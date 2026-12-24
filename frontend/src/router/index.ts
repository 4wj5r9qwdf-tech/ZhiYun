/*
 * 文件版本：1.1.1
 * 文件用途：支撑织云 ERP 前端的全站路由、登录守卫与权限控制聚合入口。
 * 功能目的：集中管理全站路由守卫与多标签同步，并经由强校验聚合函数接入各并行开发赛道的子路由与权限映射，消除多人冲突与越权风险。
 * 设计思路：保持既有核心路由与守卫逻辑不变，将既有保留路由名、路径与权限键传入 router/modules/index.ts，在初始化期即拦截任何覆盖、重名与匿名放行隐患。
 * 实现方法：先汇总既有核心路由与权限映射，再调用 aggregateDomainRouteModules 校验并展开各赛道模块导出的子路由、权限映射与 Fail-Closed 登录名录。
 * 关键约束：不得破坏既有路由重定向、旧链接兼容解析与权限守卫逻辑；并行赛道不得覆盖既有核心路由或权限键。
 * 依赖与引用：Docs/规范/前端规范.md；frontend/src/App.vue；frontend/src/router/modules/index.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-路由入口接入Fail-Closed核心保留校验聚合
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 既有文件头记录（仅供追溯）
 * 修改标记：ZY-ERP-20261221-独立班组任务入口，按执行权限访问。最近修改人员：JY（Codex 辅助）。最近修改时间：2026-12-21。
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 */
// 文件用途：支撑织云 ERP 前端的index启动、路由、布局或样式。
// 文件版本：1.0.0
// 功能目的：支撑织云 ERP 前端的index启动、路由、布局或样式。
// 设计思路：集中管理全局基础行为；业务页面遵循统一模板，权限由服务端复核。
// 实现方法：由 Vite/Vue 入口加载并向业务页面提供公共依赖或行为。
// 关键约束：不得与实际 API、权限和页面布局契约冲突。
// 依赖与引用：Docs/规范/前端规范.md；frontend/src/App.vue；frontend/src/router/index.ts
// 初始开发人员：JY（织云项目自研内容）
// 初始开发时间：待追溯（不以补录时间代替原始开发时间）
// 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
// 既有修改记录：ZY-ERP-20261120-注释整理；补齐文件说明和业务逻辑注释，不改变运行行为。
// 既有修改人员：Codex（智能体）
// AI辅助工具：Codex（智能体）
// 既有修改时间：2026-12-14
// 修改标记：ZY-ERP-20261214-系统日志使用独立操作日志权限
// 既有测试记录（2026-11-20）：注释整理时未执行功能测试；历史测试记录待追溯。
// 既有测试时间、测试人员及结果：见 Docs/功能任务/ZY-ERP-20261207-生产计划.md。
// 最近修改人员：JY（Codex 辅助）；最近修改时间：2026-12-15
// 修改标记：ZY-ERP-20261215-登录失效恢复；最近测试时间、人员及结果见 Docs/功能任务/ZY-ERP-20261215-登录失效恢复.md
import Login from '../views/Login.vue'
import { PRODUCTION_WORK } from '../config/modules'
import { lockedPage, rememberPageOwner, requireLogin } from '../utils/sessionRecovery'
import { canEnter, ensurePerms } from '../utils/perms'
import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useTabsStore } from '../store/tabs'
import {
  DOMAIN_ROUTE_MODULES,
  aggregateDomainRouteModules,
  collectNormalizedPaths,
  collectRouteNames,
} from './modules'

