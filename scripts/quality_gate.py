"""
文件版本：1.0.0
文件用途：织云 ERP 本地提交及候选提交增量检查。
功能目的：尽早发现空白错误、冲突标记、凭据、敏感文件和新增源码文件头缺失。
设计思路：使用 Git 暂存区或共同祖先至候选提交的差异，排除工作区和历史遗留内容。
实现方法：使用 Git 差异定位新增行和路径，按对象标识读取待提交文件，并复用审查文件头规则。
关键约束：只读，输出问题类型和位置，禁止输出凭据值或差异正文。
依赖与引用：Git、Python 3；Docs/规范/开发规范.md；.agents/skills/zhiyun-review/scripts/check_headers.py
初始开发人员：待确认
初始开发时间：2026-12-19
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-提交与PR检查，增加增量快速检查。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：隔离 Git 仓库验证见脚本测试结果。
测试范围与记录位置：scripts/test_quality_gate.py；Docs/项目记录/2026-12-19-提交与PR检查.md
"""

import argparse
import codecs
from dataclasses import dataclass
from functools import partial
import importlib.util
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile


HEADER_CHECKER = Path('.agents/skills/zhiyun-review/scripts/check_headers.py')
HUNK = re.compile(rb'^@@ -\d+(?:,\d+)? \+(\d+)(?:,\d+)? @@')
MARKER = re.compile(rb'^(?:[<]{7,}|[>]{7,}|[|]{7,})(?:[ \t]|$)|^={7,}[ \t]*$')
# 只采用有稳定格式的凭据。通用 password/token 变量、占位符和环境变量引用交给人工复核。
CREDENTIALS = (
    ('私钥', rb'-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY(?: BLOCK)?-----'),
    ('GitHub 令牌', rb'(?:gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9]{22}_[A-Za-z0-9]{59})(?![A-Za-z0-9_])'),
    ('GitLab 令牌', rb'glpat-[A-Za-z0-9_-]{20,}(?![A-Za-z0-9_-])'),
    ('AWS 访问密钥 ID', rb'(?:AKIA|ASIA)[A-Z0-9]{16}(?![A-Z0-9])'),
    ('Google API 密钥', rb'AIza[A-Za-z0-9_-]{35}(?![A-Za-z0-9_-])'),
    ('Slack 令牌', rb'xox[baprs]-[A-Za-z0-9-]{20,}(?![A-Za-z0-9-])'),
    ('Stripe 生产密钥', rb'(?:sk|rk)_live_[A-Za-z0-9]{16,}(?![A-Za-z0-9])'),
    ('OpenAI API 密钥', rb'sk-(?:proj-|svcacct-)?[A-Za-z0-9_-]{32,}(?![A-Za-z0-9_-])'),
)
CREDENTIALS = tuple((label, re.compile(rb'(?<![A-Za-z0-9_])' + pattern)) for label, pattern in CREDENTIALS)


class GateError(Exception):
    """检查本身失败，无法给出通过结论。"""


@dataclass(frozen=True)
class Change:
    status: str
    path: str
    old_path: str
    mode: bytes
    oid: str


def git(root, *args, allowed=(0,), env=None):
    # Git 诊断可能包含待检测文本，错误时只对外给出所执行的子命令及退出码。
    result = subprocess.run(['git', *args], cwd=root, env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                            check=False)
    if result.returncode not in allowed:
        command = args[2] if args[0] == '-c' else args[0]
        raise GateError(f'Git {command} 执行失败，退出码 {result.returncode}')
    return result


def compare(run_git, comparison, *options, allowed=(0,)):
    # 显式设置补丁格式，避免个人 Git 配置改变行前缀、路径引号、二进制转换或子模块输出。
    return run_git('-c', 'core.quotePath=true', 'diff', '--no-ext-diff', '--no-textconv', '--no-color',
                   '--src-prefix=a/', '--dst-prefix=b/', '--line-prefix=', '--submodule=short',
                   '--ignore-submodules=none', '--find-renames', '--ita-invisible-in-index',
                   *options, *comparison, '--', allowed=allowed)


