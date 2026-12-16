<!--
文件用途：提供织云 ERP PostManage的查询、编辑、状态展示和用户操作界面。
文件版本：1.1.0
功能目的：提供织云 ERP PostManage的查询、编辑、状态展示和用户操作界面。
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
修改标记：ZY-ERP-20261120-注释整理；补齐文件说明和业务逻辑注释，不改变运行行为；ZY-ERP-20261209-业务新增表单键盘录入
最近测试时间：2026-12-09
测试人员：JY；AI辅助执行：Codex
测试状态：前端构建及模拟接口键盘测试通过；真实浏览器和业务验收待完成
测试范围与记录位置：本次为注释/元信息整理；见 Docs/功能任务/ZY-ERP-20261120-既有功能注释整理.md；Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
-->
<script setup lang="ts">
import StandardStatusAction from '../components/StandardStatusAction.vue'
import { confirmStatusChange } from '../utils/statusConfirmation'
// 新增模式下提供可发现的键盘录入提示。
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import '../assets/standard-list-fill.css'
/**
 * 岗位管理（人员模块）—— 对齐列表页标准 B.5.1.1（基准 Person.vue）：
 * - 标题行：← 返回（PersonIndex）+ 标题，无操作按钮
 * - 筛选栏：搜索框（回车查询）+ 查询(primary)/重置 + filter-spacer + 靠右【删除选中】【新增岗位】
 * - 表格工具行：共 N 条 + ⚙列设置（colState 显隐+顺序+列宽，localStorage 按用户）
 * - a-table：table-layout fixed + 列宽拖拽（原生 th + customHeaderCell）+ scroll y
 * - a-form + a-modal：新增/编辑（编码、名称、排序、状态、备注）
 * - 后端：RuoYi 自带 /system/post 接口（list/{id}/POST/PUT/DELETE/{postIds}）
 */
import { ref, onMounted, computed, watch, nextTick, onBeforeUnmount } from 'vue'
import { pinyin } from 'pinyin-pro'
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
const keyword = ref('')   // 按岗位名称/编码搜索（前端过滤）

// 选中行（批量删除）
const selectedRowKeys = ref<number[]>([])

// 岗位归属部门（RuoYi 要求 orgId）：岗位为全厂通用，默认挂到顶层"厂区"节点
const rootOrgId = ref<string | undefined>()
async function loadRootOrg() {
  try {
    // 岗位页面使用自身的组织树接口，避免还必须授予组织管理权限。
    let res: any = await api.get('/system/post/orgTree', { params: { orgCategory: '厂区' } })
    if (res.code !== 200) throw new Error(res.msg || '读取岗位归属失败')
    if (!res.data?.length) res = await api.get('/system/post/orgTree')
    if (res.code !== 200) throw new Error(res.msg || '读取岗位归属失败')
    if (res.data?.[0]?.id != null) rootOrgId.value = String(res.data[0].id)
  } catch { /* ignore */ }
}

// 搜索走后端（keyword=名称 OR 编码模糊，全库匹配而非仅当前页）
const filteredRows = computed(() => rows.value)

