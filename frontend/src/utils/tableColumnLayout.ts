/*
 * 文件版本：1.0.0
 * 文件用途：为公共表格和功能模板计算可显示的列宽与本地排序。
 * 功能目的：在视口变化时保留用户偏好，空间不足时压缩至各列下限，恢复空间后还原。
 * 设计思路：将首选宽度与实际显示宽度分离；固定列和数据列共同分担压缩，仅数据列分配多余空间。
 * 实现方法：按各列可压缩宽度分摊溢出；本地排序使用中文自然顺序及数值比较。
 * 关键约束：不写入用户偏好、不过滤服务端分页数据；视口不足以容纳最小宽度时保留横向滚动。
 * 依赖与引用：frontend/src/components/FoundationTable.vue；frontend/src/views/SystemTemplate.vue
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
 * 文件用途：为公共表格和功能模板计算可显示的列宽与本地排序。
 * 文件版本：1.0.0
 * 功能目的：在视口变化时保留用户偏好，空间不足时压缩至各列下限，恢复空间后还原。
 * 设计思路：将首选宽度与实际显示宽度分离；固定列和数据列共同分担压缩，仅数据列分配多余空间。
 * 实现方法：按各列可压缩宽度分摊溢出；本地排序使用中文自然顺序及数值比较。
 * 关键约束：不写入用户偏好、不过滤服务端分页数据；视口不足以容纳最小宽度时保留横向滚动。
 * 依赖与引用：frontend/src/components/FoundationTable.vue；frontend/src/views/SystemTemplate.vue
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板表格完善
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与相关检查通过，浏览器目视待验收
 */

export type LayoutColumn = { key: string; min: number; preferred: number; grow?: boolean; keepPreferred?: boolean }

/**
 * 估算自动列宽：参考标题、调用方建议宽度和少量简单单元格内容，并给长文本设上限。
 * 插槽内容、复杂对象及服务端分页的未加载数据由调用方提供 width 提示，不做全量探测。
 */
export function estimateTableColumnWidth(title: string, values: unknown[], preferred = 0, limit = 280): number {
  const measure = (text: string) => Array.from(text).reduce((sum, character) => sum + (/[^\x00-\xff]/.test(character) ? 14 : 8), 0)
  const titleWidth = measure(title) + 48
  const contentWidth = values.slice(0, 50).reduce<number>((max, value) => {
    if (value == null || !['string', 'number', 'boolean'].includes(typeof value)) return max
    return Math.max(max, measure(String(value)) + 32)
  }, 0)
  // 列定义的显式宽度可能大于默认上限，不能被内容估算缩小。
  const baseline = Math.max(90, titleWidth, Number.isFinite(preferred) ? preferred : 0)
  return Math.max(baseline, Math.min(Math.max(baseline, limit), contentWidth))
}

/**
 * 根据当前容器计算实际列宽；调用方始终持有原始 preferred 值，不应保存本函数的压缩结果。
 * @param columns 可见列。grow 启用自动扩宽，keepPreferred 保留用户手动指定的宽度。
 * @param available 可用于这些列的宽度；序号和选择列等固定空间由调用方预先扣除。
 * @param fill 当自动列宽开启时均分剩余空间；用户手动列宽时保留原宽，不主动拉伸。
 */
export function fitTableColumns(columns: LayoutColumn[], available: number, fill: boolean): Record<string, number> {
  const entries = columns.map(column => {
    const min = Math.max(0, Math.ceil(Number.isFinite(column.min) ? column.min : 0))
    const preferred = Math.max(min, Math.round(Number.isFinite(column.preferred) ? column.preferred : min))
    return { ...column, min: column.keepPreferred ? preferred : min, preferred, width: preferred }
  })
  const budget = Math.max(0, Math.floor(Number.isFinite(available) ? available : 0))
  const total = entries.reduce((sum, column) => sum + column.width, 0)
  if (total > budget) {
    // 不可压缩的最小宽度不足时只压到下限，调用方通过横向滚动承载剩余宽度。
    const capacity = entries.reduce((sum, column) => sum + column.width - column.min, 0)
    const target = Math.min(total - budget, capacity)
    let remaining = target
    for (const column of entries) {
      const slack = column.width - column.min
      const reduction = capacity ? Math.min(slack, Math.floor(target * slack / capacity)) : 0
      column.width -= reduction
      remaining -= reduction
    }
    // 补齐整数取整留下的余量，保证可压缩范围内恰好贴合视口。
    for (const column of entries) {
      const reduction = Math.min(remaining, column.width - column.min)
      column.width -= reduction
      remaining -= reduction
      if (!remaining) break
    }
  } else if (fill) {
    const growing = entries.filter(column => column.grow && !column.keepPreferred)
    if (growing.length) {
      const extra = budget - total
      const each = Math.floor(extra / growing.length)
      let remainder = extra % growing.length
      for (const column of growing) { column.width += each + (remainder > 0 ? 1 : 0); remainder = Math.max(0, remainder - 1) }
    }
  }
  return Object.fromEntries(entries.map(column => [column.key, column.width]))
}

const collator = new Intl.Collator('zh-CN', { numeric: true, sensitivity: 'base' })
/** 对完整本地数据集排序；服务端分页排序必须由后端完成。 */
export function compareTableValues(left: unknown, right: unknown, numeric = false): number {
  if (numeric) {
    const a = left === '' || left == null ? NaN : Number(left)
    const b = right === '' || right == null ? NaN : Number(right)
    if (Number.isFinite(a) && Number.isFinite(b)) return a - b
    if (Number.isFinite(a)) return -1
    if (Number.isFinite(b)) return 1
  }
  return collator.compare(String(left ?? ''), String(right ?? ''))
}
