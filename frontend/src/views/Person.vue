<!--
文件用途：提供织云 ERP 人员档案管理界面的查询、编辑、状态展示和用户操作界面。
文件版本：1.2.0
功能目的：提供织云 ERP 人员档案管理界面的查询、编辑、状态展示和用户操作界面。
设计思路：使用 Vue 3 响应式状态与项目公共布局；页面编排交互，服务端负责业务规则和最终授权。
实现方法：加载选项/列表，按当前状态驱动表单和弹窗，调用业务 API 后刷新并反馈结果。
关键约束：按钮可见性不是授权；业务校验仍由服务端执行。
依赖与引用：Docs/规范/前端规范.md；frontend/src/components/StandardSidebarToggle.vue；Docs/API/API文档.md；Docs/项目记录/功能实现状态.md
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-树侧栏折叠手柄；业务新增表单键盘录入；ZY-ERP-20261209-人员组织树初始化
最近测试时间：2026-12-09
测试责任人：JY；AI辅助执行：Codex
测试状态：前端构建及模拟接口组织树和键盘测试通过；真实浏览器和业务验收待完成
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261209-功能模板样式扩展.md；Docs/API/人员信息API.md；Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md；Docs/功能任务/ZY-ERP-20261209-人员组织树初始化.md
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
-->
<script setup lang="ts">
// 新增模式下提供可发现的键盘录入提示。
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import '../assets/standard-list-fill.css'
/**
 * 人员信息（人员模块）—— ant-design-vue 重构版：
 * - a-table：排序/筛选/列设置(显隐+顺序)/固定操作列/分页 全自带（替代手写 DataTable）
 * - a-form + a-modal：表单校验/分组布局
 * - a-input/a-select/a-date-picker/a-checkbox-group：控件统一
 * - message/Modal.confirm：全局反馈（替代手写 msg/confirm）
 * - 建人员=建登录账号（工号6位，可设置独立密码）
 * - 后端 orderBy 白名单：job_no/name/org/group/emp_status/card_no/hire_date
 */
import { h, ref, computed, onActivated, onMounted, watch, reactive, nextTick, onBeforeUnmount, useId } from 'vue'
import { useRoute } from 'vue-router'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import api from '../api'
import PersonCategoryScope from '../components/PersonCategoryScope.vue'
import PermissionGate from '../components/PermissionGate.vue'
import StandardSidebarToggle from '../components/StandardSidebarToggle.vue'
import { can } from '../utils/perms'
import { focusFirstFormEntry } from '../utils/formKeyboard'

const route = useRoute()
const personTreeId = useId()
const categoryScopePerson = ref<{ id: string; name: string }>()
// 人员页面操作按目录、增删改、导入导出及密码重置分别授权；按钮组件只负责展示，方法入口仍复核权限。
const canView = computed(() => can('system:person:list'))
// 组织树使用组织目录接口，人员列表权限不代表同时拥有组织查看权限。
const canViewOrg = computed(() => can('system:org:list'))
const canAdd = computed(() => can('system:person:add'))
const canEdit = computed(() => can('system:person:edit'))
const canRemove = computed(() => can('system:person:remove'))
const canImport = computed(() => can('system:person:import') && canAdd.value)
const canExport = computed(() => canView.value && can('system:person:export'))
const canResetPassword = computed(() => can('system:person:resetPwd'))
const canViewSensitive = computed(() => can('system:person:sensitiveView'))
const canEditSensitive = computed(() => can('system:person:sensitiveEdit'))
const detailVisible = ref(false)
const detailData = ref<Record<string, any>>({})
const sensitiveDirty = new Set<string>()
const sensitiveExtensionFields = [
  'maritalStatus', 'certType', 'certNo', 'nation', 'birthDate', 'nativePlace', 'address',
  'certExpireDate', 'bankCardNo', 'hasSocial', 'socialAmount', 'socialSubsidy',
  'hasCommercial', 'commercialType', 'socialCheckDate',
]
const sensitiveDetailFields = new Set([
  'phone_number', 'email', 'marital_status', 'cert_type', 'cert_no', 'nation', 'birth_date',
  'native_place', 'address', 'cert_expire_date', 'bank_card_no', 'has_social', 'social_amount',
  'social_subsidy', 'has_commercial', 'commercial_type', 'social_check_date',
])
function markSensitiveDirty(field: string) { sensitiveDirty.add(field) }
function detailValue(field: string) {
  if (detailData.value.sensitiveFieldsMasked && sensitiveDetailFields.has(field)) return '***'
  const value = detailData.value[field]
  return value === undefined || value === null || value === '' ? '—' : value
}

// ===== 列表 =====
const rows = ref<any[]>([])
const total = ref(0)
const loading = ref(false)
const pageNum = ref(1)
const pageSize = ref(20)

// 筛选
const keyword = ref('')
// ===== 左侧组织树（点节点筛该节点及下级人员，双线：部门/小组归属都算） =====
const selectedOrgId = ref<string | null>(null)
const treeCollapsed = ref(false)
const orgCounts = ref<Record<string, number>>({})
// 类型 tag 配色（与组织架构页一致：小组绿/科室蓝/部门灰）
function typeColorOf(t: string) { return t === '小组' ? 'green' : t === '科室' ? 'blue' : 'default' }

function buildOrgTree(list: any[]): any[] {
  const map: Record<string, any> = {}
  // 后端安全范围内的 ID 可能为数字，也可能为字符串；树和筛选统一使用字符串键。
  for (const n of list) map[String(n.orgId)] = { ...n, orgId: String(n.orgId), children: [] }
  const roots: any[] = []
  for (const n of list) {
    const node = map[String(n.orgId)]
    const pid = n.parentId
    if (pid && pid !== 0 && pid !== '0' && map[String(pid)]) map[String(pid)].children.push(node)
    else roots.push(node)
  }
  return roots
}

async function loadOrgCounts() {
  if (!canView.value) { orgCounts.value = {}; return }
  try {
    const res: any = await api.get('/system/person/org-counts')
    if (res.code === 200) orgCounts.value = res.data || {}
  } catch { /* ignore */ }
}

function onTreeSelect(keys: any[]) {
  const id = keys?.length ? String(keys[0]) : null
  selectedOrgId.value = id
  orgId.value = id ?? undefined
  pageNum.value = 1
  loadList()
}

const empStatus = ref<string | undefined>()
const orgId = ref<string | undefined>()

// 筛选栏"部门"下拉变化 → 树高亮同步
watch(orgId, (v) => { selectedOrgId.value = v ? String(v) : null })
const gender = ref<string | undefined>()
const postsFilter = ref('')
const rolesFilter = ref('')
const orderBy = ref('')   // 字段:asc|desc
const showDeleted = ref(false)   // 查看已删除人员（可恢复）
const includeSystem = ref(false) // 含系统账号（默认隐藏内置超管 admin）

// 状态颜色
const statusColor: Record<string, string> = { 试用: 'orange', 在职: 'green', 离职: 'red', 长假: 'blue' }

// 表格列（a-table）：sortable → 后端 orderBy；fixed 操作列
// 列不设固定 width，让表格自适应撑满容器；用户拖拽改宽后由 colState.width 覆盖
const ALL_COLUMNS = [
  { title: '工号', dataIndex: 'job_no', key: 'job_no', sorter: true },
  { title: '姓名', dataIndex: 'name', key: 'name', sorter: true },
  { title: '性别', dataIndex: 'gender', key: 'gender' },
  { title: '手机号', dataIndex: 'phone_masked', key: 'phone_masked' },
  { title: '钉钉号', dataIndex: 'dingtalk_account', key: 'dingtalk_account' },
  { title: '部门', dataIndex: 'org_name', key: 'org_name', sorter: true },
  { title: '岗位', dataIndex: 'posts', key: 'posts', ellipsis: true },
  { title: '角色', dataIndex: 'roles', key: 'roles', ellipsis: true },
  { title: '业务职责', dataIndex: 'business_duties', key: 'business_duties', ellipsis: true },
  { title: '状态', dataIndex: 'emp_status', key: 'emp_status', sorter: true },
  { title: '员工卡', dataIndex: 'card_no', key: 'card_no', sorter: true },
]

