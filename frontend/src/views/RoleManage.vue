<!--
文件用途：提供织云 ERP RoleManage的查询、编辑、状态展示和用户操作界面。
文件版本：1.1.0
功能目的：提供织云 ERP RoleManage的查询、编辑、状态展示和用户操作界面。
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
修改标记：ZY-ERP-20261201-角色权限树改为节点独立勾选；ZY-ERP-20261209-角色数据范围保存
最近测试时间：2026-12-09
测试人员：JY；AI辅助执行：Codex
测试状态：前端回归、隔离数据库真实保存与无头浏览器回读通过；真实员工会话待验收
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261209-角色数据范围保存.md；组织树及角色权限树原测试记录另见相应任务记录
-->
<script setup lang="ts">
import '../assets/standard-list-fill.css'
/**
 * 角色管理（系统模块）—— 对齐列表页标准 B.5.1.1/B.5.1.2：
 * - 标题行：← 返回（SystemIndex）+ 标题
 * - 筛选栏：搜索角色名（后端模糊）+ 查询(primary)/重置 + 靠右【新增角色】
 * - 表格：序号列 + colState 列设置 + 列宽拖拽 + 图标操作列（编辑/分配权限/删除）
 * - 分配权限弹窗：菜单树打钩（含按钮级权限码 list/query/add/edit/remove，有审核功能时补 xxx:audit 按钮自动出现）
 * - 后端：复用 RuoYi /system/role 全套（list/add/edit/permission/delete）+ /system/menu/treeselect
 * - roleId 为雪花 bigint → JSON 字符串，全程 String 处理禁止 Number
 */
import { ref, onMounted, computed, nextTick, onBeforeUnmount, watch } from 'vue'
import { PlusOutlined, SearchOutlined } from '@ant-design/icons-vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import api from '../api'
import { can } from '../utils/perms'


// ===== 列表 =====
const rows = ref<any[]>([])
const total = ref(0)
const loading = ref(false)
const pageNum = ref(1)
const pageSize = ref(20)
const keyword = ref('')

async function loadList() {
  loading.value = true
  try {
    const res: any = await api.get('/system/role/list', {
      params: { pageNum: pageNum.value, pageSize: pageSize.value, roleName: keyword.value.trim() },
    })
    if (res.code === 200) { rows.value = res.data.rows || []; total.value = res.data.total || 0 }
    else message.error(res.msg || '加载失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '加载失败') }
  finally { loading.value = false }
}

function onPageChange(p: number, ps: number) { pageNum.value = p; pageSize.value = ps; loadList() }
function showTotalText(t: number) { return `共 ${t} 条` }
function onSearch() { pageNum.value = 1; loadList() }
function resetFilters() { keyword.value = ''; pageNum.value = 1; loadList() }

// 本系统角色数据范围映射；自定义节点关系由 sys_role_org 保存。 / Map this application's role data scopes; custom node links are stored in sys_role_org.
const DATA_SCOPE: Record<string, string> = {
  '1': '全部数据', '2': '自定义节点', '3': '本组织及以下', '5': '仅本人',
}
function scopeLabel(v: any) { return DATA_SCOPE[String(v)] || String(v ?? '') }
function statusText(s: any) { return String(s) === '0' ? '启用' : '停用' }
function statusColor(s: any) { return String(s) === '0' ? 'green' : 'red' }

// ===== 列设置（colState） =====
const ALL_COLUMNS = [
  { title: '角色名称', dataIndex: 'roleName', key: 'roleName' },
  { title: '权限字符', dataIndex: 'roleKey', key: 'roleKey' },
  { title: '数据范围', key: 'dataScope' },
  { title: '状态', key: 'status' },
  { title: '排序', dataIndex: 'roleSort', key: 'roleSort' },
]
type ColState = { key: string; visible: boolean; width?: number }
const colState = ref<ColState[]>([])
const colSetOpen = ref(false)
// 自动模式不持久化计算宽度，仅在用户拖动后记录个人列宽。
const manualWidths = ref(false)
let widthObserver: ResizeObserver | undefined
const colStoreKey = computed(() => `role_list_v1:${localStorage.getItem('userId') || 'anon'}`)
const opsWidth = ref(Number(localStorage.getItem(`${colStoreKey.value}:ops_w`)) || 200)  // 操作列宽可拖拽并持久化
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
/** 自动列宽按表头及可用空间分配，空间不足时保留横向滚动。 */
async function scheduleAutoFit() {
  await nextTick()
  if (manualWidths.value) return
  const body = document.querySelector<HTMLElement>('.role-table .ant-table-body')
  const container = document.querySelector<HTMLElement>('.role-table .ant-table-container')
  const available = Math.max(0, (body?.clientWidth || container?.clientWidth || 0) - 2)
  if (!available) return
  opsWidth.value = 200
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
    const container = document.querySelector<HTMLElement>('.role-table .ant-table-container')
    if (container) widthObserver?.observe(container)
  })
})
onBeforeUnmount(() => widthObserver?.disconnect())

