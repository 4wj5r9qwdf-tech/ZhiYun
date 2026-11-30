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
// 最近修改人员：Codex（智能体）
// AI辅助工具：Codex（智能体）
// 最近修改时间：2026-11-25
// 修改标记：ZY-ERP-20261125-款式部件裁片基础资料；款式部件与裁剪树合并为单一画布配置路由
// 既有测试记录（2026-11-20）：注释整理时未执行功能测试；历史测试记录待追溯。
// 最近测试时间：2026-11-25
// 测试人员：Codex（开发自测）
// 测试状态：前端 TypeScript 检查与 Vite 生产构建通过；登录后的路由和菜单访问待 JY 验收
// 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节
import { canOpenFunction } from '../config/modules'
import { ensurePerms } from '../utils/perms'
import { createRouter, createWebHistory } from 'vue-router'
import { useTabsStore } from '../store/tabs'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/home' },
    { path: '/login', name: 'Login', component: () => import('../views/Login.vue'), meta: { title: '登录' } },
    // /home = 工作台（登录默认首页）
    { path: '/home', name: 'Workbench', component: () => import('../views/Workbench.vue'), meta: { title: '工作台' } },
    // /system = 系统模块布局（左侧导航+顶栏），子路由在内容区渲染
    {
      path: '/system',
      component: () => import('../views/Home.vue'),
      children: [
        { path: 'notice', name: 'NoticeManage', component: () => import('../views/NoticeManage.vue'), meta: { title: '通知公告', tab: true } },
        { path: 'online', name: 'OnlineUsers', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'online' }, meta: { title: '在线用户', tab: true } },
        { path: 'operlog', name: 'OperationLogs', component: () => import('../views/SystemMonitor.vue'), props: { kind: 'logs' }, meta: { title: '系统日志', tab: true } },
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
        { path: 'tag', name: 'TagManage', component: () => import('../views/TagManage.vue'), meta: { title: '标签管理', tab: true } },
        { path: 'color', name: 'ColorManage', component: () => import('../views/ColorManage.vue'), meta: { title: '颜色管理', tab: true } },
        { path: 'size', name: 'SizeManage', component: () => import('../views/SizeManage.vue'), meta: { title: '尺码管理', tab: true } },
        { path: 'size-group', name: 'SizeGroupManage', component: () => import('../views/SizeGroupManage.vue'), meta: { title: '尺码组管理', tab: true } },
        { path: 'unit', name: 'UnitManage', component: () => import('../views/UnitManage.vue'), meta: { title: '计量单位', tab: true } },
        { path: 'category', name: 'CategoryManage', component: () => import('../views/CategoryManage.vue'), meta: { title: '分类管理', tab: true } },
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
    { path: '/order', component: () => import('../views/Home.vue'), children: [{ path: '', name: 'OrderIndex', component: () => import('../views/OrderIndex.vue'), meta: { title: '订单' } }, { path: 'manage', name: 'CustomerOrderManage', component: () => import('../views/CustomerOrderManage.vue'), meta: { title: '客户订单', tab: true } }, { path: 'customer', name: 'CustomerManage', component: () => import('../views/CustomerManage.vue'), meta: { title: '客户档案', tab: true } }, { path: 'demand-plans', name: 'MaterialDemandPlanManage', component: () => import('../views/MaterialDemandPlanManage.vue'), meta: { title: '物料需求计划', tab: true } }] },
    { path: '/stock', component: () => import('../views/Home.vue'), children: [
      { path: '', name: 'StockIndex', component: () => import('../views/StockIndex.vue'), meta: { title: '库存' } },
      { path: 'warehouse', name: 'WarehouseManage', component: () => import('../views/WarehouseManage.vue'), meta: { title: '仓库管理', tab: true } },
      { path: 'layout', name: 'WarehouseLayoutManage', component: () => import('../views/WarehouseLayoutManage.vue'), meta: { title: '仓库布局', tab: true } },
      { path: 'materials', name: 'MaterialManage', component: () => import('../views/MaterialManage.vue'), meta: { title: '物料档案', tab: true } },
      { path: 'locations', name: 'WarehouseLocationManage', redirect: to => ({ name: 'WarehouseLayoutManage', query: to.query, hash: to.hash }) },
    ] },
    { path: '/rd', component: () => import('../views/Home.vue'), children: [
      { path: '', name: 'RAndDIndex', component: () => import('../views/RAndDIndex.vue'), meta: { title: '研发' } },
      { path: 'styles', name: 'StyleManage', component: () => import('../views/StyleManage.vue'), meta: { title: '款式档案', tab: true } },
      { path: 'style-boms', name: 'StyleBomManage', component: () => import('../views/StyleBomManage.vue'), meta: { title: '款式 BOM', tab: true } },
      { path: 'components', name: 'ComponentCatalogManage', component: () => import('../views/StyleCutCatalogManage.vue'), props: { kind: 'part' }, meta: { title: '部件资料', tab: true } },
      { path: 'cut-types', name: 'CutTypeCatalogManage', component: () => import('../views/StyleCutCatalogManage.vue'), props: { kind: 'cutType' }, meta: { title: '裁剪类型', tab: true } },
      { path: 'pattern-pieces', name: 'PatternPieceCatalogManage', component: () => import('../views/StyleCutCatalogManage.vue'), props: { kind: 'piece' }, meta: { title: '裁片资料', tab: true } },
      { path: 'style-cut-compositions', name: 'StyleCutCompositionManage', component: () => import('../views/StyleCutStructureManage.vue'), meta: { title: '款式部件裁剪构成', tab: true } },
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
  ],
})