// 列设置：显隐 + 顺序 + 列宽，按"列表页+用户"持久化（localStorage，key 带 userId）
type ColState = { key: string; visible: boolean; width?: number }
const colState = ref<ColState[]>([])
const colSetOpen = ref(false)
// 自动模式不持久化计算宽度，仅在用户拖动后记录个人列宽。
const manualWidths = ref(false)
let widthObserver: ResizeObserver | undefined   // 列设置下拉受控开关（操作期间保持打开）
const colStoreKey = computed(() => `person_list_v2:${localStorage.getItem('userId') || 'anon'}`)
const opsWidth = ref(Number(localStorage.getItem(`${colStoreKey.value}:ops_w`)) || 240)  // 操作列宽可拖拽并持久化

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
function toggleCol(key: string) {
  const s = colState.value.find(c => c.key === key)
  if (s) { s.visible = !s.visible; saveColState(); void scheduleAutoFit() }
}
function showAllCols() {
  colState.value = ALL_COLUMNS.map(c => ({ key: c.key, visible: true }))
  manualWidths.value = false
  try { localStorage.removeItem(`${colStoreKey.value}:manual_widths`); localStorage.removeItem(`${colStoreKey.value}:ops_w`) } catch { /* ignore */ }
  saveColState()
  void scheduleAutoFit()
}
/** 自动列宽按表头及可用空间分配，空间不足时保留横向滚动。 */
async function scheduleAutoFit() {
  await nextTick()
  if (manualWidths.value) return
  const body = document.querySelector<HTMLElement>('.person-table .ant-table-body')
  const container = document.querySelector<HTMLElement>('.person-table .ant-table-container')
  const available = Math.max(0, (body?.clientWidth || container?.clientWidth || 0) - 2)
  if (!available) return
  opsWidth.value = 240
  const visible = colState.value.filter(c => c.visible)
  let required = 48 + 64 + opsWidth.value
  for (const col of colState.value) {
    col.width = Math.max(90, Array.from(String(ALL_COLUMNS.find(c => c.key === col.key)?.title || col.key)).length * 16 + 48)
    if (col.visible) required += col.width
  }
  const extra = visible.length ? Math.max(0, Math.floor((available - required) / visible.length)) : 0
  for (const col of visible) col.width = (col.width || 90) + extra
}
onMounted(() => {
  void scheduleAutoFit()
  widthObserver = new ResizeObserver(() => { void scheduleAutoFit() })
  nextTick(() => {
    const container = document.querySelector<HTMLElement>('.person-table .ant-table-container')
    if (container) widthObserver?.observe(container)
  })
})
onBeforeUnmount(() => widthObserver?.disconnect())

function colTitle(key: string) { return ALL_COLUMNS.find(c => c.key === key)?.title || key }
// 列设置里上下移动排序（拖拽或按钮）
function moveCol(index: number, dir: -1 | 1) {
  const arr = colState.value
  const j = index + dir
  if (j < 0 || j >= arr.length) return
  ;[arr[index], arr[j]] = [arr[j], arr[index]]
  saveColState()
}
onMounted(loadColState)

// 列宽拖拽调整：改 colState 里对应列的 width 并持久化
function onColResize(key: string, w: number) {
  manualWidths.value = true
  try { localStorage.setItem(`${colStoreKey.value}:manual_widths`, '1') } catch { /* ignore */ }
  if (key === 'ops') { saveColState(); opsWidth.value = Math.max(120, Math.round(w)); try { localStorage.setItem(`${colStoreKey.value}:ops_w`, String(opsWidth.value)) } catch { /* ignore */ } return }
  const s = colState.value.find(c => c.key === key)
  if (s) { s.width = Math.max(60, Math.round(w)); saveColState() }
}

// 拖拽后短暂抑制 click（否则 mousedown→mouseup 后的 click 会触发 antd 排序，表格重排导致边框跳变）
let suppressHeaderClickUntil = 0

// 表头 mousedown：只在 th 右缘 14px 内才开始拖拽（否则让位给排序点击）
function onHeaderMouseDown(key: string, e: MouseEvent) {
  if (key === 'index') return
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
    const onMove = (ev: MouseEvent) => onColResize('ops', fromLeft ? startW - (ev.clientX - startX) : startW + (ev.clientX - startX))
    const onUp = () => {
      document.removeEventListener('mousemove', onMove)
      document.removeEventListener('mouseup', onUp)
      document.body.style.cursor = ''
      suppressHeaderClickUntil = Date.now() + 300
    }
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
  const onMove2 = (ev: MouseEvent) => onColResize(key, startW2 + (ev.clientX - startX2))
  const onUp2 = () => {
    document.removeEventListener('mousemove', onMove2)
    document.removeEventListener('mouseup', onUp2)
    document.body.style.cursor = ''
    suppressHeaderClickUntil = Date.now() + 300
  }
  document.addEventListener('mousemove', onMove2)
  document.addEventListener('mouseup', onUp2)
  document.body.style.cursor = 'col-resize'
  e.preventDefault()
  e.stopPropagation()
}
// 表头 click：刚拖拽过则吞掉，避免触发排序
function onHeaderClick(e: MouseEvent) {
  if (Date.now() < suppressHeaderClickUntil) { e.preventDefault(); e.stopPropagation() }
}

// 按 colState 顺序+显隐生成实际列（操作列固定最后、不可隐藏；应用自定义列宽）
// 每列加 customHeaderCell → 原生 th 绑 mousedown（右缘拖拽改宽），th 由 antd 布局保证与数据对齐
const autoScrollWidth = computed(() => 48 + 64 + opsWidth.value + colState.value.filter(c => c.visible).reduce((sum, c) => sum + (c.width || 120), 0))

const columns = computed(() => {
  // 序号列不参与列宽拖拽，避免与固定列分界和阴影重叠。
  const idx = { title: '序号', key: 'index', width: 64, align: 'center' as const, fixed: 'left' as const,
    customHeaderCell: () => ({ class: 'zy-th-noresize' }) }
  const ops = { title: '操作', key: 'ops', width: opsWidth.value, fixed: 'right' as const,
    customHeaderCell: () => ({ class: 'ops-th', onMousedown: (e: MouseEvent) => onHeaderMouseDown('ops', e), onClick: onHeaderClick }) }
  const list = colState.value
    .filter(c => c.visible)
    .map(c => {
      const base = ALL_COLUMNS.find(a => a.key === c.key)!
      return { ...base, ...(c.width != null ? { width: c.width } : {}), customHeaderCell: () => ({ onMousedown: (e: MouseEvent) => onHeaderMouseDown(c.key, e), onClick: onHeaderClick }) }
    })
    .filter(Boolean)
  return [idx, ...list, ops]
})

// 下拉数据
const orgs = ref<any[]>([])
const orgNodes = ref<any[]>([])   // 组织树（表单下拉数据源）
const orgLoading = ref(false)
const orgLoadError = ref('')
let orgLoadVersion = 0
let orgLoadPromise: Promise<void> | undefined
const posts = ref<any[]>([])
const roles = ref<any[]>([])
const businessDutyOptions = ref([
  { label: '业务员', value: 'SALES' }, { label: '跟单员', value: 'FOLLOWER' },
  { label: '采购员', value: 'PURCHASER' }, { label: '计划员', value: 'PLANNER' },
  { label: '仓管员', value: 'WAREHOUSE' }, { label: '质检员', value: 'QUALITY' },
])

// 所属部门树选：全部非小组节点（小组是末级不当下级部门）
// 组织节点全树可选（万物皆部门：人员可挂任意层级节点）
const orgOptions = computed(() => orgNodes.value)


// ===== 弹窗 =====
const activeTab = ref('base')   // 表单 Tab 分页（基本信息[含手机号/邮箱]/任职信息/合同薪酬/社保保险）
const showDlg = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()

const emptyForm = () => ({
  userId: null as string | null,
  jobNo: '', name: '', gender: '1', email: '', phoneNumber: '', orgId: undefined as string | undefined,
  status: '0', remark: '',
  password: '',
  postIds: [] as string[],
  roleIds: [] as string[],
  businessDuties: [] as string[],
  ext: {
    dingTalkAccount: '', maritalStatus: '', certType: '身份证', certNo: '', nation: '', education: '', birthDate: '',
    graduateSchool: '', nativePlace: '', address: '', certExpireDate: '',
    hireDate: '', empType: '正式', leaveDate: '', cardNo: '', empStatus: '试用',
    bankCardNo: '', signEntity: '', contractYears: undefined as number | undefined, contractStart: '', contractEnd: '',
    hasSocial: '0', socialAmount: undefined as number | undefined, socialSubsidy: undefined as number | undefined,
    hasCommercial: '0', commercialType: '', socialCheckDate: '',
    isDorm: '0',
  },
})
const form = ref(emptyForm())

