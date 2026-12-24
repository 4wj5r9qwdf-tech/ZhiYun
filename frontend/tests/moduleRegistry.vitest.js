/*
 * 文件版本：1.1.0
 * 文件用途：验证前端分模块菜单与路由扩展注册脚手架的聚合正确性、Fail-Closed 认证守卫与冲突硬拦截。
 * 功能目的：确认 7 条并行赛道槽位均已接入主入口、无同名目录歧义、全站功能卡片与真实路由/权限一一对齐，并拦截匿名绕过与静默覆盖。
 * 设计思路：同时校验真实 router 实例与 aggregateDomainRouteModules 纯函数，对正常聚合与 5 类非法冲突输入做双向断言。
 * 实现方法：使用 Vitest 校验 config/modules.ts、router/index.ts、router/modules/index.ts 及磁盘目录边界。
 * 关键约束：仅使用静态导入与内存对象断言，不触发真实接口请求。
 * 依赖与引用：frontend/src/config/modules.ts；frontend/src/router/index.ts；frontend/src/router/modules/index.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：lfg
 * 初始开发时间：2026-12-24
 * 当前责任人：lfg
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-补充真实路由一致性、Fail-Closed自动鉴权与冲突拦截负例单测
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 */
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import { MODULES, MODULE_FUNCTIONS, PRODUCTION_WORK } from '../src/config/modules'
import { INVENTORY_EXTRA_FUNCTIONS } from '../src/config/moduleSlots/inventory'
import { PRODUCTION_FLOW_FUNCTIONS } from '../src/config/moduleSlots/productionFlow'
import { CUTTING_FUNCTIONS } from '../src/config/moduleSlots/cutting'
import { SEWING_FUNCTIONS } from '../src/config/moduleSlots/sewing'
import { OUTSOURCING_FUNCTIONS } from '../src/config/moduleSlots/outsourcing'
import { FINISHING_FUNCTIONS } from '../src/config/moduleSlots/finishing'
import { SHIPPING_FUNCTIONS } from '../src/config/moduleSlots/shipping'
import router, { ROUTE_PERMS } from '../src/router'
import {
  DOMAIN_ROUTE_MODULES,
  EXTRA_NEED_AUTH,
  EXTRA_PRODUCTION_ROUTES,
  EXTRA_ROUTE_PERMS,
  EXTRA_STOCK_ROUTES,
  aggregateDomainRouteModules,
} from '../src/router/modules'

const DummyComponent = { template: '<div />' }

