/*
 * 文件版本：1.1.0
 * 文件用途：库存赛道（T1 / T4）前端路由与权限扩展注册文件。
 * 功能目的：隔离库存余额、期初库存、独立收货、领退料及盘点页面的路由注册，避免修改共享 router/index.ts。
 * 设计思路：导出 DomainRouteModule 对象，由 router/modules/index.ts 自动聚合。
 * 实现方法：T1/T4 在 stockRoutes、routePerms 与 needAuth 中登记各自页面。
 * 关键约束：仅登记库存赛道路由；禁止修改其他赛道或公共路由守卫。
 * 依赖与引用：frontend/src/router/modules/types.ts；frontend/src/router/modules/index.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-预留库存赛道路由注册槽位
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { DomainRouteModule } from './types'

// 供 T1（库存余额/期初/收货）与 T4（领料/退料/盘点）注册 /stock 下子路由及权限码。
export const inventoryRouteModule: DomainRouteModule = {
  domain: 'inventory',
  stockRoutes: [],
  routePerms: {},
  needAuth: [],
}
