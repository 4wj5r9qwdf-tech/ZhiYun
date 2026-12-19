"""复核织云实际待推送及本机快进整合的 Git 对象。

文件版本：1.1.0
文件用途：从 Git 待更新引用取得候选与基线，联合执行审查和质量门禁。
功能目的：拦截旧证据、跳过审核的中间提交、本机合并提交和备份外发。
设计思路：固定对象 ID，以远端真实引用选择比较范围，从受信任的本地策略树加载检查器。
实现方法：临时裸仓只读访问本地对象，逐提交校验并执行可信版本的快速测试。
关键约束：不检出候选代码、不操作当前索引或远端引用、不输出远端地址。
依赖与引用：scripts/review_gate.py、scripts/quality_gate.py、scripts/internal_docs_gate.py、.githooks/pre-push
初始开发人员：待确认
当前责任人：待确认
最近修改人员：JY
AI辅助工具：Codex
初始开发时间、最近修改时间、最近测试时间：2026-12-19
修改标记：ZY-ERP-20261219-推送与整合检查
修改标记：ZY-ERP-20261219-内部资料防误提交
测试人员：JY（测试责任，Codex 辅助执行）
测试状态：Codex 执行隔离 Git 仓库与本机裸远端回归，未操作真实远端。
测试范围与记录位置：scripts/test_delivery_gate.py
"""

import argparse
from dataclasses import dataclass
from functools import partial
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


MAIN = 'refs/heads/main'
TRUSTED_MAIN = 'refs/remotes/origin/main'
BACKUP_PREFIX = 'refs/zhiyun-backup/'
PROTECTED = {MAIN, 'refs/heads/dev'}
OID = re.compile(r'[0-9a-f]{40}|[0-9a-f]{64}')
INTERNAL_DOCS_POLICY = 'scripts/internal_docs_gate.py'
POLICY_FILES = (
    'scripts/review_gate.py', 'scripts/quality_gate.py', 'scripts/test_quality_gate.py',
    '.agents/skills/zhiyun-review/scripts/check_headers.py', INTERNAL_DOCS_POLICY,
)


class DeliveryError(Exception):
    """目标、策略或证据无法安全核验。"""


@dataclass(frozen=True)
class Update:
    head: str
    destination: str
    previous: str


def git(*args, allowed=(0,), **options):
    # 远端地址可能带有凭据，Git 失败日志只保留子命令和退出码。
    env = dict(options.pop('env', os.environ), GIT_GRAFT_FILE=os.devnull)
    result = subprocess.run(('git', '--no-replace-objects', *args), capture_output=True, check=False, env=env, **options)
    if result.returncode not in allowed:
        raise DeliveryError(f'Git {args[0]} 执行失败，退出码 {result.returncode}')
    return result


def git_line(*args, allowed=(0,)):
    return os.fsdecode(git(*args, allowed=allowed).stdout.removesuffix(b'\n'))


def resolve(ref, allow_missing=False):
    codes = (0, 1) if allow_missing else (0,)
    return git_line('rev-parse', '--quiet', '--verify', '--end-of-options', ref + '^{commit}', allowed=codes)


def ancestor(base, head):
    return git('merge-base', '--is-ancestor', base, head, allowed=(0, 1)).returncode == 0


def push_updates(lines, oid_length):
    zero = '0' * oid_length
    for line in lines:
        fields = line.split()
        if (len(fields) != 4 or any(len(fields[i]) != oid_length or not OID.fullmatch(fields[i]) for i in (1, 3))
                or not fields[2].startswith('refs/') or ((fields[0] == '(delete)') != (fields[1] == zero))):
            raise DeliveryError('Git 待推送引用格式无效')
        source, head, destination, previous = fields
        if source.startswith(BACKUP_PREFIX) or destination.startswith(BACKUP_PREFIX):
            raise DeliveryError('本机备份引用禁止推送')
        if destination in PROTECTED:
            raise DeliveryError('受保护分支仅通过 PR 更新，禁止直接推送或删除')
        if not destination.startswith(('refs/heads/', 'refs/tags/')):
            raise DeliveryError('只接受功能分支及发布标签引用')
        yield Update('' if head == zero else head, destination, '' if previous == zero else previous)


def remote_commit(oid):
    commit = resolve(oid, allow_missing=True)
    if not commit:
        raise DeliveryError('本机缺少实际推送目标的基线或旧提交，请先从该目标获取后重试')
    return commit


