/*
 * 文件版本：1.0.0
 * 文件用途：向业务页面提供统一品牌选项
 * 功能目的：向业务页面提供统一品牌选项
 * 设计思路：保存选项列表并通过公共 HTTP 请求读取，加载失败显示错误
 * 实现方法：保存选项列表并通过公共 HTTP 请求读取，加载失败显示错误
 * 关键约束：选择候选沿用调用页面授权，仅返回品牌标识与显示信息
 * 依赖与引用：frontend/src/utils/foundation.ts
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
 */
// 品牌选项沿用调用页面的业务权限。订单只用选项做筛选，明细品牌以选款和服务端快照为准。
import { ref } from 'vue'
import message from 'ant-design-vue/es/message'
import { foundationError, foundationRequest } from './foundation'

export type BrandOption = { value: string; code: string; label: string; status: string }

export function useBrandOptions() {
  const brandOptions = ref<BrandOption[]>([])
  async function loadBrandOptions() {
    try {
      brandOptions.value = await foundationRequest<BrandOption[]>('get', '/order/brands/options')
    } catch (error) {
      message.error('品牌选项加载失败：' + foundationError(error))
    }
  }
  return { brandOptions, loadBrandOptions }
}
