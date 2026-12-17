# 文件版本：1.0.0
# 文件用途：用准备交付的提交验证文件权限、依赖和指定业务用例
# 功能目的：用准备交付的提交验证文件权限、依赖和指定业务用例。
# 设计思路：在临时仓库只检出指定提交，使用该版本自己的测试入口，避免混入工作区改动。
# 实现方法：从本地 Git 获取提交，核对状态，按层安装依赖、测试和可选构建。
# 关键约束：仅运行受信任的项目提交，不接入运行库，不在检出后修补缺失文件或权限。
# 依赖与引用：Git、Python 3、pnpm、JDK、Maven Wrapper，见 Docs/规范/开发规范.md 第五节。
# 初始开发人员：JY
# 初始开发时间：2026-12-17
# 当前责任人：JY
# 最近修改人员：JY（Codex 辅助）
# 最近修改时间：2026-12-17
# 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
# 最近测试时间：2026-12-17
# 测试人员：待确认（Codex 辅助）
# 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
# 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
# 既有文件头记录（仅供追溯）
"""织云 ERP 独立检出验证，版本 1.0.0。

功能目的：用准备交付的提交验证文件权限、依赖和指定业务用例。
设计思路：在临时仓库只检出指定提交，使用该版本自己的测试入口，避免混入工作区改动。
实现方法：从本地 Git 获取提交，核对状态，按层安装依赖、测试和可选构建。
关键约束：仅运行受信任的项目提交，不接入运行库，不在检出后修补缺失文件或权限。
依赖与引用：Git、Python 3、pnpm、JDK、Maven Wrapper，见 Docs/规范/开发规范.md 第五节。
初始开发人员、当前责任人、最近修改人员：JY
初始开发时间、最近修改时间、最近测试时间：2026-12-17
修改标记：ZY-ERP-20261217-独立检出验证
测试人员：待确认。AI 辅助工具：Codex。
测试状态及范围：见 Docs/项目记录/2026-12-17-独立检出与技能验证.md。
"""
import argparse
import os
from pathlib import Path
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[1]
RUNNER = Path('.agents/skills/zhiyun-regression/scripts/run.py')


def git(folder, *args):
    """限定操作目录，任一 Git 命令失败即终止，避免误测其他版本。"""
    return subprocess.check_output(['git', *args], cwd=folder, text=True).strip()


def run(folder, *args):
    """保留逐项命令和输出，子进程失败时不生成通过结论。"""
    print('+', *args, flush=True)
    subprocess.run(args, cwd=folder, check=True)


def verify(args):
    # 先锁定完整提交号，避免验证期间原分支继续提交导致取错版本。
    sha = git(ROOT, 'rev-parse', '--verify', '--end-of-options', args.ref + '^{commit}')
    print('独立检出', sha, flush=True)
    with tempfile.TemporaryDirectory(prefix='zhiyun-checkout-') as tmp:
        checkout = Path(tmp).resolve()
        if checkout == ROOT or ROOT in checkout.parents:
            raise SystemExit('请将临时目录设置在仓库之外。')
        # 从本机仓库取单个提交，不添加远端，不修改源仓库的索引、分支或工作区。
        git(checkout, 'init', '--quiet')
        git(checkout, 'fetch', '--quiet', '--no-tags', '--depth=1', str(ROOT), sha)
        git(checkout, 'checkout', '--quiet', '--detach', sha)
        if git(checkout, 'rev-parse', 'HEAD') != sha or git(checkout, 'status', '--porcelain'):
            raise SystemExit('检出结果与目标提交不符或工作区不干净。')

        # 在执行安装和测试前暴露缺失的 Git 权限，禁止用 chmod 掩盖问题。
        backend = checkout / 'RuoYi-Vue-Plus'
        frontend = checkout / 'frontend'
        if not (checkout / RUNNER).is_file():
            raise SystemExit('目标提交缺少定向回归入口。')
        if args.layer != 'frontend':
            mode = git(checkout, 'ls-tree', 'HEAD', '--', 'RuoYi-Vue-Plus/mvnw')
            if not mode.startswith('100755 ') or not os.access(backend / 'mvnw', os.X_OK):
                raise SystemExit('Maven Wrapper 不可执行，请检查 Git 模式 100755 和检出盘的执行权限。')
            run(backend, './mvnw', '--version')
        if args.layer != 'backend':
            run(frontend, 'pnpm', 'install', '--frozen-lockfile')

        # 每组只跑一次。按指定版本的分组定义验证，保留实际用例数和跳过项。
        for suite in dict.fromkeys(args.suites):
            run(checkout, sys.executable, str(RUNNER), suite, '--layer', args.layer)
        if args.build:
            if args.layer != 'backend':
                run(frontend, 'pnpm', 'run', 'build')
            if args.layer != 'frontend':
                run(backend, './mvnw', '-B', '-pl', 'ruoyi-admin', '-am', 'package', '-DskipTests')
        print('独立检出验证通过', sha, flush=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description='在临时 Git 仓库验证本地指定提交，结束后自动清理。')
    parser.add_argument('suites', nargs='+', help='测试分组，例如 production order')
    parser.add_argument('--ref', default='HEAD', help='本地提交、标签或分支，默认 HEAD')
    parser.add_argument('--layer', choices=['frontend', 'backend', 'all'], default='all')
    parser.add_argument('--build', action='store_true', help='回归后执行所选层构建')
    try:
        verify(parser.parse_args())
    except subprocess.CalledProcessError as error:
        sys.exit(error.returncode)
