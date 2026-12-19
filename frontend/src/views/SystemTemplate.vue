<!--
文件版本：1.4.0
文件用途：展示织云 ERP 可复用的列表、表单、选择器和报表交互。
功能目的：让开发人员和业务人员体验公共页面组件及多种实现方式。
设计思路：使用虚构的内存数据展示可独立组合的页面标准件；报表示例按需加载。
实现方法：通过 Vue 响应式状态编排演示列表、筛选、表单、树和示例弹窗。
关键约束：示例不接入实际业务数据；真实业务仍由服务端执行权限与规则。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue；frontend/src/components/StandardKeyboardGuide.vue；frontend/src/utils/formKeyboard.ts
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
既有文件头记录（仅供追溯）
-->
<!--
文件用途：展示织云 ERP 可复用的列表、表单、选择器和报表交互。
文件版本：1.4.0
功能目的：让开发人员和业务人员体验公共页面组件及多种实现方式。
设计思路：使用虚构的内存数据展示可独立组合的页面标准件；报表示例按需加载。
实现方法：通过 Vue 响应式状态编排演示列表、筛选、表单、树和示例弹窗。
关键约束：示例不接入实际业务数据；真实业务仍由服务端执行权限与规则。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue；frontend/src/views/SystemTemplatePrinting.vue；frontend/src/components/StandardKeyboardGuide.vue；frontend/src/utils/formKeyboard.ts
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-新增表单键盘录入；功能模板新增与选择示例完善
本次查询区优化：JY（Codex 辅助），2026-12-09；测试与范围见 Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
本次日期时间查询示例：JY（Codex 辅助），2026-12-09；测试与范围见 Docs/功能任务/ZY-ERP-20261209-功能模板日期时间查询.md
最近测试时间：2026-12-09
测试责任人：JY；AI辅助执行：Codex
测试状态：组件交互及无头浏览器模拟接口检查通过，用户验收待完成
测试范围与记录位置：见 Docs/功能任务/ZY-ERP-20261209-功能模板新增与选择示例完善.md；Docs/功能任务/ZY-ERP-20261209-功能模板样式扩展.md
最近修改：2026-12-15，Codex，接入公共本机备份与异常恢复。仅记录单据字段，恢复前核验当前来源。
依赖及测试：frontend/src/composables/useDocumentBackup.ts、frontend/src/components/DocumentRecovery.vue、frontend/src/components/DocumentBackupStatus.vue，见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。
最近修改：2026-12-16，Codex，增加按需加载的打印示例入口；单据/报表/标签样例不读取业务数据。构建与隔离 Chrome 测试见 Docs/功能任务/ZY-ERP-20261216-打印模块接入.md。
-->
<!--
  功能模板（系统模块）—— 织云 ERP 列表页标准件全集展览
  后期开发按需从本页/OrgManage/Person 搬对应区块；每块顶部注释标注对应规范条目。

  标准件清单：
  B.5.1.1 列表页四件套：序号列 / 列宽拖拽(customHeaderCell+右缘14px) / 自适应列宽(列名最小宽+操作列实测) /
          操作列按钮式(primary编辑/danger删除, size=small, 操作列左/右缘16px可拖) / 后端分页禁前端过滤
  连续新增：保存并新增 / 带入上次成功保存内容 / 清空内容（共用 savedFormDefaults 工具）
  B.5.1.2 表单弹窗：a-modal mask-closable=false + keyboard=false / 校验跳Tab / 多选勾选弹窗
  定版布局：页头行=查询条件左置(无标题无返回)；按钮行=+新增(最左)→查询→重置……动作/列设置(最右)
  左树面板：树+类型tag+人数角标+点击筛选该节点及下级+贴主菜单边缘的窄竖条折叠手柄
  行选择框：rowSelection(勾选跨页保持/批量操作按需显隐)
  列排序：sortable → 后端 orderBy 白名单(或前端sorter, 见注)
  列筛选（报表场景）：主查询圈范围 → 列内切片（如产量报表筛某员工）→ 合计按最终结果集重算；
          主查询变化/重新查询自动清空列筛选（主查询优先）；后端分页项目须把 filters 上送接口+合计接口同参
  演示数据：纯前端内存生成, 不入库不内置——刷新即重置
-->
<script setup lang="ts">
import StandardStatusAction from '../components/StandardStatusAction.vue'
import { confirmStatusChange } from '../utils/statusConfirmation'
import DocumentBackupStatus from '../components/DocumentBackupStatus.vue'
import DocumentRecovery from '../components/DocumentRecovery.vue'
import { useDocumentBackup } from '../composables/useDocumentBackup'
import '../assets/standard-list-fill.css'
import { ref, computed, onMounted, onBeforeUnmount, nextTick, watch, defineAsyncComponent } from 'vue'
import dayjs, { type Dayjs } from 'dayjs'
import { DatePicker } from 'ant-design-vue'
import { PlusOutlined, SearchOutlined, SettingOutlined, ImportOutlined, ExportOutlined, AppstoreOutlined, BarChartOutlined, PrinterOutlined, CloseOutlined, QuestionCircleOutlined, ApartmentOutlined, ProfileOutlined, LinkOutlined, UnorderedListOutlined, DeleteOutlined } from '@ant-design/icons-vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import StandardPicker from '../components/StandardPicker.vue'
import ImportResultTable from '../components/ImportResultTable.vue'
import BatchResultModal from '../components/BatchResultModal.vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import EditorSectionNav from '../components/EditorSectionNav.vue'
import ReferenceSelectField from '../components/ReferenceSelectField.vue'
import StandardTreePanel from '../components/StandardTreePanel.vue'
import StandardColumnWidthControl from '../components/StandardColumnWidthControl.vue'
import ColumnResizeGuide from '../components/ColumnResizeGuide.vue'
import { useColumnResizeGuide } from '../composables/useColumnResizeGuide'
import { useSavedRowAfterModalClose, useSavedRowHighlight } from '../composables/useSavedRowHighlight'
import StandardKeyboardGuide from '../components/StandardKeyboardGuide.vue'
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import SystemTemplateShowcase from './SystemTemplateShowcase.vue'
import { can } from '../utils/perms'
import { createSavedFormDefaults } from '../utils/savedFormDefaults'
import { compareTableValues, estimateTableColumnWidth, fitTableColumns } from '../utils/tableColumnLayout'
import { isComposingKey } from '../utils/keyboard'
import { focusFirstFormError, handleFormEntryKey } from '../utils/formKeyboard'

// 样式示例只维护独立的内存数据，不改变当前模板列表。
const showcaseOpen = ref(false)
// 报表示例及图表库首次打开时加载；关闭即销毁，演示数据不会影响模板列表。
const reportsOpen = ref(false)
// 打印设计器按需加载，避免普通列表浏览时载入打印引擎及条码依赖。
const printDemoOpen = ref(false)
const keyboardGuideOpen = ref(false)
const SystemTemplateReports = defineAsyncComponent(() => import('./SystemTemplateReports.vue'))
const SystemTemplatePrinting = defineAsyncComponent(() => import('./SystemTemplatePrinting.vue'))

// ===== 演示数据（内存生成，不入库） =====
type DemoNode = { orgId: string; orgName: string; orgCategory: string; children?: DemoNode[] }
type BasicDetail = { id: string; name: string; quantity: number | null }
type DemoRow = { id: string; code: string; name: string; orgId: string; type: string; status: string; amount: number; owner: string; ownerIds?: string[]; remark: string; createdAt: string; updatedAt: string; reviewStatus?: 'pending' | 'approved'; detailGroups?: { title: string; items: string[] }[]; sampleDetails?: BasicDetail[] }

const demoTree: DemoNode[] = [
  { orgId: 'd1', orgName: '总部', orgCategory: '部门', children: [
    { orgId: 'd11', orgName: '生产中心', orgCategory: '部门', children: [
      { orgId: 'd111', orgName: '一车间', orgCategory: '科室' },
      { orgId: 'd112', orgName: '二车间', orgCategory: '科室' },
    ] },
    { orgId: 'd12', orgName: '销售中心', orgCategory: '部门', children: [
      { orgId: 'd121', orgName: '华东销售科', orgCategory: '科室' },
    ] },
  ] },
]
const flatOrgs = (() => {
  const out: { orgId: string; orgName: string; orgCategory: string; parentName: string }[] = []
  const walk = (ns: DemoNode[], parentName = '无') => ns.forEach(n => { out.push({ orgId: n.orgId, orgName: n.orgName, orgCategory: n.orgCategory, parentName }); if (n.children) walk(n.children, n.orgName) })
  walk(demoTree)
  return out
})()
// 纯示例资料使用稳定 ID；工号和岗位用于区分同名人员及演示多列查询。
type DemoPerson = { id:string; name:string; jobNo:string; orgId:string; post:string; disabled?:boolean }
const demoPeople: DemoPerson[] = [
  { id:'p1', name:'张三', jobNo:'D001', orgId:'d111', post:'车间主管' },
  { id:'p2', name:'李四', jobNo:'D002', orgId:'d112', post:'生产跟单' },
  { id:'p3', name:'王五', jobNo:'D003', orgId:'d121', post:'客户跟单' },
  { id:'p4', name:'陈晨', jobNo:'D004', orgId:'d111', post:'计划员' },
  { id:'p5', name:'刘洋', jobNo:'D005', orgId:'d112', post:'质检员' },
  { id:'p6', name:'赵宁', jobNo:'D006', orgId:'d121', post:'业务员' },
  { id:'p7', name:'周敏', jobNo:'D007', orgId:'d11', post:'生产主管' },
  { id:'p8', name:'孙悦', jobNo:'D008', orgId:'d12', post:'销售主管' },
  { id:'p9', name:'张三', jobNo:'D009', orgId:'d112', post:'工艺员' },
  { id:'p10', name:'林晓', jobNo:'D010', orgId:'d1', post:'综合管理' },
  { id:'p11', name:'何明', jobNo:'D011', orgId:'d111', post:'仓库协调' },
  { id:'p12', name:'徐静', jobNo:'D012', orgId:'d121', post:'业务助理', disabled:true },
]
const orgPickerItems = flatOrgs.map(org => ({ id:org.orgId, name:org.orgName, orgId:org.orgId, category:org.orgCategory, parentName:org.parentName, searchText:`${org.orgName} ${org.orgCategory} ${org.parentName}` }))
const personPickerItems = demoPeople.map(person => ({ ...person, orgName:flatOrgs.find(org=>org.orgId===person.orgId)?.orgName || '—', status:person.disabled ? '停用' : '启用', selectedLabel:`${person.name} · ${person.jobNo}`, searchText:`${person.name} ${person.jobNo} ${person.post} ${flatOrgs.find(org=>org.orgId===person.orgId)?.orgName || ''}` }))
const orgPickerColumns = [{ title:'组织名称', dataIndex:'name', key:'name', width:150 }, { title:'类型', dataIndex:'category', key:'category', width:90 }, { title:'上级组织', dataIndex:'parentName', key:'parentName', width:130 }]
const personPickerColumns = [{ title:'工号', dataIndex:'jobNo', key:'jobNo', width:90 }, { title:'姓名', dataIndex:'name', key:'name', width:90 }, { title:'所属组织', dataIndex:'orgName', key:'orgName', width:130 }, { title:'岗位', dataIndex:'post', key:'post', width:130 }, { title:'状态', dataIndex:'status', key:'status', width:80 }]
const demoTimeFormat = 'YYYY-MM-DD HH:mm:ss'
// 示例时间仅保存在本页内存，生成过去不同日期和时刻以便体验筛选。
const demoToday = dayjs().startOf('day')
const demoRows = ref<DemoRow[]>(Array.from({ length: 23 }, (_, i) => ({
  id: 'r' + (i + 1),
  code: 'T' + String(1001 + i),
  name: '模板演示记录' + (i + 1),
  orgId: flatOrgs[i % flatOrgs.length].orgId,
  type: ['部门', '科室', '小组'][i % 3],
  status: i % 5 === 4 ? '1' : '0',
  amount: 1000 + i * 37,
  owner: ['张三', '李四', '王五'][i % 3],
  remark: i % 3 === 0 ? '' : '备注' + i,
  createdAt: demoToday.subtract(i + 1, 'day').hour(8 + i % 9).minute(i * 7 % 60).format(demoTimeFormat),
  updatedAt: demoToday.subtract(i + 1, 'day').hour(8 + i % 9).minute(i * 7 % 60).add(i % 4, 'hour').format(demoTimeFormat),
  reviewStatus: 'pending',
  detailGroups: [
    { title: '联系人', items: [`业务对接：${['张三', '李四', '王五'][i % 3]} · 138****0000`, ...(i % 2 ? ['采购对接：赵六 · 139****0000'] : [])] },
    { title: '地址', items: ['办公联系 · 北京市朝阳区', ...(i % 3 ? ['样衣收件 · 北京市大兴区'] : [])] },
  ],
})))
/** 演示操作成功后更新内存中的修改时间；不代表真实业务的服务端审计时间。 */
function markDemoUpdated(row: DemoRow) { row.updatedAt = dayjs().format(demoTimeFormat) }

// ===== 左树面板：点节点筛该节点及下级；再点取消 =====
const treeCollapsed = ref(false)
const selectedOrgId = ref<string | null>(null)
const treeResetKey = ref(0)
function onTreeSelect(key: string | null) { selectedOrgId.value = key }
function walkIds(ns: DemoNode[]): string[] { return ns.flatMap(n => [n.orgId, ...(n.children ? walkIds(n.children) : [])]) }
/** 找到实际选择的节点，筛选时只包含该节点及其下级。 */
function findNode(ns: DemoNode[], id: string): DemoNode | undefined {
  for (const node of ns) { if (node.orgId === id) return node; const found = findNode(node.children || [], id); if (found) return found }
}
const orgCountMap = computed(() => {
  const m: Record<string, number> = {}
  const walk = (ns: DemoNode[]) => ns.forEach(n => {
    m[n.orgId] = demoRows.value.filter(r => walkIds([n]).includes(r.orgId)).length
    if (n.children) walk(n.children)
  })
  walk(demoTree)
  return m
})
function typeColorOf(t: string) { return t === '小组' ? 'green' : t === '科室' ? 'blue' : 'default' }

