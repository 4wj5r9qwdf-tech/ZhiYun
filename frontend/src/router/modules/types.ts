/*
 * 文件版本：1.1.0
 * 文件用途：定义前端分模块路由与权限映射的统一契约类型。
 * 功能目的：让各生产与库存赛道在独立路由子文件中注册页面、权限码与登录守卫，不直接修改共享 router/index.ts。
 * 设计思路：以 DomainRouteModule 声明子路由挂载目标（/production 或 /stock）以及对应 routePerms/needAuth 映射。
 * 实现方法：由 router/modules/index.ts 汇总所有赛道模块并交由 router/index.ts 统一挂载。
 * 关键约束：同一路由 name 在全站必须唯一；权限码须与服务端 Sa-Token 及 sys_menu 一致。
 * 依赖与引用：frontend/src/router/index.ts；frontend/src/router/modules/index.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-补充domain标识字段以支持路由冲突精准报错
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { RouteRecordRaw } from 'vue-router'

/** 单个并行开发赛道的前端路由与权限扩展注册块 */
export interface DomainRouteModule {
  /** 赛道唯一标识（用于启动期冲突检测精准定位来源赛道） */
  domain: string
  /** 挂载到 /production 布局下的子路由（生产模块页面） */
  productionRoutes?: RouteRecordRaw[]
  /** 挂载到 /stock 布局下的子路由（库存模块页面） */
  stockRoutes?: RouteRecordRaw[]
  /** 路由 name 到后端权限码的准入映射（防止绕过卡片直达 URL） */
  routePerms?: Record<string, string>
  /** 需要登录校验的路由 name 列表（未配 routePerms 但需登录的页面可在此显式登记） */
  needAuth?: string[]
}