async function loadList() {
  loading.value = true
  try {
    const res: any = await api.get('/system/post/list', {
      params: { pageNum: pageNum.value, pageSize: pageSize.value, keyword: keyword.value.trim() },
    })
    if (res.code === 200) {
      rows.value = res.data.rows || []
      total.value = res.data.total || 0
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

function onSearch() { selectedRowKeys.value = []; pageNum.value = 1; loadList() }
function resetFilters() { keyword.value = ''; selectedRowKeys.value = []; loadList() }

// ===== 列设置（colState：显隐+顺序+宽度，localStorage 按用户） =====
const ALL_COLUMNS = [
  { title: '岗位名称', dataIndex: 'postName', key: 'postName' },
  { title: '岗位编码', dataIndex: 'postCode', key: 'postCode' },
  { title: '排序', dataIndex: 'postSort', key: 'postSort' },
  { title: '状态', dataIndex: 'status', key: 'status' },
  { title: '备注', dataIndex: 'remark', key: 'remark' },
]
type ColState = { key: string; visible: boolean; width?: number }
const colState = ref<ColState[]>([])
const colSetOpen = ref(false)
// 自动模式不持久化计算宽度，仅在用户拖动后记录个人列宽。
const manualWidths = ref(false)
let widthObserver: ResizeObserver | undefined
// v1：2026-10-26 列顺序调整（岗位名称提首位），升版让新默认顺序对已存 colState 的用户立即生效
const colStoreKey = computed(() => `post_list_v1:${localStorage.getItem('userId') || 'anon'}`)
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
/** 自动列宽按表头及可用空间分配，空间不足时保留横向滚动。 */
async function scheduleAutoFit() {
  await nextTick()
  if (manualWidths.value) return
  const body = document.querySelector<HTMLElement>('.post-table .ant-table-body')
  const container = document.querySelector<HTMLElement>('.post-table .ant-table-container')
  const available = Math.max(0, (body?.clientWidth || container?.clientWidth || 0) - 2)
  if (!available) return
  opsWidth.value = 140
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
    const container = document.querySelector<HTMLElement>('.post-table .ant-table-container')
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

// 按 colState 顺序+显隐生成列（操作列固定最后；customHeaderCell 绑拖拽）
const autoScrollWidth = computed(() => 48 + 64 + opsWidth.value + colState.value.filter(c => c.visible).reduce((sum, c) => sum + (c.width || 120), 0))

const columns = computed(() => {
  // 序号列表头禁画拖拽手柄线（全局 th::after 会无差别画线，叠加 fixed 列分界会花）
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

// ===== 列宽拖拽（原生表头 + customHeaderCell） =====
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
// 查看角色沿用详情表单，隐藏写入口并禁止编辑。
const viewOnly = ref(false)
const saving = ref(false)
const formRef = ref()

const emptyForm = () => ({
  postId: null as number | null,
  orgId: '' as string,
  postCode: '', postName: '',
  postSort: 0,
  remark: '',
})
const form = ref(emptyForm())

// a-form 校验规则
const rules: any = {
  postCode: [{ required: true, message: '请输入岗位编码', trigger: 'blur' }],
  postName: [{ required: true, message: '请输入岗位名称', trigger: 'blur' }],
}

// ===== 岗位编码自动生成（可手改）：中文取拼音首字母，非中文原样，全大写 =====
const postCodeTouched = ref(false)   // 用户手动改过编码后不再自动覆盖
function suggestCode(name: string): string {
  if (!name.trim()) return ''
  const parts = pinyin(name.trim(), {
    pattern: 'first', type: 'array', nonZh: 'consecutive',
  })
  return parts.join('').replace(/\s+/g, '').toUpperCase().slice(0, 30)
}
// 新增时：岗位名一变就刷新建议编码（除非用户手动改过）；
// 生成后主动清掉该字段的陈旧校验红标（曾 blur 空编码触发的"请输入岗位编码"不会因 model 变化自动消失）
watch(() => form.value.postName, (v) => {
  if (!isEdit.value && !postCodeTouched.value) {
    form.value.postCode = suggestCode(v)
    nextTick(() => formRef.value?.clearValidate(['postCode']))
  }
})

function changePostStatus(row: { postId: string | number; postName: string }, checked: unknown) {
  const enabled = checked === true
  const action = enabled ? '启用' : '停用'
  return confirmStatusChange({
    title: `确认${action}岗位「${row.postName}」？`,
    content: enabled ? '启用后可再次分配此岗位。' : '已分配人员的岗位不能停用。',
    okText: '确认',
    cancelText: '取消',
    onOk: async () => {
      try {
        const res: any = await api.put(`/system/post/${row.postId}/status`, { status: enabled ? '0' : '1' })
        if (res.code !== 200) throw new Error(res.msg || `${action}失败`)
        message.success(`已${action}`)
        await loadList()
      } catch (error: any) {
        message.error(error?.response?.data?.msg || error?.message || `${action}失败`)
        throw error
      }
    },
  })
}

function openAdd() {
  viewOnly.value = false
  isEdit.value = false
  postCodeTouched.value = false   // 新增：允许按岗位名自动建议编码
  form.value = emptyForm()
  showDlg.value = true
}

async function openEdit(row: any) {
  isEdit.value = true
  viewOnly.value = !can('system:post:edit')
  postCodeTouched.value = true    // 编辑：保留原编码，不自动覆盖
  // 详情接口返回驼峰字段；若返回 null 则退化用行数据
  let d: any = null
  try {
    const res: any = await api.get(`/system/post/${row.postId}`)
    if (res.code === 200) d = res.data
  } catch { d = null }
  if (!d) d = row
  form.value = {
    postId: d.postId,
    orgId: d.orgId == null ? '' : String(d.orgId),
    postCode: d.postCode || '', postName: d.postName || '',
    postSort: d.postSort ?? 0,
    remark: d.remark || '',
  }
  showDlg.value = true
}

async function save() {
  if (saving.value || viewOnly.value || !can(isEdit.value ? 'system:post:edit' : 'system:post:add')) return
  // 校验和归属检查期间锁定提交，检查失败时立即解锁。
  saving.value = true
  try { await formRef.value?.validate() } catch { saving.value = false; return }
  // 编辑保留原归属；新增使用厂区默认归属，缺失时明确提示，不发送空 ID。
  const orgId = isEdit.value ? form.value.orgId : rootOrgId.value
  if (!orgId) { message.error('无法确定岗位归属组织，请检查组织配置后重试'); saving.value = false; return }
  try {
    const payload: any = {
      postCode: form.value.postCode, postName: form.value.postName,
      postSort: form.value.postSort ?? 0, remark: form.value.remark,
      orgId,
    }
    if (isEdit.value) payload.postId = form.value.postId
    else payload.status = '0'
    const res: any = isEdit.value
      ? await api.put('/system/post', payload)
      : await api.post('/system/post', payload)
    if (res.code === 200) { message.success('保存成功'); showDlg.value = false; loadList() }
    else message.error(res.msg || '保存失败')
  } catch (e: any) {
    message.error(e?.response?.data?.msg || '保存失败')
  } finally { saving.value = false }
}

// ===== 删除（单条 / 批量，二次确认）=====
async function doDelete(ids: number[]) {
  if (!ids.length) return
  const idStr = ids.join(',')
  const res: any = await api.delete(`/system/post/${idStr}`)
  if (res.code === 200) {
    message.success('已删除')
    selectedRowKeys.value = selectedRowKeys.value.filter(k => !ids.includes(k))
    // 当前页删光了就回退一页
    if (filteredRows.value.length === ids.length && pageNum.value > 1) pageNum.value--
    loadList()
  } else {
    message.error(res.msg || '删除失败')
    throw new Error(res.msg || '删除失败')   // 让 Modal.confirm 停留在打开态，不静默关闭
  }
}

function removeOne(row: any) {
  Modal.confirm({
    title: '删除岗位',
    content: `确认删除岗位「${row.postName}（${row.postCode}）」？`,
    okText: '删除', okType: 'danger', cancelText: '取消',
    onOk: async () => {
      try { await doDelete([row.postId]) } catch (e: any) { message.error(e?.response?.data?.msg || '删除失败') }
    },
  })
}

function removeBatch() {
  const n = selectedRowKeys.value.length
  Modal.confirm({
    title: '批量删除岗位',
    content: `确认删除选中的 ${n} 个岗位？删除后不可恢复。`,
    okText: '删除', okType: 'danger', cancelText: '取消',
    onOk: async () => {
      try { await doDelete([...selectedRowKeys.value]) } catch (e: any) { message.error(e?.response?.data?.msg || '删除失败') }
    },
  })
}

const rowSelection = computed(() => ({
  selectedRowKeys: selectedRowKeys.value,
  onChange: (keys: any[]) => { selectedRowKeys.value = keys },
}))

onMounted(() => { loadList(); loadRootOrg(); loadColState() })
</script>

<template>
  <div class="zy-list-page">
    <!-- 页头行：查询条件左置（对齐组织架构定版布局，无标题无返回） -->
    <div class="page-header">
      <div class="head-filters">
        <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" placeholder="搜索岗位名称/编码" allow-clear style="width:200px" @press-enter="onSearch">
          <template #prefix><SearchOutlined style="color:#86909C" /></template>
        </a-input></label>
      </div>
    </div>

    <!-- 按钮行：新增岗位（最左）→ 查询 → 重置 …… 删除选中/列设置（最右） -->
    <div class="filter-bar">
      <a-button v-if="can('system:post:add')" type="primary" @click="openAdd"><PlusOutlined />新增岗位</a-button>
      <a-button type="primary" @click="onSearch">查询</a-button>
      <a-button @click="resetFilters">重置</a-button>
      <span class="filter-spacer"></span>
      <a-button v-if="can('system:post:remove')" :disabled="!selectedRowKeys.length" danger @click="removeBatch">
        删除选中{{ selectedRowKeys.length ? `（${selectedRowKeys.length}）` : '' }}
      </a-button>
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
      :data-source="filteredRows"
      :loading="loading"
      :pagination="{
        total,
        current: pageNum,
        pageSize,
        showSizeChanger: true,
        showQuickJumper: true,
        showTotal: showTotalText,
        onChange: onPageChange,
      }"
      table-layout="fixed"
      :scroll="{ x: autoScrollWidth, y: 'calc(100vh - 360px)' }"
      :row-selection="can('system:post:remove') ? rowSelection : undefined"
      row-key="postId"
      size="middle"
      class="post-table zy-fill-table"
    >
      <template #bodyCell="{ column, record, index }">
        <template v-if="column.key === 'index'">
          {{ (pageNum - 1) * pageSize + index + 1 }}
        </template>
        <template v-if="column.key === 'status'">
          <StandardStatusAction :checked="record.status === '0'" :disabled="!can('system:post:edit')" :change-status="value => changePostStatus({ postId: record.postId, postName: record.postName }, value)" />
        </template>
        <template v-else-if="column.key === 'ops'">
          <div class="ops-btns">
            <a-button :type="can('system:post:edit') ? 'primary' : 'default'" size="small" @click="openEdit(record)">{{ can('system:post:edit') ? '编辑' : '查看' }}</a-button>
            <a-button v-if="can('system:post:remove')" danger size="small" @click="removeOne(record)">删除</a-button>
          </div>
        </template>
      </template>
    </a-table>

    <!-- 新增/编辑 -->
    <a-modal
      :mask-closable="false"
      :keyboard="false"
      v-model:open="showDlg"
      :title="viewOnly ? '查看岗位' : isEdit ? '编辑岗位' : '新增岗位'"
      width="520px"
      :confirm-loading="saving"
      ok-text="保存"
      cancel-text="取消"
      @ok="save"
    >
      <a-form ref="formRef" :model="form" :rules="rules" :disabled="viewOnly" :label-col="{ span: 6 }" :wrapper-col="{ span: 16 }" v-business-form-keyboard="{ enabled: showDlg && !isEdit && !viewOnly && !saving && can('system:post:add'), submit: save }"><StandardFormKeyboardHint v-if="showDlg && !isEdit && !viewOnly && !saving && can('system:post:add')" action="保存" />
        <a-form-item label="岗位名称" name="postName">
          <a-input v-model:value="form.postName" placeholder="如 缝纫工 / 质检" :maxlength="30" />
        </a-form-item>
        <a-form-item label="岗位编码" name="postCode">
          <a-input v-model:value="form.postCode" placeholder="按岗位名自动生成，可修改" :maxlength="30" @change="postCodeTouched = true" />
        </a-form-item>
        <a-form-item label="排序" name="postSort">
          <a-input-number v-model:value="form.postSort" :min="0" style="width: 100%" placeholder="数字越小越靠前" />
        </a-form-item>
        <a-form-item label="备注">
          <a-textarea v-model:value="form.remark" :rows="3" :maxlength="200" placeholder="选填" />
        </a-form-item>
      </a-form>
      <template v-if="viewOnly" #footer><a-button @click="showDlg = false">关闭</a-button></template>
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

.post-table { width: 100%; background: #fff; border-radius: 10px; }
.post-table :deep(.ant-table) { font-size: 13px; }
.post-table :deep(.ant-table-thead > tr > th) { background: #FAFBFD; }
.post-table :deep(.ant-table-thead > tr > th),
.post-table :deep(.ant-table-tbody > tr > td) { border-right: 1px solid #F0F2F5; }
.post-table :deep(.ant-table-thead > tr > th:last-child),
.post-table :deep(.ant-table-tbody > tr > td:last-child) { border-right: none; }
.post-table :deep(.ant-table-tbody > tr:hover > td) { background: #F5F8FF; }

.ops-btns .ant-btn-sm { padding-inline: 5px; }
.ops-btns { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.ops-link { display: inline-flex; align-items: center; gap: 4px; margin-right: 10px; font-size: 13px; }
.danger-link { color: #F53F3F; }
.danger-link:hover { color: #cb2634; }
</style>

<!-- 非 scoped：列宽拖拽手柄（原生表头 th::after 画右缘线） -->
<style>
.post-table .ant-table-thead > tr > th { position: relative; }
.post-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last)::after { content: ''; position: absolute; right: -1px; top: 0; bottom: 0; width: 12px; cursor: col-resize; transition: background .12s; }
.post-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):hover { border-right-color: #C9CDD4; }
.post-table .ant-table-thead > tr > th:not(.zy-th-noresize):not(.ops-th):not(.ant-table-cell-fix-left-first):not(.ant-table-cell-fix-left-last):not(.ant-table-cell-fix-right-first):not(.ant-table-cell-fix-right-last):active::after { background: rgba(30,94,255,.15); }
</style>
