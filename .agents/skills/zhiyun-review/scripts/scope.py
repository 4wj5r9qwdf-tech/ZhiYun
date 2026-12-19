# 文件版本：1.2.0
# 文件用途：枚举待审 Git 变更及关注点
# 功能目的：枚举待审 Git 变更及关注点
# 设计思路：以 NUL 分隔路径，分别打印暂存、工作区、新增或提交范围
# 实现方法：以 NUL 分隔路径，分别打印暂存、工作区、新增或提交范围
# 关键约束：路径提示不构成缺陷或授权
# 依赖与引用：.agents/skills/zhiyun-review/SKILL.md
# 初始开发人员：待追溯
# 初始开发时间：待追溯
# 当前责任人：待确认
# 最近修改人员：JY（Codex 辅助）
# 最近修改时间：2026-12-19
# 修改标记：ZY-ERP-20261219-提交与PR检查，固定审查版本和复测证据
# 最近测试时间：2026-12-19
# 测试人员：待确认（Codex 辅助）
# 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
# 测试范围与记录位置：`Docs/项目记录/2026-12-19-提交与PR检查.md`
"""织云审查范围清单。只读 Git 路径，区分提交、暂存、未暂存及新增文件。
版本 1.2.0 | Codex 辅助 | 2026-12-19
依赖 Git。测试记录见 Docs/项目记录/2026-12-19-提交与PR检查.md。
"""
import argparse
import os
from pathlib import Path
import subprocess


def git(*args):
    # 关闭外部差异程序，路径用 NUL 分隔，兼容有空格和中文的文件名。
    return subprocess.check_output(['git', *args])


def concerns(path):
    # 仅提示需要阅读的边界，不从文件名推断缺陷或授权。
    name = Path(path).name.lower()
    if name.startswith('.env') or name.endswith(('.key', '.pem', '.p12', '.log')):
        return '配置或敏感材料，勿展开内容'
    labels = []
    if path.endswith('.sql'):
        labels.append('空库/升级/存量数据')
    if path.startswith('frontend/src/'):
        labels.append('回填/ID精度/权限/错误恢复')
    if '/src/main/' in path and path.endswith(('.java', '.xml')):
        labels.append('服务端鉴权/状态/并发/事务')
    if any(key in path.lower() for key in ('mcp', 'snailai', 'docs/api/', 'docs/skills/')):
        labels.append('工具契约/员工权限/确认')
    if 'test' in path.lower():
        labels.append('断言/负例/模拟边界')
    return '、'.join(labels) or '核对用途与依赖'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument('--base', help='与待审版本比较的基线')
    modes.add_argument('--staged', action='store_true', help='只列出本次提交的暂存文件')
    parser.add_argument('--head', help='指定待审提交，配合 --base 使用')
    parser.add_argument('paths', nargs='*', help='相对仓库根目录的文件或目录')
    args = parser.parse_args()
    os.chdir(os.fsdecode(git('rev-parse', '--show-toplevel')).rstrip('\n'))
    diff = ['diff', '--no-ext-diff', '--no-renames', '--name-only', '-z']
    if args.head and not args.base:
        parser.error('--head 必须与 --base 一起使用')
    if args.base:
        # 限定到提交快照，不混入未提交文件，也不拉取远端。
        base = git('rev-parse', '--verify', '--end-of-options', args.base + '^{commit}').decode().strip()
        head = git('rev-parse', '--verify', '--end-of-options', (args.head or 'HEAD') + '^{commit}').decode().strip()
        ancestor = git('merge-base', base, head).decode().strip()
        print('共同祖先', ancestor, '待审提交', head)
        groups = {'已提交': [*diff, ancestor, head]}
    elif args.staged:
        groups = {'暂存': [*diff, '--cached']}
    else:
        groups = {'暂存': [*diff, '--cached'], '工作区': diff,
                  '未跟踪': ['ls-files', '--others', '--exclude-standard', '-z']}
    # 分层保留同一文件的两种修改，避免相反修改被抵消。
    for label, command in groups.items():
        data = git('--literal-pathspecs', *command, '--', *args.paths)
        paths = [os.fsdecode(item) for item in data.split(b'\0') if item]
        print(label, len(paths))
        for path in paths:
            print(repr(path), concerns(path))


if __name__ == '__main__':
    main()