def advertised_main(destination):
    # pre-push 的第二参数是实际推送地址，可能不同于同名 remote 的 fetch 地址。
    fields = git('ls-remote', '--refs', '--', destination, MAIN).stdout.split()
    if len(fields) != 2 or fields[1] != MAIN.encode() or not OID.fullmatch(fields[0].decode('ascii')):
        raise DeliveryError('实际推送目标未提供唯一的 main 基线')
    return remote_commit(fields[0].decode('ascii'))


def check_push(destination):
    object_format = git_line('rev-parse', '--show-object-format')
    updates = list(push_updates(sys.stdin, {'sha1': 40, 'sha256': 64}[object_format]))
    if not updates:
        return
    main = advertised_main(destination)
    backups = git_line('for-each-ref', '--format=%(objectname)', BACKUP_PREFIX).splitlines()
    ranges = set()
    for update in updates:
        if not update.head:
            if update.previous and update.destination.startswith('refs/heads/'):
                latest = remote_commit(update.previous)
                if not ancestor(latest, main):
                    raise DeliveryError('远端分支尖端尚未并入实际目标的 main，禁止删除')
            continue

        head = resolve(update.head)
        if any(ancestor(backup, head) for backup in backups):
            raise DeliveryError('候选包含本机备份提交，禁止通过分支、对象号或标签推送')
        if update.destination.startswith('refs/tags/'):
            if not ancestor(head, main):
                raise DeliveryError('发布标签须指向已并入实际目标 main 的提交')
            continue
        previous = remote_commit(update.previous) if update.previous else ''
        if git('merge-base', main, head, allowed=(0, 1)).returncode:
            raise DeliveryError('候选提交与实际目标 main 没有共同历史')
        # 将远端未合并分支回退到旧节点或主线会丢弃增量，效果等同绕过删除检查。
        if (previous and not ancestor(previous, head) and not ancestor(previous, main)
                and (ancestor(head, previous) or ancestor(head, main))):
            raise DeliveryError('远端分支仍有未合并提交，禁止回退到不含新提交的版本')
        # 既不把旧目标包含的对象重复视作本次推送，也不把其他本地分支当成排除基线。
        ranges.add((head, main, previous))

    if ranges:
        verify_in_isolation(sorted(ranges))
    print(f'推送检查通过，共 {len(updates)} 个引用，远端 main {main}。', flush=True)


def check_merge(base_ref, head_ref, policy=None):
    base, head = resolve(base_ref), resolve(head_ref)
    if not ancestor(base, head):
        raise DeliveryError('候选无法快进到目标。请在独立工作树重放变更并对新基线重新审查')
    trusted = resolve(TRUSTED_MAIN, allow_missing=True)
    # GitHub 已并入 main 的历史可快进同步，包括服务端已有的合并提交。
    if base != head and not (trusted and ancestor(head, trusted)):
        verify_in_isolation([(head, base, trusted)], policy)
    print(f'整合检查通过，目标 {base}，候选 {head}。', flush=True)


def policy_commit(explicit=None):
    pinned = git_line('config', '--local', '--get', 'zhiyun.policyCommit', allowed=(0, 1))
    policy = resolve(explicit or pinned or TRUSTED_MAIN, allow_missing=True)
    if not policy:
        raise DeliveryError('缺少本地可信规则。请获取 origin/main 或指明已核验的本地策略提交')
    return policy


def read_policy_file(commit, path):
    entry = git('ls-tree', '-z', commit, '--', path).stdout
    if not entry and path == INTERNAL_DOCS_POLICY:
        # 首次启用允许使用随本机钩子安装的检查器。基线包含该规则后始终使用可信提交版本。
        return Path(__file__).with_name('internal_docs_gate.py').read_bytes()
    if not entry.startswith((b'100644 blob ', b'100755 blob ')):
        raise DeliveryError(f'可信规则提交缺少普通文件 {path}')
    return git('cat-file', 'blob', f'{commit}:{path}').stdout