def comparison_range(run_git, base, head):
    if base is not None:
        # 固定提交对象，防止比较过程中分支移动，目标分支独有的提交不算入候选改动。
        base_id = run_git('rev-parse', '--verify', '--end-of-options', f'{base}^{{commit}}').stdout.decode().strip()
        head_id = run_git('rev-parse', '--verify', '--end-of-options', f'{head}^{{commit}}').stdout.decode().strip()
        ancestor = run_git('merge-base', base_id, head_id).stdout.decode().strip()
        return ancestor, (ancestor, head_id)

    # 固定暂存比较的基线。首个提交没有 HEAD 时，Git 的 --cached 自动与空树比较。
    prior_tree = run_git('rev-parse', '--verify', '--quiet', 'HEAD^{tree}', allowed=(0, 1)).stdout.decode().strip()
    return prior_tree, ('--cached', prior_tree) if prior_tree else ('--cached',)


def changes_from_raw(raw):
    # 使用 NUL 分隔的文件名及完整 blob ID，正确读取中文、带空格和部分暂存文件。
    records = iter(raw.split(b'\0')[:-1])
    for metadata in records:
        _, mode, _, oid, status = metadata.split()
        old_path = os.fsdecode(next(records))
        kind = status[:1].decode()
        path = os.fsdecode(next(records)) if kind in ('R', 'C') else old_path
        yield Change(kind, path, old_path, mode, oid.decode())


def added_lines(patch):
    path = None
    line_number = None
    for line in patch.split(b'\n'):
        if line.startswith(b'diff --git '):
            path = None
            line_number = None
        elif (match := HUNK.match(line)) is not None:
            line_number = int(match[1])
        elif line_number is None and line.startswith(b'+++ b/'):
            # Git 给带空格的未加引号路径追加制表符。
            path = os.fsdecode(line[6:].rstrip(b'\t'))
        elif line_number is None and line.startswith(b'+++ "b/'):
            path = os.fsdecode(codecs.escape_decode(line[7:line.rfind(b'"')])[0])
        elif path is not None and line_number is not None and line.startswith(b'+'):
            yield path, line_number, line[1:].rstrip(b'\r')
            line_number += 1
        elif line_number is not None and line.startswith(b' '):
            line_number += 1


def sensitive_path(path):
    name = Path(path).name.lower()
    if name == '.env' or name.startswith('.env.') or name.endswith(('.env', '.env.local')) or '.env.' in name:
        return not name.endswith(('.example', '.sample', '.template', '.dist'))
    return name.endswith(('.key', '.p12', '.pfx', '.jks', '.keystore', '.kdbx')) or name in {
        '.git-credentials', '.netrc', '_netrc', '.pypirc', 'id_rsa', 'id_dsa', 'id_ecdsa', 'id_ed25519',
    }


def display_path(path):
    # 文件名也可能包含控制字符或可识别的凭据。保留中文并避免控制符进入终端或 CI 日志。
    data = os.fsencode(path)
    for _, pattern in CREDENTIALS:
        data = pattern.sub('[已隐藏]'.encode(), data)
    return ''.join(char if char.isprintable() else f'\\u{ord(char):04x}' for char in os.fsdecode(data))


def header_issues(run_git, prior_tree, changes):
    # 只把新增普通文件交给结构检查，原地修改、真实重命名和历史缺失由既有审查流程处理。
    new_files = [change for change in changes if change.status in ('A', 'C', 'T') and change.mode.startswith(b'100')]
    if not new_files:
        return

    # 审查器从执行脚本所在版本加载，不能从待检查文件的 Git blob 执行代码。
    checker_path = Path(__file__).resolve().parents[1] / HEADER_CHECKER
    spec = importlib.util.spec_from_file_location('zhiyun_check_headers', checker_path)
    if spec is None or spec.loader is None or not checker_path.is_file():
        raise GateError('无法加载织云审查文件头检查器')
    checker = importlib.util.module_from_spec(spec)
    # 调用共享检查器只读代码，避免在检查时生成仓库内的 Python 缓存。
    sys.dont_write_bytecode = True
    spec.loader.exec_module(checker)

    # 用基线树及差异构造待检文件集合，不把未跟踪或仅 intent-to-add 的文件当成伴随文件或引用。
    known = set()
    if prior_tree:
        names = run_git('ls-tree', '-r', '--name-only', '-z', prior_tree).stdout
        known = {os.fsdecode(path) for path in names.split(b'\0') if path}
    changed_objects = {}
    for change in changes:
        if change.status in ('R', 'D'):
            known.discard(change.old_path)
        if change.status not in ('D', 'U'):
            known.add(change.path)
            changed_objects[change.path] = change.oid

    def read(path):
        oid = changed_objects.get(path, f'{prior_tree}:{path}')
        try:
            return run_git('cat-file', 'blob', oid).stdout.decode('utf-8-sig')
        except UnicodeDecodeError:
            raise GateError(f'{display_path(path)}：文件头无法按 UTF-8 读取') from None

    for change in new_files:
        issues, _ = checker.check(change.path, read, known)
        for issue in issues or ():
            # 复用字段与引用判断，避免把待检查文件的任意字段值转进日志。
            if issue.startswith(('依赖与引用 ', '测试范围与记录位置 ')):
                issue = issue.split(' ', 1)[0] + '包含无效路径'
            yield f'{display_path(change.path)}：{display_path(issue)}'