// 既有核心路由级权限映射（并行赛道严禁覆盖其中任意键）。
const CORE_ROUTE_PERMS: Record<string, string> = {
  NoticeManage: 'system:notice:list',
  LoginLogs: 'monitor:logininfo:list', CodeGeneratorManage: 'tool:gen:list',
  FrameworkAdminConsole: 'monitor:admin:list', FrameworkSnailJobConsole: 'system:snailjob:list', FrameworkSnailAiConsole: 'system:snailai:list',
  FrameworkApiDocs: 'system:api-docs:list',
  SnailAiTraces: 'system:snailai:trace:list',
  ClientDirectory: 'system:client:list',
  StorageDirectory: 'system:ossConfig:list',
  FileDirectory: 'system:oss:list',
  ParameterDirectory: 'system:config:list',
  ApprovalBindingManage: 'approval:binding:list',
  ApprovalCopies: 'approval:copy:list', ApprovalWaiting: 'approval:waiting:list', ApprovalInitiated: 'approval:initiated:list', ApprovalFinished: 'approval:finished:list',
  ApprovalDefinitions: 'workflow:definition:list', ApprovalCategories: 'workflow:category:list',
  ApprovalInstances: 'workflow:instance:list', ApprovalTaskMonitor: 'workflow:task:list', WorkflowSpelManage: 'workflow:spel:list', WorkflowLeaveDemo: 'workflow:leave:list',
  DictionaryDirectory: 'system:dict:list',
  CacheOverview: 'monitor:cache:list',
  MenuDirectory: 'system:menu:list',
  OperationLogs: 'monitor:operlog:list',
  OnlineUsers: 'monitor:online:list',
  Person: 'system:person:list', OrgManage: 'system:org:list',
  PostManage: 'system:post:list', RoleManage: 'system:role:list', SystemTemplate: 'system:template:list', TagManage: 'system:tag:list', BuildingManage: 'system:building:list',
  PrintHiprintComparison: 'system:print-template:list', PrintPdfmeComparison: 'system:print-template:list',
  StyleManage: 'rd:style:list',
  CustomerOrderManage: 'order:customer-order:list',
  OrderAdjustmentManage: 'order:order-adjustment:list',
  SelfOrderManage: 'order:self-order:list',
  MaterialDemandPlanManage: 'order:material-demand-plan:list',
  ProductionStageManage: 'production:stage:list',
  ProductionOperationManage: 'production:operation:list',
  ProductionPlanManage: 'production:plan:list',
  MyProductionTasks: 'production:task:execute',
  LegacyProductionPlanManage: 'production:plan:list',
  OutputPlanManage: 'production:plan:list',
  ...Object.fromEntries(Object.values(PRODUCTION_WORK).map(page=>[page.route,'production:plan:list'])),
  StyleBomManage: 'rd:bom:list',
  ComponentCatalogManage: 'rd:component:list',
  CutTypeCatalogManage: 'rd:cut-type:list',
  PatternPieceCatalogManage: 'rd:pattern-piece:list',
  StyleCutCompositionManage: 'rd:style-cut-composition:list',
  StyleRequirementManage: 'rd:style-requirement:list',
  StyleProcessPlanManage: 'rd:style-process:list',
  WarehouseManage: 'inventory:warehouse:list', WarehouseLayoutManage: 'inventory:location:list', MaterialManage: 'inventory:material:list',
  SizeManage: 'system:size:list', SizeGroupManage: 'system:size-group:list', ColorManage: 'system:color:list',
  UnitManage: 'system:unit:list', CategoryManage: 'system:category:list',
  Company: 'system:company:list', CustomerManage: 'system:customer:list', BrandManage: 'system:brand:list', CountryRegionManage: 'system:country:list',
}

// 既有生产与库存布局核心子路由，用于向聚合校验器声明不可占用的保留路径。
const CORE_PRODUCTION_CHILDREN: RouteRecordRaw[] = [
  { path: '', name: 'ProductionIndex', component: () => import('../views/ProductionIndex.vue'), meta: { title: '生产' } },
  // 旧书签进入研发的正式入口，沿用目标页的权限校验和模块高亮。
  { path: 'stages', redirect: { name: 'ProductionStageManage' } },
  { path: 'operations', redirect: { name: 'ProductionOperationManage' } },
  { path: 'plans', name: 'ProductionPlanManage', component: () => import('../views/ProductionWorkbench.vue'), meta: { title: '生产计划工作台', tab: true } },
  { path: 'my-tasks', name: 'MyProductionTasks', component: () => import('../components/ProductionTaskPanel.vue'), props: { standalone:true, orderId:'', sourceType:'', schedules:[], plans:[] }, meta: { title: '我的生产任务', tab: true } },
  { path: 'legacy-plans', name: 'LegacyProductionPlanManage', component: () => import('../views/ProductionPlanManage.vue'), meta: { title: '历史生产计划', tab: true } },
  { path: 'output-plans', name: 'OutputPlanManage', component: () => import('../views/ProductionPlanManage.vue'), props: { outputOnly: true }, meta: { title: '投产计划', tab: true } },
  { path: 'production-material-demand', name: 'ProductionMaterialDemand', redirect: to => ({
    name:'MaterialDemandPlanManage',query:to.query.workId?{legacyWorkId:to.query.workId}
      :to.query.planId?{openOutput:to.query.planId}:{orderId:to.query.orderId},
  }) },
  ...Object.entries(PRODUCTION_WORK).map(([work,page])=>({ path:page.path, name:page.route,
    component:() => import('../views/ProductionPlanManage.vue'), props:{work}, meta:{title:page.title,tab:true} })),
]

