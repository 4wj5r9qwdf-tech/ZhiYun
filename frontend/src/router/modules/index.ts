/*
 * 文件版本：1.1.0
 * 文件用途：汇总并强校验所有并行开发赛道的路由与权限扩展注册模块。
 * 功能目的：将 7 条独立赛道的子路由、权限映射和登录校验名单聚合后交给 router/index.ts，在启动和单测期阻断匿名放行、命名冲突与静默覆盖。
 * 设计思路：提供纯函数 aggregateDomainRouteModules，统一按 Fail-Closed 原则自动把所有非重定向业务路由纳入登录校验，并拦截重复 name、重复 path、覆盖核心权限键与空权限串。
 * 实现方法：按固定赛道顺序遍历赛道模块，结合主路由传入的保留名录执行递归路径与命名校验后返回只读聚合结果。
 * 关键约束：聚合过程不改变既有核心路由行为；任何重复路由 name/path、无 name 业务路由、冲突权限键或空权限串都必须立即抛出 Error。
 * 依赖与引用：frontend/src/router/index.ts；frontend/src/router/modules/types.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-新增Fail-Closed路由聚合与命名/路径/权限冲突硬校验
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import type { RouteRecordRaw } from 'vue-router'
import type { DomainRouteModule } from './types'
import { inventoryRouteModule } from './inventory'
import { productionFlowRouteModule } from './productionFlow'
import { cuttingRouteModule } from './cutting'
import { sewingRouteModule } from './sewing'
import { outsourcingRouteModule } from './outsourcing'
import { finishingRouteModule } from './finishing'
import { shippingRouteModule } from './shipping'

/** 聚合校验时的核心保留清单，用于阻止并行赛道覆盖既有主路由与权限映射。 */
export interface RouteAggregationReserveOptions {
  reservedRouteNames?: Iterable<string>
  reservedProductionPaths?: Iterable<string>
  reservedStockPaths?: Iterable<string>
  reservedPermKeys?: Iterable<string>
}

/** 分赛道路由聚合结果（needAuth 已自动覆盖所有非重定向业务路由，默认 Fail-Closed）。 */
export interface AggregatedDomainRoutes {
  productionRoutes: RouteRecordRaw[]
  stockRoutes: RouteRecordRaw[]
  routePerms: Record<string, string>
  needAuth: string[]
}

/** 规范化子路由路径，去除多余首尾斜杠，便于检测同布局下的路径撞车。 */
export function normalizeRouteSegment(segment: string): string {
  return segment.trim().replace(/^\/+|\/+$/g, '')
}

/** 递归收集一组路由定义中的全部显式路由名称。 */
export function collectRouteNames(routes: readonly RouteRecordRaw[]): string[] {
  const names: string[] = []
  const visit = (items: readonly RouteRecordRaw[]) => {
    for (const item of items) {
      if (typeof item.name === 'string' && item.name.trim()) {
        names.push(item.name.trim())
      }
      if (item.children?.length) {
        visit(item.children)
      }
    }
  }
  visit(routes)
  return names
}

/** 收集某布局下所有直接及嵌套子路由的规范化相对路径，用于唯一性核对。 */
export function collectNormalizedPaths(routes: readonly RouteRecordRaw[], parentPrefix = ''): string[] {
  const paths: string[] = []
  for (const route of routes) {
    const seg = normalizeRouteSegment(route.path)
    const fullPath = parentPrefix ? (seg ? `${parentPrefix}/${seg}` : parentPrefix) : seg
    paths.push(fullPath)
    if (route.children?.length) {
      paths.push(...collectNormalizedPaths(route.children, fullPath))
    }
  }
  return paths
}

/**
 * 确定性聚合各并行赛道的子路由、权限映射与需登录名单。
 * <p>
 * 强制安全与防冲突策略：
 * 1. 所有非 redirect 业务路由必须提供非空字符串 name，并自动加入 needAuth（默认拒绝未登录直达，防止漏配导致匿名绕过）；
 * 2. 禁止与核心保留路由或其它赛道出现重复路由 name、同布局重复 path；
 * 3. 禁止覆盖核心保留 ROUTE_PERMS 键或与其他赛道冲突，且权限码不得为空字符串（防止 canEnter('') 放行）。
 */
