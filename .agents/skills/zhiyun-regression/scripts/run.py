# 文件版本：1.0.0
# 文件用途：按业务分组执行现有回归
# 功能目的：按业务分组执行现有回归
# 设计思路：针对 Node、Vitest 和 Maven 读取本轮实际报告
# 实现方法：针对 Node、Vitest 和 Maven 读取本轮实际报告
# 关键约束：跳过或零用例不能冒充通过
# 依赖与引用：.agents/skills/zhiyun-regression/SKILL.md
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
"""织云定向回归入口，按现有测试文件分组，阻止零用例误报成功。
版本 1.0.0 | JY · Codex 辅助 | 2026-12-16 | ZY-ERP-20261216-开发技能
依赖 frontend/tests、Vitest、RuoYi-Vue-Plus Maven Wrapper 和 Surefire。
测试记录见 Docs/项目记录/2026-12-16-智能体协作优化.md。
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[4]
FRONT = ROOT / 'frontend'
BACK = ROOT / 'RuoYi-Vue-Plus'
# 三列分别对应纯计算、DOM 组件、服务端。未列入的业务按实际测试另行执行。
SUITES = {
    'production': ('productionPlanExtra productionPlanSpecs productionPlanMaterials',
                   'productionDemandReference', 'ProductionPlanQuantityTest ProductionPlanDeleteTest'),
    'demand': ('materialDemandAllocation', 'materialDemandWorkspace',
               'MaterialDemandPlanControllerTest MaterialDemandMissingBomTest MaterialDemandBackupRoundingTest'),
    'order': ('', 'customerOrderBrandFlow', 'CustomerOrderPriceAccessTest CustomerOrderDestinationTest'),
    'approval': ('', 'approvalPicker', 'FlwTaskControllerSecurityTest'),
    'entry': ('formKeyboard keyboardLogic', 'businessKeyboard documentBackup sessionRecovery', ''),
    'directory': ('treePanel', 'personOrgTree otherOrgTrees businessPickers', ''),
}


def check(ok, reason):
    if not ok:
        raise SystemExit(reason)


def run(folder, command):
    # 不读取或导出 ERP 登录配置。命令失败时保留真实退出状态。
    print(folder.name, *command, flush=True)
    result = subprocess.run(command, cwd=folder, stdout=subprocess.PIPE, text=True)
    if result.returncode:
        print(result.stdout[-3000:])
        raise SystemExit(result.returncode)
    return result.stdout


def frontend(node, dom):
    # 每份脚本独立计数，防止一个空文件被同组其它测试掩盖。
    for name in node.split():
        # 直接运行 node:test 文件。--test 会把没有注册用例的空文件计为一次成功。
        tap = run(FRONT, ['node', '--test-reporter=tap', f'tests/{name}.test.js'])
        passed = re.search(r'^# pass (\d+)', tap, re.M)
        check(passed and int(passed[1]) > 0, 'Node 未执行有效断言用例')
        print(name, '通过', passed[1], re.findall(r'^# (?:skipped|todo) \d+', tap, re.M))
    if dom:
        # Vitest 支持模糊匹配，核实每个预期文件都有通过的测试。
        files = [f'tests/{n}.vitest.js' for n in dom.split()]
        with tempfile.TemporaryDirectory() as tmp:
            report = Path(tmp) / 'vitest.json'
            run(FRONT, ['pnpm', 'exec', 'vitest', 'run', '--config', 'vitest.config.ts',
                        '--reporter=json', '--outputFile', str(report), *files])
            results = json.loads(report.read_text())['testResults']
            for name in files:
                cases = [a for r in results if Path(r['name']).resolve() == (FRONT / name).resolve()
                         for a in r['assertionResults']]
                passed = sum(a['status'] == 'passed' for a in cases)
                check(passed > 0, f'{name} 未执行有效用例')
                print(name, '通过', passed, '其余', len(cases) - passed)


def backend(tests):
    # -am 的上游模块可以没有同名测试，目标模块必须生成本轮报告。
    module = 'ruoyi-modules/ruoyi-workflow' if tests == 'FlwTaskControllerSecurityTest' else 'ruoyi-admin'
    start = time.time_ns()
    run(BACK, ['./mvnw', '-B', '-pl', module, '-am', '-DskipTests=false',
               '-Dtest=' + ','.join(tests.split()), '-Dsurefire.failIfNoSpecifiedTests=false', 'test'])
    for name in tests.split():
        reports = [p for p in (BACK / module / 'target/surefire-reports').glob(f'TEST-*.{name}.xml')
                   if p.stat().st_mtime_ns >= start]
        check(len(reports) == 1, f'{name} 未取得唯一的新报告')
        data = ET.parse(reports[0]).getroot().attrib
        skipped = int(data['skipped'])
        count = int(data['tests']) - skipped
        check(count > 0 and int(data['failures']) == int(data['errors']) == 0, f'{name} 未通过')
        print(name, '通过', count, '跳过', skipped)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('suite', choices=SUITES)
    parser.add_argument('--layer', choices=['frontend', 'backend', 'all'], default='all')
    args = parser.parse_args()
    node, dom, tests = SUITES[args.suite]
    if args.layer != 'backend':
        frontend(node, dom)
    if args.layer == 'backend' or (args.layer == 'all' and tests):
        check(tests, '该组没有后端预设，请指定相关 Maven 测试')
        backend(tests)