// ===== 查询条件（页头行，变更即查 + 回车查询） =====
const keyword = ref('')
const fType = ref<string | undefined>()
const fStatus = ref<string | undefined>()
const fReview = ref<'pending' | 'approved' | undefined>()
const fAmountMin = ref<number>()
const fAmountMax = ref<number>()
type DateRange = [string | null, string | null]
type DateQueryMode = 'date-range' | 'day' | 'time-range' | 'moment'
const dateQueryOptions = [
  {value:'date-range',label:'日期范围'}, {value:'day',label:'指定日期'},
  {value:'time-range',label:'时间范围'}, {value:'moment',label:'指定时刻'},
]
const createdDateMode = ref<DateQueryMode>('date-range')
const fCreatedPoint = ref<string>()
const fCreatedRange = ref<DateRange>()
const updatedTimeMode = ref<DateQueryMode>('time-range')
const fUpdatedPoint = ref<string>()
const fUpdatedRange = ref<DateRange>()
// 组件类型只声明双端字符串；启用 allow-empty 后实际可以包含空端点，统一在这里适配。
const createdRangeModel = computed<[string, string] | undefined>({ get: () => fCreatedRange.value as [string, string] | undefined, set: value => { fCreatedRange.value = value || undefined } })
const updatedRangeModel = computed<[string, string] | undefined>({ get: () => fUpdatedRange.value as [string, string] | undefined, set: value => { fUpdatedRange.value = value || undefined } })
// 每次展开日期控件时刷新快捷范围；页面跨天打开也不会沿用旧日期。
function makeDatePresets(): { label: string; value: [Dayjs, Dayjs] }[] {
  const now = dayjs()
  return [
    {label:'今天',value:[now.startOf('day'),now.endOf('day')]},
    {label:'近7天',value:[now.subtract(6,'day').startOf('day'),now.endOf('day')]},
    {label:'本月',value:[now.startOf('month'),now.endOf('day')]},
  ]
}
const datePresets = ref(makeDatePresets())
function refreshDatePresets(open: boolean) { if (open) datePresets.value = makeDatePresets() }
// 模式切换时清除原模式条件，避免隐藏的日期继续影响查询。
watch(createdDateMode, () => { fCreatedPoint.value = undefined; fCreatedRange.value = undefined })
watch(updatedTimeMode, () => { fUpdatedPoint.value = undefined; fUpdatedRange.value = undefined })
const hasCreatedFilter = computed(() => Boolean(fCreatedPoint.value || fCreatedRange.value?.some(Boolean)))
const hasUpdatedFilter = computed(() => Boolean(fUpdatedPoint.value || fUpdatedRange.value?.some(Boolean)))
const advancedFiltersOpen = ref(false)
const advancedFilterCount = computed(() => Number(fAmountMin.value != null) + Number(fAmountMax.value != null) + Number(hasCreatedFilter.value) + Number(hasUpdatedFilter.value))
const invalidAmountRange = computed(() => fAmountMin.value != null && fAmountMax.value != null && fAmountMin.value > fAmountMax.value)
// 列筛选状态（受控）：叠加在主查询结果之上的切片；主查询变化/重新查询时清空（主查询优先）
const colFilters = ref<Record<string, any[]>>({})
const queryFields = [keyword, fType, fStatus, fReview, fAmountMin, fAmountMax, fCreatedPoint, fCreatedRange, fUpdatedPoint, fUpdatedRange, selectedOrgId] as const
watch(queryFields, () => { colFilters.value = {} })

const pageNum = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const sortState = ref<{ key: string; order: 'ascend' | 'descend' } | null>(null)
function loadList() { loading.value = true; setTimeout(() => { loading.value = false }, 150) }
watch(queryFields, () => { pageNum.value = 1; selectedRowKeys.value = [] })
function resetFilters() {
  keyword.value = ''; fType.value = undefined; fStatus.value = undefined; fReview.value = undefined
  fAmountMin.value = undefined; fAmountMax.value = undefined; advancedFiltersOpen.value = false
  createdDateMode.value = 'date-range'; fCreatedPoint.value = undefined; fCreatedRange.value = undefined
  updatedTimeMode.value = 'time-range'; fUpdatedPoint.value = undefined; fUpdatedRange.value = undefined
  selectedOrgId.value = null; treeCollapsed.value = false; treeResetKey.value++; pageNum.value = 1; colFilters.value = {}; selectedRowKeys.value = []
}
function runSearch() { pageNum.value = 1; colFilters.value = {}; selectedRowKeys.value = []; loadList() }
// 输入法确认候选词期间不执行查询，避免误清理列表选择与列筛选。
function searchOnEnter(event:KeyboardEvent) { if(!isComposingKey(event)) runSearch() }

/** 格式固定的本地日期或分钟字符串可直接比较；空边界表示不限制该方向。 */
function withinDateRange(value: string, range: DateRange | undefined) {
  if (!range?.some(Boolean)) return true
  return Boolean(value) && (!range[0] || value >= range[0]) && (!range[1] || value <= range[1])
}
/** 日期按整天、时刻按整分钟匹配；旧示例若没有时间，未筛选时保留，有筛选时排除。 */
function matchesDateQuery(value: string | undefined, mode: DateQueryMode, point: string | undefined, range: DateRange | undefined) {
  const normalized = (value || '').slice(0, mode === 'day' || mode === 'date-range' ? 10 : 16)
  return (!point || (Boolean(normalized) && normalized === point)) && withinDateRange(normalized, range)
}
// ===== 列表数据：树选节点及下级 + 主查询过滤（后端分页项目换成接口；此处演示为前端切片） =====
const filteredRows = computed(() => {
  const selected = selectedOrgId.value ? findNode(demoTree, selectedOrgId.value) : undefined
  const ids = selected ? walkIds([selected]) : null
  return demoRows.value.filter(r =>
    (!ids || ids.includes(r.orgId))
    && (!keyword.value.trim() || (r.name + r.code + r.owner + (r.detailGroups || []).flatMap(group => group.items).join(' ')).includes(keyword.value.trim()))
    && (!fType.value || r.type === fType.value)
    && (!fStatus.value || r.status === fStatus.value)
    && (!fReview.value || (r.reviewStatus || 'pending') === fReview.value)
    && (fAmountMin.value == null || r.amount >= fAmountMin.value)
    && (fAmountMax.value == null || r.amount <= fAmountMax.value)
    && matchesDateQuery(r.createdAt, createdDateMode.value, fCreatedPoint.value, fCreatedRange.value)
    && matchesDateQuery(r.updatedAt, updatedTimeMode.value, fUpdatedPoint.value, fUpdatedRange.value))
})
// 列筛选切片（叠加在主查询结果上；合计基于最终结果集）
const colFilteredRows = computed(() => filteredRows.value.filter(r => {
  for (const [key, vals] of Object.entries(colFilters.value)) {
    if (vals && vals.length && !vals.includes(String((r as any)[key]))) return false
  }
  return true
}))
// 排序只生成当前视图，不改变原始演示记录；取消排序后恢复原有顺序。
const sortedRows = computed(() => {
  const sort = sortState.value
  if (!sort) return colFilteredRows.value
  return [...colFilteredRows.value].sort((a: any, b: any) => {
    const result = compareTableValues(a[sort.key], b[sort.key], sort.key === 'amount')
    return sort.order === 'ascend' ? result : -result
  })
})
const pagedRows = computed(() => sortedRows.value.slice((pageNum.value - 1) * pageSize.value, pageNum.value * pageSize.value))
const total = computed(() => colFilteredRows.value.length)
// 合计：按最终结果集（主查询 ∩ 列筛选）重算——报工数量/金额类合计跟筛选走
const summary = computed(() => ({
  count: colFilteredRows.value.length,
  amount: colFilteredRows.value.reduce((s2, r) => s2 + (r.amount || 0), 0),
}))

// ===== 行选择框（批量操作按需显隐；跨页保持勾选） =====
const selectedRowKeys = ref<string[]>([])
const batchResultOpen = ref(false)
const batchResultTitle = ref('批量操作结果')
const batchSucceeded = ref(0)
const batchFailures = ref<{ name: string; reason: string }[]>([])
function showBatchResult(title: string, succeeded: number, failures: { name: string; reason: string }[] = []) {
  batchResultTitle.value = title; batchSucceeded.value = succeeded; batchFailures.value = failures; batchResultOpen.value = true
}
const hasSelection = computed(() => selectedRowKeys.value.length > 0)
function removeBatch() {
  Modal.confirm({
    title: `删除选中 ${selectedRowKeys.value.length} 条？`,
    content: '演示操作：仅内存生效，刷新即恢复',
    onOk: () => {
      const count = demoRows.value.filter(r => selectedRowKeys.value.includes(r.id)).length
      demoRows.value = demoRows.value.filter(r => !selectedRowKeys.value.includes(r.id))
      selectedRowKeys.value = []
      showBatchResult('批量删除结果（内存演示）', count)
    },
  })
}

// ===== 列表列（序号列/操作列在 columns computed 内拼接；sortable→orderBy 白名单） =====
// 关联详情列示范“单元格摘要 + 悬停/聚焦/点击展开多组子记录”的公共交互。 / Demonstrate the shared summary-plus-popover pattern for grouped child records.
const ALL_COLUMNS = [
  { title: '编码', key: 'code', width: 110, sorter: true },
  { title: '名称', key: 'name', width: 180, sorter: true },
  { title: '所属组织', key: 'orgId', width: 130 },
  { title: '类型', key: 'type', width: 90 },
  { title: '状态', key: 'status', width: 100 },
  { title: '审核状态', key: 'reviewStatus', width: 110 },
  { title: '金额', key: 'amount', width: 110, sorter: true },
  // 列筛选（报表场景标准件）：主查询圈范围 → 列内切片（如产量报表里筛某员工）；
  // 本演示为前端全量内存数据直接过滤；后端分页项目请把 filters 值作为查询参数上送接口，
  // 合计接口带同样参数（保证跨页筛选正确 + 合计=最终结果集）
  { title: '负责人', key: 'owner', width: 110, filters: [] as { text: string; value: string }[], filterMultiple: true },
  { title: '关联详情', key: 'detailGroups', width: 132 },
  { title: '备注', key: 'remark', width: 160 },
  { title: '创建时间', key: 'createdAt', width: 170, sorter: true },
  { title: '修改时间', key: 'updatedAt', width: 170, sorter: true },
]
type ColState = { key: string; visible: boolean; width?: number }
const colState = ref<ColState[]>([])
const colSetOpen = ref(false)
// 仅用户拖动列宽后保存固定宽度；自动计算结果不写入个人设置。
const manualWidths = ref(false)
const preferredWidths = ref<Record<string, number>>({})
const preferredOpsWidth = ref<number>()
// 只保留用户明确拖动或用列设置调整过的列。进入手动模式时记录的其他列仍可压缩。
const resizedColumns = ref(new Set<string>())
const tableViewport = ref<HTMLElement>()
const { guide, startGuide, updateGuide, endGuide } = useColumnResizeGuide()
const { highlightSavedRow, savedRowClass } = useSavedRowHighlight(tableViewport)
const rowClassName = (row: DemoRow) => savedRowClass(row.id)
let widthObserver: ResizeObserver | undefined
const colStoreKey = computed(() => `tpl_list:${localStorage.getItem('userId') || 'anon'}`)
const opsWidth = ref(120)

