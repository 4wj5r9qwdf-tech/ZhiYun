/**
 * 功能目的：保存成功返回列表后，对当前列表中实际渲染的目标行给出一次短反馈。
 * 设计思路：使用调用方确认成功的记录主键定位，避免把刷新和普通状态更新误当成保存。
 * 实现方法：等待列表渲染，按主键定位当前页；只在目标行超出表体可视区时滚动到该行，切换页面时清理。
 * 依赖与引用：FoundationTable.vue；standard-list-fill.css。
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
