/*
 * 文件版本：1.1.0
 * 文件用途：后整与成品质检赛道（T10）前端路由与权限扩展注册文件。
 * 功能目的：隔离后整分段点数打码、后整报工、成品质检、返修菲票与次品仓路由，避免并行修改共享 router/index.ts。
 * 设计思路：导出 DomainRouteModule 对象，由 router/modules/index.ts 自动聚合。
 * 实现方法：T10 在 productionRoutes、routePerms 与 needAuth 中登记后整与质检页面。
 * 关键约束：仅登记后整赛道路由，子路径建议以 finishing/ 开头避免重名。
 * 依赖与引用：frontend/src/router/modules/types.ts；frontend/src/router/modules/index.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-预留后整与质检赛道路由注册槽位
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { DomainRouteModule } from './types'

// 供 T10（后整点数打码/报工/成品质检/返修RK/次品仓）注册 /production 下后整子路由。
export const finishingRouteModule: DomainRouteModule = {
  domain: 'finishing',
  productionRoutes: [],
  routePerms: {},
  needAuth: [],
}
