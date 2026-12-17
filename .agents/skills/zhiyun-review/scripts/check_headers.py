"""
文件版本：1.0.0
文件用途：织云代码审查的文件头结构检查。
功能目的：定位变更文件缺少的元信息和失效的仓库引用。
设计思路：按 Git 比较范围选择相同快照读取文件头和引用目标。
实现方法：解析前置注释或 Markdown 元信息表，校验字段值、版本格式和仓库内文件路径。
关键约束：只读，不访问外部 URL。注释是否足够、历史记录是否属实由评审者核实。
依赖与引用：`Docs/规范/开发规范.md`；`.agents/skills/zhiyun-review/SKILL.md`
初始开发人员：JY
初始开发时间：2026-12-17
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，增加文件头检查入口。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：用例与执行结果见审查记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
"""
import argparse
import json
import os
import posixpath
import re
import subprocess
from pathlib import Path
from urllib.parse import unquote

# 同一含义可以用旧标签或组合标签登记；当前记录不读取“既有测试”等历史条目。
FIELDS = {
    '文件版本': ('文件版本', '版本'),
    '文件用途': ('文件用途', '模块'),
    '功能目的': ('功能目的',),
    '设计思路': ('设计思路', '设计思路与实现方法', '设计与实现', '设计及实现'),
    '实现方法': ('实现方法', '主要处理路径', '设计思路与实现方法', '设计与实现', '设计及实现'),
    '关键约束': ('关键约束',),
    '依赖与引用': ('依赖与引用', '依赖', '依赖与测试记录', '依赖及测试'),
    '初始开发人员': ('初始开发人员', '初始编制人员', '初始开发人员、当前责任人、最近修改人员'),
    '初始开发时间': ('初始开发时间', '初始编制时间', '初始开发时间、最近修改时间', '初始开发时间、最近修改时间、最近测试时间'),
    '当前责任人': ('当前责任人', '维护责任', '初始开发人员、当前责任人、最近修改人员'),
    '最近修改人员': ('最近修改人员', '初始开发人员、当前责任人、最近修改人员'),
    '最近修改时间': ('最近修改时间', '初始开发时间、最近修改时间', '初始开发时间、最近修改时间、最近测试时间'),
    '修改标记': ('修改标记',),
    '最近测试时间': ('最近测试时间', '测试时间', '初始开发时间、最近修改时间、最近测试时间'),
    '测试人员': ('测试人员', '测试责任人'),
    '测试状态': ('测试状态',),
    '测试范围与记录位置': ('测试范围与记录位置', '测试范围及记录位置', '测试范围与记录', '验证记录'),
}
SOURCE = {'.java', '.kt', '.vue', '.ts', '.tsx', '.js', '.jsx', '.mjs', '.cjs',
          '.sql', '.py', '.sh', '.bash', '.ps1', '.css', '.scss', '.less',
          '.md', '.yaml', '.yml', '.xml', '.toml', '.properties'}
SIDECAR = {'.json', '.png', '.jpg', '.jpeg', '.gif', '.webp', '.ico', '.pdf',
           '.woff', '.woff2', '.ttf', '.zip', '.xlsx'}
# 原样保留上游 wrapper 及自动生成锁文件。Skill 链接属于 Git 链接，不是文本正文。
GENERATED = {'RuoYi-Vue-Plus/mvnw', 'RuoYi-Vue-Plus/mvnw.cmd',
             'frontend/pnpm-lock.yaml', 'frontend/src/types/components.d.ts'}
REFERENCE_FIELDS = {'依赖与引用', '测试范围与记录位置'}
KNOWN_LABELS = sorted({label for aliases in FIELDS.values() for label in aliases}
                      | {'AI辅助工具', 'AI辅助执行', '本次检查', '最近测试'}, key=len, reverse=True)
LABEL = re.compile(r'(?:^|[；;。]\s*|\|\s*)(' + '|'.join(KNOWN_LABELS) + r')\s*[：:]\s*')


def git(*args):
    return subprocess.run(['git', *args], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, check=True).stdout


