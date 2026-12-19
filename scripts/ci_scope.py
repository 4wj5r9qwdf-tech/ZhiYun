"""织云 PR 构建范围计算。

文件版本：1.0.0
文件用途：选出需要构建及测试的前端、后端层。
功能目的：让纯文档改动跳过应用构建，同时覆盖共享配置、迁移及文件移动。
设计思路：以 PR 的共同祖先为起点，无法归入已知范围的改动检查两层。
实现方法：读取 Git 以空字符分隔的路径，输出前端开关和后端 Maven 范围。
关键约束：只接受完整提交号。Git 查询失败时立即退出。
依赖与引用：`.github/workflows/quality.yml`、`scripts/test_ci_scope.py`
初始开发人员：待确认
初始开发时间：2026-12-19
当前责任人：待确认
最近修改人员：待确认
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-提交与PR检查
最近测试时间：2026-12-19
测试人员：待确认
AI辅助工具：Codex
测试状态：本地范围单元测试与 Git 历史验证通过。
测试范围与记录位置：`scripts/test_ci_scope.py`
"""

import argparse
import os
import re
import subprocess


# ruoyi-admin 的默认依赖覆盖这些业务模块。员工 Skill 是 ruoyi-ai 运行和测试读取的数据。
ERP_PATHS = (
    "Docs/Skills/",
    "sql/",
    "RuoYi-Vue-Plus/ruoyi-admin/",
    "RuoYi-Vue-Plus/ruoyi-api/",
    "RuoYi-Vue-Plus/ruoyi-modules/ruoyi-ai/",
    "RuoYi-Vue-Plus/ruoyi-modules/ruoyi-demo/",
    "RuoYi-Vue-Plus/ruoyi-modules/ruoyi-job/",
    "RuoYi-Vue-Plus/ruoyi-modules/ruoyi-system/",
    "RuoYi-Vue-Plus/ruoyi-modules/ruoyi-workflow/",
)


def commit_sha(value):
    if not re.fullmatch(r"[0-9a-f]{40}|[0-9a-f]{64}", value):
        raise argparse.ArgumentTypeError("必须传入完整的 Git 提交号")
    return value


def changed_paths(base, head):
    # 使用共同祖先排除目标分支独有的提交。重命名拆为删除和新增，使跨层移动检查两层。
    result = subprocess.check_output(
        ["git", "diff", "--name-only", "--no-renames", "-z", f"{base}...{head}", "--"]
    )
    return [os.fsdecode(path) for path in result.split(b"\0") if path]


def required_layers(paths):
    frontend = False
    backend = "none"
    for path in paths:
        if path.startswith("frontend/"):
            frontend = True
        elif path.startswith(ERP_PATHS) and not path.endswith("/pom.xml"):
            if backend == "none":
                backend = "admin"
        # 共享依赖、父 POM、独立模块和构建配置需覆盖 Maven 的完整项目列表。
        elif path.startswith("RuoYi-Vue-Plus/"):
            backend = "reactor"
        elif not (path.startswith("Docs/") or path in {"AGENTS.md", "README.md", "LICENSE"}):
            frontend = True
            backend = "reactor"
    return frontend, backend


def main():
    parser = argparse.ArgumentParser(description="计算 PR 必须执行的应用检查层")
    parser.add_argument("--base", required=True, type=commit_sha)
    parser.add_argument("--head", required=True, type=commit_sha)
    args = parser.parse_args()

    frontend, backend = required_layers(changed_paths(args.base, args.head))
    print(f"frontend={str(frontend).lower()}")
    print(f"backend={backend}")


if __name__ == "__main__":
    main()
