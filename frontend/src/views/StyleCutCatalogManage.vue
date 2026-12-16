<!--
文件用途：独立维护部件、裁剪类型或裁片中的一种基础资料目录。
文件版本：1.3.0
功能目的：将可复用基础档案按业务功能分开管理，供款式部件裁剪构成引用。
设计思路：通过固定路由属性选择一种目录；共享展示和表单代码，但每种资料使用独立菜单、权限和数据库表。
实现方法：按 kind 调用白名单目录 API，服务端生成数字编码和助记码建议，并执行引用检查、启停和审计。
关键约束：本页面只维护全局目录，不编辑款式部件、裁剪类型适用范围或裁片组合关系；款式侧统一在部件裁剪构成中配置。
依赖与引用：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md；Docs/API/款式部件裁片API.md；Docs/规范/前端规范.md
初始开发人员：Codex（智能体）
初始开发时间：2026-11-25
当前责任人：JY
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-09
修改标记：ZY-ERP-20261201-裁剪类型资料审计列及全列宽度适配；基础目录增删改权限拆分；ZY-ERP-20261209-业务新增表单键盘录入
最近测试时间：2026-12-09
测试人员：JY；AI辅助执行：Codex
测试状态：前端构建及模拟接口键盘测试通过；真实浏览器和业务验收待完成
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节；Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
-->
<script setup lang="ts">
import StandardStatusAction from '../components/StandardStatusAction.vue'
import { confirmStatusChange } from '../utils/statusConfirmation'
// 新增模式下提供可发现的键盘录入提示。
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import '../assets/standard-list-fill.css'
import { computed, ref, watch } from 'vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import { PlusOutlined } from '@ant-design/icons-vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import FoundationTable from '../components/FoundationTable.vue'
import PermissionGate from '../components/PermissionGate.vue'
import { foundationError, foundationRequest } from '../utils/foundation'
import { can } from '../utils/perms'

type CatalogKind = 'part' | 'cutType' | 'piece'
type CatalogRow = { id: string; code: string; mnemonicCode: string; name: string; status: string; sortOrder: number; remark: string; referenceCount: number; creatorName?: string; createTime?: string; updaterName?: string; updateTime?: string }
type CatalogForm = { id?: string; code?: string; name: string; mnemonicCode: string; sortOrder: number; remark: string }

const props = defineProps<{ kind: CatalogKind }>()
const labels: Record<CatalogKind, { title: string; listPermission: string; addPermission: string; editPermission: string; removePermission: string }> = {
  part: { title: '部件资料', listPermission: 'rd:component:list', addPermission: 'rd:component:add', editPermission: 'rd:component:edit', removePermission: 'rd:component:remove' },
  cutType: { title: '裁剪类型资料', listPermission: 'rd:cut-type:list', addPermission: 'rd:cut-type:add', editPermission: 'rd:cut-type:edit', removePermission: 'rd:cut-type:remove' },
  piece: { title: '裁片资料', listPermission: 'rd:pattern-piece:list', addPermission: 'rd:pattern-piece:add', editPermission: 'rd:pattern-piece:edit', removePermission: 'rd:pattern-piece:remove' },
}
const endpoint = '/rd/style-cut'
const title = computed(() => labels[props.kind].title)
const canList = computed(() => can(labels[props.kind].listPermission))
// 操作按钮与服务端一致：目录可见权限和对应单项操作权限必须同时具备。
const canEdit = computed(() => canList.value && can(labels[props.kind].editPermission))
const rows = ref<CatalogRow[]>([])
const loading = ref(false)
const keyword = ref('')
const statusFilter = ref<string>()
const dialogOpen = ref(false)
const editing = ref(false)
const saving = ref(false)
let mnemonicRequest = 0
let mnemonicTimer: ReturnType<typeof setTimeout> | undefined
const mnemonicManual = ref(false)
let generatedForName = ''
const form = ref<CatalogForm>({ name: '', mnemonicCode: '', sortOrder: 0, remark: '' })
const columns = computed(() => [
  { key: 'code', title: '编码', width: 130, minWidth: 110 },
  { key: 'mnemonicCode', title: '助记码', width: 140, minWidth: 90 },
  { key: 'name', title: '名称', width: 210, minWidth: 105 },
  { key: 'referenceCount', title: '款式引用数', width: 120, minWidth: 120, numeric: true },
  { key: 'sortOrder', title: '排序', width: 90, minWidth: 70, numeric: true },
  { key: 'status', title: '状态', width: 110, minWidth: 80 },
  { key: 'remark', title: '备注', width: 220, minWidth: 100 },
  // 裁剪类型需可追溯维护人员和时间；列设置默认隐藏，避免常用列表过宽。
  ...(props.kind === 'cutType' ? [
    { key: 'creatorName', title: '创建人', width: 140, minWidth: 100, defaultVisible: false },
    { key: 'createTime', title: '创建时间', width: 180, minWidth: 150, defaultVisible: false },
    { key: 'updaterName', title: '最后修改人', width: 140, minWidth: 128, defaultVisible: false },
    { key: 'updateTime', title: '最后修改时间', width: 180, minWidth: 150, defaultVisible: false },
  ] : []),
])

