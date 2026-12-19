"""用临时 Git 仓库验证织云审查证据的正反例。

文件版本：1.1.1
修改标记：ZY-ERP-20261219-分阶段验证，覆盖推送和合并结果
文件用途：覆盖风险、证据绑定、Git 钩子、独立备份及 PR 复核。
功能目的：验证有效证据能够完成提交，缺失、过期、阻断或错绑会被拒绝。
设计思路：独立创建的 Git 仓库执行真实 Git 操作并读取提交对象。
实现方法：保存合成审查证据，模拟正常提交、临时快照和绕过本机检查后的远端复核。
关键约束：不接触项目内容、现有提交、用户 Git 配置或业务服务。
依赖与引用：scripts/review_gate.py、scripts/test_pre_commit.sh
修改标记：ZY-ERP-20261219-智能体交付，兼容仅报告当前分支的引用事务。
初始开发人员：待确认（Codex 辅助）
初始开发时间：2026-12-19
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
修改标记：ZY-ERP-20261219-内部资料，分级检查器与测试纳入关键门禁
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-正式提交审查门禁
最近测试时间：2026-12-19
测试人员：Codex 辅助
测试状态：本地隔离测试，未运行 GitHub Actions。
测试范围与记录位置：scripts/test_review_gate.py
"""

from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import textwrap
import unittest


ROOT = Path(__file__).resolve().parents[1]


