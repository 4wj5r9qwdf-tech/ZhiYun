"""在临时 Git 仓库验证真实推送、整合和基线选择。

文件版本：1.1.0
文件用途：织云推送与本机分支整合门禁的端到端测试。
功能目的：验证错误操作不更新引用，正常操作按实际候选通过。
设计思路：使用本机临时裸远端及独立工作区构造派生、合并和异常历史。
实现方法：用 Git 的真实钩子入口核对失败原因及本机或远端引用。
关键约束：不接触业务仓库、真实远端、开发者身份和实际密钥。
依赖与引用：scripts/delivery_gate.py、scripts/internal_docs_gate.py、.githooks/pre-push、.githooks/reference-transaction
初始开发人员：待确认
当前责任人：待确认
最近修改人员：JY
AI辅助工具：Codex
初始开发时间、最近修改时间、最近测试时间：2026-12-19
修改标记：ZY-ERP-20261219-推送与整合检查
修改标记：ZY-ERP-20261219-内部资料防误提交
测试人员：JY（测试责任，Codex 辅助执行）
测试状态：Codex 执行隔离 Git 仓库与本机裸远端回归，未操作真实远端。
测试范围与记录位置：scripts/test_delivery_gate.py
"""

from datetime import datetime, timedelta, timezone
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
POLICY_FILES = (
    'scripts/review_gate.py', 'scripts/quality_gate.py', 'scripts/test_quality_gate.py', 'scripts/delivery_gate.py',
    'scripts/internal_docs_gate.py',
    '.agents/skills/zhiyun-review/scripts/check_headers.py',
)