onMounted(() => {
  const q = route.query.keyword
  if (typeof q === 'string' && q) keyword.value = q
  loadList(); loadOrgCounts()
  // 首次打开就读取左侧树，不能依赖用户打开新增或编辑弹窗。
  if (canView.value) void loadOrgOptions()
})

// 缓存标签重新激活时刷新组织，不重置当前筛选；首屏并发请求由同一 Promise 合并。
onActivated(() => { if (canView.value) void loadOrgOptions() })

// 组织目录授权变化时丢弃已加载数据和旧请求，避免展示已撤销的组织信息。
watch(canViewOrg, allowed => {
  if (!allowed) {
    orgLoadVersion++
    orgLoadPromise = undefined
    orgLoading.value = false
    orgLoadError.value = ''
    orgs.value = []; orgNodes.value = []
  } else if (canView.value) void loadOrgOptions()
})
// 权限异步就绪或重新授权后，人员目录可见时补上组织树加载。
watch(canView, allowed => { if (allowed) void loadOrgOptions() })

// 已在人员页时，从搜索再次跳入（query 变化）也重新定位
watch(() => route.query.keyword, (q) => {
  if (typeof q === 'string' && q && route.name === 'Person') {
    keyword.value = q
    pageNum.value = 1
    loadList()
  }
})

async function loadList() {
  // 没有目录查看权限时不发起列表请求，也不保留上次渲染的数据。
  if (!canView.value) { rows.value = []; total.value = 0; loading.value = false; return }
  loading.value = true
  try {
    const res: any = await api.get('/system/person/list', {
      params: {
        pageNum: pageNum.value, pageSize: pageSize.value,
        keyword: keyword.value, empStatus: empStatus.value ?? '',
        orgId: orgId.value ?? undefined, subtree: orgId.value ? '1' : undefined, gender: gender.value ?? '',
        posts: postsFilter.value, roles: rolesFilter.value, orderBy: orderBy.value,
        delFlag: showDeleted.value ? '1' : '0',
        includeSystem: includeSystem.value ? '1' : '0',
      },
    })
    if (res.code === 200) { rows.value = res.data.rows; total.value = res.data.total }
  } finally { loading.value = false }
}

// a-table 排序 → 后端 orderBy
function onTableChange(_pag: any, _filt: any, sorter: any) {
  if (sorter?.order) {
    const dir = sorter.order === 'descend' ? 'desc' : 'asc'
    orderBy.value = `${sorter.field}:${dir}`
  } else orderBy.value = ''
  loadList()
}

function onPageChange(p: number, ps: number) { pageNum.value = p; pageSize.value = ps; loadList() }

function showTotalText(t: number) { return `共 ${t} 条` }

