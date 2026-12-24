/*
 * 文件版本：1.1.0
 * 文件用途：库存赛道（T1 / T4）新增功能卡片注册扩展点。
 * 功能目的：让库存总账、期初、收货、领退、盘点任务独立维护自身入口卡片，避免修改共享 modules.ts 造成多人冲突。
 * 设计思路：按赛道隔离数组导出，由 config/modules.ts 统一聚合至库存（stock）模块。
 * 实现方法：T1（Wave 1）与 T4（Wave 2）按顺序仅在本文件追加 module 为 stock 的 FunctionDef 项。
 * 关键约束：禁止在本文件注册非库存赛道卡片；权限码须落在分配号段 1766100000000001000~1499（T1:1000~1199、T4:1200~1499）。
 * 依赖与引用：frontend/src/config/moduleSlots/types.ts；frontend/src/config/modules.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-迁至config/moduleSlots并明确T1与T4菜单子号段
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { FunctionDef } from './types'

// 供 T1（库存余额/期初/收货）与 T4（领料/退料/盘点）按波次顺序追加库存模块卡片。
export const INVENTORY_EXTRA_FUNCTIONS: FunctionDef[] = []