function colTitle(key: string) { return ALL_COLUMNS.find(c => c.key === key)?.title || key }
function moveCol(index: number, dir: -1 | 1) {
  const arr = colState.value
  const j = index + dir
  if (j < 0 || j >= arr.length) return
  ;[arr[index], arr[j]] = [arr[j], arr[index]]
  saveColState()
}

const autoScrollWidth = computed(() => 48 + 64 + opsWidth.value + colState.value.filter(c => c.visible).reduce((sum, c) => sum + (c.width || 120), 0))

const columns = computed(() => {
  const idx = { title: '序号', key: 'index', width: 64, align: 'center' as const, fixed: 'left' as const,
    customHeaderCell: () => ({ class: 'zy-th-noresize' }) }
  const ops = { title: '操作', key: 'ops', width: opsWidth.value, fixed: 'right' as const,
    customHeaderCell: () => ({ class: 'ops-th', onMousedown: (e: MouseEvent) => onHeaderMouseDown('ops', e), onClick: onHeaderClick }) }
  const list = colState.value
    .filter(c => c.visible)
    .map(c => ({ ...ALL_COLUMNS.find(a => a.key === c.key)!, ...(c.width != null ? { width: c.width } : {}), customHeaderCell: () => ({ onMousedown: (e: MouseEvent) => onHeaderMouseDown(c.key, e), onClick: onHeaderClick }) }))
    .filter(Boolean)
  return [idx, ...list, ops]
})

// ===== 列宽拖拽 =====
let suppressHeaderClickUntil = 0
function onColResize(key: string, w: number) {
  manualWidths.value = true
  try { localStorage.setItem(`${colStoreKey.value}:manual_widths`, '1') } catch { /* ignore */ }
  if (key === 'ops') { saveColState(); opsWidth.value = Math.max(120, Math.round(w)); try { localStorage.setItem(`${colStoreKey.value}:ops_w`, String(opsWidth.value)) } catch { /* ignore */ } return }
  const s = colState.value.find(c => c.key === key)
  if (s) { s.width = Math.max(60, Math.round(w)); saveColState() }
}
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
function onHeaderClick(e: MouseEvent) {
  if (Date.now() < suppressHeaderClickUntil) { e.preventDefault(); e.stopPropagation() }
}

// ===== 新增/编辑 =====
const showDlg = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const originalRoleScope = ref('')
const originalRoleOrgIds = ref<string[]>([])

const emptyForm = () => ({
  orgIds: [] as string[],   // 数据范围=自定义部门时勾选
  roleId: '' as string,
  roleName: '',
  roleKey: '',
  dataScope: '1',
  roleSort: 0,
  status: '0',
  remark: '',
})
const form = ref(emptyForm())

const rules: any = {
  roleName: [{ required: true, message: '请输入角色名称', trigger: 'blur' }],
  roleKey: [{ required: true, message: '请输入权限字符', trigger: 'blur' }],
}