let loadSequence = 0
// 每个目录单独缓存最近一次完整列表；再次切换时立即展示并在后台刷新。
const catalogCache: Partial<Record<CatalogKind, CatalogRow[]>> = {}
/** 查询仅应用最近一次请求的结果，避免快速切换目录时旧请求覆盖当前列表。 */
async function load(background = false) {
  const sequence = ++loadSequence
  const kind = props.kind
  const search = keyword.value.trim()
  loading.value = !background
  try {
    const result = await foundationRequest<CatalogRow[]>('get', `${endpoint}/catalog/${kind}`, search ? { keyword: search } : undefined)
    if (sequence === loadSequence && kind === props.kind) {
      if (!search) catalogCache[kind] = result || []
      rows.value = (result || []).filter(row => !statusFilter.value || row.status === statusFilter.value)
    }
  } catch (error) {
    if (sequence === loadSequence) message.error(foundationError(error))
  } finally {
    if (sequence === loadSequence) loading.value = false
  }
}

/** 新建时编码可手填，也可由后端按规则生成；名称变更后预览助记码。 */
function add() {
  mnemonicRequest++
  clearTimeout(mnemonicTimer)
  mnemonicManual.value = false
  generatedForName = ''
  editing.value = false
  form.value = { name: '', mnemonicCode: '', sortOrder: 0, remark: '' }
  dialogOpen.value = true
}

/** 编辑时保留已有编码和助记码，允许手工修改。 */
function edit(row: CatalogRow) {
  mnemonicRequest++
  clearTimeout(mnemonicTimer)
  mnemonicManual.value = false
  generatedForName = row.name.trim()
  editing.value = true
  form.value = { id: row.id, code: row.code, name: row.name, mnemonicCode: row.mnemonicCode || '', sortOrder: row.sortOrder, remark: row.remark || '' }
  dialogOpen.value = true
}

/** 使用服务端统一拼音规则生成助记码预览，避免浏览器自行拼音与后端规则不一致。 */
async function previewMnemonic(force = false) {
  const name = form.value.name.trim()
  if (!name || (!force && (mnemonicManual.value || generatedForName === name))) return
  if (force) mnemonicManual.value = false
  const request = ++mnemonicRequest
  const formAtRequest = form.value
  try {
    const result = await foundationRequest<string>('get', `${endpoint}/catalog/${props.kind}/mnemonic-preview`, { name })
    if (request === mnemonicRequest && form.value === formAtRequest && form.value.name.trim() === name && !mnemonicManual.value) {
      form.value.mnemonicCode = result || ''
      generatedForName = name
    }
  } catch (error) {
    if (request === mnemonicRequest && form.value === formAtRequest) message.error(foundationError(error))
  }
}