class ReviewGateTests(unittest.TestCase):

    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix='zhiyun-review-test-')
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name)
        self.env = {key: value for key, value in os.environ.items() if not key.startswith('GIT_')}
        self.env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM='1')
        self.git('init', '-q')
        self.git('config', 'user.name', 'Review Gate Fixture')
        self.git('config', 'user.email', 'fixture@example.invalid')
        self.stage('README.md', 'fixture baseline')
        self.git('commit', '-qm', 'fixture baseline')
        self.base = self.git('rev-parse', 'HEAD').strip()
        self.git('config', 'core.hooksPath', '.githooks')
        shutil.copytree(ROOT / '.githooks', self.repo / '.githooks')
        (self.repo / 'scripts').mkdir()
        for name in ('quality_gate.py', 'review_gate.py', 'internal_docs_gate.py'):
            shutil.copy2(ROOT / 'scripts' / name, self.repo / 'scripts' / name)
        checker = Path('.agents/skills/zhiyun-review/scripts/check_headers.py')
        (self.repo / checker.parent).mkdir(parents=True)
        shutil.copy2(ROOT / checker, self.repo / checker)

    def run_command(self, *arguments, error=None):
        result = subprocess.run(arguments, cwd=self.repo, env=self.env, capture_output=True, text=True, check=False)
        if error is None:
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        else:
            self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertIn(error, result.stderr)
        return result.stdout

    def git(self, *arguments, **kwargs):
        return self.run_command('git', *arguments, **kwargs)

    def gate(self, *arguments, **kwargs):
        return self.run_command(sys.executable, '-B', 'scripts/review_gate.py', *arguments, **kwargs)

    def stage(self, path, contents):
        file = self.repo / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(contents + '\n', encoding='utf-8')
        self.git('add', '--', path)

    def evidence(self):
        value = json.loads(self.gate('inspect'))
        value.pop('paths')
        value.update(
            implementer='Fixture Developer', reviewer='Fixture Reviewer', verdict='pass',
            reviewed_at=datetime.now(timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ'),
            blocking_findings=[], tests=[{'command': 'fixture test', 'result': 'pass'}],
        )
        return value

    def record(self, evidence, error=None):
        path = self.repo / 'review-fixture.json'
        path.write_text(json.dumps(evidence), encoding='utf-8')
        return self.gate('record', '--file', str(path), error=error)

    def verified_commit(self, message):
        self.record(self.evidence())
        self.git('commit', '-qm', message)
        return self.git('rev-parse', 'HEAD').strip()

    def verify_pr(self, head='HEAD', error=None):
        commit = self.git('rev-parse', head).strip()
        return self.gate('verify-pr', '--base', self.base, '--head', commit, error=error)

    def test_missing_staged_head_and_index_bound_evidence(self):
        self.stage('README.md', 'first candidate')
        self.git('commit', '-qm', 'missing', error='缺少本机审查证据')
        self.record(self.evidence())
        # 未暂存的更改不影响核验，暂存的更改必须重新审查。
        (self.repo / 'README.md').write_text('unstaged\n', encoding='utf-8')
        self.gate('verify')
        self.git('add', 'README.md')
        self.git('commit', '-qm', 'stale tree', error='HEAD / tree 不一致')
        self.record(self.evidence())
        self.git('-c', 'core.hooksPath=/dev/null', 'commit', '--allow-empty', '--only', '-qm', 'different parent')
        self.git('commit', '-qm', 'stale parent', error='HEAD / tree 不一致')

    def test_expired_rejected_self_review_and_missing_tests(self):
        self.stage('README.md', 'candidate')
        evidence = self.evidence()
        stale = (datetime.now(timezone.utc) - timedelta(days=8)).strftime('%Y-%m-%dT%H:%M:%SZ')
        self.record(dict(evidence, reviewed_at=stale), error='已过期')
        self.record(dict(evidence, reviewer='fixture developer'), error='不同的实施者')
        self.record(dict(evidence, blocking_findings=['pending']), error='未解决的阻断问题')
        self.record(dict(evidence, tests=[]), error='测试命令及结果')
        self.record(dict(evidence, tests=[{'command': 'fixture test', 'result': 'fail'}]), error='测试命令及结果')

    def test_internal_document_guard_and_its_tests_require_critical_review(self):
        # 两个文件分别验证，避免前一个文件的风险掩盖另一项漏判。
        for name in ('scripts/internal_docs_gate.py', 'scripts/test_internal_docs_gate.py'):
            with self.subTest(name=name):
                self.stage(name, 'fixture')
                self.assertEqual(self.evidence()['risk'], 'critical')
                self.git('restore', '--staged', '--', name)

    def test_classifies_contract_business_permission_and_critical(self):
        self.stage('Docs/reference.md', 'document')
        self.assertEqual(self.evidence()['risk'], 'low')
        self.stage('components/widget.txt', 'changed display')
        self.assertEqual(self.evidence()['risk'], 'medium')
        self.stage('components/widget.txt', '@PreAuthorize("read")')
        self.assertEqual(self.evidence()['risk'], 'high')
        self.git('rm', '--cached', 'components/widget.txt')
        self.stage('Docs/API/reference.md', 'public contract')
        evidence = self.evidence()
        self.assertEqual(evidence['risk'], 'high')
        self.record(dict(evidence, risk='low'), error='低于扫描结果')
        self.record(evidence, error='隔离验证')
        isolation = {'environment': 'fixture sandbox', 'command': 'fixture isolation', 'result': 'pass'}
        self.record(dict(evidence, isolation=isolation))
        self.stage('sql/migration.sql', 'SELECT 1;')
        evidence = self.evidence()
        self.assertEqual(evidence['risk'], 'critical')
        self.record(dict(evidence, isolation=isolation), error='回滚验证')
        rollback = {'command': 'fixture rollback', 'result': 'pass'}
        self.record(dict(evidence, isolation=isolation, rollback=rollback))

    def test_pr_accepts_all_reviewed_commits_and_rejects_unreviewed_intermediate(self):
        self.stage('README.md', 'first')
        first = self.verified_commit('first')
        self.stage('README.md', 'second')
        second = self.verified_commit('second')
        self.assertNotEqual(first, second)
        self.assertIn('共 2 个提交', self.verify_pr())
        self.assertIn('Zhiyun-Review:', self.git('show', '-s', '--format=%B', first))

        self.stage('README.md', 'unguarded')
        self.git('commit', '--no-verify', '-qm', 'no evidence')
        self.stage('README.md', 'end')
        self.verified_commit('reviewed head')
        self.verify_pr(error='只提供一个 Zhiyun-Review')

    def test_pr_rejects_copied_and_duplicate_trailers(self):
        self.stage('README.md', 'reviewed')
        reviewed = self.verified_commit('reviewed')
        trailer = next(line for line in self.git('show', '-s', '--format=%B', reviewed).splitlines()
                       if line.startswith('Zhiyun-Review:'))
        self.stage('README.md', 'different')
        self.record(self.evidence())
        self.git('commit', '-qm', 'manual trailer', '-m', trailer, error='请删除旧 trailer')
        self.git('commit', '--no-verify', '-qm', 'copied', '-m', trailer)
        self.verify_pr(error='HEAD / tree 不一致')
        self.git('commit', '--no-verify', '--allow-empty', '-qm', 'duplicate', '-m', trailer + '\n' + trailer)
        self.verify_pr(error='只提供一个 Zhiyun-Review')

    def test_amend_cannot_bypass_parent_binding(self):
        self.stage('README.md', 'reviewed')
        previous = self.verified_commit('reviewed')
        self.stage('README.md', 'amend attempt')
        self.record(self.evidence())
        self.git('commit', '--amend', '-qm', 'replacement', error='HEAD / tree 不一致')
        self.assertEqual(self.git('rev-parse', 'HEAD').strip(), previous)

    def test_branch_only_transaction_also_verifies_amend(self):
        self.stage('README.md', 'first')
        previous = self.verified_commit('first')
        self.stage('README.md', 'second')
        evidence = self.evidence()
        rewritten = self.git('commit-tree', evidence['tree'], '-p', self.base, '-m',
                             'rewrite\n\nZhiyun-Review: ' + json.dumps(evidence)).strip()
        branch = self.git('symbolic-ref', 'HEAD').strip()
        # 新版 Git 可能仅报告解引用后的分支，符号引用的新目标也可能是 ref: 而非哈希。
        result = subprocess.run([sys.executable, '-B', 'scripts/review_gate.py', 'verify-reference'],
            cwd=self.repo, env=self.env, capture_output=True, text=True,
            input=f'{previous} ref:{branch} HEAD\n{previous} {rewritten} {branch}\n')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('HEAD / tree 不一致', result.stderr)

    def test_old_commit_time_cannot_extend_evidence_at_pr_check(self):
        self.stage('README.md', 'expired evidence')
        evidence = self.evidence()
        old = (datetime.now(timezone.utc) - timedelta(days=8)).strftime('%Y-%m-%dT%H:%M:%SZ')
        evidence['reviewed_at'] = old
        self.env['GIT_COMMITTER_DATE'] = old
        commit = self.git('commit-tree', evidence['tree'], '-p', self.base, '-m',
                          'old review\n\nZhiyun-Review: ' + json.dumps(evidence)).strip()
        self.verify_pr(head=commit, error='已过期')

    def test_backup_records_only_index_and_keeps_formal_branch_unchanged(self):
        self.stage('README.md', 'staged')
        (self.repo / 'README.md').write_text('unstaged\n', encoding='utf-8')
        self.gate('backup', 'handoff')
        ref = 'refs/zhiyun-backup/handoff'
        self.assertEqual(self.git('rev-parse', 'HEAD').strip(), self.base)
        self.assertEqual(self.git('show', f'{ref}:README.md').strip(), 'staged')
        self.assertEqual(self.git('diff', '--cached', '--name-only').strip(), 'README.md')
        self.gate('backup', 'handoff', error='update-ref 执行失败')
        self.verify_pr(head=ref, error='只提供一个 Zhiyun-Review')

    def workflow_step(self, workflow, name, **context):
        # 从受测文件提取命名步骤，避免测试内另写一份与 CI 漂移的判断。
        source = (ROOT / '.github/workflows' / workflow).read_text(encoding='utf-8')
        step = source.split('      - name: ' + name + '\n', 1)[1].split('\n      - ', 1)[0]
        script = textwrap.dedent(step.split('        run: |\n', 1)[1])
        return subprocess.run(['bash', '-euo', 'pipefail', '-c', script], cwd=self.repo,
                              env={**self.env, **context}, capture_output=True, text=True)

    def test_push_checks_the_uploaded_revision_and_missing_review(self):
        self.git('update-ref', 'refs/remotes/origin/main', self.base)
        self.stage('README.md', 'reviewed')
        head = self.verified_commit('reviewed')
        def push(after):
            return self.workflow_step('push-quality.yml', 'Check uploaded objects and integration result',
                                      AFTER=after, BEFORE='0' * 40, GITHUB_REF='refs/heads/codex/test')
        good = push(head)
        self.assertEqual(good.returncode, 0, good.stderr)
        self.assertNotEqual(push(self.base).returncode, 0)
        # 模拟其他客户端在受控仓库外生成未经审查的提交。
        self.stage('README.md', 'unreviewed')
        self.git('-c', 'core.hooksPath=/dev/null', 'commit', '-qm', 'unreviewed')
        failure = push(self.git('rev-parse', 'HEAD').strip())
        self.assertNotEqual(failure.returncode, 0)
        self.assertIn('Zhiyun-Review', failure.stderr)

    def test_push_rejects_transient_credential_even_with_matching_review_metadata(self):
        self.git('update-ref', 'refs/remotes/origin/main', self.base)
        # 只在临时仓库中合成明显的假令牌，验证后续删掉也不会漏查。
        token = 'ghp_' + 'x' * 36
        self.stage('README.md', token)
        trailer = 'Zhiyun-Review: ' + json.dumps(self.evidence())
        self.git('commit', '--no-verify', '-qm', 'transient fixture', '-m', trailer)
        self.stage('README.md', 'clean again')
        head = self.verified_commit('clean again')
        result = self.workflow_step('push-quality.yml', 'Check uploaded objects and integration result',
                                    AFTER=head, BEFORE='0' * 40, GITHUB_REF='refs/heads/codex/test')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('疑似凭据', result.stderr)
        self.assertNotIn(token, result.stdout + result.stderr)

    def test_pr_parents_and_actual_main_tree_must_match(self):
        self.stage('README.md', 'candidate')
        head = self.verified_commit('candidate')
        def merge(tree):
            commit = self.git('commit-tree', tree, '-p', self.base, '-p', head, '-m', 'fixture merge').strip()
            self.git('checkout', '-q', '--detach', commit)
            return commit
        def check_main(commit, before):
            return self.workflow_step('push-quality.yml', 'Check uploaded objects and integration result',
                                      AFTER=commit, BEFORE=before, GITHUB_REF='refs/heads/main')
        merged = merge(head + '^{tree}')
        good = check_main(merged, self.base)
        self.assertEqual(good.returncode, 0, good.stderr)
        self.assertNotEqual(check_main(merged, head).returncode, 0)
        for candidate, expected in [(head, 0), (self.base, 1)]:
            check = self.workflow_step('quality.yml', 'Verify GitHub tested the expected integration',
                                       GITHUB_SHA=merged, BASE_SHA=self.base, HEAD_SHA=candidate)
            self.assertEqual(check.returncode, expected, check.stderr)
        # 父节点正确但内容意外退回旧版时也必须失败。
        self.assertNotEqual(check_main(merge(self.base + '^{tree}'), self.base).returncode, 0)


if __name__ == '__main__':
    unittest.main()