def inspect(run_git, base, head):
    prior_tree, comparison = comparison_range(run_git, base, head)
    if head is not None:
        # 提交范围的空白规则取自候选树，不读取当前检出的 .gitattributes。
        run_git = partial(run_git, env=dict(os.environ, GIT_ATTR_SOURCE=comparison[-1]))
    changes = list(changes_from_raw(compare(run_git, comparison, '--raw', '--no-abbrev', '-z').stdout))
    checked = compare(run_git, comparison, '--check', allowed=(0, 2))
    if checked.returncode:
        yield 'git diff --check 发现空白错误或冲突标记。'

    for change in changes:
        if change.status == 'U':
            yield f'{display_path(change.path)}：存在尚未解决的 Git 合并冲突'
        if change.status in ('A', 'C', 'R', 'T') and sensitive_path(change.path):
            yield f'{display_path(change.path)}：新增敏感文件路径'

    # 凭据与冲突扫描强制显示差异，避免未暂存的 .gitattributes 或 -diff 路径属性隐藏待提交文本。
    patch = compare(run_git, comparison, '--patch', '--text', '--unified=0', '--inter-hunk-context=0',
                    '--output-indicator-new=+', '--output-indicator-old=-', '--output-indicator-context= ').stdout
    for path, line_number, line in added_lines(patch):
        if MARKER.match(line):
            yield f'{display_path(path)}:{line_number}：新增冲突标记'
        for label, pattern in CREDENTIALS:
            if pattern.search(line):
                yield f'{display_path(path)}:{line_number}：疑似凭据（{label}）'

    yield from header_issues(run_git, prior_tree, changes)


def inspect_index():
    # 保留 Git hook 提供的备选索引。复制后，三次 diff 使用同一份快照，不在仓库内写入索引或对象。
    index = git(None, 'rev-parse', '--path-format=absolute', '--git-path', 'index').stdout
    index_path = Path(os.fsdecode(index[:-1]))
    git_dir = os.fsdecode(git(None, 'rev-parse', '--absolute-git-dir').stdout[:-1])
    with tempfile.TemporaryDirectory(prefix='zhiyun-quality-') as temp:
        snapshot = Path(temp) / 'index'
        try:
            shutil.copyfile(index_path, snapshot)
        except FileNotFoundError:
            # 全新仓库尚无索引时，Git 把一个尚未创建的替代索引解释为空索引。
            pass
        # 让 Git 从该索引读取 .gitattributes，避免未暂存的差异属性影响空白检查。
        env = dict(os.environ, GIT_DIR=git_dir, GIT_INDEX_FILE=str(snapshot), GIT_OPTIONAL_LOCKS='0',
                   GIT_WORK_TREE=temp)
        env.pop('GIT_ATTR_SOURCE', None)
        return list(inspect(partial(git, temp, env=env), None, None))


def main():
    parser = argparse.ArgumentParser(description='检查暂存差异，或共同祖先至候选提交的差异。')
    parser.add_argument('--base', help='目标分支的明确提交')
    parser.add_argument('--head', help='候选提交')
    args = parser.parse_args()
    if (args.base is None) != (args.head is None):
        parser.error('--base 和 --head 必须同时指定')
    try:
        if args.base is None:
            issues = inspect_index()
        else:
            root = os.fsdecode(git(None, 'rev-parse', '--show-toplevel').stdout[:-1])
            issues = list(inspect(partial(git, root), args.base, args.head))
    except (GateError, OSError) as error:
        print(f'质量检查未完成：{error}', file=sys.stderr)
        return 2
    for issue in issues:
        print(f'质量检查：{issue}', file=sys.stderr)
    if issues:
        return 1
    print('质量检查通过。')
    return 0


if __name__ == '__main__':
    sys.exit(main())
