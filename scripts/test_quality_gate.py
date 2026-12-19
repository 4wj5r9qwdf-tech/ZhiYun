"""
文件版本：1.0.0
文件用途：织云 ERP 提交质量检查的隔离测试。
功能目的：验证 Git 快照范围、违规定位及凭据输出保护。
设计思路：每例创建独立临时 Git 仓库，用实际暂存、提交及分支操作构造候选差异。
实现方法：执行质量检查命令，断言退出码、报告位置和待检快照的选取。
关键约束：隔离 Git 配置和索引；合成凭据由测试代码拼接，不接触真实凭据或 ERP 服务。
依赖与引用：Git、Python 3；scripts/quality_gate.py
初始开发人员：待确认
初始开发时间：2026-12-19
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-提交与PR检查，增加隔离 Git 回归。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：隔离 Git 仓库验证见脚本测试结果。
测试范围与记录位置：Docs/项目记录/2026-12-19-提交与PR检查.md
"""

import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


GATE = Path(__file__).with_name('quality_gate.py').resolve()
HEADER = """# 文件版本：1.0.0
# 文件用途：合成脚本。
# 功能目的：验证暂存快照。
# 设计思路与实现方法：以独立仓库隔离测试。
# 关键约束：仅使用测试数据。
# 依赖与引用：Git。
# 初始开发人员、当前责任人、最近修改人员：待确认
# 初始开发时间、最近修改时间、最近测试时间：2026-12-19
# 修改标记：合成测试
# 测试人员：待确认；测试状态：隔离测试。
# 测试范围与记录位置：隔离测试日志。
"""


class QualityGateTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix='zhiyun-gate-test-')
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name) / 'repo'
        self.root.mkdir()
        # 在 Git hook 中运行时同样隔离 GIT_DIR、GIT_INDEX_FILE、配置注入和全局忽略规则。
        self.env = {key: value for key, value in os.environ.items() if not key.startswith('GIT_')}
        self.env.update(GIT_CONFIG_NOSYSTEM='1', GIT_CONFIG_GLOBAL=os.devnull)
        self.git('init', '-q', '-b', 'main')
        self.git('config', 'user.name', '质量检查测试')
        self.git('config', 'user.email', 'quality-test@example.invalid')

    def git(self, *args, env=None):
        return subprocess.run(['git', *args], cwd=self.root, env=self.env if env is None else env,
                              check=True, capture_output=True, text=True).stdout.strip()

    def write(self, path, content):
        destination = self.root / path
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_text(content, encoding='utf-8')

    def commit(self, label):
        self.git('add', '-A')
        self.git('commit', '-qm', label)
        return self.git('rev-parse', 'HEAD')

    def gate(self, *args, code=0, env=None, cwd=None):
        result = subprocess.run([sys.executable, str(GATE), *args], cwd=cwd or self.root,
                                env=self.env if env is None else env, capture_output=True, text=True, check=False)
        output = result.stdout + result.stderr
        self.assertEqual(result.returncode, code, output)
        return output

    def test_unborn_and_partial_staging_uses_the_index(self):
        path = '子目录/新脚本 文件.py'
        self.write(path, HEADER + 'print("暂存版本")\n')
        self.git('add', '--', path)
        self.write(path, 'print("工作区没有文件头")\n' + '<' * 7 + ' unstaged\n')
        self.write('.env.local', 'GATE_PLACEHOLDER=yes\n')
        before = self.git('ls-files', '--stage')
        self.gate(cwd=self.root / '子目录')
        self.assertEqual(self.git('ls-files', '--stage'), before)

    def test_whitespace_and_credential_diagnostics_hide_diff_text(self):
        path = '资料/任意 文件\t名.txt'
        token = 'gh' + 'p_' + 'A' * 36
        self.write(path, '普通内容\n' + f'TOKEN={token}  \n')
        self.git('add', '--', path)
        output = self.gate(code=1)
        self.assertIn('git diff --check', output)
        self.assertIn('资料/任意 文件\\u0009名.txt:2', output)
        self.assertIn('GitHub 令牌', output)
        self.assertNotIn(token, output)
        self.assertNotIn('TOKEN=', output)

    def test_added_conflict_marker_reports_line(self):
        opening = '<' * 7 + ' incoming'
        closing = '>' * 7 + ' source'
        self.write('冲突.txt', '\n'.join(['首行', opening, '新内容', '=' * 7, '旧内容', closing, '']))
        self.git('add', '--', '冲突.txt')
        output = self.gate(code=1)
        self.assertIn('冲突.txt:2：新增冲突标记', output)
        self.assertIn('冲突.txt:4：新增冲突标记', output)
        self.assertIn('冲突.txt:6：新增冲突标记', output)
        self.assertNotIn(opening, output)

    def test_worktree_attributes_cannot_hide_staged_whitespace_or_credentials(self):
        token = 'gh' + 'p_' + 'Z' * 36
        self.write('note.txt', f'TOKEN={token} \n')
        self.git('add', 'note.txt')
        self.write('.gitattributes', '*.txt -diff\n')
        output = self.gate(code=1)
        self.assertIn('git diff --check', output)
        self.assertIn('note.txt:1：疑似凭据', output)
        self.assertNotIn(token, output)

    def test_commit_whitespace_rules_use_candidate_attributes(self):
        self.write('.gitattributes', '*.txt diff\n')
        base = self.commit('共同祖先')
        self.git('checkout', '-qb', 'feature')
        self.write('note.txt', '候选包含行尾空格 \n')
        candidate = self.commit('候选提交')
        self.git('checkout', '-q', 'main')
        self.write('.gitattributes', '*.txt -diff\n')
        output = self.gate('--base', base, '--head', candidate, code=1)
        self.assertIn('git diff --check', output)

    def test_existing_defects_and_plain_rename_do_not_block(self):
        token = 'gh' + 'p_' + 'X' * 36
        self.write('legacy.py', f'token = "{token}"\nprint("旧脚本")\n')
        self.write('obsolete.key', '假设旧库曾跟踪此文件\n')
        self.write('rename.py', 'print("此前没有文件头")\n')
        self.commit('旧库')
        self.write('legacy.py', f'token = "{token}"\nprint("本次只改这一行")\n')
        self.git('rm', 'obsolete.key')
        self.git('mv', 'rename.py', '改名.py')
        self.git('add', 'legacy.py')
        self.gate()

    def test_sensitive_path_reports_rename_but_allows_examples(self):
        self.write('local-example.txt', 'GATE_PLACEHOLDER=yes\n')
        self.commit('添加样例')
        self.git('mv', 'local-example.txt', '.env.local')
        self.write('.env.sample', 'GATE_PLACEHOLDER=yes\n')
        self.git('add', '.env.sample')
        output = self.gate(code=1)
        self.assertIn('.env.local：新增敏感文件路径', output)
        self.assertNotIn('.env.sample', output)

    def test_header_in_unstaged_copy_or_in_the_body_does_not_count(self):
        self.write('缺少头部.py', 'print("开头没有元信息")\n' + HEADER)
        self.git('add', '缺少头部.py')
        self.write('缺少头部.py', HEADER + 'print("工作区修复没有暂存")\n')
        self.assertIn('缺少头部.py：缺少文件版本', self.gate(code=1))

    def test_new_file_sidecar_must_be_staged_and_named_correctly(self):
        metadata = '<!--\n' + HEADER.replace('# ', '') + '-->\n'
        self.write('新增数据.json', '{}\n')
        self.write('新增数据.json.meta.md', metadata)
        self.git('add', '新增数据.json')
        self.git('add', '-N', '新增数据.json.meta.md')
        self.assertIn('缺少伴随文件', self.gate(code=1))
        self.git('add', '新增数据.json.meta.md')
        self.gate()

    def test_commit_range_uses_merge_base_and_ignores_dirty_files(self):
        self.write('shared.py', 'print("历史文件没有文件头")\n')
        self.commit('共同祖先')
        self.git('checkout', '-qb', 'feature')
        self.write('候选.py', HEADER + 'print("提交版本")\n')
        candidate = self.commit('候选提交')
        self.git('checkout', '-q', 'main')
        self.git('rm', 'shared.py')
        new_main = self.commit('主线删除旧文件')
        self.write('.env.local', '仅本地的变动\n')
        self.git('add', '.env.local')
        self.gate('--base', new_main, '--head', candidate)

    def test_commit_range_checks_candidate_not_current_checkout(self):
        self.write('shared.txt', '旧库\n')
        base = self.commit('共同祖先')
        self.git('checkout', '-qb', 'feature')
        self.write('候选.py', 'print("提交版本没有文件头")\n')
        candidate = self.commit('不合规的候选提交')
        self.git('checkout', '-q', 'main')
        self.write('候选.py', HEADER + 'print("仅工作区文件合规")\n')
        output = self.gate('--base', base, '--head', candidate, code=1)
        self.assertIn('候选.py：缺少文件版本', output)

    def test_alternate_index_is_used_instead_of_the_primary_index(self):
        self.write('shared.txt', '旧库\n')
        self.commit('共同祖先')
        self.write('.env.local', '必须从指定索引找到\n')
        alternate = dict(self.env, GIT_INDEX_FILE=str(self.root / '.git' / 'alternate-index'))
        self.git('read-tree', 'HEAD', env=alternate)
        self.git('add', '.env.local', env=alternate)
        self.gate()
        self.assertIn('.env.local：新增敏感文件路径', self.gate(env=alternate, code=1))

    def test_split_index_is_read_from_the_temporary_snapshot(self):
        self.write('shared.txt', '旧库\n')
        self.commit('共同祖先')
        self.git('update-index', '--split-index')
        self.write('.env.local', '分离索引测试\n')
        self.git('add', '.env.local')
        before = (self.root / '.git' / 'index').read_bytes()
        self.assertIn('.env.local：新增敏感文件路径', self.gate(code=1))
        self.assertEqual((self.root / '.git' / 'index').read_bytes(), before)

    def test_half_specified_or_invalid_range_fails(self):
        self.gate('--base', 'HEAD', code=2)
        self.gate('--base', 'unknown', '--head', 'unknown', code=2)


if __name__ == '__main__':
    unittest.main()