const CORE_STOCK_CHILDREN: RouteRecordRaw[] = [
  { path: '', name: 'StockIndex', component: () => import('../views/StockIndex.vue'), meta: { title: '库存' } },
  { path: 'warehouse', name: 'WarehouseManage', component: () => import('../views/WarehouseManage.vue'), meta: { title: '仓库管理', tab: true } },
  { path: 'layout', name: 'WarehouseLayoutManage', component: () => import('../views/WarehouseLayoutManage.vue'), meta: { title: '仓库布局', tab: true } },
  { path: 'materials', name: 'MaterialManage', component: () => import('../views/MaterialManage.vue'), meta: { title: '物料档案', tab: true } },
  { path: 'locations', name: 'WarehouseLocationManage', redirect: to => ({ name: 'WarehouseLayoutManage', query: to.query, hash: to.hash }) },
]

const CORE_ROUTES: RouteRecordRaw[] = [
  { path: '/', redirect: '/home' },
  { path: '/login', name: 'Login', component: Login, meta: { title: '登录' } },
  // /home = 工作台（登录默认首页）
  { path: '/home', name: 'Workbench', component: () => import('../views/Workbench.vue'), meta: { title: '工作台' } },
  // /system = 系统模块布局（左侧导航+顶栏），子路由在内容区渲染
  {
    path: '/system',
    component: () => import('../views/Home.vue'),
    children: [
      { path: 'notice', name: 'NoticeManage', component: () => import('../views/NoticeManage.vue'), meta: { title: '通知公告', tab: true } },
      { path: 'online', name: 'OnlineUsers', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'online' }, meta: { title: '在线用户', tab: true } },
      { path: 'operlog', name: 'OperationLogs', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'operlog' }, meta: { title: '系统日志', tab: true } },
      { path: 'loginInfo', name: 'LoginLogs', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'loginInfo' }, meta: { title: '登录日志', tab: true } },
      { path: 'menu-directory', name: 'MenuDirectory', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'menu-directory' }, meta: { title: '菜单管理', tab: true } },
      { path: 'cache-overview', name: 'CacheOverview', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'cache-overview' }, meta: { title: '缓存监控', tab: true } },
      { path: 'dictionary', name: 'DictionaryDirectory', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'dictionary' }, meta: { title: '字典管理', tab: true } },
      { path: 'parameters', name: 'ParameterDirectory', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'parameters' }, meta: { title: '参数设置', tab: true } },
      { path: 'files', name: 'FileDirectory', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'files' }, meta: { title: '文件管理', tab: true } },
      { path: 'storage-config', name: 'StorageDirectory', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'storage-config' }, meta: { title: '文件配置管理', tab: true } },
      { path: 'clients', name: 'ClientDirectory', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'clients' }, meta: { title: '客户端管理', tab: true } },
      { path: 'generator', name: 'CodeGeneratorManage', component: () => import('../views/CodeGeneratorManage.vue'), meta: { title: '代码生成', tab: true } },
      { path: 'admin-monitor', name: 'FrameworkAdminConsole', component: () => import('../views/FrameworkConsole.vue'), props: { kind: 'admin' }, meta: { title: 'Admin 监控', tab: true } },
      { path: 'snailjob', name: 'FrameworkSnailJobConsole', component: () => import('../views/FrameworkConsole.vue'), props: { kind: 'snailjob' }, meta: { title: 'SnailJob 任务调度', tab: true } },
      { path: 'snailai', name: 'FrameworkSnailAiConsole', component: () => import('../views/FrameworkConsole.vue'), props: { kind: 'snailai' }, meta: { title: 'SnailAI 智能体', tab: true } },
      { path: 'snailai-traces', name: 'SnailAiTraces', component: () => import('../views/SnailAiTraces.vue'), meta: { title: '智能体对话记录', tab: true } },
      { path: 'api-docs', name: 'FrameworkApiDocs', component: () => import('../views/FrameworkConsole.vue'), props: { kind: 'api' }, meta: { title: '接口文档', tab: true } },
      { path: '', name: 'SystemIndex', component: () => import('../views/SystemIndex.vue'), meta: { title: '系统管理' } },
      { path: 'company', name: 'Company', component: () => import('../views/Company.vue'), meta: { title: '公司档案', tab: true } },
      { path: 'role', name: 'RoleManage', component: () => import('../views/RoleManage.vue'), meta: { title: '角色管理', tab: true } },
      { path: 'template', name: 'SystemTemplate', component: () => import('../views/SystemTemplate.vue'), meta: { title: '功能模板', tab: true } },
      { path: 'print-hiprint', name: 'PrintHiprintComparison', component: () => import('../views/PrintTemplateComparison.vue'), props: { engine: 'hiprint' }, meta: { title: '打印模板设计 · hiprint', tab: true } },
      { path: 'print-pdfme', name: 'PrintPdfmeComparison', component: () => import('../views/PrintTemplateComparison.vue'), props: { engine: 'pdfme' }, meta: { title: '打印模板设计 · pdfme', tab: true } },
      { path: 'tag', name: 'TagManage', component: () => import('../views/TagManage.vue'), meta: { title: '标签管理', tab: true } },
      { path: 'color', name: 'ColorManage', component: () => import('../views/ColorManage.vue'), meta: { title: '颜色管理', tab: true } },
      { path: 'size', name: 'SizeManage', component: () => import('../views/SizeManage.vue'), meta: { title: '尺码管理', tab: true } },
      { path: 'size-group', name: 'SizeGroupManage', component: () => import('../views/SizeGroupManage.vue'), meta: { title: '尺码组管理', tab: true } },
      { path: 'unit', name: 'UnitManage', component: () => import('../views/UnitManage.vue'), meta: { title: '计量单位', tab: true } },
      { path: 'category', name: 'CategoryManage', component: () => import('../views/CategoryManage.vue'), meta: { title: '分类管理', tab: true } },
      { path: 'brands', name: 'BrandManage', component: () => import('../views/BrandManage.vue'), meta: { title: '品牌档案', tab: true } },
      { path: 'country-region', name: 'CountryRegionManage', component: () => import('../views/CountryRegionManage.vue'), meta: { title: '国家/地区', tab: true } },
    ],
  },
  { path: '/approve', component: () => import('../views/Home.vue'), children: [
    { path: '', name: 'ApprovalIndex', component: () => import('../views/ApprovalIndex.vue'), meta: { title: '审批' } },
    { path: 'categories', name: 'ApprovalCategories', component: () => import('../views/ApprovalCategoryManage.vue'), meta: { title: '流程类别', tab: true } },
    { path: 'definitions', name: 'ApprovalDefinitions', component: () => import('../views/ApprovalWorkbench.vue'), props: { kind: 'definition' }, meta: { title: '流程定义', tab: true } },
    { path: 'instances', name: 'ApprovalInstances', component: () => import('../views/ApprovalInstanceManage.vue'), meta: { title: '流程实例', tab: true } },
    { path: 'task-monitor', name: 'ApprovalTaskMonitor', component: () => import('../views/ApprovalTaskMonitor.vue'), meta: { title: '任务监控', tab: true } },
    { path: 'expressions', name: 'WorkflowSpelManage', component: () => import('../views/WorkflowSpelManage.vue'), meta: { title: '流程表达式', tab: true } },
    { path: 'leave-demo', name: 'WorkflowLeaveDemo', component: () => import('../views/WorkflowLeaveDemo.vue'), meta: { title: '请假流程示例', tab: true } },
    { path: 'waiting', name: 'ApprovalWaiting', component: () => import('../views/ApprovalWorkbench.vue'), props: { kind: 'waiting' }, meta: { title: '我的待办', tab: true } },
    { path: 'initiated', name: 'ApprovalInitiated', component: () => import('../views/ApprovalInitiated.vue'), meta: { title: '我发起的', tab: true } },
    { path: 'copies', name: 'ApprovalCopies', component: () => import('../views/ApprovalWorkbench.vue'), props: { kind: 'copy' }, meta: { title: '我的抄送', tab: true } },
    { path: 'finished', name: 'ApprovalFinished', component: () => import('../views/ApprovalWorkbench.vue'), props: { kind: 'finished' }, meta: { title: '我的已办', tab: true } },
    { path: 'bindings', name: 'ApprovalBindingManage', component: () => import('../views/ApprovalBindingManage.vue'), meta: { title: '审批对象配置', tab: true } },
  ] },
  { path: '/order', component: () => import('../views/Home.vue'), children: [{ path: '', name: 'OrderIndex', component: () => import('../views/OrderIndex.vue'), meta: { title: '订单' } }, { path: 'manage', name: 'CustomerOrderManage', component: () => import('../views/CustomerOrderManage.vue'), meta: { title: '客户订单', tab: true } }, { path: 'adjustments', name: 'OrderAdjustmentManage', component: () => import('../views/OrderAdjustmentManage.vue'), meta: { title: '订单调整单', tab: true } }, { path: 'self-orders', name: 'SelfOrderManage', component: () => import('../views/SelfOrderManage.vue'), meta: { title: '自主订单', tab: true } }, { path: 'customer', name: 'CustomerManage', component: () => import('../views/CustomerManage.vue'), meta: { title: '客户档案', tab: true } }, { path: 'brands', redirect: { name: 'BrandManage' } }, { path: 'demand-plans', name: 'MaterialDemandPlanManage', component: () => import('../views/MaterialDemandPlanManage.vue'), meta: { title: '物料需求计划', tab: true } }] },
  { path: '/production', component: () => import('../views/Home.vue'), children: CORE_PRODUCTION_CHILDREN },
  { path: '/stock', component: () => import('../views/Home.vue'), children: CORE_STOCK_CHILDREN },
  { path: '/rd', component: () => import('../views/Home.vue'), children: [
    { path: '', name: 'RAndDIndex', component: () => import('../views/RAndDIndex.vue'), meta: { title: '研发' } },
    { path: 'styles', name: 'StyleManage', component: () => import('../views/StyleManage.vue'), meta: { title: '款式档案', tab: true } },
    { path: 'style-boms', name: 'StyleBomManage', component: () => import('../views/StyleBomManage.vue'), meta: { title: '款式 BOM', tab: true } },
    { path: 'components', name: 'ComponentCatalogManage', component: () => import('../views/StyleCutCatalogManage.vue'), props: { kind: 'part' }, meta: { title: '部件资料', tab: true } },
    { path: 'cut-types', name: 'CutTypeCatalogManage', component: () => import('../views/StyleCutCatalogManage.vue'), props: { kind: 'cutType' }, meta: { title: '裁剪类型', tab: true } },
    { path: 'pattern-pieces', name: 'PatternPieceCatalogManage', component: () => import('../views/StyleCutCatalogManage.vue'), props: { kind: 'piece' }, meta: { title: '裁片资料', tab: true } },
    { path: 'style-cut-compositions', name: 'StyleCutCompositionManage', component: () => import('../views/StyleCutStructureManage.vue'), meta: { title: '款式部件裁剪构成', tab: true } },
    { path: 'style-requirements', name: 'StyleRequirementManage', component: () => import('../views/StyleRequirementManage.vue'), meta: { title: '款式工艺要求', tab: true } },
    { path: 'style-process-plans', name: 'StyleProcessPlanManage', component: () => import('../views/StyleProcessPlanManage.vue'), meta: { title: '款式工艺方案', tab: true } },
    { path: 'stages', name: 'ProductionStageManage', component: () => import('../views/ProductionCatalogManage.vue'), props: { kind: 'stage' }, meta: { title: '工段资料', tab: true } },
    { path: 'operations', name: 'ProductionOperationManage', component: () => import('../views/ProductionCatalogManage.vue'), props: { kind: 'operation' }, meta: { title: '工序资料', tab: true } },
  ] },
  { path: '/welfare', component: () => import('../views/Home.vue'), children: [
    { path: '', name: 'WelfareIndex', component: () => import('../views/WelfareIndex.vue'), meta: { title: '后勤' } },
  ] },
  // /person = 人员模块布局（左侧导航+顶栏），子路由在内容区渲染
  //   '' → PersonIndex（人员模块功能卡片：人员信息等）
  //   'person-info' → Person（人员信息列表，功能页）
  {
    path: '/person',
    component: () => import('../views/Home.vue'),
    children: [
      { path: '', name: 'PersonIndex', component: () => import('../views/PersonIndex.vue'), meta: { title: '人员' } },
      { path: 'person-info', name: 'Person', component: () => import('../views/Person.vue'), meta: { title: '人员信息', tab: true } },
      { path: 'org', name: 'OrgManage', component: () => import('../views/OrgManage.vue'), meta: { title: '组织架构', tab: true } },
      { path: 'post', name: 'PostManage', component: () => import('../views/PostManage.vue'), meta: { title: '岗位管理', tab: true } },
    ],
  },
  // /property = 物业资产模块布局（左侧导航+顶栏），子路由在内容区渲染
  //   '' → PropertyIndex（物业资产功能卡片：建筑档案等）
  //   'building' → BuildingManage（建筑档案页）
  {
    path: '/property',
    component: () => import('../views/Home.vue'),
    children: [
      { path: '', name: 'PropertyIndex', component: () => import('../views/PropertyIndex.vue'), meta: { title: '物业资产' } },
      { path: 'building', name: 'BuildingManage', component: () => import('../views/BuildingManage.vue'), meta: { title: '建筑档案', tab: true } },
    ],
  },
]