/** 输入停顿后按当前名称生成；新请求和手动输入会使旧结果失效。 */
watch(() => form.value.name, (name) => {
  clearTimeout(mnemonicTimer)
  mnemonicRequest++
  if (!dialogOpen.value || mnemonicManual.value) return
  if (!name.trim()) {
    form.value.mnemonicCode = ''
    generatedForName = ''
    return
  }
  mnemonicTimer = setTimeout(() => { void previewMnemonic() }, 300)
})

function editMnemonic() {
  mnemonicRequest++
  clearTimeout(mnemonicTimer)
  mnemonicManual.value = Boolean(form.value.mnemonicCode.trim())
  if (!mnemonicManual.value) void previewMnemonic()
}

/** 保存当前类型目录后回读，避免本地显示与服务端唯一性、编码规则脱节。 */
async function save(continueAdding = false) {
  if (saving.value) return
  const name = form.value.name.trim()
  if (!name) { message.warning(`请填写${title.value}名称`); return }
  saving.value = true
  try {
    clearTimeout(mnemonicTimer)
    if (!mnemonicManual.value && generatedForName !== name) {
      // 保存时直接留空，让后端按最新名称生成，避免等待中的预览结果造成旧值写入。
      mnemonicRequest++
      form.value.mnemonicCode = ''
    }
    const body = { name, code: form.value.code?.trim() || (editing.value ? '' : undefined), mnemonicCode: form.value.mnemonicCode.trim(), sortOrder: form.value.sortOrder, remark: form.value.remark.trim() }
    await foundationRequest(editing.value ? 'put' : 'post', editing.value ? `${endpoint}/catalog/${props.kind}/${form.value.id}` : `${endpoint}/catalog/${props.kind}`, body)
    if (continueAdding && !editing.value) {
      mnemonicRequest++
      mnemonicManual.value = false
      generatedForName = ''
      form.value = { name: '', mnemonicCode: '', sortOrder: 0, remark: '' }
    } else {
      dialogOpen.value = false
    }
    message.success(editing.value ? '资料已保存' : '资料已新增')
    await load()
  } catch (error) {
    message.error(foundationError(error))
  } finally {
    saving.value = false
  }
}

/** 停用保留历史引用；启用后资料可以用于后续款式组成。 */
function toggleStatus(row: CatalogRow) {
  const next = row.status === '0' ? '1' : '0'
  return confirmStatusChange({
    title: next === '0' ? `启用${title.value}` : `停用${title.value}`,
    content: next === '0' ? `确认启用“${row.name}”吗？` : `确认停用“${row.name}”吗？已有款式组成会保留，但不能在新组成中选择。`,
    okText: '确认', cancelText: '取消',
    onOk: async () => {
      await foundationRequest('put', `${endpoint}/catalog/${props.kind}/${row.id}/status`, { status: next })
      message.success(next === '0' ? '已启用' : '已停用')
      await load()
    },
  })
}

/** 已被款式组成引用的目录项仅可停用；后端仍重新查询引用数并以外键兜底。 */
function remove(row: CatalogRow) {
  if (row.referenceCount > 0) {
    message.info(`“${row.name}”已被 ${row.referenceCount} 条款式组成引用，不能删除；可停用。`)
    return
  }
  Modal.confirm({
    title: `删除${title.value}`,
    content: `确认删除“${row.name}”吗？删除后无法恢复。`,
    okText: '确认删除', cancelText: '取消', okButtonProps: { danger: true },
    onOk: async () => {
      await foundationRequest('delete', `${endpoint}/catalog/${props.kind}/${row.id}`)
      message.success('资料已删除')
      await load()
    },
  })
}

/** 三个路由复用同一页面实例；切换时先显示该目录缓存，再向服务器刷新。 */
watch(() => props.kind, (kind) => {
  keyword.value = ''
  statusFilter.value = undefined
  const cached = catalogCache[kind]
  rows.value = cached || []
  dialogOpen.value = false
  void load(Boolean(cached))
}, { immediate: true })
</script>

