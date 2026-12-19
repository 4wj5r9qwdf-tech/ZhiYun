#!/bin/sh
# 文件版本：1.2.0
# 文件用途：验证真实 Git 提交能否触发本地检查
# 功能目的：避免仅单测脚本而遗漏钩子路径、可执行权限和暂存隔离
# 设计思路：复制本次检出的钩子与依赖，在临时仓库提交正常与异常数据
# 实现方法：保留原执行权限，用提交结果、拒绝原因和提交树共同断言
# 关键约束：不操作业务仓库索引，不读取开发人员身份配置
# 依赖与引用：scripts/quality_gate.py、scripts/review_gate.py、scripts/internal_docs_gate.py、.agents/skills/zhiyun-review/scripts/check_headers.py
# 初始开发人员：待确认
# 当前责任人：待确认
# 最近修改人员：JY
# AI辅助工具：Codex
# 初始开发时间、最近修改时间、最近测试时间：2026-12-19
# 修改标记：ZY-ERP-20261219-正式提交审查门禁
# 修改标记：ZY-ERP-20261219-内部资料防误提交
# 测试人员：JY（测试责任，Codex 辅助执行）
# 测试状态：Codex 在隔离仓库执行真实提交和拒绝用例，通过
# 测试范围与记录位置：scripts/test_pre_commit.sh
set -eu
# 清除继承的 Git 仓库定位信息，防止从钩子中调用时写入调用方暂存区。
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GIT_COMMON_DIR GIT_OBJECT_DIRECTORY GIT_ALTERNATE_OBJECT_DIRECTORIES
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/scripts" "$tmp/.agents/skills/zhiyun-review/scripts"
cp -R .githooks "$tmp/"
cp scripts/quality_gate.py scripts/review_gate.py scripts/internal_docs_gate.py "$tmp/scripts/"
cp .agents/skills/zhiyun-review/scripts/check_headers.py "$tmp/.agents/skills/zhiyun-review/scripts/"
cd "$tmp"
git init -q
git config user.name QualityTest
git config user.email quality@example.invalid
git config core.hooksPath .githooks
record_fixture_review() {
    python3 - <<'PYCODE'
from datetime import datetime, timezone
import json
from pathlib import Path
import subprocess

review = json.loads(subprocess.check_output(["python3", "-B", "scripts/review_gate.py", "inspect"]))
review.pop("paths")
review.update(implementer="Fixture Developer", reviewer="Fixture Reviewer",
              reviewed_at=datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
              verdict="pass", blocking_findings=[],
              tests=[{"command": "scripts/test_pre_commit.sh (fixture)", "result": "pass"}])
Path("review-fixture.json").write_text(json.dumps(review), encoding="utf-8")
PYCODE
    python3 -B scripts/review_gate.py record --file review-fixture.json
}
printf '初始\n' > '中文 文件.txt'
git add -- '中文 文件.txt'
record_fixture_review
git commit -qm init
# 暂存区有冲突，即使工作区已修好也不能提交。
printf '%s HEAD\n' '<<<<<<<' >> '中文 文件.txt'
git add -- '中文 文件.txt'
printf '正常\n' > '中文 文件.txt'
if git commit -qm rejected >log 2>&1; then exit 1; fi
grep -q '冲突标记' log
# 反向验证，未暂存的冲突不能阻止干净的提交，也不得混入提交树。
git add -- '中文 文件.txt'
printf '%s HEAD\n' '<<<<<<<' >> '中文 文件.txt'
record_fixture_review
git commit -qm accepted
test "$(git show 'HEAD:中文 文件.txt')" = '正常'
test -n "$(git diff --name-only)"
printf 'placeholder\n' > .env
git add -f .env
if git commit -qm rejected >log 2>&1; then exit 1; fi
grep -q '敏感文件' log
test "$(git rev-list --count HEAD)" = 2
# 独立检查先于既有质量门禁，并且不会在拒绝日志输出合成正文。
git restore --staged .env
printf '%s%s\n%s\n' '资料分级' '：内部' '仅本地的合成资料正文' > '合成 资料.txt'
git add -- '合成 资料.txt'
if git commit -qm rejected >log 2>&1; then exit 1; fi
grep -q '内部资料分级标志' log
if grep -q '仅本地的合成资料正文' log; then exit 1; fi
test "$(git rev-list --count HEAD)" = 2
echo '隔离提交测试通过'
