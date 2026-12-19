"""检查织云正式提交的独立审查证据。

文件版本：1.1.1
文件用途：暂存风险分级、审查证据登记、Git 钩子及 PR 复核。
功能目的：使每次正式提交对应实际审阅、已测且无阻断问题的候选树。
设计思路：本机以 HEAD 和暂存树定位证据，PR 以提交父节点和树重算。
实现方法：校验 JSON 证据，将经过校验的证据写入唯一 Git trailer。
关键约束：验证申报格式和对象对应关系，人员身份与执行真实性由团队审查确认。
依赖与引用：Git、Python 3、Docs/规范/智能体交付与提交检查.md
修改标记：ZY-ERP-20261219-智能体交付，兼容仅报告当前分支的引用事务。
初始开发人员：待确认（Codex 辅助）
初始开发时间：2026-12-19
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
修改标记：ZY-ERP-20261219-内部资料，分级检查器与测试纳入关键门禁
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-正式提交审查门禁
修改标记：ZY-ERP-20261219-推送与整合检查，引用事务拦截本机新合并提交。
最近测试时间：2026-12-19
测试人员：Codex 辅助
测试状态：隔离仓库本地验证；GitHub 规则启用待核。
测试范围与记录位置：scripts/test_review_gate.py、scripts/test_delivery_gate.py
"""

import argparse
from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


TRAILER = 'Zhiyun-Review'
RISK = ('low', 'medium', 'high', 'critical')
TTL = timedelta(days=7)
MAX_EVIDENCE_BYTES = 16384
COMMIT_ID = re.compile(r'[0-9a-f]{40}|[0-9a-f]{64}')
CRITICAL_PREFIXES = (
    '.github/', '.githooks/', '.gitmodules', 'scripts/review_gate.py', 'scripts/quality_gate.py',
    'scripts/delivery_gate.py', 'scripts/test_delivery_gate.py', 'scripts/test_quality_gate.py',
    'scripts/internal_docs_gate.py', 'scripts/test_internal_docs_gate.py',
    'scripts/ci_scope.py', '.agents/skills/zhiyun-review/', 'sql/', 'ruoyi-vue-plus/script/sql/',
)
HIGH_PREFIXES = ('docs/api/', 'docs/skills/', '.agents/skills/', 'ruoyi-vue-plus/ruoyi-api/')
CRITICAL_PATH = re.compile(r'payment|finance|salary|payroll|costaccount|costcalc|fundflow|资金|财务|工资|成本')
HIGH_PATH = re.compile(
    r'auth|permission|datascope|security|approval|workflow|cost|'
    r'inventory|stock|warehouse|customerorder|selforder|productionplan|materialdemand|migration|deploy|'
    r'权限|审批|反审核|财务|资金|工资|成本|库存|仓库|客户订单|自主订单|投产|物料需求|迁移|部署'
)
HIGH_DIFF = re.compile(
    rb'(?:^|[^A-Za-z])(?:hasPermi|hasRole|SaCheckPermission|SaCheckRole|PreAuthorize|'
    rb'DataPermission|DataScope|permitAll|authenticated|SecurityFilterChain|'
    rb'Propagation\.REQUIRES_NEW|ON DELETE CASCADE)(?![A-Za-z])'
)
DOC_SUFFIXES = ('.md', '.mdx', '.rst', '.adoc')


class ReviewError(Exception):
    """正式提交缺少匹配的审查证据，或门禁无法完成核验。"""


def git(*arguments, input_data=None, allowed=(0,)):
    # 仅输出失败的 Git 子命令，不把候选提交描述和证据原文传入日志。
    result = subprocess.run(
        ('git', '--no-replace-objects', *arguments), input=input_data,
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False,
    )
    if result.returncode not in allowed:
        raise ReviewError(f'Git {arguments[0]} 执行失败，退出码 {result.returncode}')
    return result.stdout


def one_line(*arguments, allowed=(0,)):
    return git(*arguments, allowed=allowed).removesuffix(b'\n').decode('ascii')


def git_path(path):
    value = git('rev-parse', '--path-format=absolute', '--git-path', path).removesuffix(b'\n')
    return Path(os.fsdecode(value))


def risk_for_path(path, is_link):
    normalized = path.casefold()
    if (is_link or normalized.startswith(CRITICAL_PREFIXES)
            or normalized.endswith(('.sql', '/compose.yml', '/compose.yaml', '/dockerfile'))
            or Path(normalized).name.startswith('docker-compose.')):
        return 'critical'
    if normalized.startswith(HIGH_PREFIXES):
        return 'high'
    if (normalized.startswith('docs/') or '/' not in normalized) and normalized.endswith(DOC_SUFFIXES):
        return 'low'
    if CRITICAL_PATH.search(normalized):
        return 'critical'
    if HIGH_PATH.search(normalized):
        return 'high'
    return 'medium'