def verify_in_isolation(ranges, policy_ref=None):
    if git_line('rev-parse', '--is-shallow-repository') == 'true':
        raise DeliveryError('浅克隆无法完整比较历史，请先获取完整历史')
    policy = policy_commit(policy_ref)
    objects = git_line('rev-parse', '--path-format=absolute', '--git-path', 'objects')
    if '\n' in objects:
        raise DeliveryError('对象库路径包含换行，无法安全建立隔离检查')
    # 隔离 Git 配置、索引和工作区，不运行候选的钩子、差异驱动或测试脚本。
    environment = {key: value for key, value in os.environ.items() if not key.startswith(('GIT_', 'PYTHON'))}
    environment.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM='1', GIT_ATTR_NOSYSTEM='1')
    with tempfile.TemporaryDirectory(prefix='zhiyun-delivery-') as directory:
        root = Path(directory)
        for name in POLICY_FILES:
            file = root / name
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(read_policy_file(policy, name))
        bare = root / 'objects.git'
        git('init', '--bare', '--quiet', '--template=', f"--object-format={git_line('rev-parse', '--show-object-format')}",
            str(bare), cwd=root, env=environment)
        (bare / 'objects' / 'info' / 'alternates').write_bytes(os.fsencode(objects) + b'\n')
        internal_docs = policy_module('internal_docs_gate', root)
        try:
            # 本机的路径规则只传给隔离子进程，不写入可信树、命令参数或日志。
            private_paths = internal_docs.local_paths()
        except internal_docs.InternalDocsError as error:
            raise DeliveryError(str(error)) from None
        print(f'使用可信策略 {policy} 核对候选对象。', flush=True)
        result = subprocess.run((sys.executable, '-I', '-B', str(Path(__file__).resolve()), 'verify-objects', str(root)),
                                input=json.dumps((ranges, private_paths)), text=True, cwd=bare, env=environment,
                                check=False)
        if result.returncode:
            raise DeliveryError('候选审查、静态检查或快速测试失败')


def policy_module(name, folder):
    spec = importlib.util.spec_from_file_location(name, folder / 'scripts' / f'{name}.py')
    module = importlib.util.module_from_spec(spec)
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module


def verify_objects(folder):
    # 该子进程的 cwd 是临时裸仓。逐提交检查可识别随后删除的敏感内容或短暂出现的坏文件。
    review = policy_module('review_gate', folder)
    quality = policy_module('quality_gate', folder)
    internal_docs = policy_module('internal_docs_gate', folder)
    commits = set()
    ranges, private_paths = json.load(sys.stdin)
    for head, baseline, extra in ranges:
        commits.update(git_line('rev-list', head, '--not', baseline, *((extra,) if extra else ())).splitlines())
    checked_at = review.now_utc()
    candidates = [(commit, review.commit_data(commit)) for commit in sorted(commits)]
    for commit, data in candidates:
        try:
            # 所有引用新增对象先查内部分级，再进入会为普通问题报告文件路径的审查。
            internal_docs.check_commit(commit, data[1], private_paths)
        except internal_docs.InternalDocsError as error:
            raise DeliveryError(f'内部资料检查：{error}') from None
    for commit, data in candidates:
        try:
            review.verify_commit(commit, data, checked_at=checked_at)
            # 所有待检提交须继承目标历史，根提交不应落在新提交范围。
            if not data[1]:
                raise DeliveryError('候选包含无父节点的独立提交')
            issues = list(quality.inspect(partial(quality.git, Path.cwd()), data[1][0], commit))
            if issues:
                raise DeliveryError('\n'.join(issues))
        except (review.ReviewError, quality.GateError, DeliveryError) as error:
            raise DeliveryError(f'{commit[:12]}：{error}') from None

    if commits:
        result = subprocess.run((sys.executable, '-I', '-B', str(folder / 'scripts' / 'test_quality_gate.py')),
                                cwd=folder, check=False)
        if result.returncode:
            raise DeliveryError('可信规则的快速 Git 回归测试失败')
        print(f'审查证据与静态检查通过，共 {len(commits)} 个提交。', flush=True)


def main():
    parser = argparse.ArgumentParser(description='从可信规则复核实际待推送或整合的织云提交')
    commands = parser.add_subparsers(dest='action', required=True)
    push = commands.add_parser('pre-push', help=argparse.SUPPRESS)
    push.add_argument('remote')
    push.add_argument('destination')
    merge = commands.add_parser('verify-merge', help='在独立裸仓检查目标与可快进候选')
    merge.add_argument('--base', required=True)
    merge.add_argument('--head', required=True)
    merge.add_argument('--policy', help='已独立确认的本地规则提交，默认使用安装版本或 origin/main')
    verify = commands.add_parser('verify-objects', help=argparse.SUPPRESS)
    verify.add_argument('folder', type=Path)
    args = parser.parse_args()

    try:
        if args.action == 'pre-push':
            check_push(args.destination)
        elif args.action == 'verify-merge':
            check_merge(args.base, args.head, args.policy)
        elif args.action == 'verify-objects':
            verify_objects(args.folder)
    except (DeliveryError, OSError, UnicodeError) as error:
        print(f'交付检查：{error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
