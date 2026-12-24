/*
 * 文件版本：1.1.0
 * 文件用途：后整与成品质检赛道（T10）新增功能卡片注册扩展点。
 * 功能目的：隔离后整分段点数打码、后整报工、成品质检、返修菲票与次品仓卡片注册，防止多人并行冲突。
 * 设计思路：按后整赛道导出独立数组，由 config/modules.ts 聚合至生产（prod）模块。
 * 实现方法：T10（Wave 4）仅在本文件追加 module 为 prod 的 FunctionDef 项。
 * 关键约束：权限码须与后整赛道分配号段 1766500000000001000~1499 一致。
 * 依赖与引用：frontend/src/config/moduleSlots/types.ts；frontend/src/config/modules.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-迁至config/moduleSlots消除同名目录歧义
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { FunctionDef } from './types'

// 供 T10（Wave 4 后整点数打码/报工/成品质检/返修RK/次品仓）追加后整业务卡片。
export const FINISHING_FUNCTIONS: FunctionDef[] = []