// 导出 CSV
async function exportCsv() {
  if (!canExport.value) return
  try {
    const res: any = await api.get('/system/person/export', {
      params: {
        keyword: keyword.value, empStatus: empStatus.value ?? '',
        orgId: orgId.value ?? undefined, gender: gender.value ?? '',
        posts: postsFilter.value, roles: rolesFilter.value,
      },
    })
    if (res.code === 200) {
      const byteChars = atob(res.data.content)
      const bytes = new Uint8Array(byteChars.length)
      for (let i = 0; i < byteChars.length; i++) bytes[i] = byteChars.charCodeAt(i)
      const blob = new Blob([bytes], { type: 'text/csv;charset=utf-8' })
      const a = document.createElement('a')
      a.href = URL.createObjectURL(blob); a.download = res.data.fileName; a.click()
      URL.revokeObjectURL(a.href)
      message.success(`已导出 ${res.data.count} 条`)
    } else message.error(res.msg || '导出失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '导出失败') }
}

// 导入 CSV（前端解析，逐条新增）
function importFile(e: Event) {
  if (!canImport.value) return
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  const reader = new FileReader()
  reader.onload = async () => {
    const text = String(reader.result || '').replace(/^﻿/, '')
    const lines = text.split(/\r?\n/).filter(l => l.trim())
    if (lines.length < 2) { message.error('文件无数据'); input.value = ''; return }
    const header = lines[0].split(',').map(h => h.replace(/"/g, '').trim())
    const idx = (name: string) => header.indexOf(name)
    let ok = 0, fail = 0
    for (let i = 1; i < lines.length; i++) {
      const cols = lines[i].match(/("([^"]|"")*"|[^,]*)/g)?.filter((_, j) => j % 2 === 0).map(c => c.replace(/^"|"$/g, '').replace(/""/g, '"')) || []
      const jobNo = cols[idx('工号')]?.trim()
      const name = cols[idx('姓名')]?.trim()
      if (!jobNo || !name) { fail++; continue }
      try {
        const importRow: Record<string, any> = {
          jobNo, name,
          gender: cols[idx('性别')] === '男' ? '1' : '2',
          postIds: [], roleIds: [], businessDuties: (cols[idx('业务职责')] || '').split(/[、,，]/).map((name:string)=>businessDutyOptions.value.find(d=>d.label===name.trim())?.value).filter(Boolean),
          ext: { hireDate: new Date().toISOString().slice(0, 10), empStatus: cols[idx('状态')]?.trim() || '试用',
                 cardNo: cols[idx('员工卡')]?.trim() || '' },
        }
        // 导出中的手机号可能已经脱敏；无敏感编辑权时不把掩码字符串当作新手机号导入。
        const importedPhone = cols[idx('手机号')]?.trim() || ''
        // 导出记录可能因敏感查看权不足而包含星号掩码；掩码不能作为新员工手机号入库。
        if (canEditSensitive.value && importedPhone && !importedPhone.includes('*')) importRow.phoneNumber = importedPhone
        const res: any = await api.post('/system/person/import-row', importRow)
        if (res.code === 200) ok++; else fail++
      } catch { fail++ }
    }
    if (fail) message.warning(`导入完成：成功 ${ok} 条，失败 ${fail} 条`)
    else message.success(`导入完成：成功 ${ok} 条`)
    loadList()
  }
  reader.readAsText(file, 'utf-8')
  input.value = ''
}

/** 加载组织目录供左树、筛选和表单共用；失败显示重试，保留此前有效结果。 */
function loadOrgOptions(): Promise<void> {
  if (!canViewOrg.value) return Promise.resolve()
  if (orgLoadPromise) return orgLoadPromise
  const version = ++orgLoadVersion
  orgLoading.value = true
  orgLoadError.value = ''
  const task = (async () => {
    try {
      const result: any = await api.get('/system/org/list')
      if (result.code !== 200 || !Array.isArray(result.data)) throw new Error('组织目录读取失败')
      // 请求期间权限可能被撤销或已有更新的请求；过期结果不能覆盖当前界面。
      if (version !== orgLoadVersion || !canViewOrg.value) return
      orgs.value = flattenOrg(result.data)
      orgNodes.value = buildOrgTree(result.data)
    } catch {
      if (version === orgLoadVersion && canViewOrg.value) orgLoadError.value = '组织架构加载失败'
    } finally {
      if (version === orgLoadVersion) orgLoading.value = false
    }
  })()
  orgLoadPromise = task
  void task.finally(() => { if (orgLoadPromise === task) orgLoadPromise = undefined })
  return task
}

async function loadOptions() {
  const results = await Promise.allSettled([
      loadOrgOptions(),
      api.get('/system/post/list', { params: { pageNum: 1, pageSize: 100 } }),
      api.get('/system/role/list', { params: { pageNum: 1, pageSize: 100 } }),
      api.get('/system/person/business-duty-options'),
  ])
  const responseAt = (index: number) => results[index].status === 'fulfilled' ? results[index].value as any : {}
  const [p, r, duties] = [1, 2, 3].map(responseAt)
  try {
    if (p.code === 200) posts.value = p.data.rows || []
    if (r.code === 200) roles.value = r.data.rows || []
    if (duties.code === 200) businessDutyOptions.value = (duties.data || []).map((d:any) => ({ label: d.name, value: d.code }))
  } catch { /* ignore */ }
}

function flattenOrg(list: any[]): any[] {
  const out: any[] = []
  const walk = (arr: any[]) => arr.forEach(n => { out.push(n); if (n.children?.length) walk(n.children) })
  walk(list)
  return out
}

async function openAdd() {
  if (!canAdd.value) return
  await loadOptions()
  activeTab.value = 'base'
  sensitiveDirty.clear()
  isEdit.value = false; form.value = emptyForm(); showDlg.value = true }

async function openEdit(row: any) {
  if (!canEdit.value) return
  await loadOptions()
  activeTab.value = 'base'
  sensitiveDirty.clear()
  isEdit.value = true
  const res: any = await api.get(`/system/person/${row.user_id_text || row.user_id}`)
  if (res.code !== 200) { message.error('加载详情失败'); return }
  const d = res.data
  form.value = {
    // 雪花 ID 使用服务端返回的文本，避免 JavaScript 舍入主键。
    // Preserve the server’s text ID to avoid rounding a Snowflake ID in JavaScript.
    userId: String(row.user_id_text || row.user_id), jobNo: d.user_name, name: d.nick_name, gender: d.gender || '1',
    email: d.email || '', phoneNumber: d.phone_number || '', orgId: d.org_id ? String(d.org_id) : undefined,
    status: d.status || '0', remark: d.remark || '', password: '',
    postIds: (d.postIds || []).map(String), roleIds: (d.roleIds || []).map(String),
    businessDuties: (d.businessDuties || []).map(String),
    ext: {
      dingTalkAccount: d.dingtalk_account || '',
      // 编辑权不包含查看权：隐藏值初始化为空，字段只有被用户实际触碰后才会进入补丁请求。
      maritalStatus: canViewSensitive.value ? d.marital_status || '' : '',
      certType: canViewSensitive.value ? d.cert_type || '' : '',
      certNo: canViewSensitive.value ? d.cert_no || '' : '',
      nation: canViewSensitive.value ? d.nation || '' : '',
      education: d.education || '',
      birthDate: canViewSensitive.value ? dateOnly(d.birth_date) : '',
      graduateSchool: d.graduate_school || '',
      nativePlace: canViewSensitive.value ? d.native_place || '' : '',
      address: canViewSensitive.value ? d.address || '' : '',
      certExpireDate: canViewSensitive.value ? dateOnly(d.cert_expire_date) : '',
      hireDate: dateOnly(d.hire_date), empType: d.emp_type || '正式',
      leaveDate: dateOnly(d.leave_date), cardNo: d.card_no || '', empStatus: d.emp_status || '试用',
      bankCardNo: canViewSensitive.value ? d.bank_card_no || '' : '', signEntity: d.sign_entity || '',
      contractYears: d.contract_years ?? undefined, contractStart: dateOnly(d.contract_start), contractEnd: dateOnly(d.contract_end),
      hasSocial: canViewSensitive.value ? d.has_social ?? '0' : '',
      socialAmount: canViewSensitive.value ? d.social_amount ?? undefined : undefined,
      socialSubsidy: canViewSensitive.value ? d.social_subsidy ?? undefined : undefined,
      hasCommercial: canViewSensitive.value ? d.has_commercial ?? '0' : '',
      commercialType: canViewSensitive.value ? d.commercial_type || '' : '',
      socialCheckDate: canViewSensitive.value ? dateOnly(d.social_check_date) : '',
      isDorm: d.is_dorm || '0',
    },
  }
  showDlg.value = true
}

async function openView(row: any) {
  if (!canView.value) return
  try {
    const res: any = await api.get(`/system/person/${row.user_id_text || row.user_id}`)
    if (res.code !== 200 || !res.data) { message.error(res.msg || '加载详情失败'); return }
    detailData.value = res.data
    detailVisible.value = true
  } catch (e: any) { message.error(e?.response?.data?.msg || '加载详情失败') }
}

// 日期回显统一截取 yyyy-MM-dd（后端返回 ISO 带时间带时区，input[type=date] 不认）
const dateOnly = (v: any) => String(v || '').slice(0, 10)

// a-form 校验规则
// ===== 岗位/角色 勾选弹窗（替代多选下拉：支持模糊搜索；id 全 String 防 bigint 精度丢失） =====
const pickDlg = reactive({ open: false, kind: 'post' as 'post' | 'role', kw: '', tmp: [] as string[] })
const pickList = computed(() => (pickDlg.kind === 'post'
  ? posts.value
  : (roles.value as any[]).filter(r => String(r.roleKey) !== 'superadmin')) as any[])
const pickFiltered = computed(() => {
  const kw = pickDlg.kw.trim()
  if (!kw) return pickList.value
  return pickList.value.filter((o: any) => {
    const name = String(pickDlg.kind === 'post' ? o.postName : o.roleName)
    const code = String(pickDlg.kind === 'post' ? (o.postCode || '') : (o.roleKey || ''))
    return name.includes(kw) || code.toLowerCase().includes(kw.toLowerCase())
  })
})
const pickIdOf = (o: any) => String(pickDlg.kind === 'post' ? o.postId : o.roleId)
const pickNameOf = (o: any) => String(pickDlg.kind === 'post' ? o.postName : o.roleName)
function openPick(kind: 'post' | 'role') {
  pickDlg.kind = kind
  pickDlg.kw = ''
  pickDlg.tmp = [...(kind === 'post' ? form.value.postIds : form.value.roleIds)]
  pickDlg.open = true
}
function togglePick(id: string) {
  const i = pickDlg.tmp.indexOf(id)
  if (i >= 0) pickDlg.tmp.splice(i, 1)
  else pickDlg.tmp.push(id)
}
function confirmPick() {
  if (pickDlg.kind === 'post') form.value.postIds = [...pickDlg.tmp]
  else form.value.roleIds = [...pickDlg.tmp]
  pickDlg.open = false
}
function postNameById(id: string) { const p = posts.value.find((x: any) => String(x.postId) === id); return p ? p.postName : id }
function roleNameById(id: string) { const r = roles.value.find((x: any) => String(x.roleId) === id); return r ? r.roleName : id }
function removePick(kind: 'post' | 'role', id: string) {
  if (kind === 'post') form.value.postIds = form.value.postIds.filter(x => x !== id)
  else form.value.roleIds = form.value.roleIds.filter(x => x !== id)
}

const rules: any = {
  jobNo: [{ required: true, message: '请输入工号', trigger: 'blur' },
          { len: 6, message: '工号必须6位', trigger: 'blur' }],
  name: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  // 嵌套字段：rules 需嵌套对象、form-item name 需数组（antd-vue 不按点拆 name 字符串）
  ext: {
    hireDate: [{ required: true, message: '请选择入职日期', trigger: 'change' }],
    empStatus: [{ required: true, message: '请选择在职状态', trigger: 'change' }],
  },
}

async function save() {
  if (saving.value || !can(isEdit.value ? 'system:person:edit' : 'system:person:add')) return
  // 校验也可能异步，先锁住保存，防止键盘与鼠标同时提交。
  saving.value = true
  try {
    await formRef.value?.validate()
  } catch (e: any) {
    // 校验失败：自动切到出错字段所在的 Tab
    const first = e?.errorFields?.[0]?.name
    const key = Array.isArray(first) ? first.join('.') : String(first || '')
    if (key.startsWith('ext.hireDate') || key.startsWith('ext.empStatus')) activeTab.value = 'duty'
    else activeTab.value = 'base'
    saving.value = false
    return
  }
  try {
    const payload: any = { ...form.value, ext: { ...form.value.ext } }
    // 敏感字段查看与编辑分开授权；更新只提交本次明确改动的敏感字段，未改字段由服务端保留。
    if (isEdit.value) {
      for (const key of ['phoneNumber', 'email']) if (!canEditSensitive.value || !sensitiveDirty.has(key)) delete payload[key]
      for (const key of sensitiveExtensionFields) if (!canEditSensitive.value || !sensitiveDirty.has(`ext.${key}`)) delete payload.ext[key]
    } else if (!canEditSensitive.value) {
      for (const key of ['phoneNumber', 'email']) delete payload[key]
      for (const key of sensitiveExtensionFields) delete payload.ext[key]
    }
    // 日期字段统一 yyyy-MM-dd（防任何脏格式入库）
    for (const k of ['birthDate', 'certExpireDate', 'hireDate', 'leaveDate', 'contractStart', 'contractEnd', 'socialCheckDate']) {
      if (Object.prototype.hasOwnProperty.call(payload.ext, k)) (payload.ext as any)[k] = dateOnly((payload.ext as any)[k])
    }
    if (isEdit.value) delete payload.jobNo
    if (!payload.password) delete payload.password
    // 数字字段 undefined → null（后端 numeric 列空值收 null）
    for (const k of ['contractYears', 'socialAmount', 'socialSubsidy']) {
      if (Object.prototype.hasOwnProperty.call(payload.ext, k) && payload.ext[k] === undefined) payload.ext[k] = null
    }
    const res: any = isEdit.value
      ? await api.put('/system/person', payload)
      : await api.post('/system/person', payload)
    if (res.code === 200) { message.success('保存成功'); showDlg.value = false; loadList() }
    else message.error(res.msg || '保存失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '保存失败') }
  finally { saving.value = false }
}

/** 当前页末项回车进入下一页；最后一页才复用完整保存，快捷键可从任一页保存。 */
async function nextPersonEntryPage() {
  const pages = ['base', 'duty', 'contract', 'social']
  const index = pages.indexOf(activeTab.value)
  if (index >= 0 && index < pages.length - 1) {
    activeTab.value = pages[index + 1]!
    await focusFirstFormEntry(formRef.value?.$el)
  } else await save()
}

/** 专用入口提交新密码，普通档案表单不携带密码。 / Submit the new password through the dedicated reset action. */
function resetPwd(row: any) {
  if (!canResetPassword.value) return
  const password = ref('')
  Modal.confirm({
    title: `重置「${row.nick_name || row.name}」的密码`,
    content: () => h('input', {
      class: 'ant-input', type: 'password', autocomplete: 'new-password',
      placeholder: '请输入新密码，至少 8 个字符', value: password.value,
      onInput: (event: Event) => { password.value = (event.target as HTMLInputElement).value },
    }),
    okText: '确定', cancelText: '取消',
    onOk: async () => {
      if (password.value.trim().length < 8 || new TextEncoder().encode(password.value).length > 72) {
        message.error('密码至少 8 个字符，且不得超过 72 字节')
        throw new Error('密码格式无效')
      }
      const res: any = await api.put(`/system/person/${row.user_id_text || row.user_id}/reset-password`, { password: password.value })
      if (res.code !== 200) { message.error(res.msg || '重置失败'); throw new Error(res.msg) }
      message.success('密码已重置')
    },
  })
}

// 删除人员（软删，二次确认）
function removePerson(row: any) {
  if (!canRemove.value) return
  Modal.confirm({
    title: '删除人员',
    content: `确认删除「${row.nick_name || row.name}（工号 ${row.job_no}）」？删除后该账号将无法登录。`,
    okText: '删除', okType: 'danger', cancelText: '取消',
    onOk: async () => {
      const res: any = await api.delete(`/system/person/${row.user_id_text || row.user_id}`)
      if (res.code === 200) { message.success('已删除'); loadList() }
      else message.error(res.msg || '删除失败')
    },
  })
}

// 恢复已删除人员
function restorePerson(row: any) {
  if (!canEdit.value) return
  Modal.confirm({
    title: '恢复人员',
    content: `确认恢复「${row.nick_name || row.name}（工号 ${row.job_no}）」？恢复后可重新登录使用。`,
    okText: '恢复', cancelText: '取消',
    onOk: async () => {
      const res: any = await api.put(`/system/person/${row.user_id_text || row.user_id}/restore`)
      if (res.code === 200) { message.success('已恢复'); loadList() }
      else message.error(res.msg || '恢复失败')
    },
  })
}

// 彻底删除已删除人员（物理删，不可恢复；释放其占用的角色，之后角色管理里可删角色）
function permanentDeletePerson(row: any) {
  if (!canRemove.value) return
  Modal.confirm({
    title: '彻底删除人员',
    content: `确认彻底删除「${row.nick_name || row.name}（工号 ${row.job_no}）」？` +
      `将物理清除该账号及全部关联（角色/岗位/工作台/待办等），不可恢复；` +
      `其占用的角色将一并释放，之后可在角色管理里删除该角色。`,
    okText: '彻底删除', okType: 'danger', cancelText: '取消',
    onOk: async () => {
      const res: any = await api.delete(`/system/person/${row.user_id_text || row.user_id}/permanent`)
      if (res.code === 200) { message.success('已彻底删除'); loadList() }
      else message.error(res.msg || '彻底删除失败')
    },
  })
}

function resetFilter() {
  keyword.value = ''; empStatus.value = undefined; orgId.value = undefined
  gender.value = undefined; postsFilter.value = ''; rolesFilter.value = ''; orderBy.value = ''
  selectedOrgId.value = null; treeCollapsed.value = false
  pageNum.value = 1
  if (canView.value) loadList()
}
</script>

<template>
  <div class="zy-list-page">
    <!-- 页头行：查询条件左置（对齐组织架构定版布局，无标题无返回） -->
    <div v-if="canView" class="page-header">
      <div class="head-filters">
        <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" :placeholder="canViewSensitive ? '搜索工号/姓名/手机号' : '搜索工号/姓名'" allow-clear style="width:180px" @press-enter="loadList" /></label>
        <label class="zy-filter-field"><span>状态</span><a-select v-model:value="empStatus" placeholder="状态" allow-clear style="width:110px" @change="loadList">
          <a-select-option value="试用">试用</a-select-option>
          <a-select-option value="在职">在职</a-select-option>
          <a-select-option value="离职">离职</a-select-option>
          <a-select-option value="长假">长假</a-select-option>
        </a-select></label>
        <label class="zy-filter-field"><span>部门</span><a-select v-model:value="orgId" placeholder="部门" allow-clear style="width:140px" @change="loadList">
          <a-select-option v-for="d in orgs" :key="String(d.orgId)" :value="String(d.orgId)">{{ d.orgName }}</a-select-option>
        </a-select></label>
        <label class="zy-filter-field"><span>性别</span><a-select v-model:value="gender" placeholder="性别" allow-clear style="width:90px" @change="loadList">
          <a-select-option value="1">男</a-select-option>
          <a-select-option value="2">女</a-select-option>
        </a-select></label>
        <label class="zy-filter-field"><span>岗位</span><a-input v-model:value="postsFilter" placeholder="岗位" allow-clear style="width:110px" @press-enter="loadList" /></label>
        <label class="zy-filter-field"><span>角色</span><a-input v-model:value="rolesFilter" placeholder="角色" allow-clear style="width:110px" @press-enter="loadList" /></label>
        <a-checkbox v-if="canView" v-model:checked="showDeleted" @change="loadList">查看已删除</a-checkbox>
        <a-checkbox v-if="canView" v-model:checked="includeSystem" @change="loadList">含系统账号</a-checkbox>
      </div>
    </div>

    <!-- 按钮行：新增人员（最左）→ 查询 → 重置 …… 导出/导入/列设置（最右） -->
  <div class="filter-bar">
    <PermissionGate permissions="system:person:add"><a-button type="primary" @click="openAdd">+ 新增人员</a-button></PermissionGate>
    <PermissionGate permissions="system:person:list"><a-button type="primary" @click="loadList">查询</a-button></PermissionGate>
    <PermissionGate permissions="system:person:list"><a-button @click="resetFilter">重置</a-button></PermissionGate>
    <div class="filter-spacer"></div>
    <PermissionGate :permissions="['system:person:list', 'system:person:export']"><a-button size="middle" @click="exportCsv">↓ 导出</a-button></PermissionGate>
    <PermissionGate :permissions="['system:person:import', 'system:person:add']"><a-button size="middle" @click="($refs.impInput as HTMLInputElement)?.click()">↑ 导入</a-button><input ref="impInput" type="file" accept=".csv,text/csv" style="display:none" @change="importFile" /></PermissionGate>
    <a-dropdown v-if="canView" v-model:open="colSetOpen" :trigger="['click']">
      <a-button size="middle">⚙ 列设置</a-button>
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

    <div class="org-body" :class="{ 't-collapsed': treeCollapsed }">
      <!-- 左：组织树 -->
      <div v-if="canView" :id="personTreeId" class="org-tree-panel" :class="{ collapsed: treeCollapsed }" :inert="treeCollapsed" :aria-hidden="treeCollapsed">
        <div class="tree-head">
          <span class="tree-title">组织架构</span>
          <a v-if="selectedOrgId" class="tree-clear" @click="resetFilter">重置</a>
        </div>
        <div class="tree-body">
          <a-empty v-if="!canViewOrg" description="当前账号没有组织架构查看权限" />
          <template v-else>
          <a-alert v-if="orgLoadError" type="warning" show-icon :message="orgLoadError">
            <template #action><a-button size="small" @click="loadOrgOptions">重试</a-button></template>
          </a-alert>
          <a-spin v-if="orgNodes.length || orgLoading" :spinning="orgLoading">
          <a-tree v-if="orgNodes.length"
            :tree-data="orgNodes"
            :field-names="{ title: 'orgName', key: 'orgId', children: 'children' }"
            block-node
            default-expand-all
            :selected-keys="selectedOrgId ? [selectedOrgId] : []"
            @select="onTreeSelect"
          >
            <template #title="{ orgName, orgId, orgCategory }">
              <span class="tree-node">
                {{ orgName }}
                <a-tag v-if="orgCategory" :color="typeColorOf(orgCategory)" class="type-tag">{{ orgCategory }}</a-tag>
                <span v-if="orgCounts[String(orgId)]" class="tree-count">{{ orgCounts[String(orgId)] }}</span>
              </span>
            </template>
          </a-tree>
          <div v-else class="tree-loading">正在加载组织架构</div>
          </a-spin>
          <a-empty v-else-if="!orgLoadError" description="暂无组织数据" />
          </template>
        </div>
      </div>

      <!-- 有查看权限时才展示侧栏开关；切换不改变已选择的组织范围。 -->
      <StandardSidebarToggle v-if="canView" :collapsed="treeCollapsed" :controls="personTreeId" label="组织树" @toggle="treeCollapsed = !treeCollapsed" />
    

      <div class="org-main">


    <!-- 列表（a-table：撑满 + 列间竖线 + 列设置） -->
    <a-alert v-if="!canView" type="warning" show-icon message="当前账号没有人员目录查看权限；仍可使用已授权的新增操作。" />
    <a-table v-else
      :columns="columns"
      :data-source="rows"
      :loading="loading"
      :pagination="{ current: pageNum, pageSize, total, showSizeChanger: true, showTotal: showTotalText, onChange: onPageChange, showQuickJumper: true }"
      :scroll="{ x: autoScrollWidth, y: 'calc(100vh - 360px)' }"
      table-layout="fixed"
      :row-key="(row:any) => row.user_id_text || String(row.user_id)"
      size="middle"
      class="person-table zy-fill-table"
      @change="onTableChange"
    >
      <template #bodyCell="{ column, record, index }">
        <template v-if="column.key === 'index'">
          {{ (pageNum - 1) * pageSize + index + 1 }}
        </template>
        <template v-if="column.key === 'gender'">
          {{ record.gender === '1' ? '男' : record.gender === '2' ? '女' : '-' }}
        </template>
        <template v-else-if="column.key === 'emp_status'">
          <a-tag :color="statusColor[record.emp_status]">{{ record.emp_status || '-' }}</a-tag>
        </template>
        <template v-else-if="column.key === 'ops'">
          <!-- 查看已删除时：恢复 + 彻底删除（物理删，释放角色占用）；正常列表：编辑/重置密码/删除 -->
          <div class="ops-btns">
            <template v-if="showDeleted">
              <PermissionGate permissions="system:person:edit"><a-button type="primary" size="small" @click="restorePerson(record)">恢复</a-button></PermissionGate>
              <PermissionGate permissions="system:person:remove"><a-button danger size="small" @click="permanentDeletePerson(record)">彻底删除</a-button></PermissionGate>
            </template>
            <template v-else>
              <PermissionGate permissions="system:person:edit"><a-button type="primary" size="small" @click="openEdit(record)">编辑</a-button></PermissionGate>
              <a-button v-if="!canEdit" size="small" @click="openView(record)">查看</a-button>
              <PermissionGate permissions="system:person:categoryScope"><a-button size="small"
                @click="categoryScopePerson = { id: record.user_id_text, name: record.name }">分类权限</a-button></PermissionGate>
              <PermissionGate permissions="system:person:resetPwd"><a-button size="small" @click="resetPwd(record)">重置密码</a-button></PermissionGate>
              <PermissionGate permissions="system:person:remove"><a-button danger size="small" @click="removePerson(record)">删除</a-button></PermissionGate>
            </template>
          </div>
        </template>
      </template>
    </a-table>
    </div>
    </div>

    <PersonCategoryScope v-if="categoryScopePerson" :user-id="categoryScopePerson.id"
      :name="categoryScopePerson.name" @close="categoryScopePerson = undefined" />

    <a-modal v-model:open="detailVisible" title="查看人员" width="820px" :footer="null">
      <a-alert v-if="detailData.sensitiveFieldsMasked" type="info" show-icon message="敏感字段已隐藏；查看或编辑敏感信息需单独授权。" style="margin-bottom: 16px" />
      <a-descriptions bordered size="small" :column="2">
        <a-descriptions-item label="工号">{{ detailValue('user_name') }}</a-descriptions-item>
        <a-descriptions-item label="姓名">{{ detailValue('nick_name') }}</a-descriptions-item>
        <a-descriptions-item label="性别">{{ detailValue('gender') === '1' ? '男' : detailValue('gender') === '2' ? '女' : '—' }}</a-descriptions-item>
        <a-descriptions-item label="手机号">{{ detailValue('phone_number') }}</a-descriptions-item>
        <a-descriptions-item label="邮箱">{{ detailValue('email') }}</a-descriptions-item>
        <a-descriptions-item label="组织">{{ detailValue('org_name') }}</a-descriptions-item>
        <a-descriptions-item label="岗位">{{ (detailData.postIds || []).map(postNameById).join('、') || '—' }}</a-descriptions-item>
        <a-descriptions-item label="角色">{{ (detailData.roleIds || []).map(roleNameById).join('、') || '—' }}</a-descriptions-item>
        <a-descriptions-item label="业务职责">{{ (detailData.businessDuties || []).join('、') || '—' }}</a-descriptions-item>
        <a-descriptions-item label="婚姻状况">{{ detailValue('marital_status') }}</a-descriptions-item>
        <a-descriptions-item label="证件类型">{{ detailValue('cert_type') }}</a-descriptions-item>
        <a-descriptions-item label="证件号码">{{ detailValue('cert_no') }}</a-descriptions-item>
        <a-descriptions-item label="民族">{{ detailValue('nation') }}</a-descriptions-item>
        <a-descriptions-item label="出生日期">{{ detailValue('birth_date') }}</a-descriptions-item>
        <a-descriptions-item label="学历">{{ detailValue('education') }}</a-descriptions-item>
        <a-descriptions-item label="毕业院校">{{ detailValue('graduate_school') }}</a-descriptions-item>
        <a-descriptions-item label="籍贯">{{ detailValue('native_place') }}</a-descriptions-item>
        <a-descriptions-item label="详细地址">{{ detailValue('address') }}</a-descriptions-item>
        <a-descriptions-item label="证件到期日">{{ detailValue('cert_expire_date') }}</a-descriptions-item>
        <a-descriptions-item label="入职日期">{{ detailValue('hire_date') }}</a-descriptions-item>
        <a-descriptions-item label="员工性质">{{ detailValue('emp_type') }}</a-descriptions-item>
        <a-descriptions-item label="在职状态">{{ detailValue('emp_status') }}</a-descriptions-item>
        <a-descriptions-item label="员工卡">{{ detailValue('card_no') }}</a-descriptions-item>
        <a-descriptions-item label="离职日期">{{ detailValue('leave_date') }}</a-descriptions-item>
        <a-descriptions-item label="银行卡号">{{ detailValue('bank_card_no') }}</a-descriptions-item>
        <a-descriptions-item label="社保金额">{{ detailValue('social_amount') }}</a-descriptions-item>
        <a-descriptions-item label="社保补助">{{ detailValue('social_subsidy') }}</a-descriptions-item>
        <a-descriptions-item label="商业保险">{{ detailValue('commercial_type') }}</a-descriptions-item>
        <a-descriptions-item label="钉钉号">{{ detailValue('dingtalk_account') }}</a-descriptions-item>
        <a-descriptions-item label="备注" :span="2">{{ detailValue('remark') }}</a-descriptions-item>
      </a-descriptions>
    </a-modal>

    <!-- 新增/编辑（a-modal + a-form 校验/分组） -->
    <a-modal
      :mask-closable="false"
      :keyboard="false"
      v-model:open="showDlg"
      :title="isEdit ? '编辑人员' : '新增人员'"
      width="1100px"
      :body-style="{ maxHeight: '68vh', overflowY: 'auto', overflowX: 'hidden' }"
      :confirm-loading="saving"
      ok-text="保存"
      cancel-text="取消"
      @ok="save"
    >
      <a-alert v-if="!canViewSensitive && !canEditSensitive" type="info" show-icon message="敏感信息当前已隐藏，且没有敏感信息编辑权限；敏感字段不可查看、不可修改。" style="margin-bottom: 12px" />
      <a-alert v-else-if="isEdit && !canViewSensitive && canEditSensitive" type="info" show-icon message="当前没有敏感信息查看权限；敏感字段现值已隐藏，本次未修改的字段会保留原值。" style="margin-bottom: 12px" />
      <a-alert v-else-if="!canEditSensitive" type="info" show-icon message="敏感信息编辑权限未授权，敏感字段为只读。" style="margin-bottom: 12px" />
      <a-form ref="formRef" :model="form" :rules="rules" layout="vertical" v-business-form-keyboard="{ enabled: showDlg && !isEdit && !saving && canAdd, submit: save, onEnd: nextPersonEntryPage }"><StandardFormKeyboardHint v-if="showDlg && !isEdit && !saving && canAdd" action="保存" />
        <!-- 基本信息 -->
        <a-tabs v-model:activeKey="activeTab" class="person-tabs">
        <a-tab-pane key="base" tab="基本信息">
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item label="工号(6位)" name="jobNo"><a-input v-model:value="form.jobNo" :disabled="isEdit" :maxlength="6" placeholder="登录用户名" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="姓名" name="name"><a-input v-model:value="form.name" placeholder="请输入" /></a-form-item></a-col>
          <a-col v-if="!isEdit" :span="8"><a-form-item label="登录密码"><a-input v-model:value="form.password" type="password" placeholder="留空需在创建后重置密码" autocomplete="new-password" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="性别"><a-select v-model:value="form.gender"><a-select-option value="1">男</a-select-option><a-select-option value="2">女</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="婚姻状况"><a-select v-model:value="form.ext.maritalStatus" :disabled="!canEditSensitive" allow-clear @update:value="markSensitiveDirty('ext.maritalStatus')"><a-select-option value="">请选择</a-select-option><a-select-option value="未婚">未婚</a-select-option><a-select-option value="已婚">已婚</a-select-option><a-select-option value="离异">离异</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="证件类型"><a-select v-model:value="form.ext.certType" :disabled="!canEditSensitive" @update:value="markSensitiveDirty('ext.certType')"><a-select-option value="身份证">身份证</a-select-option><a-select-option value="护照">护照</a-select-option><a-select-option value="其他">其他</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="证件号码"><a-input v-model:value="form.ext.certNo" :disabled="!canEditSensitive" placeholder="请输入" @update:value="markSensitiveDirty('ext.certNo')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="民族"><a-input v-model:value="form.ext.nation" :disabled="!canEditSensitive" placeholder="请输入" @update:value="markSensitiveDirty('ext.nation')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="学历"><a-select v-model:value="form.ext.education" allow-clear><a-select-option value="">请选择</a-select-option><a-select-option value="初中">初中</a-select-option><a-select-option value="高中">高中</a-select-option><a-select-option value="中专">中专</a-select-option><a-select-option value="大专">大专</a-select-option><a-select-option value="本科">本科</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="出生日期"><a-input v-model:value="form.ext.birthDate" :disabled="!canEditSensitive" type="date" @update:value="markSensitiveDirty('ext.birthDate')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="毕业院校"><a-input v-model:value="form.ext.graduateSchool" placeholder="请输入" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="籍贯"><a-input v-model:value="form.ext.nativePlace" :disabled="!canEditSensitive" placeholder="请输入" @update:value="markSensitiveDirty('ext.nativePlace')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="证件到期日"><a-input v-model:value="form.ext.certExpireDate" :disabled="!canEditSensitive" type="date" @update:value="markSensitiveDirty('ext.certExpireDate')" /></a-form-item></a-col>
          <a-col :span="16"><a-form-item label="详细地址"><a-input v-model:value="form.ext.address" :disabled="!canEditSensitive" placeholder="请输入" @update:value="markSensitiveDirty('ext.address')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="手机号(登录)"><a-input v-model:value="form.phoneNumber" :disabled="!canEditSensitive" :maxlength="11" placeholder="11位，第二登录标识" @update:value="markSensitiveDirty('phoneNumber')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="钉钉号"><a-input v-model:value="form.ext.dingTalkAccount" :maxlength="128" allow-clear placeholder="请输入钉钉号（选填）" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="邮箱"><a-input v-model:value="form.email" :disabled="!canEditSensitive" placeholder="请输入" @update:value="markSensitiveDirty('email')" /></a-form-item></a-col>
          <a-col :span="24"><a-form-item label="备注"><a-input v-model:value="form.remark" placeholder="请输入" /></a-form-item></a-col>
        </a-row>
        </a-tab-pane>

        <!-- 任职页含必填字段；首次显示前也注册校验，快捷保存不能绕过它们。 -->
        <a-tab-pane key="duty" tab="任职信息" force-render>
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item label="入职日期" :name="['ext','hireDate']"><a-input v-model:value="form.ext.hireDate" type="date" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="所属部门"><a-tree-select v-model:value="form.orgId" :tree-data="orgOptions" :field-names="{ label: 'orgName', value: 'orgId', children: 'children' }" tree-default-expand-all allow-clear placeholder="选择部门/科室/班组" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="员工性质"><a-select v-model:value="form.ext.empType"><a-select-option value="正式">正式</a-select-option><a-select-option value="临时">临时</a-select-option><a-select-option value="劳务">劳务</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="在职状态" :name="['ext','empStatus']"><a-select v-model:value="form.ext.empStatus"><a-select-option value="试用">试用</a-select-option><a-select-option value="在职">在职</a-select-option><a-select-option value="离职">离职</a-select-option><a-select-option value="长假">长假</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="员工卡"><a-input v-model:value="form.ext.cardNo" placeholder="工牌号" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="离职日期"><a-input v-model:value="form.ext.leaveDate" type="date" /></a-form-item></a-col>
          <a-col :span="12">
            <a-form-item label="岗位（可多选）">
              <div class="pick-box">
                <a-tag v-for="pid in form.postIds" :key="pid" closable @close="removePick('post', pid)">{{ postNameById(pid) }}</a-tag>
                <a-tag v-if="!form.postIds.length" class="pick-empty">未选择</a-tag>
                <a class="pick-btn" role="button" tabindex="0" data-form-entry @click="openPick('post')" @keydown.enter.prevent.stop="openPick('post')" @keydown.space.prevent.stop="openPick('post')">选择岗位</a>
              </div>
            </a-form-item>
          </a-col>
          <a-col :span="12">
            <a-form-item label="角色（可多选）">
              <div class="pick-box">
                <a-tag v-for="rid in form.roleIds" :key="rid" :closable="can('system:user:edit')" @close="removePick('role', rid)">{{ roleNameById(rid) }}</a-tag>
                <a-tag v-if="!form.roleIds.length" class="pick-empty">未选择</a-tag>
                <a v-if="can('system:user:edit')" class="pick-btn" role="button" tabindex="0" data-form-entry @click="openPick('role')" @keydown.enter.prevent.stop="openPick('role')" @keydown.space.prevent.stop="openPick('role')">选择角色</a>
                <span v-else class="pick-empty">角色由有用户授权权限的人员维护</span>
              </div>
            </a-form-item>
          </a-col>
          <a-col :span="24">
            <a-form-item label="业务职责（可多选）">
              <a-checkbox-group v-model:value="form.businessDuties" :options="businessDutyOptions" />
              <div class="form-tip">用于筛选客户和业务单据中的责任人员；不代表系统权限。没有对应职责的人员不会出现在业务员、跟单员或采购员选择项中。</div>
            </a-form-item>
          </a-col>
        </a-row>
        </a-tab-pane>

        <a-tab-pane key="contract" tab="合同薪酬">
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item label="银行卡号"><a-input v-model:value="form.ext.bankCardNo" :disabled="!canEditSensitive" placeholder="敏感，脱敏" @update:value="markSensitiveDirty('ext.bankCardNo')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="签约主体"><a-input v-model:value="form.ext.signEntity" placeholder="合同签约公司" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="合同年限"><a-input-number v-model:value="form.ext.contractYears" :min="0" style="width:100%" placeholder="年" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="合同签订日期"><a-input v-model:value="form.ext.contractStart" type="date" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="合同截止日期"><a-input v-model:value="form.ext.contractEnd" type="date" /></a-form-item></a-col>
        </a-row>
        </a-tab-pane>

        <a-tab-pane key="social" tab="社保保险登记">
        <a-row :gutter="12">
          <a-col :span="8"><a-form-item label="是否缴纳社保"><a-select v-model:value="form.ext.hasSocial" :disabled="!canEditSensitive" @update:value="markSensitiveDirty('ext.hasSocial')"><a-select-option value="0">否</a-select-option><a-select-option value="1">是</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="社保缴纳金额(元/月)"><a-input-number v-model:value="form.ext.socialAmount" :disabled="!canEditSensitive" :min="0" style="width:100%" @update:value="markSensitiveDirty('ext.socialAmount')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="社保补助(元/月)"><a-input-number v-model:value="form.ext.socialSubsidy" :disabled="!canEditSensitive" :min="0" style="width:100%" @update:value="markSensitiveDirty('ext.socialSubsidy')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="是否缴纳商业险"><a-select v-model:value="form.ext.hasCommercial" :disabled="!canEditSensitive" @update:value="markSensitiveDirty('ext.hasCommercial')"><a-select-option value="0">否</a-select-option><a-select-option value="1">是</a-select-option></a-select></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="商业险种"><a-input v-model:value="form.ext.commercialType" :disabled="!canEditSensitive" placeholder="如 意外险/雇主责任险" @update:value="markSensitiveDirty('ext.commercialType')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="社保核对日期"><a-input v-model:value="form.ext.socialCheckDate" :disabled="!canEditSensitive" type="date" @update:value="markSensitiveDirty('ext.socialCheckDate')" /></a-form-item></a-col>
          <a-col :span="8"><a-form-item label="是否住宿(只登记)"><a-select v-model:value="form.ext.isDorm"><a-select-option value="0">否</a-select-option><a-select-option value="1">是</a-select-option></a-select></a-form-item></a-col>
        </a-row>
        </a-tab-pane>
        </a-tabs>
      </a-form>
    </a-modal>

    <!-- 岗位/角色勾选弹窗（模糊搜索 + 打钩） -->
    <a-modal
      :mask-closable="false"
      :keyboard="false"
      v-model:open="pickDlg.open"
      :title="pickDlg.kind === 'post' ? '选择岗位' : '选择角色'"
      width="420px"
      ok-text="确定"
      cancel-text="取消"
      @ok="confirmPick"
    >
      <a-input v-model:value="pickDlg.kw" placeholder="搜索名称/编码" allow-clear style="margin-bottom: 8px" />
      <div class="pick-list">
        <a-checkbox
          v-for="o in pickFiltered"
          :key="pickIdOf(o)"
          :checked="pickDlg.tmp.includes(pickIdOf(o))"
          class="pick-item"
          @change="togglePick(pickIdOf(o))"
        >{{ pickNameOf(o) }}</a-checkbox>
        <div v-if="!pickFiltered.length" class="pick-empty-tip">无匹配项</div>
      </div>
    </a-modal>
  </div>
</template>

<style scoped>
.zy-list-page { height: 100%; min-height: 0; display: flex; flex-direction: column; }
.org-body { flex: 1 1 0; min-height: 0 !important; }
.org-main { display: flex; flex-direction: column; min-height: 0; }
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; gap: 12px; flex-wrap: wrap; }
.head-left { display: flex; align-items: center; gap: 6px; }
.back { color: #4E5969; cursor: pointer; font-size: 18px; text-decoration: none; }
.back:hover { color: #1E5EFF; }
.head-title { font-size: 16px; font-weight: 600; color: #1D2129; }

/* 左侧组织树（对齐组织架构页） */
.org-body { display: flex; align-items: stretch; gap: 0; min-height: calc(100vh - 300px); position: relative; }

.org-tree-panel { width: 260px; flex: none; background: #fff; border-radius: 10px; box-shadow: 0 2px 8px rgba(29,33,41,.06); display: flex; flex-direction: column; overflow: hidden; transition: width .2s, opacity .2s; margin-right: 8px; }
.org-tree-panel.collapsed { width: 0; height: 0; min-height: 0; opacity: 0; margin-right: 0; padding: 0; border: none; pointer-events: none; }
.tree-head { display: flex; align-items: center; justify-content: space-between; padding: 12px 14px; border-bottom: 1px solid #F0F2F5; }
.tree-title { font-size: 14px; font-weight: 600; color: #1D2129; white-space: nowrap; }
.tree-clear { font-size: 12px; color: #1E5EFF; cursor: pointer; white-space: nowrap; }
.tree-body { flex: 1; overflow: auto; padding: 8px; }
.tree-loading { padding: 24px 8px; color: #86909c; text-align: center; }
.tree-node { display: inline-flex; align-items: center; gap: 6px; }
.type-tag { font-size: 11px; line-height: 1; padding: 1px 5px; border-radius: 3px; background: #E8FFEA; color: #00B42A; margin: 0; }
.type-tag .ant-tag { margin: 0; }
.tree-count { font-size: 11px; color: #1E5EFF; background: #E8F3FF; border-radius: 8px; padding: 0 6px; line-height: 16px; }
.org-main { flex: 1; min-width: 0; }

.head-filters { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.filter-bar { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; background: #fff; padding: 12px; border-radius: 10px; box-shadow: 0 2px 8px rgba(29,33,41,.06); margin-bottom: 12px; }
.filter-spacer { flex: 1 1 auto; min-width: 8px; }

/* 表格工具行（条数 + 列设置） */
.table-bar { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; }
.table-bar .total { font-size: 13px; color: #4E5969; }
.col-set-panel { width: 200px; border-radius: 8px; box-shadow: 0 6px 20px rgba(29,33,41,.12); }
.col-set-item { display: flex; align-items: center; justify-content: space-between; padding: 2px 8px; }
.col-move { display: inline-flex; }
.col-move .ant-btn { padding: 0 4px; height: 20px; line-height: 1; color: #86909C; }
.col-move .ant-btn:hover:not(:disabled) { color: #1E5EFF; }
.col-set-foot { display: flex; align-items: center; justify-content: space-between; padding: 4px 8px 0; }

/* 表格：撑满容器 + 列间浅竖线（不加粗外框，保持美观） */
.person-table { width: 100%; background: #fff; border-radius: 10px; }
.person-table :deep(.ant-table) { font-size: 13px; }
/* 列间竖线：只给单元格加右侧浅分割线，不加整表外框 */
.person-table :deep(.ant-table-thead > tr > th),
.person-table :deep(.ant-table-tbody > tr > td) { border-right: 1px solid #F0F2F5; }
.person-table :deep(.ant-table-thead > tr > th:last-child),
.person-table :deep(.ant-table-tbody > tr > td:last-child) { border-right: none; }
/* 表头底部、行底部分隔线 */
.person-table :deep(.ant-table-thead > tr > th) { background: #FAFBFD; }
.person-table :deep(.ant-table-tbody > tr:hover > td) { background: #F5F8FF; }

.ops-btns .ant-btn-sm { padding-inline: 5px; }
.ops-btns { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.ops-link { display: inline-flex; align-items: center; gap: 4px; margin-right: 10px; font-size: 13px; }
.person-tabs :deep(.ant-tabs-nav) { margin-bottom: 0; }
.person-tabs :deep(.ant-tabs-content-holder) { padding-top: 16px; }
.person-tabs :deep(.ant-tabs-tab) { font-size: 14px; padding: 10px 2px; }
.form-tip { margin-top: 6px; color: #86909c; font-size: 12px; line-height: 1.6; }

.pick-box { display: flex; flex-wrap: wrap; gap: 6px; align-items: center; min-height: 32px; padding: 3px 8px; border: 1px solid #E5E8EF; border-radius: 6px; background: #fff; }
.pick-box .pick-empty { color: #C9CDD4; background: #F7F8FA; border-style: dashed; }
.pick-box .pick-btn { color: #1E5EFF; white-space: nowrap; cursor: pointer; }
.pick-list { max-height: 320px; overflow-y: auto; display: flex; flex-direction: column; gap: 10px; padding: 4px 2px; }
.pick-item { margin-right: 0; }
.pick-empty-tip { color: #86909C; text-align: center; padding: 12px 0; }

.danger-link { color: #F53F3F; }
.danger-link:hover { color: #cb2634; }

/* 表格纵向滚动条：细条+去箭头（操作列右缘拖拽不被滚动条按钮截获） */
.person-table :deep(.ant-table-body) { scrollbar-width: thin; }
.person-table :deep(.ant-table-body::-webkit-scrollbar) { width: 8px; }
.person-table :deep(.ant-table-body::-webkit-scrollbar-button) { display: none; height: 0; }
.person-table :deep(.ant-table-body::-webkit-scrollbar-thumb) { background: #C9CDD4; border-radius: 4px; }
.person-table :deep(.ant-table-body::-webkit-scrollbar-track) { background: transparent; }
</style>

<!-- 非 scoped：给 antd 原生表头 th 加右缘拖拽手柄（::after 画线，th 自带 mousedown） -->
<style>
.person-table .ant-table-thead > tr > th { position: relative; }
.person-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)::after { content: ''; position: absolute; right: -1px; top: 0; bottom: 0; width: 12px; cursor: col-resize; transition: background .12s; }
.person-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):hover { border-right-color: #C9CDD4; }
.person-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):active::after { background: rgba(30,94,255,.15); }
</style>
