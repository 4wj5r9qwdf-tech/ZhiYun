/*
 * 文件版本：1.1.0
 * 文件用途：定义前端左侧模块目录与功能卡片的共享类型契约。
 * 功能目的：解耦各业务赛道的功能卡片注册子文件与主目录入口，避免循环依赖与同名目录解析歧义。
 * 设计思路：集中声明 ModuleDef 与 FunctionDef 接口，供 config/modules.ts 及 config/moduleSlots/*.ts 共同引用。
 * 实现方法：纯 TypeScript 类型导出，无运行时副作用。
 * 关键约束：字段定义须与既有 config/modules.ts 保持完全一致，不得破坏现有调用方。
 * 依赖与引用：frontend/src/config/modules.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-迁至config/moduleSlots消除与modules.ts同名目录解析歧义
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */

/** 左侧竖排一级业务模块定义 */
export interface ModuleDef {
  key: string
  icon: string
  label: string
  homeRoute?: string
}

/** 各一级模块首页展示的功能卡片定义（key 全局唯一，perm 与服务端菜单权限码对齐） */
export interface FunctionDef {
  key: string
  title: string
  desc: string
  icon: string
  route: string
  module: string
  perm?: string
}
