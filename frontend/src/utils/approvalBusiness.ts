/*
 * 文件用途：审批中心支持的业务类型、办理权限与原单入口。
 * 文件版本：1.0.0
 * 功能目的：在流程定义、待办、已办、抄送及我发起的页面统一识别业务单据。
 * 设计思路：正审和反审分别授权，穿透时共用所属单据的只读入口及数据范围。
 * 实现方法：登记单据类型与路由，通过后端标识或历史标题定位。
 * 关键约束：前端只控制入口，单据读取和办理由服务端校验权限及数据范围。
 * 依赖与引用：../views/ApprovalWorkbench.vue、../views/ApprovalInitiated.vue、../views/ApprovalBindingManage.vue
 * 初始开发人员：待确认；初始开发时间：2026-12-18；当前责任人：待确认
 * 最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-18
 * 修改标记：ZY-ERP-20261217-自主订单，接入正审和反审。
 * 最近测试时间：2026-12-18；测试人员：待确认；测试状态：DOM 回归和构建通过；测试范围与记录位置：自主订单任务记录。
 */

const businessDocuments = {
  order_adjustment: { name: '订单调整单', permission: 'order:order-adjustment', endpoint: '/order/order-adjustments', route: 'OrderAdjustmentManage', idParam: 'adjustmentId' },
  customer_order: { name: '客户订单', permission: 'order:customer-order', endpoint: '/order/customer-orders', route: 'CustomerOrderManage', idParam: 'orderId' },
  self_order: { name: '自主订单', permission: 'order:self-order', endpoint: '/order/self-orders', route: 'SelfOrderManage', idParam: 'orderId' },
  material_demand_plan: { name: '物料需求计划', permission: 'order:material-demand-plan', endpoint: '/order/material-demand-plans', route: 'MaterialDemandPlanManage', idParam: 'planId' },
} as const

type DocumentType = keyof typeof businessDocuments
type ApprovalBusinessType = DocumentType | `${DocumentType}_unapprove`

export const approvalBusinessOptions = Object.entries(businessDocuments).flatMap(([type, document]) => [
  { value: type, label: document.name },
  ...(type === 'order_adjustment' ? [] : [{ value: `${type}_unapprove`, label: document.name + '反审核' }]),
])

export function isApprovalBusinessType(type: unknown): type is ApprovalBusinessType {
  return approvalBusinessOptions.some(option => option.value === type)
}

/** 历史记录可能仅有标题，通过完整前缀兼容旧记录。 */
export function approvalBusinessType(row: { businessType?: unknown; businessTitle?: unknown }) {
  if (isApprovalBusinessType(row.businessType)) return row.businessType
  const title = String(row.businessTitle || '')
  return approvalBusinessOptions.find(option => title.startsWith(option.label + ' '))?.value || ''
}

export function approvalBusinessName(type: unknown) {
  return approvalBusinessOptions.find(option => option.value === type)?.label || ''
}

export function documentBusinessType(type: unknown) {
  return isApprovalBusinessType(type) ? String(type).replace(/_unapprove$/, '') as DocumentType : undefined
}

export function approvalDocument(type: unknown) {
  const documentType = documentBusinessType(type)
  return documentType && businessDocuments[documentType]
}