def snapshot(base, tree):
    # 关闭改名检测，确保移动既检查旧的敏感路径也检查新的路径。
    baseline = base or git('mktree', input_data=b'').decode('ascii').strip()
    records = iter(git('diff', '--raw', '-z', '--no-renames', '--no-ext-diff', '--ignore-submodules=none',
                       baseline, tree, '--').split(b'\0')[:-1])
    paths = []
    risk = 'low'
    for metadata in records:
        old_mode, new_mode, *_ = metadata[1:].split()
        path = os.fsdecode(next(records))
        paths.append(path)
        path_risk = risk_for_path(path, any(mode in (b'120000', b'160000') for mode in (old_mode, new_mode)))
        risk = max(risk, path_risk, key=RISK.index)

    if risk == 'medium':
        # 补查普通业务文件内新增或删除的权限与事务语句，证据只能把风险向上提。
        patch = git('diff', '--patch', '--text', '--unified=0', '--no-ext-diff', '--no-textconv',
                    '--no-color', '--no-renames', baseline, tree, '--')
        if any(line[:1] in (b'+', b'-') and not line.startswith((b'+++ ', b'--- '))
               and HIGH_DIFF.search(line) for line in patch.splitlines()):
            risk = 'high'

    return {'schema': 1, 'base': base, 'tree': tree, 'risk': risk, 'paths': paths}


def index_snapshot():
    # Git 提供的 GIT_INDEX_FILE 可能是本次 git commit 的临时索引，必须沿用。
    before = one_line('rev-parse', '--quiet', '--verify', 'HEAD^{commit}', allowed=(0, 1))
    tree = one_line('write-tree')
    after = one_line('rev-parse', '--quiet', '--verify', 'HEAD^{commit}', allowed=(0, 1))
    if before != after:
        raise ReviewError('生成暂存树期间 HEAD 发生变化，请重新检查')
    return snapshot(before or None, tree)


def canonical_json(value):
    return json.dumps(value, ensure_ascii=True, sort_keys=True, separators=(',', ':'))


def unique_fields(pairs):
    value = dict(pairs)
    if len(pairs) != len(value):
        raise ReviewError('JSON 证据包含重复字段')
    return value


def read_evidence(data):
    if len(data) > MAX_EVIDENCE_BYTES:
        raise ReviewError('审查证据超过大小限制')
    try:
        return json.loads(data, object_pairs_hook=unique_fields)
    except (UnicodeError, ValueError, RecursionError):
        raise ReviewError('审查证据不是有效的 JSON') from None


def text_field(value):
    return (isinstance(value, str) and bool(value.strip())
            and value == value.strip() and all(char.isprintable() for char in value))


def passing_check(value, *extra):
    fields = {'command', 'result', *extra}
    return (isinstance(value, dict) and set(value) == fields and value['result'] == 'pass'
            and all(text_field(value[key]) for key in fields - {'result'}))


def validate(evidence, candidate, now):
    fields = {'schema', 'base', 'tree', 'risk', 'implementer', 'reviewer',
              'reviewed_at', 'verdict', 'blocking_findings', 'tests'}
    if (not isinstance(evidence, dict) or not fields.issubset(evidence)
            or set(evidence) - fields - {'isolation', 'rollback'}):
        raise ReviewError('审查证据字段缺失或不受支持')
    if type(evidence['schema']) is not int or evidence['schema'] != 1:
        raise ReviewError('不支持此审查证据版本')
    if evidence['base'] != candidate['base'] or evidence['tree'] != candidate['tree']:
        raise ReviewError('审查证据与实际提交的 HEAD / tree 不一致，请重审')
    risk = evidence['risk']
    if risk not in RISK or RISK.index(risk) < RISK.index(candidate['risk']):
        raise ReviewError(f"证据风险等级低于扫描结果 {candidate['risk']} 或无效")
    implementer, reviewer = evidence['implementer'], evidence['reviewer']
    if (not text_field(implementer) or not text_field(reviewer)
            or implementer.casefold() == reviewer.casefold()):
        raise ReviewError('必须如实登记不同的实施者与独立审查者')
    if evidence['verdict'] != 'pass' or evidence['blocking_findings'] != []:
        raise ReviewError('审查未通过或仍有未解决的阻断问题')
    tests = evidence['tests']
    if not isinstance(tests, list) or not tests or not all(passing_check(test) for test in tests):
        raise ReviewError('必须记录已执行且通过的测试命令及结果')
    if (risk in ('high', 'critical') or 'isolation' in evidence) and not passing_check(
        evidence.get('isolation'), 'environment'
    ):
        raise ReviewError('高风险及重大风险候选必须登记通过的隔离验证')
    if (risk == 'critical' or 'rollback' in evidence) and not passing_check(evidence.get('rollback')):
        raise ReviewError('重大风险候选必须登记通过的回滚验证')
    try:
        timestamp = evidence['reviewed_at']
        if not isinstance(timestamp, str) or not re.fullmatch(r'\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ', timestamp):
            raise ValueError
        reviewed = datetime.strptime(timestamp, '%Y-%m-%dT%H:%M:%SZ').replace(tzinfo=timezone.utc)
    except ValueError:
        raise ReviewError('reviewed_at 必须使用 UTC，格式为 YYYY-MM-DDTHH:MM:SSZ') from None
    if not now - TTL <= reviewed <= now:
        raise ReviewError('审查证据已过期或审查时间晚于验证时点（有效期 7 天）')
    if len(canonical_json(evidence).encode('ascii')) > MAX_EVIDENCE_BYTES:
        raise ReviewError('审查证据的 trailer 超过大小限制')


