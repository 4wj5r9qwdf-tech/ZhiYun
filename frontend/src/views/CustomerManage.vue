<!--
文件用途：提供织云 ERP CustomerManage的查询、编辑、状态展示和用户操作界面。
文件版本：1.1.0
功能目的：提供织云 ERP CustomerManage的查询、编辑、状态展示和用户操作界面。
设计思路：使用 Vue 3 响应式状态与项目公共布局；页面编排交互，服务端负责业务规则和最终授权。
实现方法：加载选项/列表，按当前状态驱动表单和弹窗，调用业务 API 后刷新并反馈结果。
关键约束：按钮可见性不是授权；业务校验仍由服务端执行。
依赖与引用：Docs/规范/前端规范.md；Docs/API/API文档.md；Docs/项目记录/功能实现状态.md
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-09
修改标记：ZY-ERP-20261207-复用默认分类类型首次设置及会话暂缓；ZY-ERP-20261209-业务新增表单键盘录入；组织树加载排查
本次业务选择器统一：JY（Codex 辅助），2026-12-09；测试与范围见 Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
最近测试时间：2026-12-09
测试人员：JY；AI辅助执行：Codex
测试状态：前端构建、模拟接口组件及无头浏览器组织树测试通过；真实员工会话和业务验收待完成
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261209-组织树加载排查.md；Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
-->
<script setup lang="ts">
import '../assets/standard-list-fill.css'
import StandardStatusAction from '../components/StandardStatusAction.vue'
import { confirmStatusChange } from '../utils/statusConfirmation'
import BrandSelect from '../components/BrandSelect.vue'
import ColumnResizeGuide from '../components/ColumnResizeGuide.vue'
import { useColumnResizeGuide } from '../composables/useColumnResizeGuide'
import { useSavedRowAfterModalClose, useSavedRowHighlight } from '../composables/useSavedRowHighlight'
import { useBrandOptions } from '../utils/brands'

// 新增模式下提供可发现的键盘录入提示。
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
/** 客户档案列表，保留统一列设置、拖拽与弹窗样式。
 * 主档、多个联系人及地址通过后端事务统一保存，通用标签使用 TagSelect 组件。
 */
import { ref, onMounted, onDeactivated, onBeforeUnmount, computed, nextTick, watch } from 'vue'
import DefaultCategorySetup from '../components/DefaultCategorySetup.vue'
import { PlusOutlined, SearchOutlined } from '@ant-design/icons-vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import api from '../api'
import { can } from '../utils/perms'
import TagSelect from '../components/TagSelect.vue'
import StandardPicker from '../components/StandardPicker.vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import CountryRegionSelect from '../components/CountryRegionSelect.vue'
import AdministrativeRegionSelect from '../components/AdministrativeRegionSelect.vue'
import { getTagOptions } from '../api/tag'

// ===== 列表 =====
const rows = ref<any[]>([])
const listRoot = ref<HTMLElement>()
const { guide, startGuide, updateGuide, endGuide } = useColumnResizeGuide()
const { highlightSavedRow, savedRowClass } = useSavedRowHighlight(listRoot)
const rowClassName = (row: { id: string|number }) => savedRowClass(row.id)
const total = ref(0)
const loading = ref(false)
const treeCollapsed = ref(false)
type CustomerCategory = { id: string; name: string; schemeId: string; schemeName: string; parentId?: string; selectable: boolean }
type CategoryNode = { title: string; key: string; value: string; disabled?: boolean; children?: CategoryNode[] }
const categoryRows = ref<CustomerCategory[]>([])
const categoryFilter = ref<string>()
const schemeFilter = ref<string>()
const defaultScheme = ref<string>()
const categoryConfigured = ref<boolean | null>(null)
const categoryConfigUnavailable = ref(false)
const categoryScopeRestricted = ref(false)
const pageNum = ref(1)
const pageSize = ref(20)
const keyword = ref('')
const selectedRowKeys = ref<number[]>([])
type CustomerDetail = { contacts?: any[]; addresses?: any[] }
const customerDetailCache = ref<Record<string, CustomerDetail>>({})
const customerDetailLoading = ref<Record<string, boolean>>({})
const customerDetailErrors = ref<Record<string, string>>({})
const categorySchemes = computed(() => Array.from(new Map(categoryRows.value.filter(row => row.selectable)
  .map(row => [row.schemeId, { value: row.schemeId, label: row.schemeName }])).values())
  .filter(scheme => !defaultScheme.value || scheme.value === defaultScheme.value))
function categoryNodes(rows: CustomerCategory[], forForm = false): CategoryNode[] {
  const index = new Map(rows.map(row => [row.id, {
    key: row.id, value: row.id, title: row.name, disabled: forForm && !row.selectable, children: []
  } as CategoryNode]))
  const roots: CategoryNode[] = []
  for (const row of rows) {
    const node = index.get(row.id)!
    const parent = row.parentId ? index.get(row.parentId) : undefined
    if (parent) parent.children!.push(node)
    else roots.push(node)
  }
  return roots
}
const categoryTree = computed(() => [
  { title: '全部客户', key: 'all' },
  // 分类节点只使用分类管理返回的数据；“全部客户”作为列表筛选入口。
  ...categoryNodes(categoryRows.value.filter(row => {
    const activeScheme = defaultScheme.value || schemeFilter.value
    return !activeScheme || row.schemeId === activeScheme
  }))
])
const categoryFormTree = computed(() => {
  const nodes = categorySchemes.value.filter(scheme => !defaultScheme.value || scheme.value === defaultScheme.value).map(scheme => ({
  key: 'scheme-' + scheme.value, value: 'scheme-' + scheme.value, title: scheme.label, disabled: true,
  children: categoryNodes(categoryRows.value.filter(row => row.schemeId === scheme.value), true)
  }))
  const selected = form.value.categoryId
  if (selected && !categoryRows.value.some(row => row.id === selected && (!defaultScheme.value || row.schemeId === defaultScheme.value))) {
    nodes.push({ key: selected, value: selected, title: form.value.categoryName || '原分类', disabled: true, children: [] })
  }
  return nodes
})
async function loadCustomerCategories(initial = false) {
  try {
    const response: any = await api.get('/system/customer/category-options')
    if (response.code !== 200) throw new Error(response.msg)
    categoryRows.value = response.data.rows || []
    categoryScopeRestricted.value = !!response.data.restricted
    categoryConfigured.value = response.data.configured
    const configured = String(response.data.defaultSchemeId || '')
    defaultScheme.value = configured || undefined
    categoryConfigUnavailable.value = !!configured && !categorySchemes.value.some(item => item.value === configured)
    if (initial) schemeFilter.value = defaultScheme.value
  } catch { categoryRows.value = []; categoryConfigUnavailable.value = true; message.error('客户分类加载失败') }
}
async function applyCategorySetup() {
  await loadCustomerCategories(true)
  categoryFilter.value = undefined
  onSearch()
}
async function loadList() {
  loading.value = true
  try {
    const res: any = await api.get('/system/customer/list', {
      params: { pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value, status: statusFilter.value, salesId: salesFilter.value, tagId: tagFilter.value, categoryId: categoryFilter.value, schemeId: categoryFilter.value ? undefined : schemeFilter.value },
    })
    if (res.code === 200) {
      rows.value = res.data.rows || []
      total.value = res.data.total || 0
      void scheduleAutoFit()
    } else message.error(res.msg || '加载失败')
  } catch (e: any) {
    message.error(e?.response?.data?.msg || '加载失败')
  } finally { loading.value = false }
}

