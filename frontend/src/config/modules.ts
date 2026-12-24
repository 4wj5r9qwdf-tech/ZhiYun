/*
 * 文件版本：1.1.1
 * 文件用途：支撑织云 ERP 前端的全站模块目录与功能卡片聚合入口。
 * 功能目的：集中导出左侧模块目录与各模块功能卡片，并按赛道聚合生产与库存模块的独立扩展槽位，消除多人并行修改冲突。
 * 设计思路：保留既有基础与核心功能卡片定义不变，新增生产/库存并行赛道卡片统一从 config/moduleSlots/*.ts 聚合引入，避免同名目录解析歧义。
 * 实现方法：由 Vite/Vue 入口加载，复用 config/moduleSlots/types.ts 共享类型并展开各赛道扩展卡片数组。
 * 关键约束：不得改变既有功能卡片的 key、route、module 与权限码语义；新赛道卡片只在对应子文件追加。
 * 依赖与引用：Docs/规范/前端规范.md；frontend/src/App.vue；frontend/src/router/index.ts；frontend/src/config/moduleSlots/types.ts；Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：lfg
 * AI辅助工具：Antigravity
 * 最近修改时间：2026-12-24
 * 修改标记：ZY-T-0006-改由config/moduleSlots聚合扩展卡片以消除同名目录解析歧义
 * 最近测试时间：2026-12-24
 * 测试人员：lfg
 * 测试状态：本地前端全量单测、构建与 Chrome 实机路由回归通过，详情见任务记录（待独立复审与正式提交）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261224-生产并行防冲突脚手架.md
 * 既有文件头记录（仅供追溯）
 * 修改标记：ZY-ERP-20261221-独立班组任务入口，按执行权限访问。最近修改人员：JY（Codex 辅助）。最近修改时间：2026-12-21。
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 */
// 文件用途：支撑织云 ERP 前端的modules启动、路由、布局或样式。
// 文件版本：1.0.1
// 功能目的：支撑织云 ERP 前端的modules启动、路由、布局或样式。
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
// 最近修改时间：2026-12-14
// 修改标记：ZY-ERP-20261214-系统日志按操作日志权限显示
// 修改标记：ZY-ERP-20261216-正式打印模板，标明 pdfme 的默认用途与 hiprint 的对照用途。
// 既有测试记录（2026-11-20）：注释整理时未执行功能测试；历史测试记录待追溯。
// 最近测试时间、测试人员及结果：见 Docs/功能任务/ZY-ERP-20261207-生产计划.md。
import { canEnter } from '../utils/perms'
import type { FunctionDef, ModuleDef } from './moduleSlots/types'
import { INVENTORY_EXTRA_FUNCTIONS } from './moduleSlots/inventory'
import { PRODUCTION_FLOW_FUNCTIONS } from './moduleSlots/productionFlow'
import { CUTTING_FUNCTIONS } from './moduleSlots/cutting'
import { SEWING_FUNCTIONS } from './moduleSlots/sewing'
import { OUTSOURCING_FUNCTIONS } from './moduleSlots/outsourcing'
import { FINISHING_FUNCTIONS } from './moduleSlots/finishing'
import { SHIPPING_FUNCTIONS } from './moduleSlots/shipping'

// 保持既有导出符号完全兼容，供工作台、顶栏和各模块首页直接引用。
export type { ModuleDef, FunctionDef }
/**
 * 全站目录配置（系统级，集中维护）：
 * - modules：左侧竖排模块导航（Home/Workbench 共用）
 * - moduleFunctions：各模块的功能卡片目录（SystemIndex/PersonIndex/Workbench 共用）
 * 图标统一用 ant-design 图标组件名（字符串），渲染时动态解析（见 renderIcon 助手）。
 */

// 模块首页路由供工作台和业务页共用。未配置路由时，该模块显示开发中提示。
export const MODULES: ModuleDef[] = [
  { key: 'workbench', icon: 'DashboardOutlined', label: '工作台', homeRoute: 'Workbench' },
  { key: 'order', icon: 'ShoppingOutlined', label: '订单', homeRoute: 'OrderIndex' },
  { key: 'prod', icon: 'ApartmentOutlined', label: '生产', homeRoute: 'ProductionIndex' },
  { key: 'stock', icon: 'DatabaseOutlined', label: '库存', homeRoute: 'StockIndex' },
  { key: 'rd', icon: 'ExperimentOutlined', label: '研发', homeRoute: 'RAndDIndex' },
  { key: 'person', icon: 'TeamOutlined', label: '人员', homeRoute: 'PersonIndex' },
  { key: 'welfare', icon: 'SmileOutlined', label: '后勤', homeRoute: 'WelfareIndex' },
  { key: 'property', icon: 'BankOutlined', label: '物业资产', homeRoute: 'PropertyIndex' },
  { key: 'finance', icon: 'AccountBookOutlined', label: '财务' },
  { key: 'approve', icon: 'AuditOutlined', label: '审批', homeRoute: 'ApprovalIndex' },
  { key: 'alert', icon: 'AlertOutlined', label: '预警' },
  { key: 'system', icon: 'SettingOutlined', label: '系统管理', homeRoute: 'SystemIndex' },
]

