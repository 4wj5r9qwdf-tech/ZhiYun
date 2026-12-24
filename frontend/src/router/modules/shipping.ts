/*
 * 文件版本：1.1.0
 * 文件用途：成品入库与装箱发运赛道（T11）前端路由与权限扩展注册文件。
 * 功能目的：隔离成品批次入库、装箱方案、拣货发运与客户签收路由，避免多人并行修改共享 router/index.ts。
 * 设计思路：导出 DomainRouteModule 对象，支持按业务归属分别挂载到 /stock 或 /production。
 * 实现方法：T11 在 stockRoutes/productionRoutes、routePerms 与 needAuth 中登记成品入库发运页面。
 * 关键约束：仅登记发运赛道路由，子路径建议以 shipping/ 或 finished/ 开头避免重名。
 * 依赖与引用：frontend/src/router/modules/types.ts；frontend/src/router/modules/index.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-预留成品入库与发运赛道路由注册槽位
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { DomainRouteModule } from './types'

// 供 T11（成品批次入库/装箱方案/拣货发运/客户签收）注册子路由及权限码。
export const shippingRouteModule: DomainRouteModule = {
  domain: 'shipping',
  stockRoutes: [],
  productionRoutes: [],
  routePerms: {},
  needAuth: [],
}
