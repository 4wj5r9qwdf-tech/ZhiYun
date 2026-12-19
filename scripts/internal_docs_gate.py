"""核对即将提交或同步的内部资料。

文件版本：1.0.0
文件用途：织云暂存区及候选提交的内部资料检查。
功能目的：防止受限路径或已分级内容进入公开 Git 历史。
设计思路：按 Git 对象核对改动的存续路径和 blob，逐提交追查后续删除掩盖的新增内容。
实现方法：从 Git 索引或提交取得改动及对象号，检查分类标志和受限路径。
关键约束：只读，不输出文件名、匹配内容或本地路径配置。
依赖与引用：.githooks/pre-commit、scripts/delivery_gate.py
初始开发人员：JY
初始开发时间：2026-12-19
当前责任人：JY
最近修改人员：JY
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-内部资料防误提交
最近测试时间：2026-12-19
测试人员：JY（测试责任，Codex 辅助执行）
测试状态：Codex 执行隔离索引、提交历史与裸仓对象回归，未操作真实远端。
测试范围与记录位置：scripts/test_internal_docs_gate.py、scripts/test_delivery_gate.py
"""

import argparse
import os
import subprocess
import sys


PATH_KEY = 'zhiyun.internalPath'
DEFAULT_PATHS = ('Docs/内部/'.encode(),)
SPACE = '([[:blank:]]|　)*'
RESTRICTED_LEVELS = '内部|待确认|未确认|未分级|受限|绝密|机密|秘密|保密|未公开|禁止公开'
CLASSIFICATIONS = (
    # 旧内部主题的归档进度也可能残留在公开文档的注释内。
    f'修改标记{SPACE}(:|：).*-(联调第[0-9]+题|开发联调测试服务器，归档第|研发运维管理平台，第)',
    f'资料分级{SPACE}(:|：){SPACE}({RESTRICTED_LEVELS})',
    f'内部规划{SPACE}(,|，){SPACE}按第{SPACE}[0-9]+{SPACE}题禁止向公开仓库同步全文',
    f'文件用途{SPACE}(:|：){SPACE}织云开发联调测试服务器决策记录',
)
# 读取 Git 对象，不执行 diff 驱动。保留原始字节及对象号，避免中文路径或带换行文件名误解析。
RAW_DIFF = (
    '--raw', '-z', '--no-abbrev', '--no-ext-diff', '--no-textconv', '--no-color',
    '--no-relative', '--ignore-submodules=none', '--find-renames=50%', '-l0',
)


class InternalDocsError(Exception):
    """检查发现受限资料，或 Git 无法证明所查对象可安全同步。"""


def git(*args, allowed=(0,)):
    env = dict(os.environ, GIT_GRAFT_FILE=os.devnull, GIT_OPTIONAL_LOCKS='0', LC_ALL='C')
    result = subprocess.run(('git', '--no-replace-objects', *args), env=env,
                            stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False)
    if result.returncode not in allowed:
        # Git 错误文本也可能包含受限文件名或本地配置信息。
        raise InternalDocsError(f'无法读取 Git {args[0]} 检查对象，退出码 {result.returncode}')
    return result


def local_paths():
    """从本机 Git 配置读取补充的单文件或目录规则。尾斜杠表示整个目录。"""
    raw = git('config', '--local', '-z', '--get-all', PATH_KEY, allowed=(0, 1)).stdout
    paths = raw.split(b'\0')[:-1]
    for path in paths:
        if any(part in (b'', b'.', b'..') for part in path.removesuffix(b'/').split(b'/')):
            raise InternalDocsError(f'{PATH_KEY} 须使用仓库相对路径，目录以斜杠结尾')
    return tuple(os.fsdecode(path) for path in paths)