// 路由守卫：需登录页面，未登录跳 /login；并按路由 meta.title 更新浏览器标签标题
// 路由级权限映射：无权限直接访问 URL 也拦（卡片显隐只是第一层）
const ROUTE_PERMS: Record<string, string> = {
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
  OperationLogs: 'system-logs',
  OnlineUsers: 'monitor:online:list',
  Person: 'system:person:list', OrgManage: 'system:org:list',
  PostManage: 'system:post:list', RoleManage: 'system:role:list', SystemTemplate: 'system:template:list', TagManage: 'system:tag:list', BuildingManage: 'system:building:list',
  StyleManage: 'rd:style:list',
  CustomerOrderManage: 'order:customer-order:list',
  MaterialDemandPlanManage: 'order:material-demand-plan:list',
  StyleBomManage: 'rd:bom:list',
  ComponentCatalogManage: 'rd:component:list',
  CutTypeCatalogManage: 'rd:cut-type:list',
  PatternPieceCatalogManage: 'rd:pattern-piece:list',
  StyleCutCompositionManage: 'rd:style-cut-composition:list',
  WarehouseManage: 'inventory:warehouse:list', WarehouseLayoutManage: 'inventory:location:list', MaterialManage: 'inventory:material:list',
  SizeManage: 'system:size:list', SizeGroupManage: 'system:size-group:list', ColorManage: 'system:color:list',
  UnitManage: 'system:unit:list', CategoryManage: 'system:category:list',
  Company: 'system:company:list', CustomerManage: 'system:customer:list', CountryRegionManage: 'system:country:list',
}
const needAuth = ['NoticeManage', 'LoginLogs', 'CodeGeneratorManage', 'FrameworkAdminConsole', 'FrameworkSnailJobConsole', 'FrameworkSnailAiConsole', 'FrameworkApiDocs', 'ApprovalIndex', 'ApprovalCategories', 'ApprovalDefinitions', 'ApprovalInstances', 'ApprovalTaskMonitor', 'WorkflowSpelManage', 'WorkflowLeaveDemo', 'ApprovalWaiting', 'ApprovalCopies', 'ApprovalInitiated', 'ApprovalFinished', 'ApprovalBindingManage', 'UnitManage', 'CategoryManage', 'ClientDirectory', 'StorageDirectory', 'FileDirectory', 'ParameterDirectory', 'DictionaryDirectory', 'CacheOverview', 'MenuDirectory', 'OperationLogs', 'OnlineUsers', 'SizeManage', 'SizeGroupManage', 'ColorManage', 'OrderIndex', 'CustomerOrderManage', 'MaterialDemandPlanManage', 'CustomerManage', 'Workbench', 'SystemIndex', 'Company', 'RoleManage', 'SystemTemplate', 'TagManage', 'CountryRegionManage', 'PersonIndex', 'Person', 'OrgManage', 'PostManage', 'PropertyIndex', 'BuildingManage', 'StockIndex', 'WarehouseManage', 'WarehouseLayoutManage', 'MaterialManage', 'RAndDIndex', 'StyleManage', 'StyleBomManage', 'ComponentCatalogManage', 'CutTypeCatalogManage', 'PatternPieceCatalogManage', 'StyleCutCompositionManage', 'WelfareIndex']
router.beforeEach(async (to) => {
  const token = sessionStorage.getItem('token')
  if (to.name === 'SnailAiTraces' && !token) return { name: 'Login' }
  if (to.name === 'SnailAiTraces' && token) await ensurePerms()
  if (needAuth.includes(to.name as string) && !token) {
    return { name: 'Login' }
  }
  // 所有需登录页面统一预拉权限（首页/工作台等无 perm 映射的入口也要就绪，否则卡片全隐身）
  if (token && needAuth.includes(to.name as string)) {
    await ensurePerms()
    const tabs = useTabsStore()
    // 兼容更名前已保存的功能标签，保留仓库筛选参数。
    tabs.tabs = tabs.tabs.map(tab => tab.name === 'WarehouseLocationManage'
      ? { ...tab, name: 'WarehouseLayoutManage', title: '仓库布局', path: tab.path.replace(/^\/stock\/locations(?=[?#]|$)/, '/stock/layout') }
      : tab)
    tabs.tabs = tabs.tabs.filter(tab => {
      const required = ROUTE_PERMS[tab.name]
      const route = router.resolve(tab.path)
      return route.name === tab.name && (!required || canOpenFunction(required))
    })
    tabs.persist()
  }
  const need = ROUTE_PERMS[to.name as string]
  if (need && token && !canOpenFunction(need)) {
    return { name: 'Workbench' }
  }
  // 浏览器标签标题：织云 ERP - <页面标题>
  const t = to.meta?.title as string | undefined
  document.title = t ? `织云 ERP - ${t}` : '织云 ERP'
  return true
})

// 多标签页同步：进入带 meta.tab 的功能页 → 开 tab；进入模块首页 → 不开（但保留已开 tab，仅切激活）
router.afterEach((to) => {
  const tabs = useTabsStore()
  if (to.meta?.tab && to.name) {
    tabs.openTab({ name: String(to.name), title: String(to.meta.title || to.name), path: to.fullPath })
  } else if (to.name) {
    // 模块首页/工作台：不清 tab，仅在该 name 恰好是 tab 时同步激活（一般不会）
    tabs.setActive(String(to.name))
  }
})

export default router