function loadColState() {
  try { manualWidths.value = localStorage.getItem(`${colStoreKey.value}:manual_widths`) === '1' } catch { manualWidths.value = false }
  try {
    const raw = localStorage.getItem(colStoreKey.value)
    if (raw) {
      const saved: ColState[] = JSON.parse(raw)
      const curKeys = new Set(ALL_COLUMNS.map(c => c.key))
      const ordered: ColState[] = []
      if (!Array.isArray(saved)) throw new Error('无效列设置')
      for (const item of saved) if (item && curKeys.has(item.key)) { ordered.push({ key:item.key, visible:item.visible !== false, ...(manualWidths.value && Number.isFinite(item.width) ? {width:item.width} : {}) }); curKeys.delete(item.key) }
      for (const c of ALL_COLUMNS) if (curKeys.has(c.key)) ordered.push({ key: c.key, visible: true })
      colState.value = ordered
    } else colState.value = ALL_COLUMNS.map(c => ({ key: c.key, visible: true }))
  } catch { colState.value = ALL_COLUMNS.map(c => ({ key: c.key, visible: true })) }
  if(colState.value.length && !colState.value.some(c=>c.visible)) colState.value[0]!.visible=true
  preferredWidths.value = manualWidths.value ? Object.fromEntries(colState.value.map(c => [c.key, c.width ?? ALL_COLUMNS.find(item => item.key === c.key)?.width ?? 100])) : {}
  try { preferredOpsWidth.value = manualWidths.value ? Number(localStorage.getItem(`${colStoreKey.value}:ops_w`)) || 120 : undefined } catch { preferredOpsWidth.value = undefined }
  resizedColumns.value = new Set()
  if (manualWidths.value) {
    try {
      const keys = JSON.parse(localStorage.getItem(`${colStoreKey.value}:resized-widths`) || '[]')
      if (Array.isArray(keys)) resizedColumns.value = new Set(keys.filter(key => key === 'ops' || ALL_COLUMNS.some(column => column.key === key)))
    } catch { /* 旧设置或损坏的宽度标记按未单独调整处理。 */ }
  }
  opsWidth.value = preferredOpsWidth.value ?? 120
}
function saveColState() { try { localStorage.setItem(colStoreKey.value, JSON.stringify(colState.value.map(({ key, visible }) => manualWidths.value ? { key, visible, width: preferredWidths.value[key] } : { key, visible }))) } catch { /* 存储不可用不阻断使用。 */ } }
function toggleCol(key: string) {
  const s = colState.value.find(c => c.key === key)
  if (s) {
    if (s.visible && colState.value.filter(c => c.visible).length === 1) { message.warning('请至少保留一列数据'); return }
    s.visible = !s.visible; saveColState(); void scheduleAutoFit()
  }
}
function autoColumns() {
  manualWidths.value = false; preferredWidths.value = {}; preferredOpsWidth.value = undefined
  resizedColumns.value.clear()
  try {
    localStorage.removeItem(`${colStoreKey.value}:manual_widths`)
    localStorage.removeItem(`${colStoreKey.value}:ops_w`)
    localStorage.removeItem(`${colStoreKey.value}:resized-widths`)
  } catch { /* 存储不可用不阻断使用。 */ }
  saveColState(); void scheduleAutoFit()
}
function showAllCols() {
  colState.value = ALL_COLUMNS.map(c => ({ key: c.key, visible: true }))
  autoColumns()
}
function colTitle(key: string) { return ALL_COLUMNS.find(c => c.key === key)?.title || key }
const colFilterTags = computed(() => Object.entries(colFilters.value).flatMap(([key,values])=>values.map(value=>({key,value:String(value),title:colTitle(key)}))))
function removeColFilter(key:string,value:string) {
  const next={...colFilters.value}; next[key]=(next[key] || []).filter(item=>String(item)!==value)
  if(!next[key].length) delete next[key]
  colFilters.value=next;pageNum.value=1;selectedRowKeys.value=[]
}
function moveCol(index: number, dir: -1 | 1) {
  const arr = colState.value
  const target = index + dir
  if (target < 0 || target >= arr.length) return
  const [item] = arr.splice(index, 1)
  arr.splice(target, 0, item)
  saveColState()
}
/**
 * 自动列宽根据表头文字及容器宽度计算，窄屏不足时允许横向滚动。
 * 自动计算不持久化；手动拖动后才记录个人列宽。
 */
async function scheduleAutoFit() {
  await nextTick()
  // 容器观察器可能在拖动过程中触发，松手前由鼠标位置决定预览宽度。
  if (stopHeaderResize) return
  // 只测外层可见视口，不测被内容撑大的表格容器。
  const available = Math.max(0, (tableViewport.value?.clientWidth || 0) - 20 - 48 - 64)
  if (!available) return
  const visible = colState.value.filter(col => col.visible)
  const preferredOps = manualWidths.value ? (preferredOpsWidth.value ?? 120) : 120
  const widths=fitTableColumns([
    ...visible.map(col=>{
      const definition=ALL_COLUMNS.find(item=>item.key===col.key)!
      const readableMin=manualWidths.value ? 90 : col.key==='createdAt' || col.key==='updatedAt' ? 170 : col.key==='name' ? 140 : 90
      const preferred=manualWidths.value
        ? (preferredWidths.value[col.key] ?? definition.width)
        : estimateTableColumnWidth(definition.title,demoRows.value.slice(0,50).map(row=>(row as any)[col.key]),definition.width)
      // 将手动指定的宽度纳入布局下限，其他列用尽可压缩空间后由表格横向滚动。
      const min=Math.max(readableMin,Array.from(definition.title).length*16+48)
      return {key:col.key,min,preferred,grow:true,keepPreferred:resizedColumns.value.has(col.key)}
    }),
    {key:'__ops',min:120,preferred:preferredOps,keepPreferred:resizedColumns.value.has('ops')},
  ],available,!manualWidths.value)
  visible.forEach(col=>{col.width=widths[col.key]});opsWidth.value=widths.__ops
}

// 列排序：antd sorter（本地演示）；后端分页项目请用 sortable→orderBy 白名单（见 Person.vue）
function onTableChange(_pagination: any, filters: any, sorter: any, extra: { action: string }) {
  // 列筛选（受控）：antd filters 回传 → colFilters；主查询变化会清空（见 watch）
  const next: Record<string, any[]> = {}
  for (const [k, v] of Object.entries(filters || {})) {
    const arr = (v as any[]) || []
    if (arr.length) next[k] = arr.map(String)
  }
  colFilters.value = next
  if (extra.action === 'filter') { pageNum.value = 1; selectedRowKeys.value = [] }
  if (extra.action === 'sort') { sortState.value = sorter?.columnKey && sorter?.order ? {key:String(sorter.columnKey),order:sorter.order} : null; pageNum.value = 1 }
}

// ===== 列宽拖拽：普通列从右缘调整，固定操作列从左右边缘调整 =====
function onColResize(key: string, w: number) {
  if (key === 'ops') { opsWidth.value = Math.max(120, Math.round(w)); return }
  const s = colState.value.find(c => c.key === key)
  const title=ALL_COLUMNS.find(c=>c.key===key)?.title || key
  if (s) s.width = Math.max(90, Array.from(title).length*16+48, Math.round(w))
}
function beginManualWidths() {
  if (!manualWidths.value) { preferredWidths.value = Object.fromEntries(colState.value.map(c=>[c.key,c.width ?? ALL_COLUMNS.find(d=>d.key===c.key)?.width ?? 100])); preferredOpsWidth.value=opsWidth.value }
  manualWidths.value=true
}
function finishManualWidths(key:string) {
  if(key==='ops') preferredOpsWidth.value=opsWidth.value
  else { const col=colState.value.find(item=>item.key===key); if(col?.width) preferredWidths.value[key]=col.width }
  resizedColumns.value.add(key)
  try {
    localStorage.setItem(`${colStoreKey.value}:manual_widths`,'1')
    localStorage.setItem(`${colStoreKey.value}:resized-widths`,JSON.stringify([...resizedColumns.value]))
    if(preferredOpsWidth.value) localStorage.setItem(`${colStoreKey.value}:ops_w`,String(preferredOpsWidth.value))
  } catch { /* 存储不可用不阻断使用。 */ }
  saveColState(); void scheduleAutoFit()
}
function columnPreferredWidth(key:string) {
  const column=colState.value.find(item=>item.key===key)
  const fallback=column?.width ?? ALL_COLUMNS.find(item=>item.key===key)?.width ?? 100
  return manualWidths.value ? (preferredWidths.value[key] ?? fallback) : fallback
}
// 通过列设置按钮调整时，与拖动共用列宽下限、持久化和视口压缩规则。
function adjustColumnWidth(key:string,delta:number) {
  const col=colState.value.find(item=>item.key===key)
  if(!col || !col.visible)return
  beginManualWidths()
  onColResize(key,(preferredWidths.value[key] ?? col.width ?? 100)+delta)
  finishManualWidths(key)
}
function adjustActionWidth(delta:number) {
  beginManualWidths();onColResize('ops',(preferredOpsWidth.value ?? opsWidth.value)+delta);finishManualWidths('ops')
}
let suppressHeaderClickUntil = 0
let stopHeaderResize: (() => void) | undefined
/** 表头边缘提示可拖动，保持固定列阴影和表头分隔线不受影响。 / Show a resize cursor at header edges without replacing fixed-column shadows. */
function onHeaderMouseMove(key: string, e: MouseEvent) {
  const cell = e.currentTarget as HTMLElement
  const rect = cell.getBoundingClientRect()
  const edge = e.clientX >= rect.right - 14 || (key === 'ops' && e.clientX <= rect.left + 16)
  cell.style.cursor = edge ? 'col-resize' : ''
}
function onHeaderMouseLeave(e: MouseEvent) { (e.currentTarget as HTMLElement).style.cursor = '' }
function onHeaderMouseDown(key: string, e: MouseEvent) {
  if (e.button !== 0 || key === 'index' || key === 'selection') return
  const th = e.currentTarget as HTMLTableCellElement
  const rect = th.getBoundingClientRect()
  const fromLeft = key === 'ops' && e.clientX <= rect.left + 16
  const edgeWidth = key === 'ops' ? 16 : 14
  if (!fromLeft && e.clientX < rect.right - edgeWidth) return
  stopHeaderResize?.()
  const startX = e.clientX
  const startW = key === 'ops' ? opsWidth.value : rect.width
  let moved = false
  const onMove = (ev: MouseEvent) => {
    const delta = ev.clientX - startX
    if (!moved && !delta) return
    if (!moved) beginManualWidths()
    moved = true
    onColResize(key, startW + (fromLeft ? -delta : delta))
    updateGuide(key === 'ops' ? opsWidth.value : (colState.value.find(column => column.key === key)?.width ?? startW))
  }
  const onUp = () => {
    document.removeEventListener('mousemove', onMove); document.removeEventListener('mouseup', onUp)
    endGuide()
    document.body.style.cursor = ''; suppressHeaderClickUntil = Date.now() + 300; stopHeaderResize=undefined
    if (moved) finishManualWidths(key)
    else void scheduleAutoFit()
  }
  stopHeaderResize=onUp
  startGuide(th,tableViewport.value,startW,fromLeft)
  document.addEventListener('mousemove', onMove); document.addEventListener('mouseup', onUp)
  document.body.style.cursor = 'col-resize'
  e.preventDefault(); e.stopPropagation()
}
function onHeaderClick(e: MouseEvent) {
  if (Date.now() < suppressHeaderClickUntil) { e.preventDefault(); e.stopPropagation() }
}

// 负责人列筛选项：从当前数据取 distinct（报表项目改为接口返回枚举或固定字典）
const ownerFilters = computed(() => [...new Set(filteredRows.value.map(r => r.owner).filter(Boolean))].map(v => ({ text: v, value: v })))

const columns = computed(() => {
  const idx = {
    title: '序号', key: 'index', width: 64, align: 'center' as const, fixed: 'left' as const,
    customHeaderCell: () => ({ class: 'zy-th-noresize' }),
  }
  const ops = {
    title: '操作', key: 'ops', width: opsWidth.value, fixed: 'right' as const,
    customHeaderCell: () => ({ class: 'ops-th', onMousedown: (e: MouseEvent) => onHeaderMouseDown('ops', e), onMousemove: (e: MouseEvent) => onHeaderMouseMove('ops', e), onMouseleave: onHeaderMouseLeave, onClick: onHeaderClick }),
  }
  const list = colState.value
    .filter(c => c.visible)
    .map(c => ({
      ...ALL_COLUMNS.find(a => a.key === c.key)!,
      dataIndex: c.key,
      width: c.width ?? ALL_COLUMNS.find(a => a.key === c.key)!.width,
      ...(ALL_COLUMNS.find(a => a.key === c.key)!.sorter ? { sorter: true, sortOrder:sortState.value?.key===c.key ? sortState.value.order : null } : {}),
      ...('filters' in ALL_COLUMNS.find(a => a.key === c.key)! ? { filters:ownerFilters.value, filteredValue: colFilters.value[c.key] || null } : {}),
      customHeaderCell: () => ({ onMousedown: (e: MouseEvent) => onHeaderMouseDown(c.key, e), onMousemove: (e: MouseEvent) => onHeaderMouseMove(c.key, e), onMouseleave: onHeaderMouseLeave, onClick: onHeaderClick }),
    }))
  return [idx, ...list, ops]
})
const scrollWidth = computed(() => 48 + 64 + opsWidth.value + colState.value.filter(c => c.visible).reduce((sum, c) => sum + (c.width ?? ALL_COLUMNS.find(a => a.key === c.key)?.width ?? 100), 0))

