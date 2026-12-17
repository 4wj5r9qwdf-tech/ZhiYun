/*
 * 文件版本：1.0.0
 * 文件用途：拖动列宽期间显示表格参考线及实际生效的像素值
 * 功能目的：拖动列宽期间显示表格参考线及实际生效的像素值。
 * 设计思路：参考线和读数共用拖动起点，并采用表格已经约束的宽度，确保显示与列宽结果一致。
 * 实现方法：以表头边缘和拖动前宽度为基准，业务表格传入已应用最小值等约束后的宽度。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：frontend/src/components/ColumnResizeGuide.vue。拖动和偏好保存由表格自身处理。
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
 * 功能目的：拖动列宽期间显示表格参考线及实际生效的像素值。
 * 设计思路：参考线和读数共用拖动起点，并采用表格已经约束的宽度，确保显示与列宽结果一致。
 * 实现方法：以表头边缘和拖动前宽度为基准，业务表格传入已应用最小值等约束后的宽度。
 * 依赖：frontend/src/components/ColumnResizeGuide.vue。拖动和偏好保存由表格自身处理。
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