<template>
  <StandardListLayout>
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear :placeholder="`搜索${title}编码、助记码或名称`" style="width:340px" @press-enter="load()" /></label>
      <label class="zy-filter-field"><span>状态</span><a-select v-model:value="statusFilter" allow-clear placeholder="全部状态" style="width:140px"><a-select-option value="0">启用</a-select-option><a-select-option value="1">停用</a-select-option></a-select></label>
      <a-button type="primary" :loading="loading" @click="load()">查询</a-button>
      <a-button @click="keyword='';statusFilter=undefined;load()">重置</a-button>
    </template>
    <template #default>
      <FoundationTable :storage-key="`style_cut_catalog_${kind}`" :columns="columns" :rows="rows" :loading="loading" :action-width="160">
        <template #actions><PermissionGate :permissions="[labels[props.kind].listPermission, labels[props.kind].addPermission]"><a-button type="primary" @click="add"><template #icon><PlusOutlined /></template>新增{{ title }}</a-button></PermissionGate></template>
        <template #cell="{column,row}">
          <template v-if="column.key==='status'"><StandardStatusAction :checked="row.status==='0'" :disabled="!canEdit" :change-status="() => toggleStatus(row)" /></template>
          <template v-else>{{ row[String(column.key)] ?? '—' }}</template>
        </template>
        <template #action="{row}"><a-space><PermissionGate :permissions="[labels[props.kind].listPermission, labels[props.kind].editPermission]"><a-button type="primary" size="small" @click="edit(row)">编辑</a-button></PermissionGate><PermissionGate :permissions="[labels[props.kind].listPermission, labels[props.kind].removePermission]"><a-button danger size="small" @click="remove(row)">删除</a-button></PermissionGate></a-space></template>
      </FoundationTable>
      <a-alert class="catalog-hint" type="info" show-icon :message="`${title}是可复用的独立基础资料；编码可自行填写或按参数规则自动生成，助记码按名称生成后可编辑。`" />
    </template>
  </StandardListLayout>
  <a-modal :open="dialogOpen" :title="`${editing?'编辑':'新增'}${title}`" :width="620" :mask-closable="false" :keyboard="false" @cancel="dialogOpen=false">
    <a-form layout="vertical" v-business-form-keyboard="{ enabled: dialogOpen && !editing && !saving && canList && can(labels[props.kind].addPermission), submit: () => save(false) }"><StandardFormKeyboardHint v-if="dialogOpen && !editing && !saving && canList && can(labels[props.kind].addPermission)" action="保存" />
      <a-form-item label="编码"><a-input v-model:value="form.code" :maxlength="20" placeholder="编码可手填；自动编码开启时留空生成" /></a-form-item>
      <a-form-item :label="`${title}名称`" required><a-input v-model:value="form.name" :maxlength="kind==='piece'?100:80" :placeholder="`请输入${title}名称`" @blur="previewMnemonic()" /></a-form-item>
      <a-form-item label="助记码"><a-input v-model:value="form.mnemonicCode" :maxlength="100" placeholder="随名称自动生成，可手动编辑" @change="editMnemonic" /><div class="mnemonic-tools"><span>随名称自动生成；手动修改后保留填写内容。</span><a-button type="link" size="small" @click="previewMnemonic(true)">按名称重新生成</a-button></div></a-form-item>
      <a-form-item label="排序"><a-input-number v-model:value="form.sortOrder" :min="0" :max="1000000" :precision="0" style="width:100%" /></a-form-item>
      <a-form-item label="备注"><a-textarea v-model:value="form.remark" :maxlength="500" :rows="3" show-count /></a-form-item>
    </a-form>
    <template #footer><a-button :disabled="saving" @click="dialogOpen=false">取消</a-button><a-button v-if="!editing && kind==='piece'" :disabled="saving" @click="save(true)">保存并新增</a-button><a-button type="primary" :loading="saving" @click="save(false)">保存</a-button></template>
  </a-modal>
</template>

<style scoped>
.catalog-hint { margin-top: 14px; }
.mnemonic-tools { display: flex; align-items: center; justify-content: space-between; gap: 8px; color: #8c8c8c; font-size: 12px; }
</style>