// 结合既有核心保留名录做强校验聚合：阻断重名、同布局重复路径、覆盖核心权限键及漏配登录守卫。
const AGGREGATED_DOMAIN_ROUTES = aggregateDomainRouteModules(DOMAIN_ROUTE_MODULES, {
  reservedRouteNames: collectRouteNames(CORE_ROUTES),
  reservedProductionPaths: collectNormalizedPaths(CORE_PRODUCTION_CHILDREN),
  reservedStockPaths: collectNormalizedPaths(CORE_STOCK_CHILDREN),
  reservedPermKeys: Object.keys(CORE_ROUTE_PERMS),
})

const router = createRouter({
  history: createWebHistory(),
  routes: CORE_ROUTES.map(route => {
    if (route.path === '/production') {
      return { ...route, children: [...CORE_PRODUCTION_CHILDREN, ...AGGREGATED_DOMAIN_ROUTES.productionRoutes] }
    }
    if (route.path === '/stock') {
      return { ...route, children: [...CORE_STOCK_CHILDREN, ...AGGREGATED_DOMAIN_ROUTES.stockRoutes] }
    }
    return route
  }),
})

// 路由守卫：需登录页面，未登录跳 /login；并按路由 meta.title 更新浏览器标签标题
// 路由级权限映射：无权限直接访问 URL 也拦（卡片显隐只是第一层）
export const ROUTE_PERMS: Record<string, string> = {
  ...CORE_ROUTE_PERMS,
  // 聚合经冲突校验后的各并行赛道路由权限映射，严禁覆盖既有核心键。
  ...AGGREGATED_DOMAIN_ROUTES.routePerms,
}
const needAuth = ['NoticeManage', 'LoginLogs', 'CodeGeneratorManage', 'FrameworkAdminConsole', 'FrameworkSnailJobConsole', 'FrameworkSnailAiConsole', 'FrameworkApiDocs', 'ApprovalIndex', 'ApprovalCategories', 'ApprovalDefinitions', 'ApprovalInstances', 'ApprovalTaskMonitor', 'WorkflowSpelManage', 'WorkflowLeaveDemo', 'ApprovalWaiting', 'ApprovalCopies', 'ApprovalInitiated', 'ApprovalFinished', 'ApprovalBindingManage', 'UnitManage', 'CategoryManage', 'ClientDirectory', 'StorageDirectory', 'FileDirectory', 'ParameterDirectory', 'DictionaryDirectory', 'CacheOverview', 'MenuDirectory', 'OperationLogs', 'OnlineUsers', 'SizeManage', 'SizeGroupManage', 'ColorManage', 'OrderIndex', 'ProductionIndex', 'ProductionPlanManage', 'OutputPlanManage', 'CustomerOrderManage', 'SelfOrderManage', 'MaterialDemandPlanManage', 'CustomerManage', 'Workbench', 'SystemIndex', 'Company', 'RoleManage', 'SystemTemplate', 'TagManage', 'CountryRegionManage', 'PersonIndex', 'Person', 'OrgManage', 'PostManage', 'PropertyIndex', 'BuildingManage', 'StockIndex', 'WarehouseManage', 'WarehouseLayoutManage', 'MaterialManage', 'RAndDIndex', 'StyleManage', 'StyleBomManage', 'ComponentCatalogManage', 'CutTypeCatalogManage', 'PatternPieceCatalogManage', 'StyleCutCompositionManage', 'StyleProcessPlanManage', 'WelfareIndex', ...AGGREGATED_DOMAIN_ROUTES.needAuth]
router.beforeEach(async (to, from) => {
  // 登录期间不允许后台异步跳转替换正在填写的单据。
  if (lockedPage.value) return false
  const token = sessionStorage.getItem('token')
  const requiresLogin = needAuth.includes(to.name as string) || !!ROUTE_PERMS[to.name as string]
  if (requiresLogin && !token) {
    // 已打开业务页面时即使令牌被清除，也应先保护编辑现场。
    if (from.name && requireLogin(undefined)) return false
    return { name: 'Login' }
  }
  // 所有需登录页面统一预拉权限（首页/工作台等无 perm 映射的入口也要就绪，否则卡片全隐身）
  if (token && requiresLogin) {
    await ensurePerms()
    // 冷启动令牌已过期时立即进入登录页，避免按空权限清除原有标签。
    if (lockedPage.value) return false
    if (!sessionStorage.getItem('token')) return { name: 'Login' }
    const tabs = useTabsStore()
    // 更名或移到其他模块的旧标签先换成正式路由，再复核权限。筛选参数保留在链接中。
    tabs.tabs = tabs.tabs.map(tab => {
      if (tab.name === 'ProductionPlanManage') return { ...tab, title:'生产计划工作台' }
      if (tab.name === 'WarehouseLocationManage') {
        return { ...tab, name: 'WarehouseLayoutManage', title: '仓库布局', path: tab.path.replace(/^\/stock\/locations(?=[?#]|$)/, '/stock/layout') }
      }
      if (tab.name === 'BrandManage') {
        return { ...tab, path: tab.path.replace(/^\/order\/brands(?=[?#]|$)/, '/system/brands') }
      }
      if (tab.name === 'ProductionStageManage' || tab.name === 'ProductionOperationManage') {
        return { ...tab, path: tab.path.replace(/^\/production\//, '/rd/') }
      }
      return tab
    })
    tabs.tabs = tabs.tabs.filter(tab => {
      const required = ROUTE_PERMS[tab.name]
      const route = router.resolve(tab.path)
      return route.name === tab.name && canEnter(required)
    })
    tabs.persist()
  }
  const need = ROUTE_PERMS[to.name as string]
  if (need && token && !canEnter(need)) {
    return { name: 'Workbench' }
  }
  // 保留旧单链接和分项返回入口。来源只能从已授权的投产详情解析，不能用投产主键猜订单。
  if (to.name==='ProductionPlanManage' && !to.query.orderId) {
    const planId=to.query.planId || to.query.id
    if (typeof planId==='string' && /^\d+$/.test(planId)) {
      try {
        const api=(await import('../api')).default
        const {data}=await api.get('/production/plans/'+planId+'/output')
        if (lockedPage.value) return false
        if (data?.sourceOrderId) return {name:'ProductionPlanManage',replace:true,
          query:{...to.query,planId,orderId:data.sourceOrderId,sourceType:data.sourceType}}
      } catch {
        if (lockedPage.value) return false
      }
      // 已取消或无权限的原单由原详情接口提示，不能降级到其他订单。
      return {name:'OutputPlanManage',query:{planId},replace:true}
    }
  }
  // 浏览器标签标题：织云 ERP - <页面标题>
  const t = to.meta?.title as string | undefined
  document.title = t ? `织云 ERP - ${t}` : '织云 ERP'
  return true
})

// 多标签页同步：进入带 meta.tab 的功能页 → 开 tab；进入模块首页 → 不开（但保留已开 tab，仅切激活）
router.afterEach((to, _from, failure) => {
  if (failure || lockedPage.value) return
  rememberPageOwner(to.name === 'Login' ? null : sessionStorage.getItem('userId'))
  const tabs = useTabsStore()
  if (to.meta?.tab && to.name) {
    tabs.openTab({ name: String(to.name), title: String(to.meta.title || to.name), path: to.fullPath })
  } else if (to.name) {
    // 模块首页/工作台：不清 tab，仅在该 name 恰好是 tab 时同步激活（一般不会）
    tabs.setActive(String(to.name))
  }
})

export default router
