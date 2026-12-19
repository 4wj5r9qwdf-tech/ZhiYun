"""织云 PR 构建范围的回归验证。

文件版本：1.1.0
修改标记：ZY-ERP-20261219-分阶段验证，核对合并后的跨层变更
文件用途：核对改动范围选择与 Git 快照处理。
功能目的：避免错误跳过前端或后端，或将目标分支的独立提交算入 PR。
设计思路：用直接路径覆盖常见范围，再用临时 Git 仓库验证分叉和跨层重命名。
实现方法：运行标准库 unittest 断言所需检查层及失败退出状态。
关键约束：临时仓库与当前工作区隔离，不改变真实仓库状态。
依赖与引用：`scripts/ci_scope.py`、`.github/workflows/quality.yml`
初始开发人员：待确认
初始开发时间：2026-12-19
当前责任人：待确认
最近修改人员：待确认
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-提交与PR检查
最近测试时间：2026-12-19
测试人员：待确认
AI辅助工具：Codex
测试状态：本地单元测试通过。
测试范围与记录位置：`scripts/test_ci_scope.py`
"""

import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from ci_scope import required_layers


SCRIPT = Path(__file__).with_name("ci_scope.py").resolve()


class RequiredLayersTest(unittest.TestCase):
    def test_classifies_change_by_path(self):
        cases = (
            ([], (False, "none")),
            (["Docs/规范/开发规范.md", "README.md"], (False, "none")),
            (["Docs/Skills/款式档案/SKILL.md"], (False, "admin")),
            (["frontend/pnpm-lock.yaml", "Docs/任务.md"], (True, "none")),
            (["RuoYi-Vue-Plus/ruoyi-modules/ruoyi-workflow/src/Test.java"], (False, "admin")),
            (["RuoYi-Vue-Plus/ruoyi-admin/pom.xml"], (False, "reactor")),
            (["RuoYi-Vue-Plus/ruoyi-common/pom.xml", "sql/迁移.sql"], (False, "reactor")),
            (["RuoYi-Vue-Plus/ruoyi-extend/ruoyi-snailai-server/src/Test.java"], (False, "reactor")),
            (["sql/迁移.sql"], (False, "admin")),
            (["frontend/package.json", "sql/迁移.sql"], (True, "admin")),
            (["scripts/verify-checkout.py"], (True, "reactor")),
            ([".github/workflows/quality.yml"], (True, "reactor")),
            (["new-tool/config.json"], (True, "reactor")),
        )
        for paths, expected in cases:
            with self.subTest(paths=paths):
                self.assertEqual(required_layers(paths), expected)


class GitScopeTest(unittest.TestCase):
    def setUp(self):
        temporary_directory = tempfile.TemporaryDirectory()
        self.addCleanup(temporary_directory.cleanup)
        self.repo = Path(temporary_directory.name)
        # 隔离调用方的仓库、暂存区、全局钩子和签名配置。
        self.env = {key: value for key, value in os.environ.items() if not key.startswith("GIT_")}
        self.env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1")
        self.git("init", "--quiet", "--initial-branch=main")
        self.git("config", "user.email", "quality@example.test")
        self.git("config", "user.name", "Quality Test")
        self.write("frontend/旧 文件.txt")
        self.git("add", "--all")
        self.git("commit", "--quiet", "-m", "initial")
        self.git("branch", "feature")
        self.write("RuoYi-Vue-Plus/目标分支.txt")
        self.git("add", "--all")
        self.git("commit", "--quiet", "-m", "advance base")
        self.git("checkout", "--quiet", "feature")

    def git(self, *args):
        return subprocess.check_output(["git", *args], cwd=self.repo, env=self.env, text=True).strip()

    def write(self, name):
        path = self.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("scope fixture\n", encoding="utf-8")

    def scope(self, base, head):
        return subprocess.run(
            [sys.executable, str(SCRIPT), "--base", base, "--head", head],
            cwd=self.repo,
            env=self.env,
            text=True,
            capture_output=True,
        )

    def test_workflow_detects_edit_relocated_by_target_branch(self):
        # 主线把文件移到后端，源分支只修改原路径。运行工作流实际命令确定合并后的归属。
        old = "frontend/旧 文件.txt"
        (self.repo / old).write_text("scope fixture updated\n", encoding="utf-8")
        self.git("commit", "-qam", "edit existing file")
        head = self.git("rev-parse", "HEAD")
        self.git("checkout", "-q", "main")
        new = "RuoYi-Vue-Plus/ruoyi-admin/src/main/resources/fixture.txt"
        (self.repo / new).parent.mkdir(parents=True)
        self.git("mv", old, new)
        self.git("commit", "-qm", "move to backend")
        base = self.git("rev-parse", "HEAD")
        self.git("merge", "-q", "--no-edit", "feature")
        self.assertEqual(self.scope(base, head).stdout, "frontend=true\nbackend=none\n")
        workflow = (SCRIPT.parents[1] / ".github/workflows/quality.yml").read_text(encoding="utf-8")
        command, = [line.strip()[5:] for line in workflow.splitlines() if line.strip().startswith("run: python3 scripts/ci_scope.py ")]
        (self.repo / "scripts").mkdir()
        (self.repo / "scripts/ci_scope.py").write_bytes(SCRIPT.read_bytes())
        output = self.repo / "scope.out"
        env = dict(self.env, BASE_SHA=base, HEAD_SHA=head, GITHUB_SHA=self.git("rev-parse", "HEAD"),
                   GITHUB_OUTPUT=str(output))
        subprocess.run(["bash", "-euc", command], cwd=self.repo, env=env, check=True)
        self.assertEqual(output.read_text(), "frontend=false\nbackend=admin\n")

    def test_excludes_target_branch_changes(self):
        base = self.git("rev-parse", "main")
        self.write("frontend/本轮 新增.txt")
        self.git("add", "--all")
        self.git("commit", "--quiet", "-m", "frontend only")
        frontend_only = self.scope(base, self.git("rev-parse", "HEAD"))
        self.assertEqual(frontend_only.returncode, 0, frontend_only.stderr)
        self.assertEqual(frontend_only.stdout, "frontend=true\nbackend=none\n")

    def test_includes_both_rename_paths(self):
        base = self.git("rev-parse", "main")
        (self.repo / "sql").mkdir()
        self.git("mv", "frontend/旧 文件.txt", "sql/移动后\n文件.txt")
        self.git("commit", "--quiet", "-m", "move between layers")
        cross_layer = self.scope(base, self.git("rev-parse", "HEAD"))
        self.assertEqual(cross_layer.returncode, 0, cross_layer.stderr)
        self.assertEqual(cross_layer.stdout, "frontend=true\nbackend=admin\n")

    def test_failed_git_comparison_has_no_success_outputs(self):
        result = self.scope("0" * 40, self.git("rev-parse", "HEAD"))
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(result.stdout, "")


if __name__ == "__main__":
    unittest.main()
