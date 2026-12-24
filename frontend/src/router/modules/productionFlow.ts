/*
 * 文件版本：1.1.0
 * 文件用途：生产任务流转、吊挂监控与全链路看板赛道（T2 / T9 / T12）路由扩展注册文件。
 * 功能目的：隔离任务调整、在制品暂存、吊挂同步监控与订单全链路看板路由，避免修改共享 router/index.ts。
 * 设计思路：导出 DomainRouteModule 对象，由 router/modules/index.ts 自动聚合。
 * 实现方法：T2/T9/T12 在 productionRoutes、routePerms 与 needAuth 中登记各自页面。
 * 关键约束：仅登记本赛道路由，路由 name 不得与既有生产页面冲突。
 * 依赖与引用：frontend/src/router/modules/types.ts；frontend/src/router/modules/index.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-预留生产流转与看板赛道路由注册槽位
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { DomainRouteModule } from './types'

// 供 T2（排产任务调整/在制品暂存）、T9（吊挂监控）与 T12（订单全链路看板）注册 /production 下子路由。
export const productionFlowRouteModule: DomainRouteModule = {
  domain: 'productionFlow',
  productionRoutes: [],
  routePerms: {},
  needAuth: [],
}
