/*
 * 文件版本：1.1.0
 * 文件用途：生产任务流转、吊挂监控与总装看板赛道（T2 / T9 / T12）新增功能卡片注册扩展点。
 * 功能目的：隔离任务调整、在制品暂存、吊挂监控与全链路看板的卡片注册，避免多人并行改动共享 modules.ts。
 * 设计思路：按赛道导出独立卡片数组，由 config/modules.ts 聚合至生产（prod）模块；T2(Wave1) / T9(Wave3) / T12(Wave4) 跨波次错峰占用，互不并行冲突。
 * 实现方法：T2/T9/T12 仅在本文件追加 module 为 prod 的 FunctionDef 项。
 * 关键约束：禁止注册其他赛道卡片；对应菜单权限码须遵守细分号段（T2:1766300000000001000~1199、T9:1766300000000001700~1899、T12:1766500000000001900~1999）。
 * 依赖与引用：frontend/src/config/moduleSlots/types.ts；frontend/src/config/modules.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-迁至config/moduleSlots并明确T2/T9/T12跨波次错峰与菜单子号段
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { FunctionDef } from './types'

// 供 T2（Wave 1 排产任务调整/在制品暂存）、T9（Wave 3 吊挂同步监控）与 T12（Wave 4 订单全链路看板）跨波次追加生产模块卡片。
export const PRODUCTION_FLOW_FUNCTIONS: FunctionDef[] = []