def read_file(path):
    with path.open('rb') as stream:
        return read_evidence(stream.read(MAX_EVIDENCE_BYTES + 1))


def now_utc():
    return datetime.now(timezone.utc).replace(microsecond=0)


def register(path):
    candidate = index_snapshot()
    evidence = read_file(path)
    validate(evidence, candidate, now_utc())
    target = git_path('zhiyun-review.json')
    # 仓库元目录属于当前 worktree。原子替换确保读取者看不到半份证据。
    with tempfile.NamedTemporaryFile(mode='w', encoding='ascii', dir=target.parent, delete=False) as temp:
        pending = Path(temp.name)
        try:
            temp.write(canonical_json(evidence))
            temp.flush()
            pending.replace(target)
        finally:
            pending.unlink(missing_ok=True)
    print('已登记当前 HEAD 和暂存树的审查证据。')


def verify_index():
    if git_path('MERGE_HEAD').exists():
        raise ReviewError('正式提交只接受单父提交，请重放待提交变更并重新审查')
    candidate = index_snapshot()
    try:
        evidence = read_file(git_path('zhiyun-review.json'))
    except FileNotFoundError:
        raise ReviewError('缺少本机审查证据，请先执行 inspect 和 record') from None
    validate(evidence, candidate, now_utc())
    return evidence


def review_trailers(message):
    parsed = git('interpret-trailers', '--parse', '--no-divider', input_data=message)
    for line in parsed.splitlines():
        key, _, value = line.partition(b':')
        if key.lower() == TRAILER.lower().encode('ascii'):
            yield value.strip()


def write_trailer(path):
    evidence = verify_index()
    if list(review_trailers(path.read_bytes())):
        raise ReviewError(f'提交说明已有 {TRAILER}；请删除旧 trailer 并由钩子重新写入')
    git('-c', 'trailer.where=end', 'interpret-trailers', '--in-place', '--no-divider',
        '--trailer', f'{TRAILER}: {canonical_json(evidence)}', '--', str(path.resolve()))


def commit_id(value):
    if not COMMIT_ID.fullmatch(value):
        raise argparse.ArgumentTypeError('必须传入完整的 Git 提交号')
    return value


def verify_pr(base, head):
    git('merge-base', base, head)
    commits = git('rev-list', '--reverse', f'{base}..{head}').decode('ascii').splitlines()
    if not commits:
        raise ReviewError('PR 没有找到可核验的新提交')
    failures = []
    for commit in commits:
        try:
            verify_commit(commit, checked_at=now_utc())
        except ReviewError as error:
            failures.append(f'{commit[:12]}：{error}')
    if failures:
        raise ReviewError('\n'.join(failures))
    print(f'PR 独立审查证据通过，共 {len(commits)} 个提交。')


def commit_data(commit):
    tree, parents, timestamp, message = git('show', '-s', '--format=%T%x00%P%x00%ct%x00%B', commit).split(b'\0', 3)
    return tree.decode('ascii'), parents.decode('ascii').split(), timestamp, message


