"""用合成资料验证内部资料检查。

文件版本：1.0.0
文件用途：内部资料提交及历史检查回归用例。
功能目的：验证索引、改名、删除、提交历史与诊断边界。
设计思路：在独立临时仓库生成合成正文及有无分级标记的提交。
实现方法：以普通用户的 Git 对象及真实暂存区运行检查命令。
关键约束：不操作项目实际索引，不使用真实内部资料。
依赖与引用：scripts/internal_docs_gate.py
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
测试范围与记录位置：scripts/test_internal_docs_gate.py
"""

import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


GATE = Path(__file__).with_name('internal_docs_gate.py').resolve()
PAYLOAD = '合成正文不得出现在诊断里'
PATH = '合成 资料\n待检查.txt'


class InternalDocsGateTest(unittest.TestCase):

    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix='zhiyun-private-docs-test-')
        self.addCleanup(temp.cleanup)
        self.repo = Path(temp.name)
        self.env = {key: value for key, value in os.environ.items() if not key.startswith('GIT_')}
        self.env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM='1')
        self.git('init', '-qb', 'main')
        self.git('config', 'user.name', 'Internal Docs Fixture')
        self.git('config', 'user.email', 'internal-docs@example.invalid')
        self.stage('public.txt', '公开正文')
        self.git('commit', '-qm', 'fixture baseline')
        self.baseline = self.git('rev-parse', 'HEAD')

    def command(self, *args):
        return subprocess.run(args, cwd=self.repo, env=self.env, capture_output=True, text=True, check=False)

    def git(self, *args):
        result = self.command('git', *args)
        self.assertEqual(result.returncode, 0, result.stderr)
        return result.stdout.strip()

    def stage(self, path, contents):
        path = self.repo / path
        path.parent.mkdir(parents=True, exist_ok=True)
        data = contents if isinstance(contents, bytes) else contents.encode() + b'\n'
        path.write_bytes(data)
        self.git('add', '--', str(path))

    def check_gate(self, *args, denied=None):
        result = self.command(sys.executable, '-I', '-B', GATE, *args)
        log = result.stdout + result.stderr
        for private in (PATH.split('\n')[0], PAYLOAD):
            self.assertNotIn(private, log)
        if denied is None:
            self.assertEqual(result.returncode, 0, log)
        else:
            self.assertEqual(result.returncode, 1, log)
            self.assertIn(denied, result.stderr)
        return log

    def test_classification_reads_only_the_staged_blob(self):
        self.stage(PATH, '\n'.join(('资料分级' + '：内部', PAYLOAD)))
        (self.repo / PATH).write_text('工作区已经清理', encoding='utf-8')
        self.check_gate(denied='内部资料分级标志')
        self.stage(PATH, '公开正文')
        (self.repo / PATH).write_text('资料分级' + '：内部', encoding='utf-8')
        self.check_gate()

    def test_classification_accepts_supported_spacing_and_legacy_headers(self):
        markers = ('<!-- 修改标记' + '：QA-联调第01题 -->', '资料分级' + ' : 内部', '资料分级' + '　：　内部',
                   '内部规划，按第 ' + '55 题禁止向公开仓库同步全文',
                   '文件用途' + '：织云开发联调测试服务器决策记录')
        for marker in markers:
            with self.subTest(marker_type=marker.split('：')[0]):
                self.stage(PATH, marker + '\n' + PAYLOAD)
                self.check_gate(denied='内部资料分级标志')

    def test_git_attributes_cannot_hide_marked_content(self):
        self.stage('.gitattributes', '*.bin -diff')
        self.stage('opaque.bin', b'\0\n' + ('资料分级' + ':内部').encode() + b'\n')
        self.check_gate(denied='内部资料分级标志')

    def test_restricted_levels_do_not_block_public_classification(self):
        for level in ('待确认', '未确认', '未分级', '受限', '绝密', '机密', '秘密', '保密', '未公开', '禁止公开'):
            with self.subTest(level=level):
                self.stage(PATH, '资料分级' + '：' + level)
                self.check_gate(denied='内部资料分级标志')
        self.stage(PATH, '资料分级' + '：公开')
        self.check_gate()

    def test_builtin_and_configured_paths_reject_additions_and_allow_deletion(self):
        custom = 'archive/仅本机.txt'
        builtin = 'Docs/内部/合成夹具.txt'
        self.git('config', '--local', '--add', 'zhiyun.internalPath', custom)
        self.git('config', '--local', '--add', 'zhiyun.internalPath', 'local-only/')
        self.stage('archive/仅本机.txt.public', '公开正文')
        self.stage('local-only-public/example.txt', '公开正文')
        self.check_gate()

        for path in (custom, builtin, 'local-only/example.txt'):
            with self.subTest(path_rule=path):
                self.stage(path, PAYLOAD)
                log = self.check_gate(denied='受限路径')
                self.assertNotIn(path, log)
                self.git('commit', '-qm', 'seed previously tracked fixture')
                self.git('rm', '--', path)
                self.check_gate()
                self.git('commit', '-qm', 'clean up tracked path')

    def test_a_rename_cannot_remove_the_path_classification(self):
        source = 'Docs/内部/合成夹具.txt'
        self.stage(source, PAYLOAD)
        self.git('commit', '-qm', 'seed previously tracked fixture')
        self.git('mv', '--', source, PATH)
        self.check_gate(denied='受限来源改名')

    def test_history_scans_intermediate_commits_and_allows_known_cleanup(self):
        self.stage(PATH, '\n'.join(('资料分级' + ': 内部', PAYLOAD)))
        self.git('commit', '-qm', 'classified intermediate fixture')
        classified = self.git('rev-parse', 'HEAD')
        self.git('rm', '--', PATH)
        self.git('commit', '-qm', 'remove the classified fixture')

        log = self.check_gate('--base', self.baseline, '--head', 'HEAD', denied='内部资料分级标志')
        self.assertIn(classified[:12], log)
        self.check_gate('--base', classified, '--head', 'HEAD')

    def test_history_covers_new_content_created_by_merge_in_a_bare_repository(self):
        self.git('switch', '-qc', 'fixture-topic')
        self.stage('topic.txt', '公开正文')
        self.git('commit', '-qm', 'fixture topic')
        self.git('switch', '-q', 'main')
        self.git('merge', '--no-commit', '--no-ff', 'fixture-topic')
        self.stage(PATH, '\n'.join(('资料分级' + ':内部', PAYLOAD)))
        self.git('commit', '-qm', 'classified fixture in integration result')
        head = self.git('rev-parse', 'HEAD')
        with tempfile.TemporaryDirectory(prefix='zhiyun-private-docs-bare-') as bare:
            self.git('clone', '--bare', '--quiet', str(self.repo), bare)
            self.repo = Path(bare)
            self.check_gate('--base', self.baseline, '--head', head, denied='内部资料分级标志')


if __name__ == '__main__':
    unittest.main()