// ===== 演示弹窗（B.5.1.2：mask-closable=false / keyboard=false / 保存校验） =====
const showDlg = ref(false)
// 模式二使用独立示例数据；引用选择只在确认后写入表单，保存后才加入演示列表。
const modeTwoOpen = ref(false)
const basicSaveFeedback = useSavedRowAfterModalClose(highlightSavedRow, () => showDlg.value || modeTwoOpen.value)
const modeTwoSaveFeedback = useSavedRowAfterModalClose(highlightSavedRow, () => showDlg.value || modeTwoOpen.value)
const modeTwoSaving = ref(false)
const modeTwoActive = ref('basic')
type ModeTwoDetail = { id: number; name: string; quantity: number | null }
const modeTwoPeople = demoPeople
const emptyModeTwoForm = () => ({ code:'', name:'', type:'部门', orgId:undefined as string | undefined, ownerIds:[] as string[], remark:'', details:[{id:1,name:'示例明细',quantity:10}] as ModeTwoDetail[] })
const modeTwoForm = ref(emptyModeTwoForm())
const modeTwoFormRef = ref()
const modeTwoContent = ref<HTMLElement>()
const modeTwoInitial = ref('')
const modeTwoPickerOpen = ref(false)
const modeTwoPickerKind = ref<'org' | 'person'>('org')
const modeTwoPickerSelected = ref<string[]>([])
const modeTwoPickerItems = computed(() => modeTwoPickerKind.value === 'org' ? orgPickerItems : personPickerItems)
const modeTwoOrg = computed(() => flatOrgs.filter(o=>o.orgId===modeTwoForm.value.orgId).map(o=>({id:o.orgId,name:o.orgName})))
const modeTwoOwners = computed(() => modeTwoForm.value.ownerIds.map(id=>modeTwoPeople.find(p=>p.id===id)).filter((p):p is typeof modeTwoPeople[number]=>Boolean(p)))
const modeTwoOwnerRefs = computed(() => modeTwoOwners.value.map(person=>({ id:person.id, name:`${person.name} · ${person.jobNo}` })))
const modeTwoQuantity = computed(() => modeTwoForm.value.details.reduce((total,line)=>total+(Number(line.quantity)||0),0))
const modeTwoRules = { code:[{required:true,whitespace:true,message:'请输入编码'}], name:[{required:true,whitespace:true,message:'请输入名称'}], orgId:[{required:true,message:'请选择所属组织'}] }
const modeTwoDetailColumns = [{title:'明细名称',key:'name'}, {title:'数量',key:'quantity',width:140}, {title:'操作',key:'action',width:80}]
let modeTwoDetailId = 2
const modeTwoSections = [
  { key:'basic', title:'基础资料', hint:'编码与名称' },
  { key:'reference', title:'关联信息', hint:'组织与协作人员' },
  { key:'detail', title:'明细信息', hint:'添加与调整明细' },
  { key:'confirm', title:'填写确认', hint:'检查已填写内容' },
]
function openModeTwo() { if (backup.intercept('new')) return; modeTwoForm.value = emptyModeTwoForm(); modeTwoDetailId = 2; modeTwoInitial.value=JSON.stringify(modeTwoForm.value); modeTwoActive.value = 'basic'; modeTwoOpen.value = true; void nextTick(()=>{modeTwoFormRef.value?.clearValidate();if(modeTwoContent.value){modeTwoContent.value.scrollTop=0;modeTwoContent.value.querySelector<HTMLInputElement>('input:not([disabled])')?.focus()}}) }
function goToModeTwo(key: string) { modeTwoActive.value = key; document.getElementById(`template-mode-two-${key}`)?.scrollIntoView({ behavior:'smooth', block:'start' }) }
// 手动滚动时同步当前分区，避免侧边导航停留在上一次点击的位置。
function syncModeTwoSection() {
  const container=modeTwoContent.value; if(!container)return
  const top=container.getBoundingClientRect().top
  let current=modeTwoSections[0]!.key
  for(const section of modeTwoSections) { const element=document.getElementById(`template-mode-two-${section.key}`); if(element && element.getBoundingClientRect().top-top <= 48) current=section.key }
  modeTwoActive.value=current
}
function closeModeTwo() {
  if (modeTwoSaving.value) return
  if (JSON.stringify(modeTwoForm.value) === modeTwoInitial.value) { modeTwoOpen.value=false; return }
  Modal.confirm({title:'放弃未保存的内容？',content:'关闭后，本次填写和明细修改不会保留。',okText:'放弃内容',cancelText:'继续填写',onOk:()=>{backup.clear();modeTwoOpen.value=false}})
}
function openModeTwoPicker(kind:'org' | 'person') {
  modeTwoPickerKind.value=kind
  modeTwoPickerSelected.value=kind==='org' ? (modeTwoForm.value.orgId ? [modeTwoForm.value.orgId] : []) : [...modeTwoForm.value.ownerIds]
  modeTwoPickerOpen.value=true
}
function confirmModeTwoPicker(values:string[]) {
  if(modeTwoPickerKind.value==='org') { modeTwoForm.value.orgId=values[0]; modeTwoFormRef.value?.clearValidate('orgId') }
  else modeTwoForm.value.ownerIds=[...values]
}
function addModeTwoDetail() { modeTwoForm.value.details.push({id:modeTwoDetailId++,name:'',quantity:null}) }
async function saveModeTwo() {
  if (modeTwoSaving.value) return
  modeTwoSaving.value=true
  try {
    try { await modeTwoFormRef.value?.validate() } catch (error:any) {
      const field=error?.errorFields?.[0]?.name?.[0]
      goToModeTwo(field==='orgId' ? 'reference' : 'basic')
      await nextTick(); if(field) modeTwoFormRef.value?.scrollToField(field);await focusFirstFormError(modeTwoContent.value)
      return
    }
    if (demoRows.value.some(row=>row.code.toLocaleLowerCase()===modeTwoForm.value.code.trim().toLocaleLowerCase())) { message.warning('示例编码已存在，请更换编码'); goToModeTwo('basic'); return }
    const invalidIndex=modeTwoForm.value.details.findIndex(line=>!line.name.trim() || !Number.isInteger(line.quantity) || Number(line.quantity)<=0)
    if (invalidIndex>=0) {
      const invalid=modeTwoForm.value.details[invalidIndex]!
      message.warning('请填写每条明细的名称和大于零的整数数量');goToModeTwo('detail');await nextTick()
      const fieldName=invalid.name.trim() ? '数量' : '名称'
      modeTwoContent.value?.querySelector<HTMLInputElement>(`input[aria-label="第${invalidIndex+1}条明细${fieldName}"]`)?.focus()
      return
    }
    // 示例数据仅进入当前页面内存；真实业务必须调用接口，并重新校验关联对象与权限。
    const data=modeTwoForm.value
    const now=dayjs().format(demoTimeFormat)
    const savedId=`mode-two-${Date.now()}`
    demoRows.value.unshift({id:savedId,code:data.code.trim(),name:data.name.trim(),orgId:data.orgId!,type:data.type,status:'0',amount:0,owner:modeTwoOwners.value.map(person=>person.name).join('、'),ownerIds:[...data.ownerIds],remark:data.remark,createdAt:now,updatedAt:now,reviewStatus:'pending',detailGroups:data.details.length ? [{title:'示例明细',items:data.details.map(line=>`${line.name.trim()} · ${line.quantity} 件`)}] : []})
    backup.clear()
    modeTwoSaveFeedback.queueSavedRow(savedId)
    modeTwoOpen.value=false; message.success('已保存到示例列表，刷新后重置')
  } finally { modeTwoSaving.value=false }
}
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const basicFormRoot = ref<HTMLElement>()
const initialForm = ref('')
const emptyForm = () => ({ id: null as string | null, code: '', name: '', orgId: undefined as string | undefined, type: '部门', status: '0', amount: undefined as number | undefined, owner: '', ownerIds: [] as string[], remark: '', details: [] as BasicDetail[] })
const form = ref(emptyForm())
// 两种新增样式共用一份新增备份。恢复时回到原样式，保留未填完的明细与稳定 ID。
type ExampleBackup = { kind:'basic'; form:ReturnType<typeof emptyForm>; initial:string }
  | { kind:'section'; form:ReturnType<typeof emptyModeTwoForm>; initial:string }
const backup = useDocumentBackup<ExampleBackup>({
  feature: 'template', title: '功能模板 · 录入示例', version: 1,
  allowed: () => can('system:template:list'),
  isOpen: () => showDlg.value || modeTwoOpen.value,
  capture() {
    if (modeTwoOpen.value && JSON.stringify(modeTwoForm.value) !== modeTwoInitial.value) {
      return { id:'new', summary:modeTwoForm.value.name || '分区新增示例',
        data:{ kind:'section', form:modeTwoForm.value, initial:modeTwoInitial.value } }
    }
    if (!showDlg.value || JSON.stringify(form.value) === initialForm.value) return
    return { id:form.value.id || 'new', summary:form.value.name || '普通录入示例',
      data:{ kind:'basic', form:form.value, initial:initialForm.value } }
  },
  async prepare(data, id) {
    if (!Array.isArray(data.form.details) || !Array.isArray(data.form.ownerIds)) throw new Error('示例备份不完整')
    if (data.kind === 'section') {
      return () => {
        modeTwoForm.value = data.form
        modeTwoDetailId = Math.max(0, ...data.form.details.map(line => line.id)) + 1
        modeTwoInitial.value = data.initial
        modeTwoOpen.value = true
      }
    }
    if (data.kind !== 'basic' || (data.form.id || 'new') !== id) throw new Error('示例记录不匹配')
    const row = demoRows.value.find(item => item.id === id)
    if (id !== 'new' && (!row || JSON.stringify(basicRowForm(row)) !== data.initial)) {
      throw new Error('演示列表已重置或记录已修改，无法直接恢复旧修改。')
    }
    return () => {
      isEdit.value = id !== 'new'
      reusedPrevious.value = false
      initialForm.value = data.initial
      form.value = data.form
      showDlg.value = true
    }
  },
})
const codeInput = ref()
const reusedPrevious = ref(false)
let basicDetailId = 0
const basicRequiredCount = computed(() => [form.value.code.trim(), form.value.name.trim(), form.value.orgId].filter(Boolean).length)
const basicOrg = computed(() => flatOrgs.find(org => org.orgId === form.value.orgId))
const basicOwners = computed(() => form.value.ownerIds.map(id => demoPeople.find(person => person.id === id)).filter((person): person is typeof demoPeople[number] => Boolean(person)))
const basicOwnerRefs = computed(() => basicOwners.value.map(person => ({ id:person.id, name:`${person.name} · ${person.jobNo}` })))
const basicDetailTotal = computed(() => form.value.details.reduce((sum, detail) => sum + (Number(detail.quantity) || 0), 0))
const formDefaults = () => createSavedFormDefaults(sessionStorage, `system_template:last_saved:${sessionStorage.getItem('userId') || 'anon'}`, emptyForm, ['id'])
const rules: any = {
  code: [{ required: true, whitespace: true, message: '请输入编码', trigger: 'blur' }],
  name: [{ required: true, whitespace: true, message: '请输入名称', trigger: 'blur' }],
  orgId: [{ required: true, message: '请选择所属组织', trigger: 'change' }],
  // 金额可不填；填写时不得小于零，快捷保存也不能绕过输入框的最小值约束。
  amount: [{ type: 'number', min: 0, message: '金额不能小于零', trigger: 'change' }],
}
// 兼容旧的名称演示数据；新的选择与回填均使用稳定 ID。
function ownerIdsFor(row: { owner?: string; ownerIds?: string[] }) {
  return Array.isArray(row.ownerIds) ? [...row.ownerIds] : (row.owner || '').split('、').filter(Boolean).map(name => demoPeople.find(person => person.name === name)?.id).filter((id): id is string => Boolean(id))
}
function syncBasicOwners(ids: string[]) { form.value.ownerIds = [...ids]; form.value.owner = ids.map(id => demoPeople.find(person => person.id === id)?.name).filter(Boolean).join('、') }
function addBasicDetail() {
  // 旧缓存可能包含同名临时键；新行必须与当前草稿中每一行不同。
  let id: string
  do { id = `detail-${++basicDetailId}` } while (form.value.details.some(detail => detail.id === id))
  form.value.details.push({ id, name:'', quantity:null })
  // 新行可能位于滚动区域底部，创建后直接定位名称，便于连续录入。
  void nextTick(() => {
    const input = basicFormRoot.value?.querySelector<HTMLInputElement>(`input[aria-label="第${form.value.details.length}项明细名称"]`)
    input?.scrollIntoView({ block:'nearest' }); input?.focus()
  })
}
/** 业务接入时按用户和档案类型隔离缓存；主键始终来自空表单，当前选择的归属优先于缓存。 */
function openAdd(usePrevious = true) {
  if (backup.intercept('new')) return
  isEdit.value = false
  form.value = usePrevious ? formDefaults().load() : emptyForm()
  // 兼容旧版缓存仅有姓名的情况，确保后续选择和移除仍按人员 ID 处理。
  if (!form.value.ownerIds.length && form.value.owner) form.value.ownerIds = ownerIdsFor({ owner:form.value.owner })
  if (selectedOrgId.value) form.value.orgId = selectedOrgId.value
  reusedPrevious.value = usePrevious && Boolean(form.value.code || form.value.name)
  initialForm.value = JSON.stringify(form.value)
  showDlg.value = true
  void nextTick(() => { formRef.value?.clearValidate(); codeInput.value?.focus({ cursor: 'all' }); const body = basicFormRoot.value?.closest<HTMLElement>('.ant-modal-body'); if (body) body.scrollTop = 0 })
}
function basicRowForm(row: DemoRow) {
  return { ...emptyForm(), id:row.id, code:row.code, name:row.name, orgId:row.orgId, type:row.type, status:row.status, amount:row.amount, owner:row.owner, ownerIds:ownerIdsFor(row), remark:row.remark, details:(row.sampleDetails || []).map((detail: BasicDetail)=>({ ...detail })) }
}
function openEdit(row: DemoRow) {
  if (backup.intercept(row.id)) return
  isEdit.value = true
  form.value = basicRowForm(row)
  initialForm.value = JSON.stringify(form.value); showDlg.value = true
  void nextTick(() => { formRef.value?.clearValidate(); const body = basicFormRoot.value?.closest<HTMLElement>('.ant-modal-body'); if (body) body.scrollTop = 0 })
}
/** 清空前保护用户已经修改过的草稿；重新打开采用空表单和当前组织筛选。 */
function clearBasicForm() {
  if (saving.value) return
  if (JSON.stringify(form.value) === initialForm.value) { openAdd(false); return }
  Modal.confirm({ title:'清空当前填写内容？', content:selectedOrgId.value ? '已填写的资料和补充明细将清空，当前选中的组织会保留。' : '已填写的资料和补充明细将清空。', okText:'清空内容', cancelText:'继续填写', onOk:()=>{backup.clear();openAdd(false)} })
}
/** 保留用户未保存的输入；保存进行时不能关闭，避免重复提交。 */
function closeForm() {
  if (saving.value) return
  if (JSON.stringify(form.value) === initialForm.value) { showDlg.value = false; return }
  Modal.confirm({ title: '放弃未保存的修改？', content: '关闭后，本次输入不会保存。', okText: '放弃修改', cancelText: '继续编辑', onOk: () => { backup.clear(); showDlg.value = false } })
}
/** 真实业务将内存写入替换为 await API，确认保存成功后才能记忆表单并准备下一条。 */
async function saveRow(continueAdding = false) {
  if (saving.value) return
  saving.value = true
  try {
    await formRef.value?.validate()
    if (demoRows.value.some(row => row.id !== form.value.id && row.code.toLocaleLowerCase() === form.value.code.trim().toLocaleLowerCase())) { message.warning('示例编码已存在，请修改编码后保存'); codeInput.value?.focus({ cursor:'all' }); return }
    // 每条补充明细需具备名称及正整数数量，避免不完整内容进入示例列表。
    const invalid = form.value.details.findIndex(detail => !detail.name.trim() || !Number.isInteger(detail.quantity) || Number(detail.quantity) <= 0)
    if (invalid >= 0) {
      message.warning('请填写明细名称和大于零的整数数量')
      const field = form.value.details[invalid]?.name.trim() ? '数量' : '名称'
      await nextTick(); basicFormRoot.value?.querySelector<HTMLInputElement>(`input[aria-label="第${invalid + 1}项明细${field}"]`)?.focus()
      return
    }
    const previous = isEdit.value ? demoRows.value.find(row => row.id === form.value.id) : undefined
    const details = form.value.details.map(detail => ({ ...detail, name:detail.name.trim() }))
    // 仅替换本表单维护的补充明细，保留已有联系人、地址和模式二的其他详情。
    const detailGroups = [...(previous?.detailGroups || []).filter(group => group.title !== '补充明细'), ...(details.length ? [{ title:'补充明细', items:details.map(detail=>`${detail.name} · ${detail.quantity} 件`) }] : [])]
    const now = dayjs().format(demoTimeFormat)
    const row: DemoRow = { id:form.value.id || `r${Date.now()}`, code:form.value.code.trim(), name:form.value.name.trim(), orgId:form.value.orgId!, type:form.value.type, status:form.value.status, amount:form.value.amount ?? 0, owner:form.value.owner, ownerIds:[...form.value.ownerIds], remark:form.value.remark, createdAt:previous?.createdAt || now, updatedAt:now, reviewStatus:previous?.reviewStatus || 'pending', detailGroups, sampleDetails:details }
    if (isEdit.value && form.value.id) {
      const i = demoRows.value.findIndex(row => row.id === form.value.id)
      if (i < 0) throw new Error('演示记录不存在，请刷新列表')
      demoRows.value[i] = row
    } else {
      demoRows.value.unshift(row)
    }
    backup.clear()
    formDefaults().save(form.value)
    if (continueAdding && !isEdit.value) {
      form.value.id = null
      reusedPrevious.value = true
      initialForm.value = JSON.stringify(form.value)
      await nextTick()
      formRef.value?.clearValidate()
      codeInput.value?.focus({ cursor: 'all' })
    } else {
      basicSaveFeedback.queueSavedRow(row.id)
      showDlg.value = false
    }
    message.success('已保存（内存演示，刷新即重置）')
  } catch (error: any) {
    const name = error?.errorFields?.[0]?.name
    if (name) { formRef.value?.scrollToField(name);await focusFirstFormError(basicFormRoot.value) }
    else message.error(error.message || '保存失败')
  } finally { saving.value = false }
}
function removeOne(row: any) {
  Modal.confirm({
    title: `删除「${row.name}」？`,
    content: '演示操作：仅内存生效，刷新即恢复',
    onOk: () => { demoRows.value = demoRows.value.filter(r => r.id !== row.id); message.success('已删除（内存演示）') },
  })
}
function toggleStatus(row: any, checked: any) {
  return confirmStatusChange({ title: checked ? '启用该记录？' : '停用该记录？', content: checked ? '启用后可再次用于新业务。' : '停用后不能新建引用，已有业务继续执行。', okText: '确认', cancelText: '取消', onOk: () => { row.status = checked ? '0' : '1'; markDemoUpdated(row); message.success(checked ? '已启用（内存演示）' : '已停用（内存演示）') } })
}