def verify_commit(commit, data=None, checked_at=None):
    tree, parents, timestamp, message = data if data is not None else commit_data(commit)
    if len(parents) > 1:
        raise ReviewError('正式提交只接受单父提交，请重放待提交变更并重新审查')
    values = list(review_trailers(message))
    if len(values) != 1:
        raise ReviewError(f'必须提供且只提供一个 {TRAILER} trailer')
    try:
        committed_at = datetime.fromtimestamp(int(timestamp), timezone.utc)
    except (OverflowError, OSError, ValueError):
        raise ReviewError('提交时间超出范围') from None
    if committed_at > now_utc():
        raise ReviewError('提交时间晚于实际验证时间')
    candidate = snapshot(parents[0] if parents else None, tree)
    evidence = read_evidence(values[0])
    validate(evidence, candidate, committed_at)
    # PR 还需以运行器时钟核对有效期，提交者自填的时间不能延长旧证据寿命。
    if checked_at is not None:
        validate(evidence, candidate, checked_at)


def verify_reference():
    # 附有当前 HEAD 证据的提交必须以它为第一父节点。普通 checkout、备份引用或
    # 更新远端跟踪引用不会签发这样的新审查证据，继续由 Git 正常处理。
    # 不同 Git 版本会报告 HEAD、当前分支或两者。符号引用切换不含新提交对象。
    branch = os.fsdecode(git('symbolic-ref', '-q', 'HEAD', allowed=(0, 1)).rstrip(b'\n'))
    current = one_line('rev-parse', '--quiet', '--verify', 'HEAD^{commit}', allowed=(0, 1))
    merge_state = git_path('MERGE_HEAD').exists()
    for line in sys.stdin:
        _, new, ref = line.split()
        if ref not in ('HEAD', branch) or not COMMIT_ID.fullmatch(new) or not int(new, 16) or new == current:
            continue
        data = commit_data(new)
        # MERGE_HEAD 只约束由当前 HEAD 新生成的合并提交。恢复既有的双亲基线仍由 Git 处理。
        if merge_state and len(data[1]) > 1 and data[1][0] == current:
            raise ReviewError('本机禁止生成合并提交，请先准备并核验可快进候选')
        values = list(review_trailers(data[3]))
        if len(values) != 1:
            continue
        evidence = read_evidence(values[0])
        previous = current or None
        if isinstance(evidence, dict) and evidence.get('base') == previous:
            verify_commit(new, data)


def backup(name):
    ref = f'refs/zhiyun-backup/{name}'
    if (not 1 <= len(name) <= 80 or not name[0].isalnum()
            or any(not char.isalnum() and char not in '._-' for char in name)):
        raise ReviewError('备份名称只接受字母（含汉字）、数字、点、下划线和连字符，首字须为字母或数字')
    git('check-ref-format', ref)
    base = one_line('rev-parse', '--quiet', '--verify', 'HEAD^{commit}', allowed=(0, 1))
    tree = one_line('write-tree')
    parents = ('-p', base) if base else ()
    commit = one_line('commit-tree', tree, *parents, '-m', f'织云暂存快照 {name}')
    # 通过旧值全零要求引用原先不存在，重名时保留已有备份。
    git('update-ref', ref, commit, '0' * len(commit))
    print(f'{ref} {commit}')


def main():
    parser = argparse.ArgumentParser(description='核对织云暂存或 PR 提交的独立审查证据')
    commands = parser.add_subparsers(dest='action', required=True)
    commands.add_parser('inspect', help='输出暂存候选的 HEAD、tree、风险和路径')
    record = commands.add_parser('record', help='登记本次独立审查证据')
    record.add_argument('--file', type=Path, required=True)
    commands.add_parser('verify', help='核对本机暂存候选的审查证据')
    message = commands.add_parser('commit-msg', help='校验并写入正式提交证据 trailer')
    message.add_argument('message_file', type=Path)
    pr = commands.add_parser('verify-pr', help='逐个核对 PR 新提交的审查证据')
    pr.add_argument('--base', required=True, type=commit_id)
    pr.add_argument('--head', required=True, type=commit_id)
    commands.add_parser('verify-reference', help='核对 Git 即将更新的实际提交父节点')
    save = commands.add_parser('backup', help='将暂存树原子保存到独立本地引用')
    save.add_argument('name')
    args = parser.parse_args()

    try:
        if args.action == 'inspect':
            print(json.dumps(index_snapshot(), ensure_ascii=True, indent=2))
        elif args.action == 'record':
            register(args.file)
        elif args.action == 'verify':
            verify_index()
            print('暂存审查证据通过。')
        elif args.action == 'commit-msg':
            write_trailer(args.message_file)
        elif args.action == 'verify-pr':
            verify_pr(args.base, args.head)
        elif args.action == 'verify-reference':
            verify_reference()
        elif args.action == 'backup':
            backup(args.name)
    except (ReviewError, OSError) as error:
        print(f'审查门禁：{error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
