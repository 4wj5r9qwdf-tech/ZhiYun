/*
 * 文件版本：1.1.0
 * 文件用途：缝制车间赛道（T3 / T8）新增功能卡片注册扩展点。
 * 功能目的：隔离缝制巡检、首件确认与线下报工卡片注册，防止多人并行修改共享 modules.ts。
 * 设计思路：按缝制赛道导出独立数组，由 config/modules.ts 聚合至生产（prod）模块。
 * 实现方法：T3（Wave 1）与 T8（Wave 3）按顺序仅在本文件追加 module 为 prod 的 FunctionDef 项。
 * 关键约束：权限码须与缝制赛道细分号段一致（T3:1766300000000001200~1399、T8:1766300000000001400~1699）。
 * 依赖与引用：frontend/src/config/moduleSlots/types.ts；frontend/src/config/modules.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-迁至config/moduleSlots并明确T3与T8菜单子号段
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { FunctionDef } from './types'

// 供 T3（Wave 1 缝制巡检/首件确认）与 T8（Wave 3 缝制线下报工/批量工序码）按波次顺序追加缝制业务卡片。
export const SEWING_FUNCTIONS: FunctionDef[] = []