// 功能卡片目录：moduleKey → 功能列表（key 唯一，route=路由 name，module=所属模块）
// 各环节复用同一计划来源和权限。此目录同时用于功能卡片、路由和调度台穿透。
export const PRODUCTION_WORK = {
  arrival: { title:'到料计划', path:'arrival-plans', route:'ProductionArrivalPlans', icon:'InboxOutlined', desc:'按物料、供料方式及 PO 安排预计到料' },
  schedule: { title:'生产排期', path:'schedules', route:'ProductionSchedules', icon:'CalendarOutlined', desc:'按 PO 或交付批次安排工段日期，同交期可一起排期' },
  outsourcing: { title:'外协安排', path:'outsourcing', route:'ProductionOutsourcing', icon:'ExportOutlined', desc:'按工段、工序和规格维护外协范围与数量' },
} as const
export type ProductionWork = keyof typeof PRODUCTION_WORK

export const MODULE_FUNCTIONS: FunctionDef[] = [
  { key: 'production_plan', title: '生产计划工作台', desc: '按订单和投产范围跟进用料、到料、排期、任务和外协', icon: 'ScheduleOutlined', route: 'ProductionPlanManage', module: 'prod', perm: 'production:plan:list' },
  { key: 'my_production_tasks', title: '我的生产任务', desc: '办理本班组开工、报工、完工与交接', icon: 'ScheduleOutlined', route: 'MyProductionTasks', module: 'prod', perm: 'production:task:execute' },
  { key: 'production_output_plan', title: '投产计划', desc: '按订单和交付批次编制承接量、加裁和投产量', icon: 'ProfileOutlined', route: 'OutputPlanManage', module: 'prod', perm: 'production:plan:list' },
  ...Object.entries(PRODUCTION_WORK).map(([key,work])=>({key:`production_${key}`,title:work.title,
    desc:work.desc,icon:work.icon,route:work.route,module:'prod',perm:'production:plan:list'})),
  // 生产模块各并行赛道（流转/裁剪/缝制/外协/后整）扩展卡片由独立子文件聚合，避免多人并行修改本文件。
  ...PRODUCTION_FLOW_FUNCTIONS,
  ...CUTTING_FUNCTIONS,
  ...SEWING_FUNCTIONS,
  ...OUTSOURCING_FUNCTIONS,
  ...FINISHING_FUNCTIONS,
  { key: 'approval_categories', title: '流程类别', desc: '维护审批流程分类', icon: 'FolderOutlined', route: 'ApprovalCategories', module: 'approve', perm: 'workflow:category:list' },
  { key: 'approval_definitions', title: '流程定义', desc: '查看审批流程', icon: 'ApartmentOutlined', route: 'ApprovalDefinitions', module: 'approve', perm: 'workflow:definition:list' },
  { key: 'approval_instances', title: '流程实例', desc: '查看运行中与已结束的流程实例', icon: 'ClusterOutlined', route: 'ApprovalInstances', module: 'approve', perm: 'workflow:instance:list' },
  { key: 'approval_task_monitor', title: '任务监控', desc: '查询全量待办和已办任务', icon: 'FundViewOutlined', route: 'ApprovalTaskMonitor', module: 'approve', perm: 'workflow:task:list' },
  { key: 'workflow_spel', title: '流程表达式', desc: '维护审批流程使用的表达式', icon: 'FunctionOutlined', route: 'WorkflowSpelManage', module: 'approve', perm: 'workflow:spel:list' },
  { key: 'workflow_leave_demo', title: '请假流程示例', desc: '查看框架自带的流程联动示例', icon: 'ExperimentOutlined', route: 'WorkflowLeaveDemo', module: 'approve', perm: 'workflow:leave:list' },
  { key: 'approval_waiting', title: '我的待办', desc: '查看待处理审批任务', icon: 'ClockCircleOutlined', route: 'ApprovalWaiting', module: 'approve', perm: 'approval:waiting:list' },
  { key: 'approval_initiated', title: '我发起的', desc: '查看我提交的审批进度', icon: 'SendOutlined', route: 'ApprovalInitiated', module: 'approve', perm: 'approval:initiated:list' },
  { key: 'approval_copies', title: '我的抄送', desc: '查看收到的审批抄送', icon: 'CopyOutlined', route: 'ApprovalCopies', module: 'approve', perm: 'approval:copy:list' },
  { key: 'approval_finished', title: '我的已办', desc: '查看已处理审批任务', icon: 'CheckCircleOutlined', route: 'ApprovalFinished', module: 'approve', perm: 'approval:finished:list' },
  { key: 'approval_bindings', title: '审批对象配置', desc: '配置业务单据使用的审批流程', icon: 'SettingOutlined', route: 'ApprovalBindingManage', module: 'approve', perm: 'approval:binding:list' },
  { key: 'system_notice', title: '通知公告', desc: '维护和发布通知公告', icon: 'NotificationOutlined', route: 'NoticeManage', module: 'system', perm: 'system:notice:list' },
  { key: 'system_login_logs', title: '登录日志', desc: '查看登录记录与失败信息', icon: 'LoginOutlined', route: 'LoginLogs', module: 'system', perm: 'monitor:logininfo:list' },
  { key: 'system_code_generator', title: '代码生成', desc: '导入数据库表并预览或下载生成代码', icon: 'CodeOutlined', route: 'CodeGeneratorManage', module: 'system', perm: 'tool:gen:list' },
  { key: 'framework_admin_monitor', title: 'Admin 运行监控', desc: '打开框架独立服务监控中心', icon: 'DashboardOutlined', route: 'FrameworkAdminConsole', module: 'system', perm: 'monitor:admin:list' },
  { key: 'framework_snailjob', title: 'SnailJob 任务调度', desc: '打开框架独立任务调度控制台', icon: 'ScheduleOutlined', route: 'FrameworkSnailJobConsole', module: 'system', perm: 'system:snailjob:list' },
  { key: 'framework_snailai', title: 'SnailAI 智能体', desc: '打开框架独立智能体控制台', icon: 'RobotOutlined', route: 'FrameworkSnailAiConsole', module: 'system', perm: 'system:snailai:list' },
  { key: 'snailai_traces', title: '智能体对话记录', desc: '查看员工对话及工具执行情况', icon: 'FileSearchOutlined', route: 'SnailAiTraces', module: 'system', perm: 'system:snailai:trace:list' },
  { key: 'framework_api_docs', title: '接口文档', desc: '查看框架开放的 API 契约', icon: 'ApiOutlined', route: 'FrameworkApiDocs', module: 'system', perm: 'system:api-docs:list' },
  { key: 'monitor_online', title: '在线用户', desc: '系统维护查询', icon: 'TeamOutlined', route: 'OnlineUsers', module: 'system', perm: 'monitor:online:list' },
  { key: 'monitor_operlog', title: '系统日志', desc: '查询系统操作记录和业务变更', icon: 'AuditOutlined', route: 'OperationLogs', module: 'system', perm: 'monitor:operlog:list' },
  { key: 'menu-directory', title: '菜单管理', desc: '查看系统维护资料', icon: 'MenuOutlined', route: 'MenuDirectory', module: 'system', perm: 'system:menu:list' },
  { key: 'cache-overview', title: '缓存监控', desc: '查看系统维护资料', icon: 'DashboardOutlined', route: 'CacheOverview', module: 'system', perm: 'monitor:cache:list' },
  { key: 'dictionary', title: '字典管理', desc: '查看系统维护资料', icon: 'BookOutlined', route: 'DictionaryDirectory', module: 'system', perm: 'system:dict:list' },
  { key: 'parameters', title: '参数设置', desc: '查看系统维护资料', icon: 'ControlOutlined', route: 'ParameterDirectory', module: 'system', perm: 'system:config:list' },
  { key: 'files', title: '文件管理', desc: '查看系统维护资料', icon: 'FolderOpenOutlined', route: 'FileDirectory', module: 'system', perm: 'system:oss:list' },
  { key: 'storage-config', title: '文件配置管理', desc: '查看系统维护资料', icon: 'CloudServerOutlined', route: 'StorageDirectory', module: 'system', perm: 'system:ossConfig:list' },
  { key: 'clients', title: '客户端管理', desc: '查看系统维护资料', icon: 'LaptopOutlined', route: 'ClientDirectory', module: 'system', perm: 'system:client:list' },
  // 系统模块
  { key: 'company', title: '公司档案', desc: '公司名/logo/登录背景', icon: 'BankOutlined', route: 'Company', module: 'system' , perm: 'system:company:list' },
  { key: 'system_role', title: '角色管理', desc: '权限/数据范围分配', icon: 'SafetyCertificateOutlined', route: 'RoleManage', module: 'system' , perm: 'system:role:list' },
  { key: 'system_template', title: '功能模板', desc: '标准件展览：树/列表/列设置/分页等，后期按需搬', icon: 'LayoutOutlined', route: 'SystemTemplate', module: 'system' , perm: 'system:template:list' },
  { key: 'print_pdfme_compare', title: '打印模板设计 · pdfme', desc: '默认 PDF 设计器，维护已接入业务的打印模板', icon: 'PrinterOutlined', route: 'PrintPdfmeComparison', module: 'system', perm: 'system:print-template:list' },
  { key: 'print_hiprint_compare', title: '打印模板设计 · hiprint', desc: '查看和维护 hiprint 模板，供对照试打', icon: 'PrinterOutlined', route: 'PrintHiprintComparison', module: 'system', perm: 'system:print-template:list' },
  { key: 'system_tag', title: '标签管理', desc: '按模块维护标签与常用提示', icon: 'TagsOutlined', route: 'TagManage', module: 'system' , perm: 'system:tag:list' },
  { key: 'system_color', title: '颜色管理', desc: '维护物料和款式共用颜色', icon: 'BgColorsOutlined', route: 'ColorManage', module: 'system', perm: 'system:color:list' },
  { key: 'system_size', title: '尺码管理', desc: '尺码档案与类型标签', icon: 'ColumnWidthOutlined', route: 'SizeManage', module: 'system', perm: 'system:size:list' },
  { key: 'system_size_group', title: '尺码组管理', desc: '维护尺码组合与顺序', icon: 'GroupOutlined', route: 'SizeGroupManage', module: 'system', perm: 'system:size-group:list' },
  { key: 'system_unit', title: '计量单位', desc: '全局单位档案与固定换算', icon: 'ColumnWidthOutlined', route: 'UnitManage', module: 'system', perm: 'system:unit:list' },
  { key: 'system_category', title: '分类管理', desc: '按业务体系维护多级分类', icon: 'ApartmentOutlined', route: 'CategoryManage', module: 'system', perm: 'system:category:list' },
  { key: 'system_country_region', title: '国家/地区', desc: '维护国家和地区基础资料', icon: 'GlobalOutlined', route: 'CountryRegionManage', module: 'system', perm: 'system:country:list' },
  { key: 'brands', title: '品牌档案', desc: '品牌及客户经营关系', icon: 'TagsOutlined', route: 'BrandManage', module: 'system', perm: 'system:brand:list' },
  { key: 'customer_orders', title: '客户订单', desc: '客户 PO、配码、交期和物料需求', icon: 'FileTextOutlined', route: 'CustomerOrderManage', module: 'order', perm: 'order:customer-order:list' },
  { key: 'order_adjustments', title: '订单调整单', desc: '订单变更及下游处理进度', icon: 'FileTextOutlined', route: 'OrderAdjustmentManage', module: 'order', perm: 'order:order-adjustment:list' },
  { key: 'self_orders', title: '自主订单', desc: '成品 SKU、生产批次和计划数量', icon: 'FileTextOutlined', route: 'SelfOrderManage', module: 'order', perm: 'order:self-order:list' },
  { key: 'material_demand_plans', title: '物料需求计划', desc: '按客户订单或投产计划算料，调整需求并提交审批', icon: 'FileSearchOutlined', route: 'MaterialDemandPlanManage', module: 'order', perm: 'order:material-demand-plan:list' },
  { key: 'customer_master', title: '客户档案', desc: '客户主档/联系人/地址', icon: 'TeamOutlined', route: 'CustomerManage', module: 'order', perm: 'system:customer:list' },
  // 人员模块
  { key: 'person_info', title: '人员信息', desc: '员工档案/建登录账号', icon: 'TeamOutlined', route: 'Person', module: 'person' , perm: 'system:person:list' },
  { key: 'person_org', title: '组织架构', desc: '部门/科室/小组统一管理', icon: 'ApartmentOutlined', route: 'OrgManage', module: 'person' , perm: 'system:org:list' },
  { key: 'person_post', title: '岗位管理', desc: '裁剪/缝纫/后整等岗位', icon: 'IdcardOutlined', route: 'PostManage', module: 'person' , perm: 'system:post:list' },
  // 物业资产模块
  { key: 'property_building', title: '建筑档案', desc: '厂房/行政楼/宿舍楼', icon: 'ShopOutlined', route: 'BuildingManage', module: 'property' , perm: 'system:building:list' },
  { key: 'rd_style', title: '款式档案', desc: '维护研发、样衣与订单共用款式', icon: 'TagsOutlined', route: 'StyleManage', module: 'rd', perm: 'rd:style:list' },
  { key: 'rd_bom', title: '款式 BOM', desc: '维护款式用料、核对颜色尺码并试算需求', icon: 'FileTextOutlined', route: 'StyleBomManage', module: 'rd', perm: 'rd:bom:list' },
  { key: 'rd_components', title: '部件资料', desc: '维护可复用的服装部件名称与编码', icon: 'AppstoreOutlined', route: 'ComponentCatalogManage', module: 'rd', perm: 'rd:component:list' },
  { key: 'rd_cut_types', title: '裁剪类型', desc: '维护面布、里布等企业裁剪类型', icon: 'TagsOutlined', route: 'CutTypeCatalogManage', module: 'rd', perm: 'rd:cut-type:list' },
  { key: 'rd_pattern_pieces', title: '裁片资料', desc: '维护可复用裁片名称与编码', icon: 'BuildOutlined', route: 'PatternPieceCatalogManage', module: 'rd', perm: 'rd:pattern-piece:list' },
  { key: 'rd_style_cut_compositions', title: '款式部件裁剪构成', desc: '用同一画布维护款式部件、裁剪类型、裁片用量与分包组合', icon: 'ScissorOutlined', route: 'StyleCutCompositionManage', module: 'rd', perm: 'rd:style-cut-composition:list' },
  { key: 'rd_style_requirements', title: '款式工艺要求', desc: '维护面料松布、工序操作提示及引用记录', icon: 'ProfileOutlined', route: 'StyleRequirementManage', module: 'rd', perm: 'rd:style-requirement:list' },
  { key: 'rd_style_process_plans', title: '款式工艺方案', desc: '编排款式工序、维护执行及计价配置，审核发布版本', icon: 'ApartmentOutlined', route: 'StyleProcessPlanManage', module: 'rd', perm: 'rd:style-process:list' },
  // 工段和工序是款式工艺共用的资料。保留卡片标识和查看权限，已有工作台收藏仍能打开。
  { key: 'production_stages', title: '工段资料', desc: '维护生产工段、排期顺序和默认带入范围', icon: 'ApartmentOutlined', route: 'ProductionStageManage', module: 'rd', perm: 'production:stage:list' },
  { key: 'production_operations', title: '工序资料', desc: '维护工序、所属工段及支持的计价方式', icon: 'ProfileOutlined', route: 'ProductionOperationManage', module: 'rd', perm: 'production:operation:list' },
  // 库存模块
  { key: 'inventory_warehouse', title: '仓库管理', desc: '维护仓库档案、类型标签与负责人', icon: 'DatabaseOutlined', route: 'WarehouseManage', module: 'stock', perm: 'inventory:warehouse:list' },
  { key: 'inventory_location', title: '仓库布局', desc: '维护库区、货架、货位及所属关系', icon: 'EnvironmentOutlined', route: 'WarehouseLayoutManage', module: 'stock', perm: 'inventory:location:list' },
  { key: 'inventory_material', title: '物料档案', desc: '维护库存、采购和BOM共用物料资料', icon: 'InboxOutlined', route: 'MaterialManage', module: 'stock', perm: 'inventory:material:list' },
  // 库存与成品入库发运赛道扩展卡片由独立子文件聚合，避免多人并行修改本文件。
  ...INVENTORY_EXTRA_FUNCTIONS,
  ...SHIPPING_FUNCTIONS,
]

// 取某模块的功能卡片
export function functionsOf(moduleKey: string): FunctionDef[] {
  // 按当前用户权限过滤（无 perm 标注人人可见；admin 通配）
  return MODULE_FUNCTIONS.filter(f => f.module === moduleKey && canEnter(f.perm))
}

/** 左侧模块图标可见性：模块下有卡片但全部无权限 → 隐藏；未实装模块（无卡片）维持显示 */
export function visibleModules(): ModuleDef[] {
  return MODULES.filter(m => {
    const fs = MODULE_FUNCTIONS.filter(f => f.module === m.key)
    if (fs.length === 0) return true
    return fs.some(f => canEnter(f.perm))
  })
}

// 取全部功能目录（工作台展示已加入的功能用）
export function functionMap(): Record<string, FunctionDef> {
  const m: Record<string, FunctionDef> = {}
  for (const f of MODULE_FUNCTIONS.filter(f => canEnter(f.perm))) m[f.key] = f
  return m
}