// 以下为可选标准能力的演示；不连接业务接口，也不预设实际模块的审核、导入或删除规则。
// 批量启停共用一个入口；演示仅修改内存数据，不代表业务接口规则。
const batchStatusVisible = ref(false)
const batchStatusTarget = ref<string>()
function openBatchStatus() { batchStatusTarget.value = undefined; batchStatusVisible.value = true }
function applyBatchStatus() {
  if (batchStatusTarget.value !== '0' && batchStatusTarget.value !== '1') { message.warning('请选择启用或停用'); return }
  const selected = demoRows.value.filter(row => selectedRowKeys.value.includes(row.id))
  const changed = selected.filter(row => row.status !== batchStatusTarget.value)
  const skipped = selected.length - changed.length
  for (const row of changed) { row.status = batchStatusTarget.value; markDemoUpdated(row) }
  batchStatusVisible.value = false
  selectedRowKeys.value = []
  message.success(`成功 ${changed.length} 条，跳过 ${skipped} 条，失败 0 条（内存演示）`)
}
const batchVisible = ref(false)
const batchType = ref<string>()
function batchEdit() { batchType.value = undefined; batchVisible.value = true }
function applyBatchEdit() {
  if (!batchType.value) { message.warning('请选择需要修改的类型'); return }
  const type = batchType.value
  Modal.confirm({ title: `批量修改 ${selectedRowKeys.value.length} 条？`, content: `仅修改类型为「${type}」，其他字段保持原值。`, onOk: () => {
    let count = 0
    for (const row of demoRows.value) if (selectedRowKeys.value.includes(row.id)) { row.type = type; markDemoUpdated(row); count++ }
    batchVisible.value = false; selectedRowKeys.value = []; showBatchResult('批量修改结果（内存演示）', count)
  } })
}
function batchAudit() {
  const selected = demoRows.value.filter(row => selectedRowKeys.value.includes(row.id))
  const ready = selected.filter(row => row.reviewStatus !== 'approved')
  Modal.confirm({ title: `批量审核 ${selected.length} 条？`, content: `可审核 ${ready.length} 条，已审核 ${selected.length - ready.length} 条将跳过。`, onOk: () => {
    ready.forEach(row => { row.reviewStatus = 'approved'; markDemoUpdated(row) }); selectedRowKeys.value = []
    showBatchResult('批量审核结果（内存演示）', ready.length, selected.filter(row => !ready.includes(row)).map(row => ({ name: row.name, reason: '已审核，跳过' })))
  } })
}
const exportVisible = ref(false)
const exportScope = ref('filtered')
function openExport() { exportScope.value = 'filtered'; exportVisible.value = true }
function confirmExport() { exportVisible.value = false; exportCsv(exportScope.value === 'selected') }

// 选择器保留弹窗内临时选择，只有点击确定才写回表单。
const pickerVisible = ref(false)
const pickerKind = ref<'org' | 'person'>('org')
const pickerSelected = ref<string[]>([])
const pickerMultiple = ref(false)
const pickerItems = computed(() => pickerKind.value === 'org'
    ? orgPickerItems : personPickerItems)
function openPicker(kind: 'org' | 'person', multiple = false) {
  pickerKind.value = kind; pickerMultiple.value = multiple
  pickerSelected.value = kind === 'org' ? (form.value.orgId ? [form.value.orgId] : []) : [...form.value.ownerIds]
  pickerVisible.value = true
}
function confirmPicker(values: string[]) {
  if (pickerKind.value === 'org') { form.value.orgId = values[0]; formRef.value?.clearValidate('orgId') }
  else syncBasicOwners(values)
}

const importVisible = ref(false)
const importInput = ref<HTMLInputElement>()
const importRows = ref<{ line: number; code: string; name: string; orgId: string; error: string }[]>([])
function downloadFile(name: string, content: string) {
  const url = URL.createObjectURL(new Blob(['\uFEFF' + content], { type: 'text/csv;charset=utf-8' }))
  const a = document.createElement('a'); a.href = url; a.download = name; a.click(); URL.revokeObjectURL(url)
}
function downloadImportTemplate() { downloadFile('功能模板导入示例.csv', '编码,名称,组织编码\r\nT2001,演示记录,d111') }
/** CSV 支持带引号、逗号和转义引号；校验结果由用户确认后才写入内存。 */
function parseCsvLine(line: string): string[] {
  const fields: string[] = []; let value = ''; let quoted = false
  for (let i = 0; i < line.length; i++) { const ch = line[i]; if (ch === '"') { if (quoted && line[i + 1] === '"') { value += '"'; i++ } else quoted = !quoted } else if (ch === ',' && !quoted) { fields.push(value.trim()); value = '' } else value += ch }
  if (quoted) throw new Error('引号未闭合')
  fields.push(value.trim()); return fields
}
async function readImport(event: Event) {
  const input = event.target as HTMLInputElement; const file = input.files?.[0]; if (!file) return
  try {
    const lines = (await file.text()).replace(/^\uFEFF/, '').split(/\r?\n/).filter(line => line.trim())
    if (lines.length < 2 || lines[0].trim() !== '编码,名称,组织编码') throw new Error('请使用下载的 CSV 模板')
    const seen = new Set(demoRows.value.map(r => r.code.toLowerCase()))
    importRows.value = lines.slice(1).map((line, index) => {
      let fields: string[] = []; let error = ''
      try { fields = parseCsvLine(line) } catch { error = 'CSV 引号格式错误' }
      const [code = '', name = '', orgId = ''] = fields
      if (!error && (fields.length !== 3 || !code || !name || !orgId)) error = '请填写编码、名称和组织编码'
      else if (!error && !flatOrgs.some(org => org.orgId === orgId)) error = '组织编码不存在'
      else if (!error && seen.has(code.toLowerCase())) error = '编码重复'
      if (!error) seen.add(code.toLowerCase())
      return { line: index + 2, code, name, orgId, error }
    })
  } catch (e: any) { importRows.value = []; message.error(e.message || '读取文件失败') } finally { input.value = '' }
}
function applyImport() {
  const valid = importRows.value.filter(row => !row.error)
  if (!valid.length) { message.warning('没有可导入的记录'); return }
  Modal.confirm({ title: '确认导入？', content: `有效 ${valid.length} 条，失败 ${importRows.value.length - valid.length} 条将跳过。`, onOk: () => {
    const now = dayjs().format(demoTimeFormat)
    valid.forEach((row, i) => demoRows.value.unshift({ id: `import-${Date.now()}-${i}`, code: row.code, name: row.name, orgId: row.orgId, type: '部门', status: '0', amount: 0, owner: '', remark: '', createdAt:now, updatedAt:now, reviewStatus: 'pending' }))
    message.success(`导入成功 ${valid.length} 条，失败 ${importRows.value.length - valid.length} 条（内存演示）`); importVisible.value = false; importRows.value = []
  } })
}

// ===== 导出 CSV（前端 blob，导当前筛选行；后端分页项目见 Person.vue 的 /system/person/export） =====
function exportCsv(selectedOnly = false) {
  const head = '编码,名称,所属组织,类型,状态,金额,负责人,关联详情,备注,创建时间,修改时间'
  const orgName = (id: string) => flatOrgs.find(o => o.orgId === id)?.orgName || ''
  const data = selectedOnly ? demoRows.value.filter(r => selectedRowKeys.value.includes(r.id)) : colFilteredRows.value
  if (!data.length) { message.warning(selectedOnly ? '请先选择记录' : '没有可导出的记录'); return }
  const lines = data.map(r => [r.code, r.name, orgName(r.orgId), r.type, r.status === '0' ? '启用' : '停用', r.amount, r.owner, (r.detailGroups || []).map(group => `${group.title}：${group.items.join('；')}`).join('；'), r.remark, r.createdAt, r.updatedAt].map(v => `"${String(v ?? '').replaceAll('"', '""')}"`).join(','))
  const blob = new Blob(['\ufeff' + [head, ...lines].join('\r\n')], { type: 'text/csv;charset=utf-8' })
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = '功能模板导出.csv'
  a.click()
  URL.revokeObjectURL(a.href)
  message.success(`已导出 ${data.length} 条`)
}

onMounted(() => {
  loadColState()
  loadList()
  void scheduleAutoFit()
  widthObserver = new ResizeObserver(() => { void scheduleAutoFit() })
  nextTick(() => { if (tableViewport.value) widthObserver?.observe(tableViewport.value) })
})
onBeforeUnmount(() => { stopHeaderResize?.(); widthObserver?.disconnect() })
watch(treeCollapsed, () => { void scheduleAutoFit() })
watch(demoRows, () => { if(!manualWidths.value) void scheduleAutoFit() }, { deep:true })
</script>