function onPageChange(p: number, ps: number) {
  if (p !== pageNum.value) selectedRowKeys.value = []   // 换页清空选择
  pageNum.value = p; pageSize.value = ps
  loadList()
}
function showTotalText(t: number) { return `共 ${t} 条` }
function onSearch() { pageNum.value = 1; selectedRowKeys.value = []; loadList() }
function resetFilters() { keyword.value = ''; statusFilter.value = undefined; salesFilter.value = undefined; tagFilter.value = undefined; categoryFilter.value = undefined; schemeFilter.value = defaultScheme.value; onSearch() }
function resetCategoryTree() { categoryFilter.value = undefined; schemeFilter.value = defaultScheme.value; onSearch() }
function selectCustomerCategory(keys: (string | number)[]) {
  if (!keys.length) return
  categoryFilter.value = keys[0] === 'all' ? undefined : String(keys[0])
  if (keys[0] === 'all' && !defaultScheme.value) schemeFilter.value = undefined
  onSearch()
}
/** 联系人和地址按需读取客户详情，复用后端联系方式脱敏和权限判断。 / Load child records on demand through the permission-aware customer detail endpoint. */
async function loadCustomerDetail(record: any) {
  const id = String(record.id)
  if (customerDetailCache.value[id] || customerDetailLoading.value[id]) return
  customerDetailLoading.value[id] = true
  delete customerDetailErrors.value[id]
  try {
    const response: any = await api.get('/system/customer/' + id)
    if (response.code !== 200) throw new Error(response.msg || '客户详情加载失败')
    customerDetailCache.value[id] = response.data || {}
  } catch (error: any) {
    customerDetailErrors.value[id] = error?.response?.data?.msg || error?.message || '客户详情加载失败'
  } finally {
    customerDetailLoading.value[id] = false
  }
}
function openCustomerDetail(open: boolean, record: any) { if (open) void loadCustomerDetail(record) }
function customerDetail(record: any) { return customerDetailCache.value[String(record.id)] }
function customerContacts(record: any) { return customerDetail(record)?.contacts || [] }
function customerAddresses(record: any) { return customerDetail(record)?.addresses || [] }
function customerContactSummary(record: any) { const detail = customerDetail(record); return detail ? `${detail.contacts?.length || 0} 位联系人` : '查看联系人' }
function customerAddressSummary(record: any) { const detail = customerDetail(record); return detail ? `${detail.addresses?.length || 0} 个地址` : '查看地址' }
const batchStatusOpen = ref(false)
const batchStatusTarget = ref<string>()
const batchStatusLoading = ref(false)
/** 只处理当前页选中且状态需要改变的客户；已是目标状态的记录不重复请求。 */
async function batchStatus() {
  if (batchStatusLoading.value) return
  const target = batchStatusTarget.value
  if (target !== '0' && target !== '1') { message.warning('请选择启用或停用'); return }
  const selected = new Set(selectedRowKeys.value.map(Number))
  const chosen = rows.value.filter(row => selected.has(Number(row.id)))
  const changed = chosen.filter(row => row.status !== target)
  const skipped = chosen.length - changed.length
  if (!chosen.length) { message.warning('请先选择客户'); return }
  if (!changed.length) {
    batchStatusOpen.value = false
    message.info(`所选 ${skipped} 条客户已是目标状态，无需修改`)
    return
  }
  batchStatusLoading.value = true
  try {
    // 接口可能返回业务失败，也可能网络异常；逐条统计，避免部分失败时误报全部成功。
    const results = await Promise.allSettled(changed.map(async row => {
      const res: any = await api.put(`/system/customer/${row.id}/status`, { status: target })
      if (res.code !== 200) throw new Error(res.msg || '操作失败')
      return Number(row.id)
    }))
    const failed = changed.filter((_, index) => results[index].status === 'rejected')
    const succeeded = changed.length - failed.length
    selectedRowKeys.value = failed.map(row => Number(row.id))
    batchStatusOpen.value = false
    await loadList()
    const text = `成功 ${succeeded} 条，跳过 ${skipped} 条，失败 ${failed.length} 条`
    if (failed.length) message.warning(text + '；失败的客户仍保持选中，请检查后重试')
    else message.success(text)
  } finally { batchStatusLoading.value = false }
}
/** 导出当前筛选结果中已加载记录，采用 BOM CSV 兼容 Excel。 */
async function exportRows() {
  let exportRows: any[]
  try {
    const res: any = await api.get('/system/customer/export', { params: { pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value, status: statusFilter.value, salesId: salesFilter.value, tagId: tagFilter.value, categoryId: categoryFilter.value, schemeId: categoryFilter.value ? undefined : schemeFilter.value } })
    if (res.code !== 200) throw new Error(res.msg || '导出失败')
    exportRows = res.data.rows || []
  } catch (error: any) { message.error(error?.response?.data?.msg || error?.message || '导出失败'); return }
  const quote = (v: unknown) => `"${String(v ?? '').replaceAll('"', '""')}"`
  const fields = [['客户编号','customer_code'],['客户名称','customer_name'],['客户简称','customer_short_name'],['经营品牌','brand_names'],['统一社会信用代码','unified_social_credit_code'],['国家/地区','country_display'],['业务员','sales_name'],['状态','status']]
  const csv = [fields.map(x => quote(x[0])).join(','), ...exportRows.map(row => fields.map(([,key]) => quote(key === 'status' ? (row.status === '0' ? '启用' : '停用') : row[key])).join(','))].join('\r\n')
  const url = URL.createObjectURL(new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8' }))
  const link = document.createElement('a'); link.href = url; link.download = '客户档案.csv'; link.click(); URL.revokeObjectURL(url)
}

// ===== 列设置（colState：显隐+顺序+宽度，localStorage 按用户） =====
const ALL_COLUMNS = [
  { title: '客户编号', dataIndex: 'customer_code', key: 'customer_code' },
  { title: '客户名称', dataIndex: 'customer_name', key: 'customer_name' },
  { title: '客户简称', dataIndex: 'customer_short_name', key: 'customer_short_name' },
  { title: '经营品牌', dataIndex: 'brand_names', key: 'brand_names' },
  { title: '统一社会信用代码', dataIndex: 'unified_social_credit_code', key: 'unified_social_credit_code' },
  { title: '国家/地区', dataIndex: 'country_display', key: 'country_region' },
  { title: '联系人', key: 'contacts', width: 132 },
  { title: '地址', key: 'addresses', width: 132 },
  { title: '业务员', dataIndex: 'sales_name', key: 'sales_name' },
  { title: '状态', dataIndex: 'status', key: 'status' },
]
type ColState = { key: string; visible: boolean; width?: number }
const colState = ref<ColState[]>([])
const colSetOpen = ref(false)
// 仅用户拖动列宽后保存固定宽度；自动计算结果不写入个人设置。
const manualWidths = ref(false)
let widthObserver: ResizeObserver | undefined
const colStoreKey = computed(() => `customer_list:${localStorage.getItem('userId') || 'anon'}`)
const opsWidth = ref(Number(localStorage.getItem(`${colStoreKey.value}:ops_w`)) || 140)  // 操作列宽可拖拽并持久化
function loadColState() {
  manualWidths.value = localStorage.getItem(`${colStoreKey.value}:manual_widths`) === '1'
  try {
    const raw = localStorage.getItem(colStoreKey.value)
    if (raw) {
      const saved: ColState[] = JSON.parse(raw)
      const curKeys = new Set(ALL_COLUMNS.map(c => c.key))
      const ordered: ColState[] = []
      for (const item of saved) if (curKeys.has(item.key)) { ordered.push(manualWidths.value ? item : { key: item.key, visible: item.visible }); curKeys.delete(item.key) }
      for (const c of ALL_COLUMNS) if (curKeys.has(c.key)) ordered.push({ key: c.key, visible: true })
      colState.value = ordered
      return
    }
  } catch { /* ignore */ }
  colState.value = ALL_COLUMNS.map(c => ({ key: c.key, visible: true }))
}
function saveColState() { try { localStorage.setItem(colStoreKey.value, JSON.stringify(manualWidths.value ? colState.value : colState.value.map(({ key, visible }) => ({ key, visible })))) } catch { /* ignore */ } }
function toggleCol(key: string) { const s = colState.value.find(c => c.key === key); if (s) { s.visible = !s.visible; saveColState(); void scheduleAutoFit() } }
function showAllCols() {
  colState.value = ALL_COLUMNS.map(c => ({ key: c.key, visible: true }))
  manualWidths.value = false
  try { localStorage.removeItem(`${colStoreKey.value}:manual_widths`); localStorage.removeItem(`${colStoreKey.value}:ops_w`) } catch { /* ignore */ }
  saveColState()
  void scheduleAutoFit()
}
/**
 * 自动列宽根据表头文字及容器宽度计算，窄屏不足时允许横向滚动。
 * 自动计算不持久化；手动拖动后才记录个人列宽。
 */
async function scheduleAutoFit() {
  await nextTick()
  if (!manualWidths.value) await autoFitCols(false)
}
async function autoFitCols(resetManual = true) {
  if (resetManual) {
    manualWidths.value = false
    try { localStorage.removeItem(`${colStoreKey.value}:manual_widths`); localStorage.removeItem(`${colStoreKey.value}:ops_w`) } catch { /* ignore */ }
  }
  const body = document.querySelector<HTMLElement>('.customer-table .ant-table-body')
  const container = document.querySelector<HTMLElement>('.customer-table .ant-table-container')
  const available = Math.max(0, (body?.clientWidth || container?.clientWidth || 0) - 2)
  if (!available) return
  const operation = 120
  const widths = new Map<string, number>()
  let required = 48 + 64 + operation
  for (const col of colState.value) {
    const title = ALL_COLUMNS.find(item => item.key === col.key)?.title || col.key
    const preferred = ALL_COLUMNS.find(item => item.key === col.key)?.width || 0
    const min = Math.max(90, preferred, Array.from(String(title)).length * 16 + 48)
    widths.set(col.key, min)
    if (col.visible) required += min
  }
  const visible = colState.value.filter(col => col.visible)
  const extra = visible.length ? Math.max(0, Math.floor((available - required) / visible.length)) : 0
  for (const col of colState.value) col.width = (widths.get(col.key) || 90) + (col.visible ? extra : 0)
  opsWidth.value = operation
  if (resetManual) saveColState()
}

function colTitle(key: string) { return ALL_COLUMNS.find(c => c.key === key)?.title || key }
function moveCol(index: number, dir: -1 | 1) {
  const arr = colState.value
  const j = index + dir
  if (j < 0 || j >= arr.length) return
  ;[arr[index], arr[j]] = [arr[j], arr[index]]
  saveColState()
}

// 按 colState 顺序+显隐生成列（操作列固定最后；customHeaderCell 绑拖拽）
const columns = computed(() => {
  // 序号列不参与列宽拖拽，避免与固定列分界和阴影重叠。
  const idx = { title: '序号', key: 'index', width: 64, align: 'center' as const, fixed: 'left' as const,
    customHeaderCell: () => ({ class: 'zy-th-noresize' }) }  // 序号列：固定最左、不可隐藏、不进 colState
  const ops = { title: '操作', key: 'ops', width: opsWidth.value, fixed: 'right' as const,
    customHeaderCell: () => ({ class: 'ops-th', onMousedown: (e: MouseEvent) => onHeaderMouseDown('ops', e), onClick: onHeaderClick }) }
  const list = colState.value
    .filter(c => c.visible)
    .map(c => ({ ...ALL_COLUMNS.find(a => a.key === c.key)!, ...(c.width != null ? { width: c.width } : {}), customHeaderCell: () => ({ onMousedown: (e: MouseEvent) => onHeaderMouseDown(c.key, e), onClick: onHeaderClick }) }))
    .filter(Boolean)
  return [idx, ...list, ops]
})

const scrollWidth = computed(() => 48 + 64 + opsWidth.value + colState.value.filter(c => c.visible).reduce((sum, c) => sum + (c.width || 120), 0))

// ===== 列宽拖拽（原生表头 + customHeaderCell，标准件勿改） =====
let suppressHeaderClickUntil = 0
let stopHeaderResize: (() => void) | undefined
function onColResize(key: string, w: number) {
  manualWidths.value = true
  try { localStorage.setItem(`${colStoreKey.value}:manual_widths`, '1') } catch { /* ignore */ }
  if (key === 'ops') { saveColState(); opsWidth.value = Math.max(120, Math.round(w)); try { localStorage.setItem(`${colStoreKey.value}:ops_w`, String(opsWidth.value)) } catch { /* ignore */ } return }
  const s = colState.value.find(c => c.key === key)
  if (s) { s.width = Math.max(60, Math.round(w)); saveColState() }
}
function onHeaderMouseDown(key: string, e: MouseEvent) {
  if (e.button !== 0 || key === 'index') return
  const th = e.currentTarget as HTMLTableCellElement
  const rect = th.getBoundingClientRect()
  const nextIsOps = !!th.nextElementSibling?.classList.contains('ops-th')
  const atOpsLeft = key === 'ops' && e.clientX <= rect.left + 16
  const atOpsRight = key === 'ops' && e.clientX >= rect.right - 16
  const atPrevRightOfOps = nextIsOps && e.clientX >= rect.right - 16
  if (atOpsLeft || atOpsRight || atPrevRightOfOps) {
    // 操作列：本列左/右缘、以及前驱列的右缘交界线，都归操作列（从左缘拖时宽度反向）
    const fromLeft = atOpsLeft || atPrevRightOfOps
    const startX = e.clientX
    const startW = opsWidth.value
    const onMove = (ev: MouseEvent) => {
      onColResize('ops', fromLeft ? startW - (ev.clientX - startX) : startW + (ev.clientX - startX))
      updateGuide(opsWidth.value)
    }
    stopHeaderResize?.()
    const guideHeader = atPrevRightOfOps ? th.nextElementSibling as HTMLElement : th
    startGuide(guideHeader,listRoot.value,startW,fromLeft)
    const onUp = () => {
      stopHeaderResize = undefined
      document.removeEventListener('mousemove', onMove)
      document.removeEventListener('mouseup', onUp)
      endGuide()
      document.body.style.cursor = ''
      suppressHeaderClickUntil = Date.now() + 300
    }
    stopHeaderResize = onUp
    document.addEventListener('mousemove', onMove)
    document.addEventListener('mouseup', onUp)
    document.body.style.cursor = 'col-resize'
    e.preventDefault()
    e.stopPropagation()
    return
  }
  if (key === 'ops') return
  if (e.clientX < rect.right - 14) return
  const startX2 = e.clientX
  const startW2 = rect.width
  const onMove2 = (ev: MouseEvent) => {
    onColResize(key, startW2 + (ev.clientX - startX2))
    updateGuide(colState.value.find(column => column.key === key)?.width ?? startW2)
  }
  stopHeaderResize?.()
  startGuide(th,listRoot.value,startW2)
  const onUp2 = () => {
    stopHeaderResize = undefined
    document.removeEventListener('mousemove', onMove2)
    document.removeEventListener('mouseup', onUp2)
    endGuide()
    document.body.style.cursor = ''
    suppressHeaderClickUntil = Date.now() + 300
  }
  stopHeaderResize = onUp2
  document.addEventListener('mousemove', onMove2)
  document.addEventListener('mouseup', onUp2)
  document.body.style.cursor = 'col-resize'
  e.preventDefault()
  e.stopPropagation()
}
function onHeaderClick(e: MouseEvent) {
  if (Date.now() < suppressHeaderClickUntil) { e.preventDefault(); e.stopPropagation() }
}

// ===== 客户档案新增/编辑弹窗 =====
const showDlg = ref(false)
const saveFeedback = useSavedRowAfterModalClose(highlightSavedRow, () => showDlg.value)
const isEdit = ref(false)
const viewOnly = ref(false)
const saving = ref(false)
// 同名提醒未关闭时不能重复打开提醒或绕过确认。
const duplicateConfirmOpen = ref(false)
const formRef = ref()

/** 客户表单复用标准弹窗；多联系人、多地址随主档统一保存。 */
const statusFilter = ref<string>()
const salesFilter = ref<string>()
const tagFilter = ref<string>()
const salesOptions = ref<any[]>([])
const orgNodes = ref<any[]>([])
const canViewOrg = computed(() => can('system:org:list'))
const salesLoading = ref(false)
const orgLoading = ref(false)
const salesLoadError = ref('')
const orgLoadError = ref('')
let salesRequest: Promise<void> | undefined
let orgRequest: Promise<void> | undefined
let orgRequestVersion = 0
const tagOptions = ref<any[]>([])
/** 国家/地区编码统一来自基础资料；客户所在地区与地址所在地区分别选择。 */
const countryOptions = ref<{ country_code: string; name_zh: string; name_en: string; status: string }[]>([])
/** 有标准编码时展示基础资料的当前名称，未匹配的历史值继续原样显示。 */
function countryDisplay(code: unknown, legacy: unknown) { return countryOptions.value.find(item => item.country_code === code)?.name_zh || String(legacy || '') }
const postFilter = ref<string>()
const groupFilter = ref<string>()
const posts = computed(() => [...new Set(salesOptions.value.flatMap(p => String(p.posts || '').split('、')).filter(Boolean))].map(v => ({ label: v, value: v })))
const groups = computed(() => [...new Map(salesOptions.value.filter(p => p.group_id).map(p => [String(p.group_id), { label: String(p.group_name || '未命名小组'), value: String(p.group_id) }])).values()])
type PickerOrg = { orgId: string; orgName: string; parentId?: string; children: PickerOrg[] }
/**
 * 构建人员选择器左侧组织树。
 * 有组织查看权限时，使用组织接口返回的父子关系；否则仅用客户模块允许查看的
 * 业务员选项拼出所属组织和小组，不额外请求或暴露完整组织档案。
 * 接口返回的 ID 统一按字符串比较，避免后续数值转换造成长整型精度损失。
 */
const salesTree = computed<PickerOrg[]>(() => {
  const map = new Map<string, PickerOrg>()
  for (const n of orgNodes.value) { const id = String(n.orgId); map.set(id, { orgId: id, orgName: String(n.orgName || '未命名组织'), parentId: String(n.parentId || ''), children: [] }) }
  for (const p of salesOptions.value) {
    const orgId = String(p.org_id || '__unassigned__')
    if (!map.has(orgId)) map.set(orgId, { orgId, orgName: p.org_name || '未分配组织', children: [] })
    if (p.group_id && !map.has(String(p.group_id))) map.set(String(p.group_id), { orgId: String(p.group_id), orgName: p.group_name || '未命名小组', parentId: orgId, children: [] })
  }
  const roots: PickerOrg[] = []
  for (const node of map.values()) { const parent = node.parentId && map.get(node.parentId); if (parent && parent !== node) parent.children.push(node); else roots.push(node) }
  return roots
})
/** 人员可同时属于行政组织和生产小组；保留两条 ID 路径，任一路径命中树筛选即可。 */
const salesPickerItems = computed(() => {
  const nameCounts = new Map<string, number>(), identityCounts = new Map<string, number>()
  const identity = (person: any) => [person.label, person.org_name, person.group_name, person.posts].map(value => String(value || '')).join('\u0000')
  for (const person of salesOptions.value) {
    nameCounts.set(String(person.label), (nameCounts.get(String(person.label)) || 0) + 1)
    identityCounts.set(identity(person), (identityCounts.get(identity(person)) || 0) + 1)
  }
  return salesOptions.value.map(p => {
    // 同名时用接口已有的组织和岗位区分；完全相同时再显示接口已有的人员标识，不转换长整型 ID。
    const duplicateName = (nameCounts.get(String(p.label)) || 0) > 1
    const duplicateIdentity = (identityCounts.get(identity(p)) || 0) > 1
    const label = duplicateName ? [p.label, p.org_name, p.group_name, p.posts, duplicateIdentity ? `人员标识 ${p.value}` : ''].filter(Boolean).join(' · ') : String(p.label)
    return { id:String(p.value), name:duplicateIdentity ? `${p.label}（标识 ${p.value}）` : String(p.label), selectedLabel:label, orgId:String(p.group_id || p.org_id || '__unassigned__'), orgIds:[p.org_id, p.group_id].filter(Boolean).map(String).concat(!p.org_id && !p.group_id ? ['__unassigned__'] : []), orgName:p.org_name || '—', groupName:p.group_name || '—', posts:p.posts || '—', searchText:[p.label,p.org_name,p.group_name,p.posts].filter(Boolean).join(' ') }
  })
})
const salesPickerColumns = [{ title: '姓名', dataIndex: 'name', key: 'name' }, { title: '组织', dataIndex: 'orgName', key: 'orgName' }, { title: '小组', dataIndex: 'groupName', key: 'groupName' }, { title: '岗位', dataIndex: 'posts', key: 'posts' }]
const salesPickerOpen = ref(false)
const salesSelection = ref<string[]>([])
const selectedSalesName = computed(() => salesPickerItems.value.find(p => p.id === form.value.sales_representative_id)?.selectedLabel || (form.value.sales_representative_id ? '当前人员不可用，请重新选择' : ''))
/** 岗位和小组只是查找条件，不要求人员必须属于某个预置的业务员岗位。 */
function salesItemFilter(item: { id: string }) {
  const person = salesOptions.value.find(p => String(p.value) === item.id)
  return !!person && (!postFilter.value || String(person.posts || '').split('、').includes(postFilter.value)) && (!groupFilter.value || String(person.group_id || '') === groupFilter.value)
}
/** 每次打开清空临时筛选，并带入当前已选人员；取消选择器不会修改主表单。 */
function openSalesPicker() {
  postFilter.value = undefined; groupFilter.value = undefined
  salesSelection.value = form.value.sales_representative_id ? [form.value.sales_representative_id] : []
  salesPickerOpen.value = true
  // 首屏尚在加载时复用请求；再次打开时刷新选项，不重置客户表单。
  void loadSalesReferences()
}
/** 选择器确认后保存人员 ID，而不是姓名，并即时清除必填项的旧错误提示。 */
function selectSales(ids: string[]) { form.value.sales_representative_id = ids[0]; formRef.value?.validateFields(['sales_representative_id']).catch(() => {}) }
const { brandOptions, loadBrandOptions } = useBrandOptions()
const emptyForm = () => ({ brandIds: [] as string[], id: null as number | null, categoryId: undefined as string | undefined, categoryName: '', customer_code: '', customer_name: '', customer_short_name: '', unified_social_credit_code: '', country_region: '', country_region_code: undefined as string | undefined, sales_representative_id: undefined as string | undefined, remark: '', status: '0', contacts: [] as any[], addresses: [] as any[], tagOptions: [] as { label: string; value: string; disabled?: boolean }[], tagIds: [] as string[] })
const form = ref(emptyForm())
// 记录打开时的完整主档与子项快照，仅用于判断取消时是否需要提醒；不会发送到后端。
const initialForm = ref('')
const rules: any = { customer_name: [{ required: true, message: '请输入客户名称' }], sales_representative_id: [{ required: true, message: '请选择业务员' }] }
async function openAdd() { void loadBrandOptions(); await loadCustomerCategories(); viewOnly.value = false; isEdit.value = false; form.value = emptyForm(); initialForm.value = JSON.stringify(form.value); showDlg.value = true }
async function openEdit(row: any) {
  void loadBrandOptions()
  try { await loadCustomerCategories(); const res: any = await api.get('/system/customer/' + row.id); if (res.code !== 200) return message.error(res.msg); customerDetailCache.value[String(row.id)] = res.data || {}; viewOnly.value = !can('system:customer:edit'); isEdit.value = true; form.value = { ...emptyForm(), ...res.data, categoryId: res.data.categoryId || undefined, sales_representative_id: String(res.data.sales_representative_id) }; initialForm.value = JSON.stringify(form.value); showDlg.value = true }
  catch (e: any) { message.error(e?.response?.data?.msg || '详情加载失败') }
}
/** 客户弹窗只在用户确认后丢弃尚未提交的主档与子项。 */
function closeCustomer() {
  if (saving.value) return
  if (JSON.stringify(form.value) === initialForm.value) { showDlg.value = false; return }
  Modal.confirm({ title: '放弃未保存的修改？', content: '关闭后，客户档案的本次修改不会保存。', okText: '放弃修改', cancelText: '继续编辑', onOk: () => { showDlg.value = false } })
}

// 联系人与地址共用当前编辑下标；子弹窗互斥，null 表示新增，数字表示编辑现有行。
// 修改先写入子弹窗草稿，点击确定才写回主表单；主表单保存时才通过接口提交数据库。
const contactVisible = ref(false)
const addressVisible = ref(false)
const childIndex = ref<number | null>(null)
const childSnapshot = ref('') // 打开子弹窗时的草稿快照，用于关闭时判断是否存在未保存输入。
const contactSource = ref<number>()
const blankContact = () => ({ contact_name: '', contact_title: '', phone_number: '', email: '', contact_role: '', is_primary: false })
const blankAddress = () => ({ address_type: '', recipient_name: '', recipient_phone: '', country_region: '', country_region_code: undefined as string | undefined, administrative_region_id: undefined as string | undefined, administrative_region_path: '', province: '', city: '', district: '', address_line: '', postal_code: '', is_default: false })
const contactDraft = ref(blankContact())
const addressDraft = ref(blankAddress())
const contactColumns = [{ title: '姓名', dataIndex: 'contact_name', key: 'contact_name' }, { title: '职务', dataIndex: 'contact_title', key: 'contact_title' }, { title: '电话', dataIndex: 'phone_number', key: 'phone_number' }, { title: '邮箱', dataIndex: 'email', key: 'email' }, { title: '默认', key: 'default', width: 70 }, { title: '操作', key: 'action', width: 110 }]
const addressColumns = [{ title: '用途', dataIndex: 'address_type', key: 'address_type' }, { title: '收件人', dataIndex: 'recipient_name', key: 'recipient_name' }, { title: '电话', dataIndex: 'recipient_phone', key: 'recipient_phone' }, { title: '详细地址', key: 'address' }, { title: '默认', key: 'default', width: 70 }, { title: '操作', key: 'action', width: 110 }]
/** 编辑时复制原有字段而非引用表格行，避免在子弹窗中输入就提前改变主表单。 */
function openContact(index?: number) { childIndex.value = index ?? null; contactDraft.value = { ...blankContact(), ...(index === undefined ? {} : form.value.contacts[index]) }; childSnapshot.value = JSON.stringify(contactDraft.value); contactVisible.value = true }
function openAddress(index?: number) { childIndex.value = index ?? null; contactSource.value = undefined; addressDraft.value = { ...blankAddress(), ...(index === undefined ? {} : form.value.addresses[index]) }; childSnapshot.value = JSON.stringify(addressDraft.value); addressVisible.value = true }
/** 地址可从客户联系人带出姓名与电话，带出后仍允许修改。 */
function fillRecipient(value: unknown) { if (value === undefined || value === null) return; const contact = form.value.contacts[Number(value)]; if (contact) { addressDraft.value.recipient_name = contact.contact_name || ''; addressDraft.value.recipient_phone = contact.phone_number || '' } }
/** 子弹窗取消时只放弃当前子项草稿，不影响此前已确认的其他联系人、地址或客户信息。 */
function closeChild(kind: 'contact' | 'address') {
  const close = () => { if (kind === 'contact') contactVisible.value = false; else addressVisible.value = false }
  const draft = kind === 'contact' ? contactDraft.value : addressDraft.value
  if (JSON.stringify(draft) === childSnapshot.value) { close(); return }
  Modal.confirm({ title: '放弃未保存的修改？', okText: '放弃修改', cancelText: '继续编辑', onOk: close })
}
/**
 * 联系人姓名和电话为当前接口约定的必填项。
 * 选为默认时先取消其他联系人的默认标记，保证一个客户最多一个默认联系人；
 * 此处只更新主表单草稿，后端仍会在事务中再次校验和保存。
 */
function saveContact() {
  const c = { ...contactDraft.value, contact_name: String(contactDraft.value.contact_name || '').trim(), phone_number: String(contactDraft.value.phone_number || '').trim() }
  if (!c.contact_name || !c.phone_number) { message.warning('请填写联系人姓名和联系电话'); return }
  if (c.is_primary) form.value.contacts.forEach(item => { item.is_primary = false })
  if (childIndex.value === null) form.value.contacts.push(c); else form.value.contacts.splice(childIndex.value, 1, c)
  contactVisible.value = false
}
/**
 * 地址用途和详细地址必填；用途包含“样衣”时还需收件人和电话，与后端校验保持一致。
 * 仅取消相同用途的其他默认地址，不影响办公联系、样衣收件等不同用途的默认项。
 */
function saveAddress() {
  const a = { ...addressDraft.value, address_type: String(addressDraft.value.address_type || '').trim(), address_line: String(addressDraft.value.address_line || '').trim() }
  // 明确选择行政区后清除旧测试地址的省市区文本，避免重复或冲突。
  if (a.administrative_region_id) { a.province=''; a.city=''; a.district='' }
  if (!a.address_type || !a.address_line) { message.warning('请填写地址用途和详细地址'); return }
  if (a.address_type.includes('样衣') && (!String(a.recipient_name || '').trim() || !String(a.recipient_phone || '').trim())) { message.warning('样衣收件地址须填写收件人和电话'); return }
  if (a.is_default) form.value.addresses.forEach(item => { if (String(item.address_type || '').trim() === a.address_type) item.is_default = false })
  if (childIndex.value === null) form.value.addresses.push(a); else form.value.addresses.splice(childIndex.value, 1, a)
  addressVisible.value = false
}
/**
 * 先校验主表单，再调用同名检查；同名仅提醒，用户确认后仍可继续保存。
 * saving 在异步检查及实际保存期间阻止重复提交；接口失败时保留草稿并提示错误。
 * 客户编号由数据库生成，前端显示但不参与编号生成或修改。
 */
async function save() {
  if (saving.value || duplicateConfirmOpen.value) return
  saving.value = true
  let duplicate: any
  try {
    await formRef.value?.validate()
    duplicate = await api.get('/system/customer/duplicates', { params: { name: form.value.customer_name, id: form.value.id || 0 } })
    if (duplicate.code !== 200) throw new Error(duplicate.msg || '同名检查失败')
  } catch (e: any) {
    const name = e?.errorFields?.[0]?.name
    if (name) formRef.value?.scrollToField(name)
    else message.error(e?.response?.data?.msg || e.message || '保存前检查失败')
    return
  } finally { saving.value = false }
  if (Number(duplicate.data) > 0) {
    duplicateConfirmOpen.value = true
    // 同名确认框也会挡住列表，需等它完全退场后再显示保存反馈。
    let resolveConfirmClose: () => void = () => {}
    const confirmClosed = new Promise<void>(resolve => { resolveConfirmClose = resolve })
    Modal.confirm({
      title: '存在同名客户', content: '已有同名客户，是否仍然保存？',
      afterClose: resolveConfirmClose,
      // 保存失败时确认框仍可重试；取消或成功后才解锁。
      onOk: async () => { await persist(confirmClosed); duplicateConfirmOpen.value = false },
      onCancel: () => { duplicateConfirmOpen.value = false },
    })
    return
  }
  try { await persist() } catch { /* persist 已显示错误，保持弹窗供修改 */ }
}
/** 主档、联系人、地址及标签一次提交给后端事务；成功后刷新列表和可选标签。 */
async function persist(confirmClosed?: Promise<void>) {
  if (saving.value) return
  saving.value = true
  try {
    const res: any = isEdit.value ? await api.put('/system/customer/' + form.value.id, form.value) : await api.post('/system/customer', form.value)
    if (res.code !== 200) throw new Error(res.msg || '保存失败')
    if (form.value.id) delete customerDetailCache.value[String(form.value.id)]
    message.success('保存成功')
    const refreshed = loadList()
    saveFeedback.queueSavedRow(res.data ?? form.value.id, Promise.all([refreshed, confirmClosed]))
    showDlg.value = false
    await refreshed
    await loadOptions()
  } catch (e: any) { message.error(e?.response?.data?.msg || e.message || '保存失败'); throw e } finally { saving.value = false }
}
/** 停用只改变档案可选状态，不删除记录，不改变历史订单和样衣。 */
function changeCustomerStatus(row: any) {
  const next = row.status === '0' ? '1' : '0'
  return confirmStatusChange({ title: next === '1' ? '停用客户' : '启用客户', content: next === '1' ? '历史及进行中业务不受影响，停用后不能新建引用。' : '确认启用该客户？', onOk: async () => { const res: any = await api.put('/system/customer/' + row.id + '/status', { status: next }); if (res.code !== 200) throw new Error(res.msg); await loadList() } })
}
/** 删除客户须由服务端检查业务引用，联系人和地址会随未引用的客户一起删除。 */
function deleteCustomer(row: any) {
  Modal.confirm({
    title: '删除客户档案',
    content: `确定删除“${row.customer_name}”及其联系人、地址？已被业务引用的客户不能删除，可改为停用。`,
    okText: '删除', okType: 'danger', cancelText: '取消',
    onOk: async () => {
      const res: any = await api.delete('/system/customer/' + row.id)
      if (res.code !== 200) { message.error(res.msg || '删除失败'); throw new Error(res.msg || '删除失败') }
      message.success('删除成功')
      selectedRowKeys.value = selectedRowKeys.value.filter(id => id !== Number(row.id))
      await loadList()
    },
  })
}
/** 业务员和组织分别加载；任一资料失败或缓慢都不会阻塞另一项。 */
function loadSalesPeople(): Promise<void> {
  if (salesRequest) return salesRequest
  salesLoading.value = true; salesLoadError.value = ''
  const task = (async () => {
    try {
      const response: any = await api.get('/system/customer/sales-options')
      if (response.code !== 200 || !Array.isArray(response.data)) throw new Error('业务员加载失败')
      salesOptions.value = response.data
    } catch { salesLoadError.value = '业务员加载失败' }
    finally { salesLoading.value = false }
  })()
  salesRequest = task
  void task.finally(() => { if (salesRequest === task) salesRequest = undefined })
  return task
}

/** 只有具备组织目录权限才读取完整树；失败时保留业务员所属组织并提示重试。 */
function loadSalesOrgs(): Promise<void> {
  if (!canViewOrg.value) return Promise.resolve()
  if (orgRequest) return orgRequest
  const version = ++orgRequestVersion
  orgLoading.value = true; orgLoadError.value = ''
  const task = (async () => {
    try {
      const response: any = await api.get('/system/org/list')
      if (response.code !== 200 || !Array.isArray(response.data)) throw new Error('组织架构加载失败')
      if (version === orgRequestVersion && canViewOrg.value) orgNodes.value = response.data
    } catch {
      if (version === orgRequestVersion && canViewOrg.value) orgLoadError.value = '完整组织架构加载失败，可重试'
    } finally { if (version === orgRequestVersion) orgLoading.value = false }
  })()
  orgRequest = task
  void task.finally(() => { if (orgRequest === task) orgRequest = undefined })
  return task
}
function loadSalesReferences(): Promise<void> {
  return Promise.all([loadSalesPeople(), loadSalesOrgs()]).then(() => undefined)
}
// 权限撤销后立即丢弃目录及在途旧响应；仍可按客户接口允许的业务员归属组织筛选。
watch(canViewOrg, allowed => {
  if (allowed) void loadSalesOrgs()
  else { orgRequestVersion++; orgRequest = undefined; orgLoading.value = false; orgLoadError.value = ''; orgNodes.value = [] }
})

/** 标签、地区及组织选项互不依赖；失败不会覆盖其他请求已返回的结果。 */
async function loadOptions() {
  await Promise.all([
    loadSalesReferences(),
    (async () => {
      try {
        const response: any = await getTagOptions('customer_master')
        if (response.code !== 200 || !Array.isArray(response.data)) throw new Error()
        tagOptions.value = response.data.map((t: any) => ({ label: t.tagName, value: String(t.tagId) }))
      } catch { message.error('客户标签加载失败，请稍后重试') }
    })(),
    (async () => {
      try {
        const response: any = await api.get('/system/country-region/options')
        if (response.code !== 200 || !Array.isArray(response.data)) throw new Error()
        countryOptions.value = response.data
      } catch { message.error('国家/地区资料加载失败，请稍后重试') }
    })(),
  ])
}

// 前端过滤示例（若后端已支持 keyword 过滤，可直接用 rows）
const filteredRows = computed(() => rows.value)

onMounted(async () => {
  // 分类初始化可能需要等待，不应阻塞业务员和组织树的首屏加载。
  void loadOptions()
  await loadCustomerCategories(true)
  loadColState()
  loadList()
  void scheduleAutoFit()
  widthObserver = new ResizeObserver(() => { void scheduleAutoFit() })
  nextTick(() => {
    const area = document.querySelector<HTMLElement>('.customer-table .ant-table-container')
    if (area) widthObserver?.observe(area)
  })
})
onDeactivated(() => stopHeaderResize?.())
onBeforeUnmount(() => { stopHeaderResize?.(); widthObserver?.disconnect() })
watch(treeCollapsed, () => { void scheduleAutoFit() })
</script>

<template>
  <div class="customer-page">
    <DefaultCategorySetup feature="customer" :configured="categoryConfigured" :categories="categoryRows" @saved="applyCategorySetup" />
    <StandardListLayout v-model:collapsed="treeCollapsed">
    <template #filters>
    <!-- A. 筛选栏：左筛选 + 查询/重置，右操作 -->
    <div class="customer-filter filter-bar">
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" placeholder="搜索编号/名称/简称" allow-clear style="width:200px" @press-enter="onSearch">
        <template #prefix><SearchOutlined style="color:#86909C" /></template>
      </a-input></label>
      <label class="zy-filter-field"><span>状态</span><a-select v-model:value="statusFilter" placeholder="状态" allow-clear style="width:110px" :options="[{label:'启用',value:'0'},{label:'停用',value:'1'}]" /></label>
      <label class="zy-filter-field"><span>业务员</span><a-select v-model:value="salesFilter" :options="salesOptions" show-search option-filter-prop="label" placeholder="业务员" allow-clear style="width:160px" /></label>
      <label class="zy-filter-field"><span>客户标签</span><a-select v-model:value="tagFilter" :options="tagOptions" placeholder="客户标签" allow-clear style="width:160px" /></label>
    </div>

    </template>
    <template #actions>
    <div class="filter-bar customer-actions">
      <a-button v-if="can('system:customer:add')" type="primary" @click="openAdd"><PlusOutlined />新增</a-button>
      <a-button type="primary" @click="onSearch">查询</a-button>
      <a-button @click="resetFilters">重置</a-button>
      <span class="filter-spacer"></span>
      <a-button v-if="can('system:customer:edit')" :disabled="!selectedRowKeys.length" :loading="batchStatusOpen || batchStatusLoading" @click="batchStatusTarget = undefined; batchStatusOpen = true">批量启停{{ selectedRowKeys.length ? `（${selectedRowKeys.length}）` : '' }}</a-button>
      <a-button v-if="can('system:customer:export')" @click="exportRows">↓ 导出</a-button>
      <a-dropdown v-model:open="colSetOpen" :trigger="['click']">
        <a-button>⚙ 列设置</a-button>
        <template #overlay>
          <a-card class="col-set-panel" :body-style="{ padding: '8px 4px' }">
            <div v-for="(c, i) in colState" :key="c.key" class="col-set-item">
              <a-checkbox :checked="c.visible" @change="toggleCol(c.key)">{{ colTitle(c.key) }}</a-checkbox>
              <span class="col-move">
                <a-button type="text" size="small" :disabled="i === 0" @click="moveCol(i, -1)">↑</a-button>
                <a-button type="text" size="small" :disabled="i === colState.length - 1" @click="moveCol(i, 1)">↓</a-button>
              </span>
            </div>
            <a-divider style="margin: 6px 0" />
            <div class="col-set-foot">
              <a size="small" @click="showAllCols">恢复默认</a>
              <a-button type="primary" size="small" @click="colSetOpen = false">完成</a-button>
            </div>
          </a-card>
        </template>
      </a-dropdown>
    </div>

    </template>
    <template #sidebar>
      <div class="tree-head">
        <span class="tree-title">客户分类</span>
        <a v-if="categoryFilter || schemeFilter" class="tree-clear" @click="resetCategoryTree">重置</a>
      </div>
      <div class="tree-body">
        <a-alert v-if="categoryScopeRestricted" type="info" show-icon message="列表仅显示人员分类权限内的客户；未分类客户和无权分类不会显示。预期客户未出现时，请检查人员分类权限。" style="margin-bottom:8px" />
        <a-alert v-if="categoryConfigUnavailable" type="warning" show-icon message="客户默认分类类型不可用或无权查看，请检查系统参数和分类权限。" />
        <a-select v-model:value="schemeFilter" :options="categorySchemes" :allow-clear="!defaultScheme" placeholder="全部分类类型" style="width:100%;margin-bottom:8px" @change="categoryFilter = undefined; onSearch()" />
        <a-tree :tree-data="categoryTree" :selected-keys="[categoryFilter || 'all']" block-node @select="selectCustomerCategory" />
      </div>
    </template>
    <div ref="listRoot" class="customer-list">
    <ColumnResizeGuide :guide="guide" />
    <a-table
      :columns="columns"
      :data-source="filteredRows"
      :loading="loading"
      :pagination="false"
      table-layout="fixed"
      :scroll="{ x: scrollWidth, y: 'calc(100vh - 360px)' }"
      :row-selection="{ selectedRowKeys, onChange: (keys: (string|number)[]) => selectedRowKeys = keys.map(Number) }"
      row-key="id"
      :row-class-name="rowClassName"
      size="middle"
      class="customer-table"
    >
      <template #bodyCell="{ column, record, index }">
        <!-- 序号列（标准件：固定最左、页内从 1 连续编号） -->
        <template v-if="column.key === 'index'">
          {{ (pageNum - 1) * pageSize + index + 1 }}
        </template>

        <template v-else-if="column.key === 'contacts'">
          <a-popover title="客户联系人" :trigger="['hover', 'focus', 'click']" @openChange="open => openCustomerDetail(open, record)">
            <template #content>
              <a-spin v-if="customerDetailLoading[String(record.id)]" size="small" />
              <div v-else-if="customerDetailErrors[String(record.id)]" class="customer-detail-error">
                {{ customerDetailErrors[String(record.id)] }}
                <a-button type="link" size="small" @click="loadCustomerDetail(record)">重试</a-button>
              </div>
              <a-empty v-else-if="!customerContacts(record).length" description="未维护联系人" />
              <div v-else class="customer-detail-list">
                <div v-for="(contact, contactIndex) in customerContacts(record)" :key="contact.contact_id || contactIndex" class="customer-detail-item">
                  <div class="customer-detail-heading"><strong>{{ contact.contact_name || '未命名联系人' }}</strong><a-tag v-if="contact.is_primary" color="blue">默认</a-tag></div>
                  <div v-if="contact.contact_title || contact.contact_role" class="customer-detail-meta">{{ [contact.contact_title, contact.contact_role].filter(Boolean).join(' · ') }}</div>
                  <div class="customer-detail-meta">电话：{{ contact.phone_number || '—' }}　邮箱：{{ contact.email || '—' }}</div>
                </div>
              </div>
            </template>
            <button type="button" class="customer-detail-trigger">{{ customerContactSummary(record) }}</button>
          </a-popover>
        </template>
        <template v-else-if="column.key === 'addresses'">
          <a-popover title="客户地址" :trigger="['hover', 'focus', 'click']" @openChange="open => openCustomerDetail(open, record)">
            <template #content>
              <a-spin v-if="customerDetailLoading[String(record.id)]" size="small" />
              <div v-else-if="customerDetailErrors[String(record.id)]" class="customer-detail-error">
                {{ customerDetailErrors[String(record.id)] }}
                <a-button type="link" size="small" @click="loadCustomerDetail(record)">重试</a-button>
              </div>
              <a-empty v-else-if="!customerAddresses(record).length" description="未维护地址" />
              <div v-else class="customer-detail-list">
                <div v-for="(address, addressIndex) in customerAddresses(record)" :key="address.address_id || addressIndex" class="customer-detail-item">
                  <div class="customer-detail-heading"><strong>{{ address.address_type || '未命名地址' }}</strong><a-tag v-if="address.is_default" color="blue">默认</a-tag></div>
                  <div class="customer-detail-meta">{{ [address.recipient_name, address.recipient_phone].filter(Boolean).join(' · ') || '未填写收件人' }}</div>
                  <div class="customer-detail-meta">{{ [countryDisplay(address.country_region_code, address.country_region), address.administrative_region_path || [address.province, address.city, address.district].filter(Boolean).join(' '), address.address_line, address.postal_code].filter(Boolean).join(' ') || '未填写地址' }}</div>
                </div>
              </div>
            </template>
            <button type="button" class="customer-detail-trigger">{{ customerAddressSummary(record) }}</button>
          </a-popover>
        </template>
        <template v-else-if="column.key === 'status'">
          <StandardStatusAction :checked="record.status === '0'" :disabled="!can('system:customer:edit')" :change-status="() => changeCustomerStatus(record)" />
        </template>
        <template v-else-if="column.key === 'ops'">
          <div class="ops-btns">
            <a-button v-if="!can('system:customer:edit')" size="small" @click="openEdit(record)">查看</a-button><a-button v-if="can('system:customer:edit')" type="primary" size="small" @click="openEdit(record)">编辑</a-button>
            <a-button v-if="can('system:customer:remove')" danger size="small" @click="deleteCustomer(record)">删除</a-button>
          </div>
        </template>
      </template>
    </a-table>
      <div class="customer-table-footer"><strong>合计（筛选结果）　{{ total }} 条</strong><a-pagination :current="pageNum" :page-size="pageSize" :total="total" show-size-changer show-quick-jumper :show-total="showTotalText" @change="onPageChange" /></div>
    </div>
    </StandardListLayout>

    <a-modal :open="batchStatusOpen" title="批量启停客户" :mask-closable="false" :confirm-loading="batchStatusLoading" ok-text="确认" cancel-text="取消" @ok="batchStatus" @cancel="batchStatusOpen = false">
      <p>已选择 {{ selectedRowKeys.length }} 条客户，请选择目标状态。已是目标状态的客户将自动跳过。</p>
      <a-radio-group v-model:value="batchStatusTarget" :disabled="batchStatusLoading">
        <a-radio value="0">启用</a-radio>
        <a-radio value="1">停用</a-radio>
      </a-radio-group>
    </a-modal>

    <!-- 客户主档与子项在主弹窗内统一保存；子弹窗确认后仅写回本地草稿。 -->
    <a-modal :open="showDlg" :after-close="saveFeedback.highlightAfterClose" :mask-closable="false" :keyboard="false" :title="viewOnly ? '查看客户档案' : isEdit ? '编辑客户档案' : '新增客户档案'" :width="'min(960px, calc(100vw - 32px))'" :body-style="{ maxHeight: '65vh', overflowY: 'auto', overflowX: 'hidden' }" :confirm-loading="saving" ok-text="保存" cancel-text="取消" :footer="viewOnly ? null : undefined" @ok="save" @cancel="closeCustomer">
      <a-form ref="formRef" :model="form" :rules="rules" layout="vertical" :disabled="viewOnly" v-business-form-keyboard="{ enabled: showDlg && !isEdit && !viewOnly && !saving && !duplicateConfirmOpen && can('system:customer:add'), submit: save }"><StandardFormKeyboardHint v-if="showDlg && !isEdit && !viewOnly && !saving && !duplicateConfirmOpen && can('system:customer:add')" action="保存" />
        <section class="customer-form-section">
          <h3>基本信息</h3>
          <a-row :gutter="16">
            <a-col :xs="24" :sm="12"><a-form-item label="客户名称" name="customer_name"><a-input v-model:value="form.customer_name" :maxlength="200" placeholder="请输入客户名称" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="经营品牌"><BrandSelect :value="form.brandIds" :options="brandOptions" multiple :disabled="viewOnly" placeholder="可多选经营品牌"
              @update:value="value => form.brandIds = Array.isArray(value) ? value : []" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="客户简称"><a-input v-model:value="form.customer_short_name" :maxlength="100" placeholder="可不填" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="客户编号"><a-input :value="form.customer_code" disabled placeholder="保存时自动生成" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="统一社会信用代码"><a-input v-model:value="form.unified_social_credit_code" :maxlength="18" placeholder="境外客户可不填" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="客户所在国家/地区"><span v-if="viewOnly">{{ countryDisplay(form.country_region_code, form.country_region) || '—' }}</span><CountryRegionSelect v-else v-model="form.country_region_code" :options="countryOptions" :legacy-name="form.country_region" @change="value => form.country_region = value?.name_zh || ''" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="客户分类"><a-tree-select v-model:value="form.categoryId" :tree-data="categoryFormTree" :disabled="viewOnly || categoryConfigUnavailable" allow-clear show-search tree-node-filter-prop="title" :placeholder="form.categoryName || '选择客户分类'" /><div v-if="categoryConfigUnavailable" style="color:#d46b08">默认客户分类类型不可用或无权访问，请检查参数和分类权限。</div></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="客户标签"><span v-if="viewOnly">{{ form.tagOptions?.map((item: any) => item.label).join('、') || '—' }}</span><TagSelect v-else v-model="form.tagIds" :selected-options="form.tagOptions" module-key="customer_master" module-name="客户档案" /></a-form-item></a-col>
            <a-col :xs="24" :sm="12"><a-form-item label="业务员" name="sales_representative_id"><span v-if="viewOnly">{{ selectedSalesName || '—' }}</span><a-input v-else :value="selectedSalesName" readonly placeholder="从人员信息中选择" @click="openSalesPicker"><template #suffix><a role="button" tabindex="0" data-form-entry @click.stop="openSalesPicker" @keydown.enter.prevent.stop="openSalesPicker" @keydown.space.prevent.stop="openSalesPicker">选择人员</a></template></a-input></a-form-item></a-col>
            <a-col :xs="24"><a-form-item label="备注"><a-textarea v-model:value="form.remark" :maxlength="2000" :rows="2" placeholder="可不填" /></a-form-item></a-col>
          </a-row>
        </section>
        <section class="customer-form-section">
          <h3>联系人 <a-button v-if="!viewOnly" size="small" @click="openContact()">＋添加联系人</a-button></h3>
          <a-table :columns="contactColumns" :data-source="form.contacts.map((item, index) => ({ ...item, _index: index }))" row-key="_index" size="small" :pagination="false" :scroll="{ x: 700 }">
            <template #emptyText>暂无联系人，可点击右上角添加</template>
            <template #bodyCell="{column,record}">
              <template v-if="column.key === 'default'"><a-tag v-if="record.is_primary" color="blue">默认</a-tag><span v-else>—</span></template>
              <template v-else-if="column.key === 'action' && !viewOnly"><a-button type="link" size="small" @click="openContact(record._index)">编辑</a-button><a-button type="link" danger size="small" @click="form.contacts.splice(record._index, 1)">移除</a-button></template>
            </template>
          </a-table>
        </section>
        <section class="customer-form-section">
          <h3>地址 <a-button v-if="!viewOnly" size="small" @click="openAddress()">＋添加地址</a-button></h3>
          <a-table :columns="addressColumns" :data-source="form.addresses.map((item, index) => ({ ...item, _index: index }))" row-key="_index" size="small" :pagination="false" :scroll="{ x: 700 }">
            <template #emptyText>暂无地址，可点击右上角添加</template>
            <template #bodyCell="{column,record}">
              <template v-if="column.key === 'address'">{{ [countryDisplay(record.country_region_code, record.country_region), record.administrative_region_path || [record.province, record.city, record.district].filter(Boolean).join(' '), record.address_line].filter(Boolean).join(' ') || '—' }}</template>
              <template v-else-if="column.key === 'default'"><a-tag v-if="record.is_default" color="blue">默认</a-tag><span v-else>—</span></template>
              <template v-else-if="column.key === 'action' && !viewOnly"><a-button type="link" size="small" @click="openAddress(record._index)">编辑</a-button><a-button type="link" danger size="small" @click="form.addresses.splice(record._index, 1)">移除</a-button></template>
            </template>
          </a-table>
        </section>
      </a-form>
    </a-modal>

    <StandardPicker v-model:open="salesPickerOpen" v-model="salesSelection" title="选择业务员" :tree="salesTree" :items="salesPickerItems" :columns="salesPickerColumns" :item-filter="salesItemFilter" :tree-loading="orgLoading || salesLoading" :tree-error="salesLoadError || orgLoadError" :items-loading="salesLoading" :confirm-disabled="salesLoading || !!salesLoadError" :table-scroll-x="520" :width="'min(920px, calc(100vw - 32px))'" search-placeholder="搜索姓名、组织、小组或岗位" description="选择负责该客户的人员，可通过组织、岗位和小组缩小范围。" row-select show-selected-filter @retry="loadSalesReferences" @confirm="selectSales">
      <template #filters><a-space wrap><label class="sales-picker-filter"><span>岗位</span><a-select v-model:value="postFilter" :options="posts" placeholder="全部岗位" allow-clear style="width:150px" /></label><label class="sales-picker-filter"><span>小组</span><a-select v-model:value="groupFilter" :options="groups" placeholder="全部小组" allow-clear style="width:150px" /></label></a-space></template>
    </StandardPicker>

    <a-modal :open="contactVisible" :title="childIndex === null ? '添加联系人' : '编辑联系人'" :mask-closable="false" :keyboard="false" width="640px" ok-text="确定" cancel-text="取消" @ok="saveContact" @cancel="closeChild('contact')">
      <a-form layout="vertical" v-business-form-keyboard="{ enabled: contactVisible && childIndex === null && !viewOnly && can(isEdit ? 'system:customer:edit' : 'system:customer:add'), submit: saveContact }"><StandardFormKeyboardHint v-if="contactVisible && childIndex === null && !viewOnly && can(isEdit ? 'system:customer:edit' : 'system:customer:add')" action="添加到草稿" /><a-row :gutter="16">
        <a-col :xs="24" :sm="12"><a-form-item label="联系人姓名" required><a-input v-model:value="contactDraft.contact_name" :maxlength="100" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="联系电话" required><a-input v-model:value="contactDraft.phone_number" :maxlength="100" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="职务"><a-input v-model:value="contactDraft.contact_title" :maxlength="100" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="邮箱"><a-input v-model:value="contactDraft.email" :maxlength="200" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="用途"><a-input v-model:value="contactDraft.contact_role" :maxlength="100" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="默认联系人"><a-switch v-model:checked="contactDraft.is_primary" checked-children="是" un-checked-children="否" /></a-form-item></a-col>
      </a-row></a-form>
    </a-modal>

    <a-modal :open="addressVisible" :title="childIndex === null ? '添加地址' : '编辑地址'" :mask-closable="false" :keyboard="false" width="760px" :body-style="{ maxHeight: '65vh', overflowY: 'auto', overflowX: 'hidden' }" ok-text="确定" cancel-text="取消" @ok="saveAddress" @cancel="closeChild('address')">
      <a-form layout="vertical" v-business-form-keyboard="{ enabled: addressVisible && childIndex === null && !viewOnly && can(isEdit ? 'system:customer:edit' : 'system:customer:add'), submit: saveAddress }"><StandardFormKeyboardHint v-if="addressVisible && childIndex === null && !viewOnly && can(isEdit ? 'system:customer:edit' : 'system:customer:add')" action="添加到草稿" /><a-row :gutter="16">
        <a-col :xs="24" :sm="12"><a-form-item label="地址用途" required><a-input v-model:value="addressDraft.address_type" :maxlength="100" placeholder="如：样衣收件、办公联系" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="从联系人带入（可选）"><a-select v-model:value="contactSource" :options="form.contacts.map((c, index) => ({ label: c.contact_name, value: index }))" allow-clear placeholder="选择已有联系人" @change="fillRecipient" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="收件人"><a-input v-model:value="addressDraft.recipient_name" :maxlength="100" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="收件电话"><a-input v-model:value="addressDraft.recipient_phone" :maxlength="100" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="地址所在国家/地区"><CountryRegionSelect v-model="addressDraft.country_region_code" :options="countryOptions" :legacy-name="addressDraft.country_region" @change="value => { addressDraft.country_region = value?.name_zh || ''; addressDraft.administrative_region_id=undefined; addressDraft.administrative_region_path='' }" /></a-form-item></a-col>
        <a-col :xs="24" :sm="12"><a-form-item label="行政区（可选）"><AdministrativeRegionSelect v-model="addressDraft.administrative_region_id" :country-code="addressDraft.country_region_code" @change="path => addressDraft.administrative_region_path=path" /></a-form-item></a-col>
        <a-col v-if="!addressDraft.administrative_region_id && [addressDraft.province,addressDraft.city,addressDraft.district].some(Boolean)" :xs="24"><a-alert type="info" show-icon :message="`原地址地区：${[addressDraft.province,addressDraft.city,addressDraft.district].filter(Boolean).join(' / ')}。选择行政区后将使用新选择。`" /></a-col>
        <a-col :xs="24" :sm="16"><a-form-item label="详细地址" required><a-input v-model:value="addressDraft.address_line" :maxlength="500" /></a-form-item></a-col>
        <a-col :xs="24" :sm="8"><a-form-item label="邮政编码"><a-input v-model:value="addressDraft.postal_code" :maxlength="30" /></a-form-item></a-col>
        <a-col :xs="24"><a-form-item label="默认地址（同用途最多一个）"><a-switch v-model:checked="addressDraft.is_default" checked-children="是" un-checked-children="否" /></a-form-item></a-col>
      </a-row></a-form>
    </a-modal>
  </div>
</template>

<style scoped>
.customer-page { height: 100%; min-height: 0; }
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; gap: 12px; flex-wrap: wrap; }
.head-left { display: flex; align-items: center; gap: 6px; }
.back { color: #4E5969; cursor: pointer; font-size: 18px; text-decoration: none; }
.back:hover { color: #1E5EFF; }
.head-title { font-size: 16px; font-weight: 600; color: #1D2129; }
.tree-head { display: flex; align-items: center; justify-content: space-between; padding: 10px 12px; border-bottom: 1px solid #F2F3F5; }
.tree-title { font-weight: 600; color: #1D2129; }
.tree-clear { color: #1E5EFF; cursor: pointer; font-size: 13px; }
.tree-body { flex: 1; overflow: auto; padding: 8px; font-size: 14px; }
.tree-node { display: inline-flex; align-items: center; gap: 6px; }
.tree-count { font-size: 11px; min-width: 16px; height: 16px; padding: 0 4px; border-radius: 8px; background: #E8F3FF; color: #1E5EFF; display: inline-flex; align-items: center; justify-content: center; }
.customer-list { height: 100%; box-sizing: border-box; min-width: 0; min-height: 0; display: flex; flex-direction: column; overflow: hidden; border-radius: 10px; background: #fff; }
/* 表头保留高度，表体填充剩余空间，分页留在底部。 */
.customer-list .customer-table { width: 100%; flex: 1; min-height: 0; }
.customer-table :deep(.ant-spin-nested-loading),
.customer-table :deep(.ant-spin-container),
.customer-table :deep(.ant-table),
.customer-table :deep(.ant-table-container) { height: 100%; min-height: 0; display: flex; flex-direction: column; }
.customer-table :deep(.ant-table-body) { flex: 1; min-height: 0; max-height: none !important; }
.customer-table :deep(.ant-table-body:has(.ant-table-placeholder) > table) { height: 100%; }
.customer-table-footer { flex: none; }
.customer-table-footer { display: flex; align-items: center; justify-content: space-between; min-height: 48px; padding: 8px 12px; border-top: 1px solid #F0F2F5; }
.customer-filter { margin-bottom: 8px; }
.sales-picker-filter { display:inline-flex; align-items:center; gap:6px; color:#52657c; white-space:nowrap; }
.customer-actions { margin-bottom: 12px; }
.customer-form-section { padding: 8px 0 16px; border-bottom: 1px solid #F0F2F5; }
.customer-form-section h3 { display: flex; align-items: center; justify-content: space-between; margin: 0 0 14px; color: #1D2129; font-size: 14px; font-weight: 600; }

.filter-bar { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; background: #fff; padding: 12px; border-radius: 10px; box-shadow: 0 2px 8px rgba(29,33,41,.06); margin-bottom: 12px; }
.filter-spacer { flex: 1 1 auto; min-width: 8px; }

.table-bar { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; }
.table-bar .total { font-size: 13px; color: #4E5969; }
.col-set-panel { width: 200px; border-radius: 8px; box-shadow: 0 6px 20px rgba(29,33,41,.12); }
.col-set-item { display: flex; align-items: center; justify-content: space-between; padding: 2px 8px; }
.col-move { display: inline-flex; }
.col-move .ant-btn { padding: 0 4px; height: 20px; line-height: 1; color: #86909C; }
.col-move .ant-btn:hover:not(:disabled) { color: #1E5EFF; }
.col-set-foot { display: flex; align-items: center; justify-content: space-between; padding: 4px 8px 0; }

.customer-table { width: 100%; background: #fff; border-radius: 10px; }   /* TODO 类名同步 */
.customer-table :deep(.ant-table) { font-size: 13px; }
.customer-table :deep(.ant-table-thead > tr > th) { background: #FAFBFD; }
.customer-table :deep(.ant-table-thead > tr > th),
.customer-table :deep(.ant-table-tbody > tr > td) { border-right: 1px solid #F0F2F5; }
.customer-table :deep(.ant-table-thead > tr > th:last-child),
.customer-table :deep(.ant-table-tbody > tr > td:last-child) { border-right: none; }
.customer-table :deep(.ant-table-tbody > tr:hover > td) { background: #F5F8FF; }
.customer-detail-trigger { display: inline-flex; align-items: center; padding: 2px 6px; border: 0; border-radius: 4px; color: #245ab0; background: #eef4ff; cursor: pointer; white-space: nowrap; }
.customer-detail-list { min-width: 220px; max-width: min(380px, 80vw); max-height: 320px; overflow: auto; overflow-wrap: anywhere; }
.customer-detail-item { padding: 7px 0; border-bottom: 1px solid #edf0f5; }
.customer-detail-item:last-child { border-bottom: 0; }
.customer-detail-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; color: #1d2129; }
.customer-detail-heading :deep(.ant-tag) { margin-inline-end: 0; }
.customer-detail-meta { margin-top: 4px; color: #566477; font-size: 12px; line-height: 1.55; }
.customer-detail-error { max-width: 320px; color: #d4380d; }

.ops-btns .ant-btn-sm { padding-inline: 5px; }
.ops-btns { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.ops-link { display: inline-flex; align-items: center; gap: 4px; margin-right: 10px; font-size: 13px; }
.danger-link { color: #F53F3F; }
.danger-link:hover { color: #cb2634; }
</style>

<!-- 非 scoped：列宽拖拽手柄（标准件勿改；scoped 匹配不到 h() 渲染元素） -->
<style>
.customer-table .ant-table-thead > tr > th { position: relative; }
.customer-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)::after { content: ''; position: absolute; right: -1px; top: 0; bottom: 0; width: 12px; cursor: col-resize; transition: background .12s; }
.customer-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):hover { border-right-color: #C9CDD4; }
.customer-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):active::after { background: rgba(30,94,255,.15); }
</style>