def check_changes(raw, paths):
    """核对变更后保留的路径与内容。Git 识别出的受限来源改名同样禁止。"""
    restricted = (*DEFAULT_PATHS, *(os.fsencode(path) for path in paths))

    def denied(path):
        return any(path == rule.rstrip(b'/') or (rule.endswith(b'/') and path.startswith(rule))
                   for rule in restricted)

    records = iter(raw.split(b'\0')[:-1])
    blobs = set()
    for metadata in records:
        _, mode, _, oid, status = metadata.split()
        path = next(records)
        kind = status[:1]
        if kind == b'D':
            # 旧路径或旧正文的删除是清理步骤，跳过已从新树移除的对象。
            continue
        if kind in (b'R', b'C'):
            source, path = path, next(records)
            if denied(source):
                raise InternalDocsError('发现受限来源改名或复制，请核对本机 Git 变更。')
        if denied(path):
            raise InternalDocsError('发现受限路径，请核对本机 Git 变更。')
        if mode.startswith(b'100') or mode == b'120000':
            blobs.add(oid)

    # 直接以对象号搜索完整 blob。--quiet 禁止正文和路径进入诊断，--text 覆盖自定义二进制属性。
    pattern_args = [option for pattern in CLASSIFICATIONS for option in ('-e', pattern)]
    blobs = sorted(blobs)
    for start in range(0, len(blobs), 256):
        result = git('grep', '--quiet', '--text', '--extended-regexp', '--no-textconv', *pattern_args,
                     *blobs[start:start + 256], '--', allowed=(0, 1))
        if result.returncode == 0:
            raise InternalDocsError('发现内部资料分级标志，请核对本机 Git 变更。')


def check_commit(commit, parents, paths):
    """以第一父提交为基线，检查本提交引入的内容，包括合并结果。"""
    objects = (parents[0], commit) if parents else (commit,)
    raw = git('diff-tree', '--root', '--no-commit-id', '-r', *RAW_DIFF, *objects, '--').stdout
    try:
        check_changes(raw, paths)
    except InternalDocsError as error:
        raise InternalDocsError(f'{commit[:12]}：{error}') from None


def resolve(ref):
    return git('rev-parse', '--verify', '--end-of-options', f'{ref}^{{commit}}').stdout.decode('ascii').strip()


def check_history(head, bases, paths):
    # 从明确基线排除已知的提交，包含候选中的中间提交，防止最终树已删除导致误判。
    if git('rev-parse', '--is-shallow-repository').stdout == b'true\n':
        raise InternalDocsError('浅克隆无法核对完整历史，请先获取完整历史。')
    head_id = resolve(head)
    base_ids = [resolve(ref) for ref in bases]
    revisions = git('rev-list', '--parents', head_id, '--not', *base_ids).stdout.decode('ascii')
    for line in revisions.splitlines():
        commit, *parents = line.split()
        check_commit(commit, parents, paths)


def main():
    parser = argparse.ArgumentParser(description='检查 Git 暂存区，或检查新提交的内部资料分级及路径。')
    parser.add_argument('--head', help='待检查的候选提交')
    parser.add_argument('--base', action='append', default=[], help='排除已知历史的基线，可重复指定')
    args = parser.parse_args()
    if args.base and args.head is None:
        parser.error('--base 必须与 --head 一起指定')
    try:
        paths = local_paths()
        if args.head is None:
            # --cached 使用 Git 提供的实际索引，包括按路径提交时的备选索引。
            raw = git('diff', '--cached', '--ita-invisible-in-index', *RAW_DIFF, '--').stdout
            check_changes(raw, paths)
        else:
            check_history(args.head, args.base, paths)
    except (InternalDocsError, OSError) as error:
        # OSError 可能包含配置或仓库的真实磁盘路径，只输出中性错误。
        message = str(error) if isinstance(error, InternalDocsError) else '无法启动 Git 检查。'
        print(f'内部资料检查：{message}', file=sys.stderr)
        return 1
    print('内部资料检查通过。')
    return 0


if __name__ == '__main__':
    sys.exit(main())