<template>
  <DocumentRecovery :backup="backup" />
  <div class="tpl-container">
    <StandardListLayout v-model:collapsed="treeCollapsed">
    <!-- 页头行：查询条件左置（定版布局：无标题无返回） -->
    <template #filters>
      <div class="head-filters">
        <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" placeholder="搜索编码/名称/负责人" allow-clear style="width:200px" @press-enter="searchOnEnter">
          <template #prefix><SearchOutlined style="color:#86909C" /></template>
        </a-input></label>
        <label class="zy-filter-field"><span>类型</span><a-select v-model:value="fType" allow-clear placeholder="类型" style="width:110px" @change="loadList">
          <a-select-option value="部门">部门</a-select-option>
          <a-select-option value="科室">科室</a-select-option>
          <a-select-option value="小组">小组</a-select-option>
        </a-select></label>
        <label class="zy-filter-field"><span>状态</span><a-select v-model:value="fStatus" allow-clear placeholder="状态" style="width:100px" @change="loadList">
          <a-select-option value="0">启用</a-select-option>
          <a-select-option value="1">停用</a-select-option>
        </a-select></label>
        <label class="zy-filter-field"><span>审核状态</span><a-select v-model:value="fReview" allow-clear placeholder="全部" style="width:110px" @change="loadList">
          <a-select-option value="pending">待审核</a-select-option>
          <a-select-option value="approved">已审核</a-select-option>
        </a-select></label>
        <a-button type="link" class="filter-more" :aria-expanded="advancedFiltersOpen" @click="advancedFiltersOpen = !advancedFiltersOpen">{{ advancedFiltersOpen ? '收起筛选' : '更多筛选' }}<span v-if="advancedFilterCount" class="filter-count">{{ advancedFilterCount }}</span></a-button>
        <div v-if="advancedFiltersOpen" class="advanced-filter-area">
          <div class="advanced-filter-row">
            <span class="advanced-filter-label">金额范围</span>
            <a-input-number :value="fAmountMin" :min="0" aria-label="金额下限" placeholder="最低金额" @update:value="value => fAmountMin = value == null ? undefined : Number(value)" />
            <span class="advanced-filter-separator">至</span>
            <a-input-number :value="fAmountMax" :min="0" aria-label="金额上限" placeholder="最高金额" @update:value="value => fAmountMax = value == null ? undefined : Number(value)" />
            <span v-if="invalidAmountRange" class="advanced-filter-error">金额下限不能大于上限</span>
          </div>
          <div class="advanced-filter-row advanced-date-row">
            <div class="advanced-time-field">
              <span class="advanced-filter-label">创建时间</span>
              <a-select v-model:value="createdDateMode" aria-label="创建时间查询方式" :options="dateQueryOptions" />
              <DatePicker v-if="createdDateMode === 'day' || createdDateMode === 'moment'" v-model:value="fCreatedPoint"
                :show-time="createdDateMode === 'moment' ? {format:'HH:mm'} : undefined" :format="createdDateMode === 'moment' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'" :value-format="createdDateMode === 'moment' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'"
                :aria-label="createdDateMode === 'moment' ? '创建时刻' : '创建日期'" :placeholder="createdDateMode === 'moment' ? '选择创建日期和时间' : '选择创建日期'" />
              <a-range-picker v-else v-model:value="createdRangeModel" :show-time="createdDateMode === 'time-range' ? {format:'HH:mm'} : undefined"
                :format="createdDateMode === 'time-range' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'" :value-format="createdDateMode === 'time-range' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'"
                :allow-empty="[true,true]" :presets="datePresets" :placeholder="createdDateMode === 'time-range' ? ['创建开始时间','创建结束时间'] : ['创建开始日期','创建结束日期']" @open-change="refreshDatePresets" />
            </div>
            <div class="advanced-time-field">
              <span class="advanced-filter-label">修改时间</span>
              <a-select v-model:value="updatedTimeMode" aria-label="修改时间查询方式" :options="dateQueryOptions" />
              <DatePicker v-if="updatedTimeMode === 'day' || updatedTimeMode === 'moment'" v-model:value="fUpdatedPoint"
                :show-time="updatedTimeMode === 'moment' ? {format:'HH:mm'} : undefined" :format="updatedTimeMode === 'moment' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'" :value-format="updatedTimeMode === 'moment' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'"
                :aria-label="updatedTimeMode === 'moment' ? '修改时刻' : '修改日期'" :placeholder="updatedTimeMode === 'moment' ? '选择修改日期和时间' : '选择修改日期'" />
              <a-range-picker v-else v-model:value="updatedRangeModel" :show-time="updatedTimeMode === 'time-range' ? {format:'HH:mm'} : undefined"
                :format="updatedTimeMode === 'time-range' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'" :value-format="updatedTimeMode === 'time-range' ? 'YYYY-MM-DD HH:mm' : 'YYYY-MM-DD'"
                :allow-empty="[true,true]" :presets="datePresets" :placeholder="updatedTimeMode === 'time-range' ? ['修改开始时间','修改结束时间'] : ['修改开始日期','修改结束日期']" @open-change="refreshDatePresets" />
            </div>
          </div>
          <p class="advanced-filter-hint">日期包含所选整天；时间精确到分钟，范围包含起止时刻。可只填写开始或结束。</p>
        </div>
      </div>
    </template>

    <!-- 按钮行：+新增（最左）→ 查询 → 重置 …… 批量/导出/列设置（最右） -->
    <template #actions>
    <div class="filter-bar">
      <a-button type="primary" @click="openAdd()"><PlusOutlined />新增</a-button>
      <a-button @click="showcaseOpen = true"><AppstoreOutlined />更多样式示例</a-button>
      <a-button @click="reportsOpen = true"><BarChartOutlined />报表示例</a-button>
      <a-button @click="printDemoOpen = true"><PrinterOutlined />打印示例</a-button>
      <a-button @click="keyboardGuideOpen = true"><QuestionCircleOutlined />键盘指引</a-button>
      <a-button type="primary" @click="runSearch">查询</a-button>
      <a-button @click="resetFilters">重置</a-button>
      <span class="filter-spacer"></span>
      <a-button :disabled="!hasSelection" :loading="batchStatusVisible" @click="openBatchStatus">批量启停{{ hasSelection ? `（${selectedRowKeys.length}）` : '' }}</a-button>
      <a-button :disabled="!hasSelection" @click="batchEdit">批量修改</a-button>
      <a-button :disabled="!hasSelection" @click="batchAudit">批量审核</a-button>
      <a-button :disabled="!hasSelection" danger @click="removeBatch">
        删除选中{{ hasSelection ? `（${selectedRowKeys.length}）` : '' }}
      </a-button>
      <a-button @click="importRows = []; importVisible = true"><ImportOutlined />导入</a-button>
      <a-button @click="openExport"><ExportOutlined />导出</a-button>
      <a-dropdown v-model:open="colSetOpen" :trigger="['click']">
        <a-button><SettingOutlined />列设置</a-button>
        <template #overlay>
          <a-card class="col-set-panel" :body-style="{ padding: '8px 4px' }">
            <div class="col-set-hint">可拖动表头，或使用 − / + 每次调整 10 像素。手动调整的列会保留宽度，空间不足时可横向滚动。</div>
            <div v-for="(c, i) in colState" :key="c.key" class="col-set-item">
              <a-checkbox :checked="c.visible" @change="toggleCol(c.key)">{{ colTitle(c.key) }}</a-checkbox>
              <span class="col-move">
                <StandardColumnWidthControl :label="colTitle(c.key)" :width="columnPreferredWidth(c.key)" :disabled="!c.visible" @adjust="adjustColumnWidth(c.key,$event)" />
                <a-button type="text" size="small" :aria-label="`将${colTitle(c.key)}上移`" :disabled="i === 0" @click="moveCol(i, -1)">↑</a-button>
                <a-button type="text" size="small" :aria-label="`将${colTitle(c.key)}下移`" :disabled="i === colState.length - 1" @click="moveCol(i, 1)">↓</a-button>
              </span>
            </div>
            <div class="col-set-item"><span>操作列</span><StandardColumnWidthControl label="操作" :width="manualWidths ? (preferredOpsWidth ?? opsWidth) : opsWidth" @adjust="adjustActionWidth" /></div>
            <a-divider style="margin: 6px 0" />
            <div class="col-set-foot">
              <a-button size="small" @click="autoColumns">自动列宽</a-button>
              <a-button size="small" @click="showAllCols">恢复默认</a-button>
              <a-button type="primary" size="small" @click="colSetOpen = false">完成</a-button>
            </div>
          </a-card>
        </template>
      </a-dropdown>
    </div>
    <div v-if="colFilterTags.length" class="tpl-active-filters"><span>列筛选</span><button v-for="tag in colFilterTags" :key="`${tag.key}:${tag.value}`" type="button" :aria-label="`移除${tag.title}筛选：${tag.value}`" @click="removeColFilter(tag.key,tag.value)">{{ tag.title }}：{{ tag.value }} <CloseOutlined aria-hidden="true" /></button><a-button type="link" size="small" @click="colFilters = {}; pageNum = 1; selectedRowKeys = []">清除列筛选</a-button></div>
    </template>

    <!-- 树搜索仅查找节点；选择节点才改变列表范围，选择“全部”只清除树范围。 -->
    <template #sidebar>
      <StandardTreePanel title="组织架构" description="选择节点查看其下级记录" :nodes="demoTree" :reset-key="treeResetKey" key-field="orgId" title-field="orgName" :selected-key="selectedOrgId" @select="onTreeSelect">
        <template #meta="{node}"><a-tag v-if="node.orgCategory" :color="typeColorOf(node.orgCategory)" class="type-tag">{{ node.orgCategory }}</a-tag><span v-if="orgCountMap[node.orgId] !== undefined" class="tree-count" :title="`含下级共 ${orgCountMap[node.orgId]} 条记录`">{{ orgCountMap[node.orgId] }}</span></template>
      </StandardTreePanel>
    </template>
    <template #default>
      <div ref="tableViewport" class="tpl-viewport">
        <ColumnResizeGuide :guide="guide" />
        <a-table
          :columns="columns"
          :data-source="pagedRows"
          :loading="loading"
          :row-selection="{ selectedRowKeys, onChange: (keys: any[]) => { selectedRowKeys = keys as any } }"
          :pagination="{ total, current: pageNum, pageSize, showSizeChanger: true, showQuickJumper: true, showTotal: (t: number) => `共 ${t} 条`, onChange: (p: number, ps: number) => { pageNum = p; pageSize = ps } }"
          :scroll="{ x: scrollWidth, y: 'calc(100vh - 390px)' }"
          table-layout="fixed"
          row-key="id"
          :row-class-name="rowClassName"
          size="middle"
          class="tpl-table zy-fill-table"
          @change="onTableChange"
        >
          <template #bodyCell="{ column, record, index }">
            <template v-if="column.key === 'index'">
              {{ (pageNum - 1) * pageSize + index + 1 }}
            </template>
            <template v-else-if="column.key === 'orgId'">
              {{ flatOrgs.find(o => o.orgId === record.orgId)?.orgName || '—' }}
            </template>
            <template v-else-if="column.key === 'type'">
              <a-tag :color="typeColorOf(record.type)">{{ record.type }}</a-tag>
            </template>
            <template v-else-if="column.key === 'status'">
              <StandardStatusAction :checked="record.status === '0'" :change-status="v => toggleStatus(record, v)" />
            </template>
            <template v-else-if="column.key === 'reviewStatus'">
              <a-tag :color="record.reviewStatus === 'approved' ? 'green' : 'orange'">{{ record.reviewStatus === 'approved' ? '已审核' : '待审核' }}</a-tag>
            </template>
            <template v-else-if="column.key === 'detailGroups'">
              <a-popover title="关联详情" :trigger="['hover', 'focus', 'click']">
                <template #content>
                  <div v-if="record.detailGroups?.length" class="tpl-detail-list">
                    <section v-for="group in record.detailGroups" :key="group.title" class="tpl-detail-group">
                      <div class="tpl-detail-heading"><strong>{{ group.title }}</strong><span>{{ group.items.length }} 项</span></div>
                      <div v-for="(item, itemIndex) in group.items" :key="itemIndex" class="tpl-detail-item">{{ item }}</div>
                    </section>
                  </div>
                  <a-empty v-else description="暂无关联详情" />
                </template>
                <button v-if="record.detailGroups?.length" type="button" class="tpl-detail-trigger">{{ record.detailGroups.reduce((count: number, group: { items: string[] }) => count + group.items.length, 0) }} 项详情</button>
                <span v-else>暂无详情</span>
              </a-popover>
            </template>
            <template v-else-if="column.key === 'amount'">
              {{ record.amount?.toLocaleString() }}
            </template>
            <template v-else-if="column.key === 'remark'">
              {{ record.remark || '—' }}
            </template>
            <template v-else-if="column.key === 'ops'">
              <div class="ops-btns">
                <a-button type="primary" size="small" @click="openEdit(record as DemoRow)">编辑</a-button>
                <a-button danger size="small" @click="removeOne(record)">删除</a-button>
              </div>
            </template>
          </template>
          <template #summary>
            <a-table-summary fixed>
              <a-table-summary-row>
                <a-table-summary-cell :index="0" :col-span="columns.length + 1" class="summary-cell">合计（筛选结果）　{{ summary.count }} 条　金额 ￥{{ summary.amount.toLocaleString() }}</a-table-summary-cell>
              </a-table-summary-row>
            </a-table-summary>
          </template>
        </a-table>
      </div>
    </template>
    </StandardListLayout>

    <!-- 新增/编辑弹窗（B.5.1.2） -->
    <a-modal
      :open="showDlg"
      :after-close="basicSaveFeedback.highlightAfterClose"
      :mask-closable="false"
      :keyboard="false"
      :title="isEdit ? '编辑演示记录' : '新增演示记录'"
      :width="'min(880px, calc(100vw - 32px))'"
      ok-text="保存"
      cancel-text="取消"
      :confirm-loading="saving"
      :body-style="{ maxHeight: 'min(70vh, 720px)', overflowY: 'auto', overflowX: 'hidden' }"
      :closable="!saving"
      @cancel="closeForm"
    >
      <div class="basic-form-intro"><span class="basic-intro-icon"><ProfileOutlined /></span><div><strong>{{ isEdit ? '修改演示资料' : '填写演示资料' }}</strong><p>填写基础信息，选择关联对象，并按需添加补充明细。</p></div><span class="basic-required-count">必填 {{ basicRequiredCount }} / 3</span></div>
      <div v-if="!isEdit" class="continuous-add-tip"><span>{{ reusedPrevious ? '已带入上次成功保存的内容，修改编码和名称即可继续新增。' : '保存并新增会保留填写内容，供下一条记录修改使用。' }}</span><a-button type="link" size="small" :disabled="saving" @click="clearBasicForm">清空内容</a-button></div>
      <StandardFormKeyboardHint v-if="!isEdit" />
      <div ref="basicFormRoot"><a-form ref="formRef" name="template-basic-form" :model="form" :rules="rules" layout="vertical" @keydown.capture="handleFormEntryKey($event, () => saveRow(), !isEdit && !saving)">
        <section class="basic-form-section">
          <div class="basic-section-heading"><span><ProfileOutlined /></span><div><h3>基础信息</h3><p>识别这条记录的编码和名称</p></div></div>
          <a-row :gutter="16">
            <a-col :xs="24" :sm="12"><a-form-item label="编码" name="code"><a-input ref="codeInput" v-model:value="form.code" :maxlength="20" placeholder="请输入唯一编码" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="名称" name="name"><a-input v-model:value="form.name" :maxlength="30" placeholder="请输入记录名称" /></a-form-item></a-col>
          </a-row>
        </section>
        <section class="basic-form-section">
          <div class="basic-section-heading"><span><LinkOutlined /></span><div><h3>关联信息</h3><p>选择所属组织和负责人员</p></div></div>
          <a-row :gutter="16">
            <a-col :xs="24" :sm="12"><a-form-item label="所属组织" name="orgId"><ReferenceSelectField label="所属组织" :items="basicOrg ? [{id:basicOrg.orgId,name:basicOrg.orgName}] : []" placeholder="选择一个所属组织" field-clickable @choose="openPicker('org')" @remove="form.orgId=undefined" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="负责人"><ReferenceSelectField label="负责人" :items="basicOwnerRefs" multiple placeholder="可选择多位人员" field-clickable @choose="openPicker('person', true)" @remove="id=>syncBasicOwners(form.ownerIds.filter(item=>item!==id))" /></a-form-item></a-col>
          </a-row>
          <div v-if="basicOrg || basicOwners.length" class="basic-reference-summary"><span v-if="basicOrg"><strong>组织</strong>{{ basicOrg.parentName === '无' ? basicOrg.orgName : `${basicOrg.parentName} / ${basicOrg.orgName}` }} · {{ basicOrg.orgCategory }}</span><span v-if="basicOwners.length"><strong>人员</strong>{{ basicOwners.length }} 人<span v-if="basicOwners.length === 1"> · {{ basicOwners[0]?.post }}</span></span></div>
        </section>
        <section class="basic-form-section">
          <div class="basic-section-heading"><span><ApartmentOutlined /></span><div><h3>其他信息</h3><p>设置类型、金额和状态</p></div></div>
          <a-row :gutter="16">
            <a-col :xs="24" :sm="8"><a-form-item label="类型"><a-select v-model:value="form.type"><a-select-option value="部门">部门</a-select-option><a-select-option value="科室">科室</a-select-option><a-select-option value="小组">小组</a-select-option></a-select></a-form-item></a-col>
            <a-col :xs="24" :sm="8"><a-form-item label="金额" name="amount"><a-input-number v-model:value="form.amount" style="width:100%" :min="0" placeholder="请输入金额" /></a-form-item></a-col>
            <a-col :xs="24" :sm="8"><a-form-item label="状态"><div class="basic-status"><a-switch v-model:checked="form.status" checked-value="0" un-checked-value="1" checked-children="启用" un-checked-children="停用" /><span>{{ form.status === '0' ? '可用于选择' : '已停用' }}</span></div></a-form-item></a-col>
          </a-row>
        </section>
        <section class="basic-form-section basic-detail-section">
          <div class="basic-section-heading"><span><UnorderedListOutlined /></span><div><h3>补充明细 <small>选填</small></h3><p>演示一条记录关联多项内容</p></div><a-button size="small" @click="addBasicDetail"><PlusOutlined />添加明细</a-button></div>
          <div v-if="!form.details.length" class="basic-detail-empty">暂无补充明细，可按需添加</div>
          <div v-for="(detail, index) in form.details" :key="detail.id" class="basic-detail-row">
            <span class="basic-detail-index">{{ index + 1 }}</span>
            <a-input v-model:value="detail.name" :maxlength="40" :aria-label="`第${index + 1}项明细名称`" placeholder="填写明细名称" />
            <a-input-number :value="detail.quantity ?? undefined" :min="1" :precision="0" :aria-label="`第${index + 1}项明细数量`" placeholder="数量" @update:value="value=>detail.quantity=value == null ? null : Number(value)" />
            <a-button type="text" danger :aria-label="`移除第${index + 1}项明细`" :title="`移除第${index + 1}项明细`" @click="form.details.splice(index, 1)"><DeleteOutlined /></a-button>
          </div>
          <div v-if="form.details.length" class="basic-detail-total">共 {{ form.details.length }} 项 <span>合计数量 <strong>{{ basicDetailTotal }}</strong></span></div>
        </section>
        <section class="basic-form-section basic-remark"><a-form-item label="备注"><a-textarea v-model:value="form.remark" :maxlength="100" :rows="2" placeholder="可填写补充说明" show-count /></a-form-item></section>
      </a-form></div>
      <template #footer><div class="continuous-add-footer"><DocumentBackupStatus :text="backup.status.value" /><a-button :disabled="saving" @click="closeForm">取消</a-button><a-button v-if="!isEdit" :loading="saving" @click="saveRow(true)">保存并新增</a-button><a-button type="primary" :loading="saving" @click="saveRow()">保存</a-button></div></template>
    </a-modal>
    <!-- 分区表单示例包含引用选择、明细编辑和保存确认；数据只保留在演示列表。 -->
    <a-modal :open="modeTwoOpen" :after-close="modeTwoSaveFeedback.highlightAfterClose" title="新增页面模式二（示例）" :width="1080" :body-style="{ padding: 0, overflowX: 'hidden' }" :mask-closable="false" :keyboard="!modeTwoSaving" :closable="!modeTwoSaving" :footer="null" @cancel="closeModeTwo">
      <div class="mode-two-layout">
        <EditorSectionNav eyebrow="功能模板" title="创建示例资料" description="按需要填写，也可以通过左侧导航定位。" :sections="modeTwoSections" :active="modeTwoActive" @select="goToModeTwo" />
        <div ref="modeTwoContent" class="mode-two-content" @scroll.passive="syncModeTwoSection">
          <StandardFormKeyboardHint />
          <a-form ref="modeTwoFormRef" name="template-section-form" :model="modeTwoForm" :rules="modeTwoRules" layout="vertical" @keydown.capture="handleFormEntryKey($event, saveModeTwo, !modeTwoSaving && !modeTwoPickerOpen)">
            <section id="template-mode-two-basic" class="mode-two-section">
              <div class="mode-two-section-title"><span>01</span><div><h3>基础资料</h3><p>先填写容易识别的编码和名称。</p></div></div>
              <div class="mode-two-fields">
                <a-form-item label="编码" name="code"><a-input v-model:value="modeTwoForm.code" :maxlength="20" placeholder="请输入示例编码" /></a-form-item>
                <a-form-item label="名称" name="name"><a-input v-model:value="modeTwoForm.name" :maxlength="80" placeholder="请输入示例名称" /></a-form-item>
                <a-form-item label="类型" name="type"><a-select v-model:value="modeTwoForm.type" :options="['部门','科室','小组'].map(value=>({label:value,value}))" /></a-form-item>
              </div>
            </section>
            <section id="template-mode-two-reference" class="mode-two-section">
              <div class="mode-two-section-title"><span>02</span><div><h3>关联信息</h3><p>从已有资料中选择，确认后显示在这里。</p></div></div>
              <div class="mode-two-fields">
                <a-form-item label="所属组织" name="orgId"><ReferenceSelectField label="所属组织" :items="modeTwoOrg" placeholder="请选择组织" @choose="openModeTwoPicker('org')" @remove="modeTwoForm.orgId=undefined" /></a-form-item>
                <a-form-item label="协作人员"><ReferenceSelectField label="协作人员" :items="modeTwoOwnerRefs" multiple placeholder="可选择多位人员" @choose="openModeTwoPicker('person')" @remove="id=>modeTwoForm.ownerIds=modeTwoForm.ownerIds.filter(item=>item!==id)" /></a-form-item>
              </div>
              <div v-if="modeTwoOrg.length || modeTwoOwners.length" class="mode-two-reference-summary">
                <span><strong>所属组织</strong>{{ modeTwoOrg[0]?.name || '未选择' }}</span><span><strong>协作人员</strong>{{ modeTwoOwners.length ? modeTwoOwners.map(person=>person.name).join('、') : '未选择' }}</span>
              </div>
            </section>
            <section id="template-mode-two-detail" class="mode-two-section">
              <div class="mode-two-section-title"><span>03</span><div><h3>明细信息</h3><p>可增减明细，数量会在下方汇总。</p></div><a-button size="small" @click="addModeTwoDetail"><PlusOutlined />添加明细</a-button></div>
              <a-table :columns="modeTwoDetailColumns" :data-source="modeTwoForm.details" :pagination="false" row-key="id" size="small" class="mode-two-detail-table">
                <template #bodyCell="{column,record,index}">
                  <a-input v-if="column.key==='name'" v-model:value="record.name" :aria-label="`第${index+1}条明细名称`" :maxlength="60" placeholder="请输入明细名称" />
                  <a-input-number v-else-if="column.key==='quantity'" v-model:value="record.quantity" :aria-label="`第${index+1}条明细数量`" :min="1" :precision="0" style="width:100%" placeholder="数量" />
                  <a-button v-else-if="column.key==='action'" size="small" danger :aria-label="`移除第${index+1}条明细`" @click="modeTwoForm.details=modeTwoForm.details.filter(line=>line.id!==record.id)">移除</a-button>
                </template>
              </a-table>
              <div class="mode-two-detail-total">{{ modeTwoForm.details.length }} 条明细 <span>合计数量 <strong>{{ modeTwoQuantity }}</strong></span></div>
              <a-form-item label="备注"><a-textarea v-model:value="modeTwoForm.remark" :maxlength="200" :rows="2" placeholder="可填写补充说明" /></a-form-item>
            </section>
            <section id="template-mode-two-confirm" class="mode-two-section">
              <div class="mode-two-section-title"><span>04</span><div><h3>填写确认</h3><p>保存前可以在这里核对，也可以返回任一分区修改。</p></div></div>
              <dl class="mode-two-review"><div><dt>编码</dt><dd>{{ modeTwoForm.code || '未填写' }}</dd></div><div><dt>名称</dt><dd>{{ modeTwoForm.name || '未填写' }}</dd></div><div><dt>类型</dt><dd>{{ modeTwoForm.type }}</dd></div><div><dt>所属组织</dt><dd>{{ modeTwoOrg[0]?.name || '未选择' }}</dd></div><div><dt>协作人员</dt><dd>{{ modeTwoOwners.length ? modeTwoOwners.map(person=>person.name).join('、') : '未选择' }}</dd></div><div><dt>明细数量</dt><dd>{{ modeTwoForm.details.length }} 条，合计 {{ modeTwoQuantity }} 件</dd></div><div class="review-wide"><dt>明细清单</dt><dd v-if="modeTwoForm.details.length" class="review-lines"><span v-for="line in modeTwoForm.details" :key="line.id">{{ line.name || '未填写名称' }} · {{ line.quantity ?? '未填写数量' }} 件</span></dd><dd v-else>未添加明细</dd></div><div class="review-wide"><dt>备注</dt><dd>{{ modeTwoForm.remark || '未填写' }}</dd></div></dl>
            </section>
          </a-form>
        </div>
      </div>
      <div class="mode-two-footer"><DocumentBackupStatus v-if="backup.status.value" :text="backup.status.value" /><span v-else>保存示例后仅在当前页面显示</span><a-button :disabled="modeTwoSaving" @click="closeModeTwo">取消</a-button><a-button type="primary" :loading="modeTwoSaving" @click="saveModeTwo">保存示例</a-button></div>
    </a-modal>
    <SystemTemplateShowcase v-model:open="showcaseOpen" @open-section-form="openModeTwo" />
    <SystemTemplateReports v-if="reportsOpen" v-model:open="reportsOpen" />
    <SystemTemplatePrinting v-if="printDemoOpen" v-model:open="printDemoOpen" />
    <a-modal v-model:open="keyboardGuideOpen" title="键盘操作指引" :footer="null" :mask-closable="false"><StandardKeyboardGuide /></a-modal>
    <StandardPicker
      v-model:open="modeTwoPickerOpen"
      v-model="modeTwoPickerSelected"
      :title="modeTwoPickerKind === 'org' ? '选择组织' : '选择协作人员'"
      :tree="demoTree"
      :items="modeTwoPickerItems"
      :columns="modeTwoPickerKind === 'org' ? orgPickerColumns : personPickerColumns"
      :multiple="modeTwoPickerKind === 'person'"
      :width="'min(920px, calc(100vw - 32px))'"
      :table-scroll-x="modeTwoPickerKind === 'org' ? 420 : 560"
      :page-size="6"
      :page-size-options="['6', '12', '20']"
      :description="modeTwoPickerKind === 'org' ? '选择一个组织，可通过左侧组织树缩小范围。' : '可跨组织、跨页选择；停用人员仅供查看。'"
      :search-placeholder="modeTwoPickerKind === 'org' ? '搜索组织名称或上级' : '搜索工号、姓名、组织或岗位'"
      row-select
      show-selected-filter
      dim-disabled-rows
      @confirm="confirmModeTwoPicker"
    >
      <template #cell="{ column, text }">
        <a-tag v-if="column.key === 'status'" :color="text === '启用' ? 'green' : 'default'">{{ text }}</a-tag>
        <template v-else>{{ text }}</template>
      </template>
    </StandardPicker>
    <!-- 统一查询选择器：树筛选、关键词、结果列表、临时选择与已选数。 -->
    <StandardPicker
      v-model:open="pickerVisible"
      v-model="pickerSelected"
      :title="pickerKind === 'org' ? '选择组织' : '选择人员'"
      :tree="demoTree"
      :items="pickerItems"
      :columns="pickerKind === 'org' ? orgPickerColumns : personPickerColumns"
      :multiple="pickerMultiple"
      :width="'min(920px, calc(100vw - 32px))'"
      :table-scroll-x="pickerKind === 'org' ? 420 : 560"
      :page-size="6"
      :page-size-options="['6', '12', '20']"
      :description="pickerKind === 'org' ? '选择一个组织，可通过左侧组织树缩小范围。' : '可跨组织、跨页选择；停用人员仅供查看。'"
      :search-placeholder="pickerKind === 'org' ? '搜索组织名称或上级' : '搜索工号、姓名、组织或岗位'"
      row-select
      show-selected-filter
      dim-disabled-rows
      @confirm="confirmPicker"
    >
      <template #cell="{ column, text }">
        <a-tag v-if="column.key === 'status'" :color="text === '启用' ? 'green' : 'default'">{{ text }}</a-tag>
        <template v-else>{{ text }}</template>
      </template>
    </StandardPicker>
    <BatchResultModal v-model:open="batchResultOpen" :title="batchResultTitle" :succeeded="batchSucceeded" :failures="batchFailures" />
    <a-modal v-model:open="batchStatusVisible" title="批量启停演示" :mask-closable="false" ok-text="确认" cancel-text="取消" @ok="applyBatchStatus">
      <p>已选择 {{ selectedRowKeys.length }} 条记录，请选择目标状态。已是目标状态的记录将自动跳过。</p>
      <a-radio-group v-model:value="batchStatusTarget"><a-radio value="0">启用</a-radio><a-radio value="1">停用</a-radio></a-radio-group>
    </a-modal>
    <a-modal v-model:open="batchVisible" title="批量修改演示" :mask-closable="false" ok-text="下一步" cancel-text="取消" @ok="applyBatchEdit">
      <p>已选择 {{ selectedRowKeys.length }} 条，仅修改下方选定的字段。</p>
      <a-form layout="vertical"><a-form-item label="修改类型" required><a-select v-model:value="batchType" placeholder="请选择" :options="[{label:'部门',value:'部门'},{label:'科室',value:'科室'},{label:'小组',value:'小组'}]" /></a-form-item></a-form>
    </a-modal>
    <a-modal v-model:open="exportVisible" title="导出演示" :mask-closable="false" ok-text="导出" cancel-text="取消" @ok="confirmExport">
      <a-radio-group v-model:value="exportScope"><a-radio value="filtered">当前筛选结果（{{ colFilteredRows.length }} 条）</a-radio><a-radio value="selected" :disabled="!hasSelection">选中记录（{{ selectedRowKeys.length }} 条）</a-radio></a-radio-group>
    </a-modal>
    <a-modal v-model:open="importVisible" title="导入演示" width="760px" :mask-closable="false" ok-text="导入有效记录" cancel-text="取消" @ok="applyImport">
      <p>下载模板，填写后选择 UTF-8 CSV 文件；校验后确认导入，演示数据刷新即重置。示例组织编码：总部 d1、生产中心 d11、一车间 d111、二车间 d112、销售中心 d12、华东销售科 d121。</p>
      <a-space><a-button @click="downloadImportTemplate">下载模板</a-button><a-button type="primary" @click="importInput?.click()">选择文件</a-button></a-space>
      <input ref="importInput" type="file" accept=".csv,text/csv" style="display:none" @change="readImport" />
      <ImportResultTable :rows="importRows" />
    </a-modal>
  </div>
