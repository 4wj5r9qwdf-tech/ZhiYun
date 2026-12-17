# 文件版本：1.0.0
# 文件用途：按表名、接口或字段查找业务引用
# 功能目的：按表名、接口或字段查找业务引用
# 设计思路：使用 Git 路径和 ripgrep 找定义及使用证据，按文件和结果上限打印位置
# 实现方法：使用 Git 路径和 ripgrep 找定义及使用证据，按文件和结果上限打印位置
# 关键约束：只作定位，不能把同名命中当成业务联动
# 依赖与引用：.agents/skills/zhiyun-impact/SKILL.md
# 初始开发人员：待追溯
# 初始开发时间：待追溯
# 当前责任人：待确认
# 最近修改人员：JY（Codex 辅助）
# 最近修改时间：2026-12-17
# 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
# 最近测试时间：2026-12-17
# 测试人员：待确认（Codex 辅助）
# 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
# 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
"""织云流程证据定位。按实际表名、字段、路由或类名列出定义与引用位置。
版本 1.0.0 | JY · Codex 辅助 | 2026-12-16 | ZY-ERP-20261216-开发技能
依赖 Git 和 ripgrep。测试记录见 Docs/项目记录/2026-12-16-智能体协作优化.md。
"""
import argparse
from pathlib import Path
import subprocess

# 仅在工程源码、业务契约与测试中找字面量，不输出原始数据或代码行。
AREAS = {
    '规范与任务': ['Docs/功能任务', 'Docs/规划', 'Docs/地基'],
    '契约与技能': ['Docs/API', 'Docs/Skills'],
    '前端': ['frontend/src'],
    '服务端': ['RuoYi-Vue-Plus/ruoyi-admin/src/main', 'RuoYi-Vue-Plus/ruoyi-modules/*/src/main'],
    '数据结构': ['sql'],
    '测试': ['frontend/tests', 'RuoYi-Vue-Plus/ruoyi-admin/src/test', 'RuoYi-Vue-Plus/ruoyi-modules/*/src/test'],
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('keys', nargs='+', help='区分大小写，多个关键字取并集')
    parser.add_argument('--limit', type=int, default=6, help='每类最多显示的文件数')
    args = parser.parse_args()
    if args.limit < 1 or any(not k.strip() or '\n' in k for k in args.keys):
        parser.error('需要有效的单行搜索词和正数上限')
    root = Path(subprocess.check_output(['git', 'rev-parse', '--show-toplevel'], text=True).strip())
    found = False
    for label, patterns in AREAS.items():
        folders = sorted(p.relative_to(root) for pat in patterns for p in root.glob(pat)
                         if p.is_dir() and p.resolve().is_relative_to(root))
        if not folders:
            print(label, '目录缺失')
            continue
        # 每个文件只列首个位置。退出码 1 代表未命中，读取错误必须单独报告。
        command = ['rg', '--no-config', '-F', '-n', '--no-heading', '--with-filename',
                   '--only-matching', '--max-count', '1', '--glob', '*.{java,xml,ts,js,mjs,vue,sql,md}']
        for key in args.keys:
            command.extend(['-e', key])
        result = subprocess.run([*command, '--', *folders], cwd=root, stdout=subprocess.PIPE, text=True)
        if result.returncode not in (0, 1):
            raise SystemExit(result.returncode)
        hits = sorted({line.split(':', 1)[0]: line for line in result.stdout.splitlines()}.values())
        print(label, len(hits), '个文件，显示', min(args.limit, len(hits)))
        found |= bool(hits)
        for hit in hits[:args.limit]:
            print(' ', hit)
    if not found:
        raise SystemExit('没有字面命中。请改用实际字段名、路由片段、表名或 JSON 键，不可据此判断无影响。')


if __name__ == '__main__':
    main()