class DeliveryGateTest(unittest.TestCase):

    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix='zhiyun-delivery-test-')
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.repo = self.root / 'worktree'
        self.remote = self.root / 'remote.git'
        self.repo.mkdir()
        self.env = {key: value for key, value in os.environ.items() if not key.startswith('GIT_')}
        self.env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM='1')
        self.git('init', '-qb', 'main')
        self.git('init', '-qb', 'main', '--bare', str(self.remote))
        self.git('config', 'user.name', 'Delivery Gate Fixture')
        self.git('config', 'user.email', 'delivery-fixture@example.invalid')
        for name in POLICY_FILES:
            path = self.repo / name
            path.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(ROOT / name, path)
        shutil.copytree(ROOT / '.githooks', self.repo / '.githooks')
        self.stage('README.md', 'trusted seed')
        self.git('add', '--all')
        self.bypass('commit', '-qm', 'trusted fixture, pre-existing history')
        self.base = self.git('rev-parse', 'HEAD')
        self.git('remote', 'add', 'origin', str(self.remote))
        self.bypass('push', 'origin', 'main')
        self.git('config', 'core.hooksPath', '.githooks')

    def run_checked(self, *args, error=None, env=None):
        process = subprocess.run(args, cwd=self.repo, env=env or self.env, check=False, capture_output=True, text=True)
        if error is None:
            self.assertEqual(process.returncode, 0, process.stdout + process.stderr)
        else:
            self.assertNotEqual(process.returncode, 0, process.stdout + process.stderr)
            self.assertIn(error, process.stderr)
        return process.stdout.strip()

    def git(self, *args, **options):
        return self.run_checked('git', *args, **options)

    def bypass(self, *args, **options):
        # 仅测试夹具可直接模拟已有远端历史或跳过源端钩子的坏提交。
        return self.git('-c', 'core.hooksPath=/dev/null', *args, **options)

    def gate(self, *args, **options):
        return self.run_checked(sys.executable, '-I', '-B', 'scripts/delivery_gate.py', *args, **options)

    def remote_ref(self, ref):
        return self.git('--git-dir', str(self.remote), 'for-each-ref', '--format=%(objectname)', ref)

    def stage(self, path, contents):
        file = self.repo / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(contents + '\n', encoding='utf-8')
        self.git('add', '--', path)

    def review_commit(self, message, bypass=False, stale=False):
        gate = (sys.executable, '-B', 'scripts/review_gate.py')
        evidence = json.loads(self.run_checked(*gate, 'inspect'))
        evidence.pop('paths')
        reviewed = datetime.now(timezone.utc) - (timedelta(days=8) if stale else timedelta())
        evidence.update(implementer='Fixture Developer', reviewer='Fixture Reviewer', verdict='pass',
                        reviewed_at=reviewed.strftime('%Y-%m-%dT%H:%M:%SZ'), blocking_findings=[],
                        tests=[{'command': 'temporary repository fixture', 'result': 'pass'}])
        if evidence['risk'] in ('high', 'critical'):
            evidence['isolation'] = {'environment': 'temporary fixture', 'command': 'fixture check', 'result': 'pass'}
        if evidence['risk'] == 'critical':
            evidence['rollback'] = {'command': 'fixture recovery', 'result': 'pass'}
        if bypass or stale:
            env = self.env | {'GIT_COMMITTER_DATE': evidence['reviewed_at']}
            self.bypass('commit', '-qm', message, '-m', 'Zhiyun-Review: ' + json.dumps(evidence), env=env)
        else:
            file = self.root / 'evidence.json'
            file.write_text(json.dumps(evidence), encoding='utf-8')
            self.run_checked(*gate, 'record', '--file', str(file))
            self.git('commit', '-qm', message)
        return self.git('rev-parse', 'HEAD')

    def new_reviewed_branch(self, name='reviewed'):
        self.git('switch', '-c', name)
        self.stage('README.md', f'candidate {name}')
        return self.review_commit(name)

    def test_first_push_checks_requested_object_with_trusted_rules(self):
        candidate = self.new_reviewed_branch()
        self.git('switch', 'main')
        self.stage('README.md', 'unchecked current HEAD')
        self.bypass('commit', '-qm', 'unchecked current HEAD')
        # 工作区规则与待推提交不同。如果执行工作区文件，即使候选有效也会失败。
        (self.repo / 'scripts/quality_gate.py').write_text('raise SystemExit(97)\n', encoding='utf-8')
        self.stage('dirty.txt', 'staged work unrelated to this push')
        before = self.git('status', '--porcelain')
        output = self.git('push', 'origin', 'reviewed:refs/heads/accepted')
        self.assertIn('静态检查通过，共 1 个提交', output)
        self.assertIn(self.base, output)
        self.assertEqual(self.remote_ref('refs/heads/accepted'), candidate)
        self.assertEqual(self.git('status', '--porcelain'), before)

    def test_push_rejects_classified_intermediate_commit_with_trusted_scanner(self):
        self.git('switch', '-c', 'redacted-intermediate')
        path = 'private-fixture.txt'
        payload = '合成正文仅供 Git 门禁回归'
        self.stage(path, '\n'.join(('资料分级' + '：内部', payload)))
        self.bypass('commit', '-qm', 'classified fixture')
        self.git('rm', '--', path)
        self.bypass('commit', '-qm', 'remove classified fixture')
        # 先提供可信规则。随后修改工作区，验证对历史使用的是可信版本。
        (self.repo / 'scripts/internal_docs_gate.py').write_text('raise SystemExit(97)\n', encoding='utf-8')
        result = subprocess.run(('git', 'push', 'origin', 'redacted-intermediate'), cwd=self.repo, env=self.env,
                                capture_output=True, text=True, check=False)
        self.assertNotEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn('内部资料分级标志', result.stderr)
        self.assertNotIn(payload, result.stderr)
        self.assertNotIn(path, result.stderr)
        self.assertFalse(self.remote_ref('refs/heads/redacted-intermediate'))

    def test_push_first_installation_uses_local_path_rules(self):
        scanner = 'scripts/internal_docs_gate.py'
        self.git('rm', '--cached', '--', scanner)
        self.bypass('commit', '-qm', 'fixture main prior to installing the scanner')
        self.bypass('push', 'origin', 'main')
        self.git('config', '--local', '--add', 'zhiyun.internalPath', 'private-fixture.txt')
        self.git('switch', '-c', 'private-path')
        self.stage('private-fixture.txt', 'unmarked private path fixture')
        self.bypass('commit', '-qm', 'private path fixture')
        self.git('push', 'origin', 'private-path', error='受限路径')
        self.assertFalse(self.remote_ref('refs/heads/private-path'))

    def test_existing_branch_checks_only_new_commits_and_no_other_ref_is_updated_on_failure(self):
        self.git('switch', '-c', 'incremental')
        self.stage('README.md', 'previously accepted fixture history')
        old = self.review_commit('expired review', stale=True)
        self.bypass('push', 'origin', 'incremental')
        self.stage('README.md', 'valid increment')
        accepted = self.review_commit('valid increment')
        self.assertIn('静态检查通过，共 1 个提交', self.git('push', 'origin', 'incremental'))
        self.assertNotEqual(old, accepted)
        self.git('switch', 'main')
        self.new_reviewed_branch('otherwise-valid')
        self.git('switch', 'incremental')
        self.stage('README.md', 'unchecked intermediate')
        self.bypass('commit', '-qm', 'unchecked intermediate')
        self.stage('README.md', 'valid final commit')
        self.review_commit('valid final commit')
        self.git('push', 'origin', 'incremental', 'otherwise-valid', error='只提供一个 Zhiyun-Review')
        self.assertEqual(self.remote_ref('refs/heads/incremental'), accepted)
        self.assertEqual(self.remote_ref('refs/heads/otherwise-valid'), '')

    def test_pushed_scripts_are_data_and_failure_in_trusted_quick_tests_blocks_delivery(self):
        self.git('switch', '-c', 'candidate-policy')
        self.stage('scripts/quality_gate.py', 'raise SystemExit(95)')
        candidate = self.review_commit('candidate policy only', bypass=True)
        self.git('switch', 'main')
        self.git('push', 'origin', 'candidate-policy')
        self.assertEqual(self.remote_ref('refs/heads/candidate-policy'), candidate)

        # 显式固定另一份测试策略，用真实失败的测试验证推送不会只声称“已经检查”。
        self.git('switch', '-c', 'trusted-test-failure')
        self.stage('scripts/test_quality_gate.py', 'raise SystemExit(1)')
        self.bypass('commit', '-qm', 'trusted failing fixture test')
        self.git('config', 'zhiyun.policyCommit', self.git('rev-parse', 'HEAD'))
        self.git('switch', 'main')
        self.new_reviewed_branch('valid-candidate')
        self.git('push', 'origin', 'valid-candidate', error='可信规则的快速 Git 回归测试失败')
        self.assertEqual(self.remote_ref('refs/heads/valid-candidate'), '')

    def test_push_url_main_is_the_baseline_not_the_fetch_url_or_local_branch(self):
        different_remote = self.root / 'different.git'
        self.git('init', '-qb', 'main', '--bare', str(different_remote))
        self.bypass('push', str(different_remote), 'main')
        self.stage('README.md', 'first remote only')
        self.bypass('commit', '-qm', 'accepted by first remote only')
        self.bypass('push', 'origin', 'main')
        self.new_reviewed_branch()
        self.git('remote', 'set-url', '--push', 'origin', str(different_remote))
        self.git('push', 'origin', 'reviewed', error='只提供一个 Zhiyun-Review')
        self.assertEqual(self.git('--git-dir', str(different_remote), 'for-each-ref', 'refs/heads/reviewed'), '')

    def test_rejects_quality_issue_even_when_a_later_reviewed_commit_removes_it(self):
        self.git('switch', '-c', 'transient-marker')
        self.stage('README.md', '<' * 7 + ' fixture')
        self.review_commit('synthesized fixture evidence', bypass=True)
        self.stage('README.md', 'restored final checkout')
        self.review_commit('reviewed cleanup')
        self.git('push', 'origin', 'transient-marker', error='冲突标记')
        self.assertEqual(self.remote_ref('refs/heads/transient-marker'), '')

    def test_backup_references_and_object_aliases_are_never_published(self):
        self.stage('README.md', 'temporary staged copy')
        self.run_checked(sys.executable, '-B', 'scripts/review_gate.py', 'backup', 'handoff')
        backup = 'refs/zhiyun-backup/handoff'
        self.git('branch', 'backup-alias', backup)
        self.git('tag', '-a', 'backup-tag', backup, '-m', 'fixture annotated tag')
        oid = self.git('rev-parse', backup)
        self.git('push', 'origin', f'{backup}:refs/heads/direct', error='备份引用禁止推送')
        self.git('push', 'origin', f'{oid}:refs/heads/by-oid', error='候选包含本机备份提交')
        self.git('push', 'origin', 'backup-alias', error='候选包含本机备份提交')
        self.git('push', 'origin', 'backup-tag', error='候选包含本机备份提交')
        self.assertEqual(self.remote_ref('refs'), self.base)

    def test_branch_delete_requires_merged_tip_and_release_tag_requires_main_ancestry(self):
        candidate = self.new_reviewed_branch()
        self.bypass('push', 'origin', 'reviewed')
        self.git('tag', '-a', 'release', candidate, '-m', 'fixture release')
        self.git('push', 'origin', '--delete', 'reviewed', error='尚未并入')
        self.git('push', 'origin', 'release', error='发布标签须指向已并入')
        self.git('push', 'origin', 'reviewed:main', error='受保护分支')
        self.git('push', 'origin', '--delete', 'main', error='受保护分支')
        self.bypass('push', 'origin', 'reviewed:main')
        self.git('push', 'origin', 'release')
        self.git('push', 'origin', '--delete', 'reviewed')
        self.assertEqual(self.remote_ref('refs/heads/reviewed'), '')
        self.assertEqual(self.remote_ref('refs/heads/main'), candidate)
        self.assertEqual(self.remote_ref('refs/tags/release'), self.git('rev-parse', 'release'))

    def test_push_blocks_unmerged_rewind_but_allows_independently_reviewed_replay(self):
        first = self.new_reviewed_branch()
        self.stage('README.md', 'second reviewed commit on the remote feature')
        old = self.review_commit('second reviewed commit')
        self.bypass('push', 'origin', 'reviewed')
        self.git('push', 'origin', f'+{first}:refs/heads/reviewed', error='禁止回退')
        self.git('push', 'origin', '+main:refs/heads/reviewed', error='禁止回退')
        self.assertEqual(self.remote_ref('refs/heads/reviewed'), old)

        self.git('switch', 'main')
        new = self.new_reviewed_branch('reviewed-replay')
        self.git('push', 'origin', f'--force-with-lease=refs/heads/reviewed:{old}', 'reviewed-replay:reviewed')
        self.assertEqual(self.remote_ref('refs/heads/reviewed'), new)

    def test_local_verification_is_read_only_before_fast_forward(self):
        candidate = self.new_reviewed_branch()
        self.git('switch', '-c', 'integration', 'main')
        self.stage('dirty.txt', 'unrelated staged work')
        before = self.git('status', '--porcelain')
        output = self.gate('verify-merge', '--base', 'integration', '--head', 'reviewed')
        self.assertIn(candidate, output)
        self.assertIn('静态检查通过，共 1 个提交', output)
        self.assertEqual(self.git('status', '--porcelain'), before)
        self.assertEqual(self.git('rev-parse', 'integration'), self.base)
        self.git('restore', '--staged', 'dirty.txt')
        self.git('merge', '--ff-only', candidate)
        self.assertEqual(self.git('rev-parse', 'integration'), candidate)

    def test_failed_local_verification_leaves_target_index_and_worktree_unchanged(self):
        self.git('switch', '-c', 'unchecked')
        self.stage('README.md', 'unchecked change')
        self.bypass('commit', '-qm', 'unchecked')
        self.git('switch', '-c', 'integration', 'main')
        self.stage('dirty.txt', 'unchanged staging')
        before = self.git('status', '--porcelain')
        index = self.git('write-tree')
        self.gate('verify-merge', '--base', 'integration', '--head', 'unchecked', error='只提供一个 Zhiyun-Review')
        self.assertEqual(self.git('rev-parse', 'integration'), self.base)
        self.assertEqual(self.git('status', '--porcelain'), before)
        self.assertEqual(self.git('write-tree'), index)

    def test_direct_merge_commit_is_blocked_even_when_pre_merge_hook_is_skipped(self):
        self.new_reviewed_branch()
        self.git('switch', '-c', 'integration', 'main')
        self.git('merge', '--no-ff', '--no-edit', 'reviewed', error='本机禁止生成合并提交')
        self.git('merge', '--abort')
        self.git('merge', '--no-ff', '--no-verify', '--no-edit', 'reviewed', error='本机禁止生成合并提交')
        self.assertEqual(self.git('rev-parse', 'integration'), self.base)

    def test_merging_diverged_candidates_requires_new_linear_candidate(self):
        self.new_reviewed_branch()
        self.git('switch', 'main')
        target = self.new_reviewed_branch('integration')
        self.gate('verify-merge', '--base', target, '--head', 'reviewed', error='候选无法快进')
        self.assertEqual(self.git('rev-parse', 'integration'), target)

    def test_explicit_commit_after_no_commit_merge_is_blocked(self):
        self.new_reviewed_branch()
        self.git('switch', '-c', 'integration', 'main')
        self.git('merge', '--no-commit', '--no-ff', 'reviewed')
        self.git('commit', '--no-verify', '-m', 'attempt merge', error='本机禁止生成合并提交')
        self.assertEqual(self.git('rev-parse', 'integration'), self.base)
        self.git('merge', '--abort')

    def test_ff_only_pull_preserves_existing_server_merge_history(self):
        self.new_reviewed_branch('topic')
        self.git('switch', '-c', 'server-main', 'main')
        self.bypass('merge', '--no-ff', '--no-edit', 'topic')
        server = self.git('rev-parse', 'HEAD')
        self.bypass('push', 'origin', 'server-main:main')
        self.git('switch', 'main')
        self.git('pull', '--ff-only', 'origin', 'main')
        self.assertEqual(self.git('rev-parse', 'HEAD'), server)
        self.new_reviewed_branch('after-merge')
        self.git('switch', 'main')
        self.stage('local.txt', 'prior staged content retained during abort')
        self.git('restore', '--staged', 'local.txt')
        before = self.git('status', '--porcelain')
        self.git('merge', '--no-ff', '--no-edit', 'after-merge', error='本机禁止生成合并提交')
        self.git('merge', '--abort')
        self.assertEqual(self.git('rev-parse', 'HEAD'), server)
        self.assertEqual(self.git('status', '--porcelain'), before)


if __name__ == '__main__':
    unittest.main()