function openAdd() {
  roleEditVersion++
  roleOrgRequest = undefined
  roleOrgLoading.value = false; roleOrgError.value = ''; roleOrgReady.value = true
  isEdit.value = false
  form.value = emptyForm()
  showDlg.value = true
}

async function openEdit(row: any) {
  const version = ++roleEditVersion
  roleOrgRequest = undefined
  roleOrgLoading.value = false; roleOrgError.value = ''; roleOrgReady.value = false
  isEdit.value = true
  let d: any = null
  try {
    const res: any = await api.get(`/system/role/${row.roleId}`)
    if (res.code === 200) d = res.data
  } catch { d = null }
  if (version !== roleEditVersion) return
  if (!d) d = row
  form.value = {
    orgIds: [],
    roleId: String(d.roleId),
    roleName: d.roleName || '', roleKey: d.roleKey || '',
    dataScope: String(d.dataScope || '1'), roleSort: Number(d.roleSort ?? 0),
    status: String(d.status || '0'), remark: d.remark || '',
  }
  originalRoleScope.value = form.value.dataScope
  originalRoleOrgIds.value = []
  showDlg.value = true
  // 不论当前范围类型，都读取关联表完整快照，便于切回自定义及检测并发修改。
  void loadRoleOrgs(form.value.roleId)
}