def leading_comments(source):
    """只读取前置声明。文件正文中的模板、示例和字段名称不能充当文件头。"""
    rest = source.lstrip('\ufeff')
    if rest.startswith('---\n'):
        _, separator, after = rest[4:].partition('\n---\n')
        if separator:
            rest = after
    rest = re.sub(r'\A(?:<\?xml[^>]*\?>\s*|#![^\n]*\n)', '', rest, count=1)
    # Markdown 可在标题之后紧接元信息表。
    rest = re.sub(r"\A# [^\n]+\n(?=\s*\|)", "", rest, count=1)
    parts = []
    while rest := rest.lstrip():
        block = next(((start, end) for start, end in
                      [('<!--', '-->'), ('/*', '*/'), ('"""', '"""'), ("'''", "'''")]
                      if rest.startswith(start)), None)
        if block:
            start, end = block
            body, sep, rest = rest[len(start):].partition(end)
            if not sep:
                break
            parts.extend(re.sub(r'^\s*\* ?', '', line) for line in body.splitlines())
        elif rest.startswith(('# ', '//', '-- ')):
            match = re.match(r'^(?:# |// ?|-- )([^\n]*)(?:\n|$)', rest)
            if not match:
                break
            parts.append(match[1])
            rest = rest[match.end():]
        elif rest.startswith('|'):
            line, _, rest = rest.partition('\n')
            cells = line.split('|')[1:-1]
            if len(cells) == 2 and cells[0].strip() in KNOWN_LABELS:
                parts.append(cells[0].strip() + '：' + cells[1].strip())
        else:
            break
    return parts


def fields(source):
    result = {}
    for line in leading_comments(source):
        line = line.strip()
        if line == '既有文件头记录（仅供追溯）':
            break
        labels = list(LABEL.finditer(line))
        for i, match in enumerate(labels):
            end = labels[i+1].start() if i+1 < len(labels) else len(line)
            value = line[match.end():end].strip(' \t;；|')
            if value:
                result.setdefault(match[1], []).append(value)
    return {name: [value for alias in aliases for value in result.get(alias, ())]
            for name, aliases in FIELDS.items()}


def references(value):
    """识别 Markdown 链接、反引号及常见裸路径。模块名、API 路由和外部链接略过。"""
    # Markdown 文件链接与纯反引号字面量分开处理，避免误把 API 路由当本地文件。
    explicit = re.compile(r'\[[^\]]+\]\(\s*(?:<([^>]+)>|([^\s)]+))\s*\)|`([^`]+)`')
    for match in explicit.finditer(value):
        target = next(group for group in match.groups() if group is not None)
        if match[3] is None or re.search(
                r'\.(?:java|vue|ts|tsx|js|py|md|sql|sh|xml|yaml|yml|json|toml|css|properties|png|svg|xlsx)(?:#.*)?$'
                r'|^\.{1,2}/|^/(?:home|mnt|tmp|Users|etc|var)/|^[A-Za-z]:[\\/]', target):
            yield target
    bare = re.compile(r'(?<![\w:/])(?:\.{1,2}/|[\w.-]+/)[^\s；;、，,。`|<>()（）\[\]#]+\.[A-Za-z][\w.-]*(?:#[^\s；;、，,。`|<>()（）\[\]]+)?')
    for token in bare.findall(explicit.sub(' ', value)):
        yield token
    # 单文件引用也可以出现在依赖说明中，例如同目录的主要入口。
    yield from re.findall(r'(?<![\w/.-])[\w.-]+\.(?:java|vue|ts|js|py|md|sql|yaml|json)(?![\w./-])', explicit.sub(' ', bare.sub(' ', value)))
    # 仓库根目录中没有斜线的常用文件也可能作为裸引用。
    yield from re.findall(r'(?<![/\w])(?:AGENTS\.md|README\.md|\.gitignore)(?![\w/])', explicit.sub(' ', value))


def path_issue(target, path, known):
    target = unquote(target.split('#', 1)[0])
    if not target or re.match(r'^(https?://|mailto:)', target, re.IGNORECASE):
        return None
    if target.startswith('/') or re.match(r'^[A-Za-z]:[\\/]', target):
        return f'引用须用项目内相对路径 {target}'
    # 裸路径优先按项目根目录解析。相对 Markdown 链接和显式 ./ 支持同目录。
    local = posixpath.normpath(posixpath.join(posixpath.dirname(path), target))
    candidates = (local,) if target.startswith(('./', '../')) else (posixpath.normpath(target), local)
    for candidate in candidates:
        if candidate in known or any(p.startswith(candidate.rstrip('/') + '/') for p in known):
            return None
    return f'引用路径不存在 {target}'