</template>

<style scoped>
.mode-two-layout { display:grid; grid-template-columns:205px minmax(0,1fr); height:min(650px,calc(100dvh - 200px)); min-height:0; }
.mode-two-content { overflow:auto; min-width:0; padding:24px 28px; scroll-behavior:smooth; background:#fbfcff; }
.mode-two-section { padding:18px 20px 4px; margin-bottom:14px; border:1px solid #e8edf5; border-radius:10px; background:#fff; }
.mode-two-section-title { display:flex; align-items:flex-start; gap:10px; margin-bottom:18px; }
.mode-two-section-title > span { display:grid; place-items:center; flex:none; width:32px; height:32px; border-radius:9px; color:#3672d1; background:#ecf3ff; font-size:12px; font-weight:600; }
.mode-two-section-title > div { flex:1; min-width:0; }.mode-two-section h3 { margin:0; color:#263854; font-size:15px; }
.mode-two-section p { margin:4px 0 0; color:#8998ad; font-size:12px; line-height:1.5; }
.mode-two-fields { display:grid; grid-template-columns:repeat(auto-fit,minmax(200px,1fr)); gap:0 16px; }
.mode-two-reference-summary { display:flex; flex-wrap:wrap; gap:8px 20px; padding:10px 12px; margin:-4px 0 16px; border-radius:7px; background:#f6f9fe; color:#56677d; font-size:12px; }
.mode-two-reference-summary strong { margin-right:8px; color:#8a99ac; font-weight:400; }
.mode-two-detail-table :deep(.ant-table-thead > tr > th) { background:#f7f9fc; font-size:12px; }
.mode-two-detail-total { display:flex; justify-content:space-between; padding:10px 2px 16px; color:#8a99ac; font-size:12px; }.mode-two-detail-total strong { color:#315fa9; font-size:14px; }
.mode-two-review { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:12px 20px; margin:0 0 16px; padding:14px 16px; border-radius:8px; background:#f6f9fe; }.mode-two-review dt { color:#8a99ac; font-size:12px; }.mode-two-review dd { margin:4px 0 0; color:#344660; overflow-wrap:anywhere; }.mode-two-review .review-wide { grid-column:1/-1; }.review-lines { display:flex; flex-wrap:wrap; gap:6px; }.review-lines span { padding:3px 7px; border-radius:5px; color:#456c9f; background:#e8f1ff; font-size:12px; }
.mode-two-footer { display:flex; align-items:center; justify-content:flex-end; gap:8px; padding:12px 16px; border-top:1px solid #edf0f5; }.mode-two-footer > span { margin-right:auto; color:#99a6b5; font-size:12px; }
@media(max-width:760px) { .mode-two-layout { grid-template-columns:1fr; grid-template-rows:auto minmax(0,1fr); } }
.basic-form-intro { display:flex; align-items:center; gap:12px; padding:10px 14px; margin-bottom:10px; border:1px solid #e3edfb; border-radius:9px; background:#f7faff; }
.basic-intro-icon { display:grid; place-items:center; flex:none; width:38px; height:38px; border-radius:10px; background:#e8f1ff; color:#2f6bd2; font-size:18px; }.basic-form-intro > div { flex:1; min-width:0; }.basic-form-intro strong { color:#263b58; font-size:14px; }.basic-form-intro p { margin:3px 0 0; color:#8494a9; font-size:12px; }.basic-required-count { flex:none; color:#5274a5; font-size:12px; font-variant-numeric:tabular-nums; }
.basic-form-section { padding:12px 16px 2px; margin-bottom:10px; border:1px solid #edf1f6; border-radius:9px; background:#fff; }.basic-section-heading { display:flex; align-items:center; gap:10px; margin-bottom:9px; }.basic-section-heading > span { display:grid; place-items:center; flex:none; width:29px; height:29px; border-radius:8px; color:#4778c9; background:#eff5ff; }.basic-section-heading > div { display:flex; align-items:baseline; flex-wrap:wrap; gap:3px 10px; flex:1; min-width:0; }.basic-section-heading h3 { margin:0; color:#344862; font-size:13px; line-height:18px; }.basic-section-heading h3 small { margin-left:4px; color:#a1adba; font-size:11px; font-weight:400; }.basic-section-heading p { margin:0; color:#96a4b4; font-size:12px; line-height:1.4; }
.basic-form-section :deep(.ant-form-item) { margin-bottom:14px; }.basic-reference-summary { display:flex; flex-wrap:wrap; gap:8px 20px; padding:9px 11px; margin:0 0 14px; border-radius:7px; background:#f6f9fe; color:#5a6f8a; font-size:12px; }.basic-reference-summary strong { margin-right:7px; color:#8d9bad; font-weight:400; }.basic-status { display:flex; align-items:center; min-height:32px; gap:8px; color:#8291a3; font-size:12px; }
.basic-detail-section { padding-bottom:14px; }.basic-detail-empty { padding:13px; border:1px dashed #e1e8f2; border-radius:7px; color:#a0adbc; background:#fafcff; text-align:center; font-size:12px; }.basic-detail-row { display:grid; grid-template-columns:24px minmax(0,1fr) 120px 32px; align-items:center; gap:8px; margin-top:8px; }.basic-detail-index { color:#91a0b2; text-align:center; font-size:12px; font-variant-numeric:tabular-nums; }.basic-detail-row :deep(.ant-input-number) { width:100%; }.basic-detail-total { display:flex; justify-content:space-between; gap:12px; margin-top:10px; color:#8c9aab; font-size:12px; }.basic-detail-total strong { margin-left:5px; color:#315fa9; }.basic-remark { padding-top:12px; }.basic-remark :deep(.ant-form-item) { margin-bottom:18px; }
@media(max-width:520px) { .basic-form-intro { align-items:flex-start; }.basic-required-count { padding-top:2px; }.basic-detail-row { grid-template-columns:20px minmax(0,1fr) 84px 28px; gap:5px; }.basic-form-section { padding-left:12px; padding-right:12px; } }
.continuous-add-tip { display:flex; align-items:center; justify-content:space-between; gap:8px; color:#86909C; font-size:12px; margin-bottom:12px; }
.continuous-add-footer { display:flex; justify-content:flex-end; gap:8px; }
.tpl-container { height: 100%; min-height: 0; }
.page-header { display: flex; align-items: center; margin-bottom: 16px; gap: 10px; flex-wrap: wrap; }
.head-filters { display: flex; align-items: center; gap: 8px 12px; flex-wrap: wrap; }
.filter-more { padding-inline: 4px; }.filter-count { display:inline-flex; align-items:center; justify-content:center; min-width:18px; height:18px; margin-left:4px; border-radius:9px; background:#e8f1ff; color:#225bc0; font-size:11px; }
.advanced-filter-area { flex:1 1 100%; min-width:0; padding:10px 12px; border:1px solid #e5ecf6; border-radius:8px; background:#f9fbff; }
.advanced-filter-row { display:flex; align-items:center; flex-wrap:wrap; gap:8px; }.advanced-filter-row :deep(.ant-input-number) { width:140px; }.advanced-filter-label { color:#4e5969; font-size:13px; white-space:nowrap; }.advanced-filter-separator { color:#8a99ab; }.advanced-filter-error { color:#cf3e3e; font-size:12px; }
.advanced-date-row { gap:10px 20px; margin-top:10px; }.advanced-time-field { display:flex; align-items:center; flex-wrap:wrap; min-width:0; gap:8px; }.advanced-time-field > :deep(.ant-select) { width:110px; }.advanced-time-field > :deep(.ant-picker) { width:320px; max-width:100%; }.advanced-filter-hint { margin:8px 0 0; color:#8291a6; font-size:12px; }
.filter-bar { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; background: #fff; padding: 12px; border-radius: 10px; box-shadow: 0 2px 8px rgba(29,33,41,.06); }
.filter-spacer { flex: 1 1 auto; min-width: 8px; }
.tpl-active-filters { display:flex; align-items:center; flex-wrap:wrap; gap:6px; padding:8px 4px 0; color:#8190a2; font-size:12px; }.tpl-active-filters button:not(.ant-btn) { display:inline-flex; align-items:center; gap:4px; padding:3px 7px; border:1px solid #d7e6ff; border-radius:5px; background:#f3f7ff; color:#315fa9; cursor:pointer; }.tpl-active-filters button:not(.ant-btn):focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }

.type-tag { font-size: 11px; line-height: 1; padding: 1px 5px; border-radius: 3px; margin: 0; }
.tree-count { font-size: 11px; min-width: 16px; height: 16px; padding: 0 4px; border-radius: 8px; background: #E8F3FF; color: #1E5EFF; display: inline-flex; align-items: center; justify-content: center; }
.tpl-detail-trigger { display: inline-flex; align-items: center; padding: 2px 6px; border: 0; border-radius: 4px; color: #245ab0; background: #eef4ff; cursor: pointer; white-space: nowrap; }
.tpl-detail-list { min-width: 220px; max-width: min(380px, 80vw); max-height: 320px; overflow: auto; overflow-wrap: anywhere; }
.tpl-detail-group + .tpl-detail-group { margin-top: 8px; padding-top: 8px; border-top: 1px solid #edf0f5; }
.tpl-detail-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 4px; color: #1d2129; }
.tpl-detail-heading span,.tpl-detail-item { color: #566477; font-size: 12px; line-height: 1.55; }

.tpl-viewport { display:flex; flex-direction:column; height:100%; min-height:0; min-width:0; }
.tpl-table :deep(.ant-table) { font-size: 14px; }
.tpl-table :deep(.ant-table-tbody .ant-btn-sm) { min-height: 28px; }
.tpl-table :deep(.ant-table-thead > tr > th) { background: #F7F8FA; font-weight: 600; }
.tpl-table :deep(.ant-table-tbody > tr:hover > td) { background: #F5F8FF; }

/* 操作列按钮组（紧凑，自适应列宽按其内容实测） */
.ops-btns { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.ops-btns .ant-btn-sm { padding-inline: 5px; }
.summary-cell { font-weight: 600; background: #F7F8FA; }

/* 列设置面板 */
.col-set-panel { width: min(360px, 90vw); border-radius: 8px; box-shadow: 0 6px 20px rgba(29,33,41,.12); }
.col-set-hint { padding: 4px 8px 8px; color: #86909c; font-size: 12px; line-height: 1.5; }
.col-set-item { display: flex; align-items: center; justify-content: space-between; padding: 2px 8px; }
.col-move { display: inline-flex; align-items:center; gap:4px; flex:none; }
.col-move .ant-btn { padding: 0 4px; height: 20px; line-height: 1; color: #86909C; }
.col-move .ant-btn:hover:not(:disabled) { color: #1E5EFF; }
.col-set-foot { display: flex; align-items: center; justify-content: space-between; gap:4px; padding: 4px 4px 0; }
</style>