async function save() {
  try { await formRef.value?.validate() } catch { return }
  // 自定义范围的原始节点未读到时不能将空数组当作用户选择提交。
  if (form.value.dataScope === '2' && isEdit.value && !roleOrgReady.value) { message.error('已有组织范围尚未加载，请重试后保存'); return }
  const sameOrgIds = (a: string[], b: string[]) => {
    const expected = [...b].sort()
    return a.length === expected.length && [...a].sort().every((id, index) => id === expected[index])
  }
  const scopeChanged = isEdit.value && (form.value.dataScope !== originalRoleScope.value ||
    (form.value.dataScope === '2' && !sameOrgIds(form.value.orgIds, originalRoleOrgIds.value)))
  if (scopeChanged && !roleOrgReady.value) { message.error('已有组织范围尚未加载，请重试后保存'); return }
  saving.value = true
  try {
    const payload: any = {
      roleId: isEdit.value ? form.value.roleId : undefined,
      roleName: form.value.roleName, roleKey: form.value.roleKey,
      roleSort: form.value.roleSort ?? 0,
      // 新增沿用原接口；编辑只有范围确实变更时才附带完整快照，基础编辑不碰权限。
      dataScope: isEdit.value ? undefined : form.value.dataScope,
      orgIds: !isEdit.value && form.value.dataScope === '2' ? form.value.orgIds : undefined,
      scopeChange: scopeChanged ? {
        dataScope: form.value.dataScope,
        orgIds: form.value.dataScope === '2' ? [...form.value.orgIds] : undefined,
        expectedDataScope: originalRoleScope.value,
        expectedOrgIds: [...originalRoleOrgIds.value],
      } : undefined,
      status: form.value.status, remark: form.value.remark,
    }
    const res: any = isEdit.value ? await api.put('/system/role', payload) : await api.post('/system/role', payload)
    if (res.code === 200) { message.success('保存成功'); showDlg.value = false; loadList() }
    else message.error(res.msg || '保存失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '保存失败') }
  finally { saving.value = false }
}

function removeOne(row: any) {
  Modal.confirm({
    title: '删除角色',
    content: `确认删除角色「${row.roleName}」？角色下已分配人员时后端会拒绝。`,
    okText: '删除', okType: 'danger', cancelText: '取消',
    onOk: async () => {
      try {
        const res: any = await api.delete(`/system/role/${row.roleId}`)
        if (res.code === 200) { message.success('已删除'); loadList() }
        else message.error(res.msg || '删除失败')
      } catch (e: any) { message.error(e?.response?.data?.msg || '删除失败') }
    },
  })
}

// ===== 分配权限（菜单树打钩，含按钮级） =====
const permDlg = ref({ open: false, roleId: '', roleName: '' })
const permTree = ref<any[]>([])          // 菜单树（含 C 页面 + F 按钮）
const permChecked = ref<string[]>([])    // 已勾选（String id）
const permHalf = ref<string[]>([])
const permSaving = ref(false)

// 权限节点保留各自的授权；半选仅表达子树未全部授权，不改变实际保存的节点。
const permDisplay = computed(() => {
  const granted = new Set(permChecked.value)
  const checked: string[] = [], halfChecked: string[] = []
  const visit = (node: any): { any: boolean, full: boolean } => {
    const key = String(node.id)
    const children = (node.children || []).map(visit)
    const own = granted.has(key)
    const any = own || children.some((child: any) => child.any)
    const full = own && children.every((child: any) => child.full)
    if (full) checked.push(key)
    else if (any) halfChecked.push(key)
    return { any, full }
  }
  permTree.value.forEach(visit)
  return { checked, halfChecked }
})

/**
 * 祖先闭包：把 keys 中每个节点的所有祖先节点补进来。
 * 根因修复：严格模式(role.menu_check_strictly=1)回显的 checkedKeys 只含角色实际存了行的节点；
 * 按钮(F)勾了而所属 C 页面/M 目录没落库时，用户"有按钮码却进不了页面"，且再次原样保存
 * 会永久丢失父级行。保存前必须把"勾了叶子"闭包成"叶子+全部祖先"一起提交。
 */
function ancestorClosure(tree: any[], keys: Iterable<string>): string[] {
  const parentOf = new Map<string, string>()
  const walk = (nodes: any[], parent?: string) => {
    for (const n of nodes || []) {
      if (parent !== undefined) parentOf.set(String(n.id), parent)
      walk(n.children, String(n.id))
    }
  }
  walk(tree)
  const out = new Set<string>(keys)
  for (const k of out) {
    let p = parentOf.get(k)
    while (p !== undefined) {
      out.add(p)
      p = parentOf.get(p)
    }
  }
  return [...out]
}

async function openPerm(row: any) {
  permDlg.value = { open: true, roleId: String(row.roleId), roleName: row.roleName }
  permTree.value = []
  permChecked.value = []
  permHalf.value = []
  try {
    const res: any = await api.get(`/system/menu/roleMenuTreeselect/${row.roleId}`)
    if (res.code === 200) {
      permTree.value = res.data.menus || []
      // 严格勾选下，接口按角色配置只回传实际授权节点；补齐必要祖先以显示页面/目录入口，但不勾选兄弟操作权限。
      permChecked.value = ancestorClosure(permTree.value, (res.data.checkedKeys || []).map(String))
      permHalf.value = []
    } else message.error(res.msg || '加载菜单失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '加载菜单失败') }
}

async function savePerm() {
  permSaving.value = true
  try {
    // 提交前补全祖先闭包：勾了按钮隐含所属页面/目录一起落库（否则"给了查询却进不了页面/列表403"）
    const ids = new Set<string>(permChecked.value)
    const menuIds = ancestorClosure(permTree.value, ids)
    const res: any = await api.put('/system/role/permission', {
      roleId: permDlg.value.roleId,
      menuIds,
    })
    if (res.code === 200) { message.success('权限已分配'); permDlg.value.open = false }
    else message.error(res.msg || '分配失败')
  } catch (e: any) { message.error(e?.response?.data?.msg || '分配失败') }
  finally { permSaving.value = false }
}


// ===== 自定义组织节点（数据范围=2）勾选弹窗 =====
const orgDlg = ref({ open: false, saving: false })
const orgTreeData = ref<any[]>([])      // 当前账号有权查看的组织树
const orgChecked = ref<string[]>([])
const canViewOrg = computed(() => can('system:org:list'))
const orgTreeLoading = ref(false)
const orgTreeError = ref('')
const orgTreeLoaded = ref(false)
const roleOrgLoading = ref(false)
const roleOrgError = ref('')
const roleOrgReady = ref(true)
let roleOrgRequest: Promise<void> | undefined
let roleEditVersion = 0
let orgPickVersion = 0

function buildOrgTree(list: any[]): any[] {
  const map: Record<string, any> = {}
  // checkedKeys 与接口 ID 都按字符串处理，数字 ID 也能正确回显。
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

async function openOrgPick() {
  const version = ++orgPickVersion
  orgDlg.value.open = true
  orgTreeData.value = []; orgTreeLoaded.value = false; orgTreeError.value = ''
  orgTreeLoading.value = true
  // 等待读回旧的角色节点后才允许操作，不能把未加载视作“未选择”。
  if (isEdit.value && !roleOrgReady.value) await loadRoleOrgs(form.value.roleId)
  if (version !== orgPickVersion || !orgDlg.value.open) return
  if (isEdit.value && !roleOrgReady.value) {
    orgTreeError.value = '已有组织范围加载失败，无法确认'
    orgTreeLoading.value = false
    return
  }
  orgChecked.value = [...form.value.orgIds]
  if (!canViewOrg.value) {
    orgTreeError.value = '当前账号没有组织架构查看权限'
    orgTreeLoading.value = false
    return
  }
  try {
    const res: any = await api.get('/system/org/list')
    if (res.code !== 200 || !Array.isArray(res.data)) throw new Error('加载组织失败')
    if (version !== orgPickVersion || !canViewOrg.value) return
    // 每次成功后挂载新树，default-expand-all 才能展开异步到达的首批节点。
    orgTreeData.value = buildOrgTree(res.data)
    orgTreeLoaded.value = true
  } catch {
    if (version === orgPickVersion && canViewOrg.value) orgTreeError.value = '组织架构加载失败，请重试'
  } finally { if (version === orgPickVersion) orgTreeLoading.value = false }
}

// 编辑回显写入主表单；请求去重并阻止旧角色的响应覆盖新打开的角色。
function loadRoleOrgs(roleId: string): Promise<void> {
  if (roleOrgRequest) return roleOrgRequest
  const version = roleEditVersion
  roleOrgLoading.value = true; roleOrgError.value = ''
  const task = (async () => {
    try {
      const res: any = await api.get(`/system/role/${roleId}/data-scope`)
      if (res.code !== 200 || !Array.isArray(res.data?.orgIds) || !res.data?.dataScope) throw new Error('已有组织范围加载失败')
      if (version !== roleEditVersion || form.value.roleId !== roleId) return
      // 范围下拉框加载期间禁用，采用同一快照的范围类型与节点，避免跨请求混合版本。
      form.value.dataScope = String(res.data.dataScope)
      originalRoleScope.value = form.value.dataScope
      form.value.orgIds = res.data.orgIds.map(String)
      originalRoleOrgIds.value = [...form.value.orgIds]
      roleOrgReady.value = true
    } catch {
      if (version === roleEditVersion) roleOrgError.value = '已有组织范围加载失败，请重试'
    } finally { if (version === roleEditVersion) roleOrgLoading.value = false }
  })()
  roleOrgRequest = task
  void task.finally(() => { if (roleOrgRequest === task) roleOrgRequest = undefined })
  return task
}

function confirmOrgPick() {
  if (!canViewOrg.value || orgTreeLoading.value || !orgTreeLoaded.value || orgTreeError.value) return
  form.value.orgIds = [...orgChecked.value]
  orgDlg.value.open = false
}

// 授权撤销后不展示缓存数据，也不允许使用在途响应确认节点。
watch(canViewOrg, allowed => {
  if (!allowed) {
    orgPickVersion++; orgTreeData.value = []; orgTreeLoaded.value = false; orgTreeLoading.value = false
    if (orgDlg.value.open) orgTreeError.value = '当前账号没有组织架构查看权限'
  } else if (orgDlg.value.open) void openOrgPick()
})


// antd tree 的 check 回调可能是数组或 {checkedKeys,...} 对象，统一取数组
function extractKeys(v: any): string[] {
  if (Array.isArray(v)) return v.map(String)
  if (v && Array.isArray(v.checkedKeys)) return v.checkedKeys.map(String)
  if (v && Array.isArray(v.checked)) return v.checked.map(String)
  return []
}
function onOrgCheck(keys: any) {
  // 看不到的已有节点不得因树组件只回传可见项而被悄悄删除。
  const visible = new Set<string>()
  const collect = (nodes: any[]) => { for (const node of nodes) { visible.add(String(node.orgId)); collect(node.children || []) } }
  collect(orgTreeData.value)
  orgChecked.value = [...new Set([...extractKeys(keys), ...orgChecked.value.filter(id => !visible.has(id))])]
}
function onPermCheck(_keys: any, e: any) {
  const key = String(e.node.key)
  const granted = new Set(permChecked.value)
  const find = (nodes: any[]): any => {
    for (const node of nodes || []) {
      if (String(node.id) === key) return node
      const found = find(node.children)
      if (found) return found
    }
  }
  const node = find(permTree.value)
  if (!node) return
  const apply = (item: any, add: boolean) => {
    if (add) granted.add(String(item.id)); else granted.delete(String(item.id))
    for (const child of item.children || []) apply(child, add)
  }
  if (permDisplay.value.halfChecked.includes(key)) apply(node, true)
  else if (granted.has(key)) apply(node, false)
  else granted.add(key)
  permChecked.value = ancestorClosure(permTree.value, granted)
}

onMounted(() => { loadList(); loadColState() })
</script>

<template>
  <div class="zy-list-page">
    <!-- 页头行：查询条件左置（对齐组织架构定版布局，无标题无返回） -->
    <div class="page-header">
      <div class="head-filters">
        <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" placeholder="搜索角色名称" allow-clear style="width:200px" @press-enter="onSearch">
          <template #prefix><SearchOutlined style="color:#86909C" /></template>
        </a-input></label>
      </div>
    </div>

    <!-- 按钮行：新增角色（最左）→ 查询 → 重置 …… 列设置（最右） -->
    <div class="filter-bar">
      <a-button type="primary" @click="openAdd"><PlusOutlined />新增角色</a-button>
      <a-button type="primary" @click="onSearch">查询</a-button>
      <a-button @click="resetFilters">重置</a-button>
      <span class="filter-spacer"></span>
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

    <a-table
      :columns="columns"
      :data-source="rows"
      :loading="loading"
      :pagination="{ total, current: pageNum, pageSize, showSizeChanger: true, showQuickJumper: true, showTotal: showTotalText, onChange: onPageChange }"
      table-layout="fixed"
      :scroll="{ x: autoScrollWidth, y: 'calc(100vh - 360px)' }"
      row-key="roleId"
      size="middle"
      class="role-table zy-fill-table"
    >
      <template #bodyCell="{ column, record, index }">
        <template v-if="column.key === 'index'">
          {{ (pageNum - 1) * pageSize + index + 1 }}
        </template>
        <template v-else-if="column.key === 'roleName'">
          <span class="role-name">{{ record.roleName }}</span>
        </template>
        <template v-else-if="column.key === 'dataScope'">
          {{ scopeLabel(record.dataScope) }}
        </template>
        <template v-else-if="column.key === 'status'">
          <a-tag :color="statusColor(record.status)">{{ statusText(record.status) }}</a-tag>
        </template>
        <template v-else-if="column.key === 'ops'">
          <div class="ops-btns">
            <a-button v-if="record.roleKey !== 'superadmin'" type="primary" size="small" @click="openEdit(record)">编辑</a-button>
            <a-button v-else size="small" disabled title="系统内置角色，不可编辑删除">编辑</a-button>
            <a-button size="small" @click="openPerm(record)">分配权限</a-button>
            <a-button v-if="record.roleKey !== 'superadmin'" danger size="small" @click="removeOne(record)">删除</a-button>
            <a-button v-else danger size="small" disabled title="系统内置角色，不可编辑删除">删除</a-button>
          </div>
        </template>
      </template>
    </a-table>

    <!-- 新增/编辑角色 -->
    <a-modal
      v-model:open="showDlg"
      :mask-closable="false"
      :keyboard="false"
      :title="isEdit ? '编辑角色' : '新增角色'"
      width="560px"
      :confirm-loading="saving"
      ok-text="保存"
      cancel-text="取消"
      @ok="save"
    >
      <a-form ref="formRef" :model="form" :rules="rules" :label-col="{ span: 6 }" :wrapper-col="{ span: 16 }">
        <a-form-item label="角色名称" name="roleName">
          <a-input v-model:value="form.roleName" placeholder="如 生产管理 / 质检 / 跟单" :maxlength="30" />
        </a-form-item>
        <a-form-item label="权限字符" name="roleKey">
          <a-input v-model:value="form.roleKey" placeholder="英文标识，如 production / qc" :maxlength="100" />
        </a-form-item>
        <a-form-item label="数据范围">
          <a-select v-model:value="form.dataScope" :disabled="isEdit && !roleOrgReady" @change="form.dataScope === '2' ? openOrgPick() : undefined">
            <a-select-option value="1">全部数据</a-select-option>
            <a-select-option value="2">自定义节点</a-select-option>
            <a-select-option value="3">本组织及以下</a-select-option>
            <a-select-option value="5">仅本人</a-select-option>
          </a-select>
          <div v-if="form.dataScope === '2'" class="scope-orgs">
            <a class="pick-btn" @click="openOrgPick">选择节点</a>
            <span v-if="roleOrgLoading" class="scope-tip">正在加载已有节点</span>
            <span v-else-if="roleOrgError" class="scope-tip">{{ roleOrgError }}</span>
            <span v-else-if="form.orgIds.length" class="scope-tip">已选 {{ form.orgIds.length }} 个节点</span>
            <span v-else class="scope-tip">未选择</span>
          </div>
          <a-alert v-if="isEdit && roleOrgError" type="warning" show-icon :message="roleOrgError"><template #action><a-button size="small" @click="loadRoleOrgs(form.roleId)">重试</a-button></template></a-alert>
        </a-form-item>
        <a-form-item label="排序">
          <a-input-number v-model:value="form.roleSort" :min="0" style="width:100%" placeholder="数字越小越靠前" />
        </a-form-item>
        <a-form-item label="状态">
          <a-switch v-model:checked="form.status" checked-value="0" un-checked-value="1" checked-children="启用" un-checked-children="停用" />
        </a-form-item>
        <a-form-item label="备注">
          <a-textarea v-model:value="form.remark" :rows="2" :maxlength="200" placeholder="选填" />
        </a-form-item>
      </a-form>
    </a-modal>

    <!-- 自定义部门勾选弹窗 -->
    <a-modal
      v-model:open="orgDlg.open"
      :mask-closable="false"
      :keyboard="false"
      title="选择数据范围节点"
      width="460px"
      :ok-button-props="{ disabled: orgTreeLoading || !orgTreeLoaded || !!orgTreeError || !canViewOrg }"
      ok-text="确定"
      cancel-text="取消"
      @ok="confirmOrgPick"
    >
      <div class="perm-tree">
        <div class="perm-tip">选择父节点时会联动当前可见下级；不同功能的数据范围仍按现有规则计算。</div>
        <div v-if="orgTreeLoading" role="status"><a-spin size="small" /> 正在加载组织架构</div>
        <a-alert v-else-if="orgTreeError" type="warning" show-icon :message="orgTreeError">
          <template #action><a-button v-if="canViewOrg" size="small" @click="openOrgPick">重试</a-button></template>
        </a-alert>
        <a-empty v-else-if="orgTreeLoaded && !orgTreeData.length" description="暂无可查看的组织" />
        <a-tree
          v-if="!orgTreeLoading && !orgTreeError && orgTreeData.length"
          checkable
          default-expand-all
          :tree-data="orgTreeData"
          :field-names="{ key: 'orgId', title: 'orgName', children: 'children' }"
          :checked-keys="orgChecked"
          @check="onOrgCheck"
          :selectable="false"
        />
      </div>
    </a-modal>

    <!-- 分配权限（菜单树打钩，含按钮级权限码） -->
    <a-modal
      v-model:open="permDlg.open"
      :mask-closable="false"
      :keyboard="false"
      :title="`分配权限 - ${permDlg.roleName}`"
      width="520px"
      ok-text="保存权限"
      cancel-text="取消"
      :confirm-loading="permSaving"
      @ok="savePerm"
    >
      <div class="perm-tip">勾选功能可授予查看权限；下级权限部分勾选时显示半选，点击半选可全选下级权限。</div>
      <div class="perm-tree">
        <a-tree
          checkable
          :check-strictly="true"
          default-expand-all
          :tree-data="permTree"
          :field-names="{ key: 'id', title: 'label', children: 'children' }"
          :checked-keys="permDisplay"
          @check="onPermCheck"
          :selectable="false"
        />
      </div>
    </a-modal>
  </div>
</template>

<style scoped>
.zy-list-page { height: 100%; min-height: 0; display: flex; flex-direction: column; }
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; gap: 12px; flex-wrap: wrap; }
.head-left { display: flex; align-items: center; gap: 6px; }
.back { color: #4E5969; cursor: pointer; font-size: 18px; text-decoration: none; }
.back:hover { color: #1E5EFF; }
.head-title { font-size: 16px; font-weight: 600; color: #1D2129; }

.head-filters { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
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

.role-table { width: 100%; background: #fff; border-radius: 10px; }
.role-table :deep(.ant-table) { font-size: 13px; }
.role-table :deep(.ant-table-thead > tr > th) { background: #FAFBFD; }
.role-table :deep(.ant-table-thead > tr > th),
.role-table :deep(.ant-table-tbody > tr > td) { border-right: 1px solid #F0F2F5; }
.role-table :deep(.ant-table-thead > tr > th:last-child),
.role-table :deep(.ant-table-tbody > tr > td:last-child) { border-right: none; }
.role-table :deep(.ant-table-tbody > tr:hover > td) { background: #F5F8FF; }

.role-name { font-weight: 500; color: #1D2129; }
.ops-btns .ant-btn-sm { padding-inline: 5px; }
.ops-btns { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.ops-link { display: inline-flex; align-items: center; gap: 4px; margin-right: 10px; font-size: 13px; }
.ops-disabled { color: #C9CDD4; cursor: not-allowed; }
.danger-link { color: #F53F3F; }
.danger-link:hover { color: #cb2634; }

.scope-orgs { display: flex; align-items: center; gap: 10px; margin-top: 6px; }
.scope-orgs .pick-btn { color: #1E5EFF; cursor: pointer; }
.scope-tip { font-size: 12px; color: #86909C; }

.perm-tip { font-size: 12px; color: #86909C; margin-bottom: 10px; line-height: 1.6; }
.perm-tree { max-height: 420px; overflow-y: auto; border: 1px solid #F0F2F5; border-radius: 6px; padding: 8px 4px; }
</style>

<!-- 非 scoped：列宽拖拽手柄（标准件勿改） -->
<style>
.role-table .ant-table-thead > tr > th { position: relative; }
.role-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)::after { content: ''; position: absolute; right: -1px; top: 0; bottom: 0; width: 12px; cursor: col-resize; transition: background .12s; }
.role-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):hover { border-right-color: #C9CDD4; }
.role-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):active::after { background: rgba(30,94,255,.15); }
</style>