describe('前端生产并行防冲突菜单与路由脚手架', () => {
  it('既有模块导航、全站功能卡片、真实路由与权限映射保持完整一致且无同名目录歧义', () => {
    // 禁止存在与 config/modules.ts 同名的子目录，消除 Node ESM 与打包器路径解析歧义。
    const currentDir = path.dirname(fileURLToPath(import.meta.url))
    expect(fs.existsSync(path.resolve(currentDir, '../src/config/modules'))).toBe(false)
    expect(fs.existsSync(path.resolve(currentDir, '../src/config/moduleSlots'))).toBe(true)

    // 核对 12 个一级模块与既有生产/库存核心入口完整保留。
    expect(MODULES.map(m => m.key)).toEqual([
      'workbench', 'order', 'prod', 'stock', 'rd', 'person',
      'welfare', 'property', 'finance', 'approve', 'alert', 'system',
    ])

    const keys = MODULE_FUNCTIONS.map(item => item.key)
    expect(new Set(keys).size).toBe(keys.length)

    // 核心生产与库存既有入口必须全部保留。
    expect(keys).toContain('production_plan')
    expect(keys).toContain('my_production_tasks')
    expect(keys).toContain('production_output_plan')
    for (const workKey of Object.keys(PRODUCTION_WORK)) {
      expect(keys).toContain(`production_${workKey}`)
    }
    expect(keys).toContain('inventory_warehouse')
    expect(keys).toContain('inventory_location')
    expect(keys).toContain('inventory_material')

    // 真实 Vue Router 实例中必须存在每一张功能卡片对应的命名路由，且有 perm 的卡片须与路由守卫权限一致。
    const routeNames = new Set(router.getRoutes().map(r => String(r.name ?? '')))
    for (const fn of MODULE_FUNCTIONS) {
      expect(routeNames.has(fn.route), `功能卡片 ${fn.key} 指向的路由 ${fn.route} 缺失`).toBe(true)
      if (fn.perm) {
        expect(ROUTE_PERMS[fn.route], `功能卡片 ${fn.key} 对应路由 ${fn.route} 权限映射不一致`).toBe(fn.perm)
      }
    }
  })

  it('7 条并行赛道功能卡片槽位与路由扩展模块均已正确聚合', () => {
    // T0 阶段所有赛道槽位初始为空数组，不引入未实现的假菜单或死路由。
    const slotArrays = [
      INVENTORY_EXTRA_FUNCTIONS,
      PRODUCTION_FLOW_FUNCTIONS,
      CUTTING_FUNCTIONS,
      SEWING_FUNCTIONS,
      OUTSOURCING_FUNCTIONS,
      FINISHING_FUNCTIONS,
      SHIPPING_FUNCTIONS,
    ]
    for (const slot of slotArrays) {
      expect(Array.isArray(slot)).toBe(true)
      expect(slot).toHaveLength(0)
    }

    expect(DOMAIN_ROUTE_MODULES).toHaveLength(7)
    expect(EXTRA_PRODUCTION_ROUTES).toEqual([])
    expect(EXTRA_STOCK_ROUTES).toEqual([])
    expect(EXTRA_ROUTE_PERMS).toEqual({})
    expect(EXTRA_NEED_AUTH).toEqual([])
  })

  it('赛道路由聚合默认 Fail-Closed：未手写 needAuth/routePerms 的业务路由自动纳入登录校验', () => {
    const result = aggregateDomainRouteModules([
      {
        domain: 'cutting',
        productionRoutes: [
          { path: 'cutting/spread', name: 'CuttingSpreadManage', component: DummyComponent },
        ],
      },
    ])

    expect(result.productionRoutes).toHaveLength(1)
    expect(result.needAuth).toContain('CuttingSpreadManage')
  })

  it('赛道路由聚合强制拦截无名路由、前导斜杠逃逸、重复 name/path、覆盖核心权限键、幽灵权限键与空权限码', () => {
    // 1. 业务路由缺失 name 必须报错（防止绕过按 name 判定的登录守卫）。
    expect(() => aggregateDomainRouteModules([
      {
        domain: 'cutting',
        productionRoutes: [{ path: 'cutting/unnamed', component: DummyComponent }],
      },
    ])).toThrow(/name/)

    // 2. 子路由使用前导斜杠逃逸父布局前缀必须报错。
    expect(() => aggregateDomainRouteModules([
      {
        domain: 'cutting',
        productionRoutes: [{ path: '/system/role', name: 'EscapeRootRoute', component: DummyComponent }],
      },
    ])).toThrow(/前导斜杠/)

    // 3. 路由 name 与核心保留名录冲突必须报错。
    expect(() => aggregateDomainRouteModules([
      {
        domain: 'outsourcing',
        productionRoutes: [{ path: 'out/orders', name: 'ProductionOutsourcing', component: DummyComponent }],
      },
    ], { reservedRouteNames: ['ProductionOutsourcing'] })).toThrow(/重复或覆盖/)

    // 4. 同布局下相对路径与核心保留路径冲突必须报错（含尾斜杠规范化）。
    expect(() => aggregateDomainRouteModules([
      {
        domain: 'inventory',
        stockRoutes: [{ path: 'materials/', name: 'DuplicateMaterials', component: DummyComponent }],
      },
    ], { reservedStockPaths: ['materials'] })).toThrow(/重复路径/)

    // 5. 覆盖核心保留 ROUTE_PERMS 键必须报错。
    expect(() => aggregateDomainRouteModules([
      {
        domain: 'inventory',
        routePerms: { WarehouseManage: 'inventory:fake:list' },
      },
    ], { reservedPermKeys: ['WarehouseManage'] })).toThrow(/核心路由权限键/)

    // 6. routePerms 中拼错路由名（未对应本赛道已注册路由的幽灵键）必须报错，防止已登录越权。
    expect(() => aggregateDomainRouteModules([
      {
        domain: 'cutting',
        productionRoutes: [{ path: 'cutting/spread', name: 'CuttingSpreadManage', component: DummyComponent }],
        routePerms: { CuttingSpreadsManage: 'cutting:spread:list' },
      },
    ])).toThrow(/未对应本赛道已注册路由/)

    // 7. 填入空字符串权限码必须报错（防止 canEnter('') 解除守卫）。
    expect(() => aggregateDomainRouteModules([
      {
        domain: 'sewing',
        productionRoutes: [{ path: 'sewing/report', name: 'SewingReportManage', component: DummyComponent }],
        routePerms: { SewingReportManage: '   ' },
      },
    ])).toThrow(/不能为空字符串/)

    // 8. 合规相对路径 + 精确对齐的 routePerms 应顺利聚合且自动进入 needAuth。
    const valid = aggregateDomainRouteModules([
      {
        domain: 'sewing',
        productionRoutes: [{ path: 'sewing/report', name: 'SewingReportManage', component: DummyComponent }],
        routePerms: { SewingReportManage: 'sewing:report:list' },
      },
    ])
    expect(valid.routePerms).toEqual({ SewingReportManage: 'sewing:report:list' })
    expect(valid.needAuth).toEqual(['SewingReportManage'])
  })
})