def check(path, read, known):
    suffix = Path(path).suffix.lower()
    if path in GENERATED:
        return None, '上游或生成文件'
    if suffix in SIDECAR:
        path += '.meta.md'
        if path not in known:
            return [f'缺少伴随文件 {path}'], None
    elif suffix not in SOURCE and path != '.env.example':
        return None, '非受检格式'
    data = fields(read(path))
    issues = [f'缺少{name}' for name, values in data.items() if not values]
    if data['文件版本'] and not all(re.fullmatch(r'\d+\.\d+\.\d+', v) for v in data['文件版本']):
        issues.append('文件版本须为 主.次.修订')
    for field in REFERENCE_FIELDS:
        for target in dict.fromkeys(t for value in data[field] for t in references(value)):
            issue = path_issue(target, path, known)
            if issue:
                issues.append(f'{field} {issue}')
    return issues, None


def review(args):
    # 显式 Git 快照使用树上对象，不把工作区编辑和未跟踪文件当成历史证据。
    if args.base:
        mode = args.ref or 'HEAD'
        oid = git('rev-parse', '--verify', '--end-of-options', mode + '^{commit}').decode().strip()
        base = git('rev-parse', '--verify', '--end-of-options', args.base + '^{commit}').decode().strip()
        changed = git('--literal-pathspecs', 'diff', '--name-only', '--diff-filter=ACMRT', '-z', base, oid,
                      '--', *args.paths).decode().split('\0')
        entries = git('ls-tree', '-r', '-z', oid).decode().split('\0')
        mode_by_path = {row.split('\t', 1)[1]: row.split(' ', 1)[0] for row in entries if row}
        known = set(mode_by_path)
        read = lambda path: git('show', f'{oid}:{path}').decode('utf-8-sig')
    else:
        baseline = git('rev-parse', '--verify', '--end-of-options', (args.worktree_base or 'HEAD') + '^{commit}').decode().strip()
        changed = (git('--literal-pathspecs', 'diff', '--name-only', '--diff-filter=ACMRT', '-z', baseline, '--', *args.paths)
                   + git('--literal-pathspecs', 'ls-files', '--others', '--exclude-standard', '-z', '--', *args.paths)).decode().split('\0')
        known = {p for p in git('ls-files', '--cached', '--others', '--exclude-standard', '-z').decode().split('\0')
                 if p and (Path(p).exists() or Path(p).is_symlink())}
        indexed = git('ls-files', '--stage', '-z').decode().split('\0')
        mode_by_path = {row.split('\t', 1)[1]: '120000' for row in indexed if row.startswith('120000 ')}
        mode_by_path.update({p: '120000' for p in known if Path(p).is_symlink()})
        read = lambda path: Path(path).read_text(encoding='utf-8-sig')
    result = {'checked': 0, 'issues': {}, 'skipped': {}}
    for path in sorted(set(changed) - {''}):
        if path not in known:
            continue
        issues, skipped = (None, 'Git 符号链接') if mode_by_path.get(path) == '120000' else check(path, read, known)
        if skipped:
            result['skipped'][path] = skipped
        else:
            result['checked'] += 1
            if issues:
                result['issues'][path] = issues
    return result


def main():
    parser = argparse.ArgumentParser(description='只读检查文件头字段和仓库内引用。')
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument('--base', help='Git 提交比较基线。省略时检查工作区及未跟踪文件')
    modes.add_argument('--worktree-base', help='将指定基线与当前工作区比较，用于历史 PR 修复后再扫描')
    parser.add_argument('--ref', help='待审 Git 提交。与 --base 配合使用，默认 HEAD')
    parser.add_argument('--json', action='store_true', help='输出结构化逐文件发现')
    parser.add_argument('paths', nargs='*', help='相对仓库根目录限定路径')
    args = parser.parse_args()
    if args.ref and not args.base:
        parser.error('--ref 需要 --base')
    # CLI 路径和工作区快照以仓库根为准。
    os.chdir(git('rev-parse', '--show-toplevel').decode().strip())
    result = review(args)
    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        print(f"检查 {result['checked']}，存在问题 {len(result['issues'])}，跳过 {len(result['skipped'])}")
        for path, issues in result['issues'].items():
            for issue in issues:
                print(f'{path}: {issue}')
        for path, reason in result['skipped'].items():
            print(f'{path}: 跳过 · {reason}')
    return int(bool(result['issues']))


if __name__ == '__main__':
    raise SystemExit(main())
