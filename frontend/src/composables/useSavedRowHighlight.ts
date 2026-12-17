/*
 * 文件版本：1.0.0
 * 文件用途：保存成功返回列表后，对当前列表中实际渲染的目标行给出一次短反馈
 * 功能目的：保存成功返回列表后，对当前列表中实际渲染的目标行给出一次短反馈。
 * 设计思路：使用调用方确认成功的记录主键定位，避免把刷新和普通状态更新误当成保存。
 * 实现方法：等待列表渲染，按主键定位当前页；只在目标行超出表体可视区时滚动到该行，切换页面时清理。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：frontend/src/components/FoundationTable.vue；standard-list-fill.css。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：待确认
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/**
 * 功能目的：保存成功返回列表后，对当前列表中实际渲染的目标行给出一次短反馈。
 * 设计思路：使用调用方确认成功的记录主键定位，避免把刷新和普通状态更新误当成保存。
 * 实现方法：等待列表渲染，按主键定位当前页；只在目标行超出表体可视区时滚动到该行，切换页面时清理。
 * 依赖与引用：frontend/src/components/FoundationTable.vue；standard-list-fill.css。
 */
import { nextTick, onDeactivated, onBeforeUnmount, shallowRef, type Ref } from 'vue'

export function useSavedRowHighlight(root: Readonly<Ref<HTMLElement | undefined>>) {
  const highlightedKey = shallowRef<string>()
  let request = 0
  let timer: ReturnType<typeof setTimeout> | undefined

  function clear() {
    request++
    clearTimeout(timer)
    highlightedKey.value = undefined
  }

  async function highlightSavedRow(id: unknown) {
    if (typeof id !== 'string' && typeof id !== 'number') return
    clear()
    const ticket = request
    await nextTick()
    const key = String(id)
    if (ticket !== request || !root.value) return
    const rows = root.value.querySelectorAll<HTMLTableRowElement>('tbody > tr[data-row-key]')
    const row = Array.from(rows).find(item => item.dataset.rowKey === key)
    if (!row) return
    // 只滚动所属表体，保留横向位置及列表条件；列表翻页和筛选仍由使用者控制。
    const body = row.closest<HTMLElement>('.ant-table-body')
    if (body) {
      const bounds = body.getBoundingClientRect()
      const rowBounds = row.getBoundingClientRect()
      const visibleTop = bounds.top + body.clientTop
      const visibleBottom = visibleTop + body.clientHeight
      if (rowBounds.top < visibleTop) body.scrollTop += rowBounds.top - visibleTop
      else if (rowBounds.bottom > visibleBottom) body.scrollTop += rowBounds.bottom - visibleBottom
    }
    highlightedKey.value = key
    timer = setTimeout(clear, 1400)
  }

  function savedRowClass(id: unknown) {
    return highlightedKey.value !== undefined && String(id) === highlightedKey.value ? 'zy-saved-row' : ''
  }

  onDeactivated(clear)
  onBeforeUnmount(clear)
  return { highlightSavedRow, savedRowClass }
}

/** 保存与弹窗关闭独立完成。只有弹窗退场、列表数据就绪且没有重新打开表单时，才播放反馈。 */
export function useSavedRowAfterModalClose(highlight: (id: unknown) => void, isOpen: () => boolean) {
  let pending: { id: unknown; ready?: Promise<unknown> } | undefined
  let request = 0

  function queueSavedRow(id: unknown, ready?: Promise<unknown>) {
    request++
    pending = { id, ready }
  }

  async function highlightAfterClose() {
    const saved = pending
    if (!saved) return
    pending = undefined
    const ticket = request
    await saved.ready
    if (ticket === request && !isOpen()) highlight(saved.id)
  }

  function clear() {
    request++
    pending = undefined
  }

  onDeactivated(clear)
  onBeforeUnmount(clear)
  return { queueSavedRow, highlightAfterClose }
}