export function aggregateDomainRouteModules(
  modules: readonly DomainRouteModule[],
  options: RouteAggregationReserveOptions = {},
): AggregatedDomainRoutes {
  const seenNames = new Set<string>(Array.from(options.reservedRouteNames ?? [], n => n.trim()).filter(Boolean))
  const seenProductionPaths = new Set<string>(
    Array.from(options.reservedProductionPaths ?? [], p => normalizeRouteSegment(p)),
  )
  const seenStockPaths = new Set<string>(
    Array.from(options.reservedStockPaths ?? [], p => normalizeRouteSegment(p)),
  )
  const reservedPermKeys = new Set<string>(Array.from(options.reservedPermKeys ?? [], k => k.trim()).filter(Boolean))
  const seenPermKeys = new Set<string>()
  const needAuthSet = new Set<string>()

  const productionRoutes: RouteRecordRaw[] = []
  const stockRoutes: RouteRecordRaw[] = []
  const routePerms: Record<string, string> = {}

  const validateAndRegisterRoutes = (
    domain: string,
    layout: 'production' | 'stock',
    routes: readonly RouteRecordRaw[],
    seenPaths: Set<string>,
    moduleRouteNames: Set<string>,
    parentPrefix = '',
  ) => {
    for (const route of routes) {
      const rawPath = route.path.trim()
      // Vue Router 4 中带前导斜杠的子路由会逃逸为顶层根路径，必须强制使用相对路径。
      if (rawPath.startsWith('/')) {
        throw new Error(`赛道 [${domain}] 在 /${layout} 布局下的子路由禁止使用前导斜杠逃逸父布局：${rawPath}`)
      }
      const seg = normalizeRouteSegment(rawPath)
      const fullPath = parentPrefix ? (seg ? `${parentPrefix}/${seg}` : parentPrefix) : seg
      if (seenPaths.has(fullPath)) {
        throw new Error(`赛道 [${domain}] 在 /${layout} 布局下注册了重复路径：/${layout}/${fullPath}`)
      }
      seenPaths.add(fullPath)

      const isRedirectOnly = 'redirect' in route && route.redirect !== undefined && !route.component && !route.components
      const rawName = route.name
      if (!isRedirectOnly) {
        if (typeof rawName !== 'string' || !rawName.trim()) {
          throw new Error(`赛道 [${domain}] 的业务路由 /${layout}/${fullPath} 必须声明非空字符串 name，防止绕过登录守卫`)
        }
      }
      if (rawName !== undefined) {
        if (typeof rawName !== 'string' || !rawName.trim()) {
          throw new Error(`赛道 [${domain}] 在 /${layout}/${fullPath} 上声明了非法路由 name`)
        }
        const routeName = rawName.trim()
        if (seenNames.has(routeName)) {
          throw new Error(`赛道 [${domain}] 注册了重复或覆盖既有核心的路由 name：${routeName}`)
        }
        seenNames.add(routeName)
        moduleRouteNames.add(routeName)
        // 所有非纯重定向的业务路由默认强制纳入需登录名录（Fail-Closed）。
        if (!isRedirectOnly) {
          needAuthSet.add(routeName)
        }
      }

      if (route.children?.length) {
        validateAndRegisterRoutes(domain, layout, route.children, seenPaths, moduleRouteNames, fullPath)
      }
    }
  }

  for (const mod of modules) {
    const domain = mod.domain?.trim()
    if (!domain) {
      throw new Error('赛道路由模块缺少有效的 domain 标识')
    }

    const moduleRouteNames = new Set<string>()
    if (mod.productionRoutes?.length) {
      validateAndRegisterRoutes(domain, 'production', mod.productionRoutes, seenProductionPaths, moduleRouteNames)
      productionRoutes.push(...mod.productionRoutes)
    }
    if (mod.stockRoutes?.length) {
      validateAndRegisterRoutes(domain, 'stock', mod.stockRoutes, seenStockPaths, moduleRouteNames)
      stockRoutes.push(...mod.stockRoutes)
    }

    for (const [rawKey, rawPerm] of Object.entries(mod.routePerms ?? {})) {
      const routeName = rawKey.trim()
      if (!routeName) {
        throw new Error(`赛道 [${domain}] 存在空路由名的权限映射键`)
      }
      if (typeof rawPerm !== 'string' || !rawPerm.trim()) {
        throw new Error(`赛道 [${domain}] 路由 ${routeName} 的权限码不能为空字符串`)
      }
      if (reservedPermKeys.has(routeName)) {
        throw new Error(`赛道 [${domain}] 禁止覆盖既有核心路由权限键：${routeName}`)
      }
      if (seenPermKeys.has(routeName)) {
        throw new Error(`赛道 [${domain}] 与其它赛道重复注册了权限键：${routeName}`)
      }
      // 严禁登记未在本赛道声明的幽灵权限键，防止路由名拼错导致已登录用户绕过权限守卫。
      if (!moduleRouteNames.has(routeName)) {
        throw new Error(`赛道 [${domain}] 的 routePerms 键 ${routeName} 未对应本赛道已注册路由，请核对路由名称拼写`)
      }
      seenPermKeys.add(routeName)
      routePerms[routeName] = rawPerm.trim()
      // 带有权限码的路由同样强制要求登录态。
      needAuthSet.add(routeName)
    }

    for (const rawAuthName of mod.needAuth ?? []) {
      const authName = rawAuthName.trim()
      if (!authName) {
        throw new Error(`赛道 [${domain}] 的 needAuth 名单不得包含空白路由名`)
      }
      if (!moduleRouteNames.has(authName)) {
        throw new Error(`赛道 [${domain}] 的 needAuth 路由 ${authName} 未对应本赛道已注册路由`)
      }
      needAuthSet.add(authName)
    }
  }

  return {
    productionRoutes,
    stockRoutes,
    routePerms,
    needAuth: [...needAuthSet],
  }
}

// 按生产全链路 7 条独立赛道固定顺序注册，确保挂载顺序稳定可预测。
export const DOMAIN_ROUTE_MODULES: readonly DomainRouteModule[] = [
  inventoryRouteModule,
  productionFlowRouteModule,
  cuttingRouteModule,
  sewingRouteModule,
  outsourcingRouteModule,
  finishingRouteModule,
  shippingRouteModule,
]

const defaultAggregated = aggregateDomainRouteModules(DOMAIN_ROUTE_MODULES)

// 聚合追加到 /production 布局下的所有赛道子路由。
export const EXTRA_PRODUCTION_ROUTES: RouteRecordRaw[] = defaultAggregated.productionRoutes

// 聚合追加到 /stock 布局下的所有赛道子路由。
export const EXTRA_STOCK_ROUTES: RouteRecordRaw[] = defaultAggregated.stockRoutes

// 聚合所有赛道的路由级权限码映射（router/index.ts 守卫统一复核）。
export const EXTRA_ROUTE_PERMS: Record<string, string> = defaultAggregated.routePerms

// 聚合所有赛道需登录校验的路由名称（默认包含全部非重定向业务路由）。
export const EXTRA_NEED_AUTH: string[] = defaultAggregated.needAuth
