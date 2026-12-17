/**
 * 功能目的：拖动列宽期间显示表格参考线及实际生效的像素值。
 * 设计思路：参考线和读数共用拖动起点，并采用表格已经约束的宽度，确保显示与列宽结果一致。
 * 实现方法：以表头边缘和拖动前宽度为基准，业务表格传入已应用最小值等约束后的宽度。
 * 依赖：ColumnResizeGuide.vue。拖动和偏好保存由表格自身处理。
 */
import { shallowRef } from 'vue'

export type ColumnResizeGuideState = { x: number; top: number; height: number; width: number; labelLeft: number }

export function useColumnResizeGuide() {
  const guide = shallowRef<ColumnResizeGuideState>()
  let startX = 0
  let startWidth = 0
  let direction = 1
  let top = 0
  let height = 0

  function updateGuide(width: number) {
    const pixelWidth = Math.round(width)
    const x = Math.max(0, Math.min(window.innerWidth - 1, startX + direction * (pixelWidth - startWidth)))
    // 靠近右侧时把提示放到参考线左边，避免内容被窗口边缘截断。
    const labelLeft = window.innerWidth - x < 84 ? Math.max(4, x - 78) : x + 8
    guide.value = { x, top, height, width: pixelWidth, labelLeft }
  }

  function startGuide(header: HTMLElement, table: HTMLElement | undefined, width: number, fromLeft = false) {
    const rect = header.getBoundingClientRect()
    startX = fromLeft ? rect.left : rect.right
    startWidth = Math.round(width)
    direction = fromLeft ? -1 : 1
    top = Math.max(0, rect.top)
    const bottom = header.closest('.ant-table-container')?.getBoundingClientRect().bottom
      || table?.getBoundingClientRect().bottom || rect.bottom
    height = Math.max(1, Math.min(window.innerHeight, bottom) - top)
    updateGuide(width)
  }

  function endGuide() { guide.value = undefined }

  return { guide, startGuide, updateGuide, endGuide }
}
