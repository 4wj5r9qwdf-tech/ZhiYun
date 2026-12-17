/*
 * 文件版本：1.0.0
 * 文件用途：转换和搜索公共树面板使用的层级数据。
 * 功能目的：搜索节点时保留祖先路径，匹配父节点时保留其下级。
 * 设计思路：返回独立的显示树，不改写调用方提供的业务数据。
 * 实现方法：按调用方的字段名归一节点，再递归筛选和遍历。
 * 关键约束：仅对已提供的数据执行本地搜索，不请求或扩大数据权限范围。
 * 依赖与引用：frontend/src/components/StandardTreePanel.vue
 * 初始开发人员：JY
 * 初始开发时间：2026-12-09
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：转换和搜索公共树面板使用的层级数据。
 * 文件版本：1.0.0
 * 功能目的：搜索节点时保留祖先路径，匹配父节点时保留其下级。
 * 设计思路：返回独立的显示树，不改写调用方提供的业务数据。
 * 实现方法：按调用方的字段名归一节点，再递归筛选和遍历。
 * 关键约束：仅对已提供的数据执行本地搜索，不请求或扩大数据权限范围。
 * 依赖与引用：frontend/src/components/StandardTreePanel.vue
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-公共树面板与选择器优化
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建及组件检查通过，浏览器目视待验收
 */
export type RawTreeNode = Record<string, any>
export type DisplayTreeNode = { key: string; title: string; original: RawTreeNode; disabled?: boolean; selectable?: boolean; children?: DisplayTreeNode[] }
export type TreeFields = { key: string; title: string; children: string }

/** 按页面传入的字段名生成显示树，保留原始节点供展示插槽使用。 */
export function normalizeTreeNodes(nodes: RawTreeNode[], fields: TreeFields): DisplayTreeNode[] {
  return nodes.flatMap(node => {
    const id=node[fields.key]
    if (id === undefined || id === null) return []
    const children=Array.isArray(node[fields.children]) ? normalizeTreeNodes(node[fields.children],fields) : []
    return [{key:String(id),title:String(node[fields.title] ?? ''),original:node,disabled:node.disabled,selectable:node.selectable,children}]
  })
}

/** 匹配下级保留路径；匹配父节点保留整个子树。空查询返回原显示树。 */
export function filterTreeNodes(nodes: DisplayTreeNode[], input: string): DisplayTreeNode[] {
  const value=input.trim().toLocaleLowerCase()
  if(!value)return nodes
  const walk=(items:DisplayTreeNode[],includeChildren=false):DisplayTreeNode[]=>items.flatMap(node=>{
    const match=node.title.toLocaleLowerCase().includes(value)
    const children=walk(node.children || [],includeChildren || match)
    return includeChildren || match || children.length ? [{...node,children}] : []
  })
  return walk(nodes)
}

/** 按层级顺序展开显示树，供计算节点和展开键使用。 */
export function flattenTreeNodes(nodes: DisplayTreeNode[]): DisplayTreeNode[] { return nodes.flatMap(node=>[node,...flattenTreeNodes(node.children || [])]) }
