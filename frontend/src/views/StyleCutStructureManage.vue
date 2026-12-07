<!--
文件用途：在同一款式配置中维护款式部件、裁剪类型、裁片与分包组合关系。
文件版本：1.1.0
功能目的：把款式使用的部件、每个部件适用的裁剪类型、裁片、单件用片数和组合分包关系一次配置完成。
设计思路：部件、裁剪类型和裁片作为独立基础资料；款式关系以“款式→部件→裁剪类型→分包组→裁片”树形结构存储，列表和画布共用同一份关系数据。
实现方法：读取当前用户可管理的单款和只读目录选项；构成写入带修订号、权限校验和业务审计。
关键约束：不同裁剪类型下的部件/裁片组成互不假定相同；套装按子款单独维护；保存失败不伪装成功；画布拖放只在同一部件和裁剪类型内调整分包组。
依赖与引用：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md；Docs/API/款式部件裁片API.md；Docs/规范/前端规范.md
初始开发人员：Codex（智能体）
初始开发时间：2026-11-25
当前责任人：JY
最近修改人员：Codex（智能体）
AI辅助工具：Codex（智能体）
最近修改时间：2026-11-27
修改标记：ZY-ERP-20261127-目录选项显示数字编码和助记码并支持助记码搜索
最近测试时间：2026-11-27
测试人员：Codex（开发自测）
测试状态：npm run build 的 TypeScript 检查与 Vite 生产构建通过；实际目录选择交互待 JY 验收
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节
-->
<script setup lang="ts">
import '../assets/standard-list-fill.css'
import { computed, nextTick, onActivated, onMounted, ref, watch } from 'vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import { PlusOutlined } from '@ant-design/icons-vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import FoundationTable from '../components/FoundationTable.vue'
import StandardPicker from '../components/StandardPicker.vue'
import { foundationError, foundationRequest } from '../utils/foundation'
import { can } from '../utils/perms'

defineOptions({ name: 'StyleCutStructureManage' })

type CatalogKind = 'part' | 'cutType' | 'piece'
type CatalogOption = { id: string; code: string; mnemonicCode: string; name: string; status: string; sortOrder: number }
type StyleOption = { id: string; styleCode: string; styleName: string; categoryId: string; categoryName?: string; customerName?: string; configured?: boolean; documentCode?: string; documentStatus?: string; documentRevision?: string }
type PieceRow = { id?: string; localKey?: string; pieceId?: string; code?: string; mnemonicCode?: string; name?: string; status?: string; quantity: number; sortOrder: number }
type BundleRow = { id?: string; localKey?: string; name: string; sortOrder: number; pieces: PieceRow[] }
type CutTypeRow = { id?: string; localKey?: string; cutTypeId?: string; code?: string; mnemonicCode?: string; name?: string; status?: string; sortOrder: number; bundles: BundleRow[] }
type PartRow = { id?: string; localKey?: string; componentId?: string; code?: string; mnemonicCode?: string; name?: string; status?: string; sortOrder: number; cutTypes: CutTypeRow[] }
type Structure = { style: StyleOption; revision: string; parts: PartRow[]; remark?: string; documentCode?: string; documentStatus?: string }
type DraggedPiece = { cutType: CutTypeRow; piece: PieceRow } | undefined

const endpoint = '/rd/style-cut'
const canAdd = computed(() => can('rd:style-cut-composition:add'))
const canEdit = computed(() => !!structure.value && structure.value.documentStatus === 'draft' && can(Number(structure.value.revision) === 0 ? 'rd:style-cut-composition:add' : 'rd:style-cut-composition:edit'))
const canReview = computed(() => can('rd:style-cut-composition:review'))
const canRemove = computed(() => can('rd:style-cut-composition:remove'))
const editing = ref(false)
const creating = ref(false)
type StyleCategory = { id: string; parentId?: string | null; schemeId: string; schemeName: string; name: string }
type PickerNode = { orgId: string; orgName: string; children: PickerNode[] }
const pickerOpen = ref(false)
const pickerSelected = ref<string[]>([])
const styleCategories = ref<StyleCategory[]>([])
const categoryInvalid = ref(false)
const categoryRestricted = ref(false)
const pickerTree = computed<PickerNode[]>(() => {
  const schemes = new Map<string, PickerNode>(), nodes = new Map<string, PickerNode>()
  for (const c of styleCategories.value) {
    if (!schemes.has(c.schemeId)) schemes.set(c.schemeId, { orgId: `scheme:${c.schemeId}`, orgName: c.schemeName, children: [] })
    nodes.set(c.id, { orgId: c.id, orgName: c.name, children: [] })
  }
  for (const c of styleCategories.value) (nodes.get(c.parentId || '') || schemes.get(c.schemeId))?.children.push(nodes.get(c.id)!)
  return [...schemes.values()]
})
const pickerItems = computed(() => {
  const visibleIds = new Set(styleCategories.value.map(c => c.id))
  return styles.value.filter(row => visibleIds.has(row.categoryId)).map(row => ({ id: row.id, orgId: row.categoryId, name: row.styleName, code: row.styleCode, category: row.categoryName || '—', customer: row.customerName || '—', disabled: !!row.configured && row.id !== styleId.value, state: row.configured ? '已配置' : '可配置', searchText: [row.styleCode, row.styleName, row.categoryName, row.customerName].join(' ') }))
})
const pickerColumns = [{title:'款号',dataIndex:'code',key:'code'}, {title:'款式名称',dataIndex:'name',key:'name'}, {title:'分类',dataIndex:'category',key:'category'}, {title:'客户',dataIndex:'customer',key:'customer'}, {title:'配置状态',dataIndex:'state',key:'state'}]
/** 打开时读取当前款式作为临时选择，取消不会修改配置。 */
async function showStylePicker() {
  try {
    const data = await foundationRequest<{rows: StyleCategory[]; schemeId: string; invalid: boolean; restricted: boolean}>('get', `${endpoint}/cut-composition/style-categories`)
    categoryInvalid.value = data.invalid
    categoryRestricted.value = data.restricted
    styleCategories.value = data.invalid ? [] : (data.rows || []).map(c => ({ ...c, id: String(c.id), schemeId: String(c.schemeId), parentId: c.parentId == null ? null : String(c.parentId) })).filter(c => !data.schemeId || c.schemeId === String(data.schemeId))
    pickerSelected.value = styleId.value ? [styleId.value] : []
    pickerOpen.value = true
  } catch (error) { message.error(foundationError(error)) }
}
const keyword = ref('')
const appliedKeyword = ref('')
const columns = [
  { key: 'documentCode', title: '构成单号', width: 190 },
  { key: 'documentStatus', title: '状态', width: 100 },
  { key: 'styleCode', title: '款号', width: 160 },
  { key: 'styleName', title: '款式名称', width: 220 },
  { key: 'categoryName', title: '分类', width: 160 },
  { key: 'customerName', title: '客户', width: 180 },
  { key: 'creatorName', title: '创建人', width: 120 },
  { key: 'createTime', title: '创建时间', width: 180 },
  { key: 'reviewerName', title: '审核人', width: 120 },
  { key: 'reviewTime', title: '审核时间', width: 180 },
]
const configuredStyles = computed(() => styles.value.filter(row => row.configured && `${row.styleCode} ${row.styleName}`.toLowerCase().includes(appliedKeyword.value.toLowerCase())))
const styles = ref<StyleOption[]>([])
const styleId = ref<string>()
const structure = ref<Structure>()
const savedDraftSnapshot = ref('')
const loading = ref(false)
const saving = ref(false)
const catalogs = ref<Record<CatalogKind, CatalogOption[]>>({ part: [], cutType: [], piece: [] })
let activatedOnce = false
/** 返回构成标签时仅刷新基础资料，不重读或覆盖正在编辑的构成草稿。 */
onActivated(async () => {
  if (!activatedOnce) { activatedOnce = true; return }
  try {
    const [part, cutType, piece] = await Promise.all([
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/part`),
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/cutType`),
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/piece`),
    ])
    catalogs.value = { part: part || [], cutType: cutType || [], piece: piece || [] }
  } catch (error) { message.error(foundationError(error)) }
})
const dragged = ref<DraggedPiece>()
const structureDraft = computed(() => structure.value)
// 总览使用服务端保存响应的独立快照，后续表单编辑不会改变已展示的保存结果。
const savedOverview = ref<Structure>()
const overviewOpen = ref(false)
const overviewGroups = computed(() => {
  const result = new Map<string, { id: string; name: string; parts: { id: string; name: string; bundles: BundleRow[] }[] }>()
  for (const part of savedOverview.value?.parts || []) for (const type of part.cutTypes) {
    const id = type.cutTypeId || type.id || type.localKey || ''
    if (!result.has(id)) result.set(id, { id, name: type.name || '未命名类型', parts: [] })
    result.get(id)!.parts.push({ id: part.id || part.localKey || part.componentId || '', name: part.name || '未命名部件', bundles: type.bundles })
  }
  return [...result.values()]
})

// 仅控制显示范围，切换类型不会修改或过滤保存数据。
const viewCutType = ref<string>()
const configuredTypes = computed(() => {
  const seen = new Map<string, string>()
  for (const part of structure.value?.parts || []) for (const type of part.cutTypes) if (type.cutTypeId) seen.set(type.cutTypeId, type.name || '未命名类型')
  return [...seen].map(([value, label]) => ({ value, label }))
})

// 三级卡片选择仅影响当前视图；失效选择自动回退到第一个有效节点。
const overviewTypeId = computed(() => configuredTypes.value.some(item => item.value === viewCutType.value) ? viewCutType.value : configuredTypes.value[0]?.value)
const overviewParts = computed(() => (structure.value?.parts || []).filter(part => part.cutTypes.some(type => type.cutTypeId === overviewTypeId.value)))
const overviewTypeSearch = ref('')
const overviewPartSearch = ref('')
const overviewPieceSearch = ref('')
const visibleOverviewTypes = computed(() => configuredTypes.value.filter(item => item.label.toLowerCase().includes(overviewTypeSearch.value.trim().toLowerCase())))
const visibleOverviewParts = computed(() => overviewParts.value.filter(part => `${part.code || ''} ${part.name || ''}`.toLowerCase().includes(overviewPartSearch.value.trim().toLowerCase())))
const overviewPartId = ref<string>()
const overviewPart = computed(() => overviewParts.value.find(part => part.componentId === overviewPartId.value) || overviewParts.value[0])
const overviewPieces = computed(() => overviewPart.value?.cutTypes.find(type => type.cutTypeId === overviewTypeId.value)?.bundles.flatMap(bundle => bundle.pieces) || [])
const visibleOverviewPieces = computed(() => overviewPieces.value.filter(piece => `${piece.code || ''} ${piece.name || ''}`.toLowerCase().includes(overviewPieceSearch.value.trim().toLowerCase())))
function selectOverviewType(id: string) { viewCutType.value = id; overviewPartId.value = undefined; overviewPartSearch.value = ''; overviewPieceSearch.value = '' }
function selectOverviewPart(part: PartRow) { overviewPartId.value = part.componentId; overviewPieceSearch.value = '' }

const selectedStyle = computed(() => styles.value.find(row => row.id === styleId.value))
let localKeySequence = 0

/** 本地未保存关系行需要稳定的前端 key；兼容内网 HTTP 页面无法调用 randomUUID 的浏览器上下文。 */
function newLocalKey() {
  localKeySequence += 1
  return `local-${Date.now()}-${localKeySequence}`
}

/** 加载可访问单款及三类只读基础资料；款式部件和裁剪关系在本页统一配置。 */
async function loadBase() {
  loading.value = true
  try {
    const [styleRows, partRows, typeRows, pieceRows] = await Promise.all([
      foundationRequest<StyleOption[]>('get', `${endpoint}/cut-composition/styles`),
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/part`),
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/cutType`),
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/piece`),
    ])
    styles.value = styleRows || []
    catalogs.value = { part: partRows || [], cutType: typeRows || [], piece: pieceRows || [] }

  } catch (error) {
    message.error(foundationError(error))
  } finally {
    loading.value = false
  }
}

/** 读当前款完整配置树；画布与列表共用此对象，不各存一份配置。 */
async function loadStructure() {
  if (!styleId.value) return
  loading.value = true
  try {
    const result = await foundationRequest<{ style: StyleOption; revision: string; parts: PartRow[]; remark?: string; documentCode?: string; documentStatus?: string }>('get', `${endpoint}/cut-composition/${styleId.value}`)
    structure.value = { ...result, revision: String(result.revision), parts: result.parts || [] }
    savedDraftSnapshot.value = JSON.stringify(structure.value)
  } catch (error) {
    structure.value = undefined
    message.error(foundationError(error))
  } finally {
    loading.value = false
  }
}

/** 原子提交款式所有部件及下级裁剪树；一张表单只推进一个修订号。 */
async function saveStructure() {
  if (!canEdit.value || !styleId.value || !structureDraft.value || saving.value) return
  if (structureDraft.value.parts.some(part => !part.componentId)) { message.warning('请先为每个部件选择部件资料'); return }
  if (new Set(structureDraft.value.parts.map(part => part.componentId)).size !== structureDraft.value.parts.length) { message.warning('同一款式不能重复添加同一个部件'); return }
  if (structureDraft.value.parts.some(part => part.cutTypes.some(type => !type.cutTypeId))) { message.warning('请先为每条款式裁剪类型关系选择裁剪类型'); return }
  if (structureDraft.value.parts.some(part => part.cutTypes.some(type => type.bundles.some(bundle => bundle.pieces.length === 0)))) { message.warning('每个分包组至少要包含一个裁片'); return }
  if (structureDraft.value.parts.some(part => part.cutTypes.some(type => type.bundles.some(bundle => bundle.pieces.some(piece => !piece.pieceId))))) { message.warning('请先为每个裁片行选择裁片资料'); return }
  saving.value = true
  try {
    const saved = await foundationRequest<{ style: StyleOption; revision: string; parts: PartRow[]; remark?: string; documentCode?: string; documentStatus?: string }>('put', `${endpoint}/cut-composition/${styleId.value}`, {
      revision: structureDraft.value.revision,
      remark: structureDraft.value.remark || '',
      parts: structureDraft.value.parts.map(part => ({
        id: part.id,
        componentId: part.componentId,
        sortOrder: part.sortOrder,
        cutTypes: part.cutTypes.map((type, typeIndex) => ({
          id: type.id,
          cutTypeId: type.cutTypeId,
          sortOrder: typeIndex,
          bundles: type.bundles.map((bundle, bundleIndex) => ({
            id: bundle.id,
            name: bundle.name,
            sortOrder: bundleIndex,
            pieces: bundle.pieces.map((piece, pieceIndex) => ({ id: piece.id, pieceId: piece.pieceId, quantity: piece.quantity, sortOrder: pieceIndex })),
          })),
        })),
      })),
    })
    structure.value = { ...saved, revision: String(saved.revision), parts: saved.parts || [] }
    savedDraftSnapshot.value = JSON.stringify(structure.value)
    message.success('款式部件裁剪构成已保存')
    await loadBaseCatalogs()
    const row = styles.value.find(item => item.id === styleId.value)
    if (row) { row.configured = true; row.documentCode = saved.documentCode; row.documentStatus = saved.documentStatus; row.documentRevision = String(saved.revision) }
    try { styles.value = await foundationRequest<StyleOption[]>('get', `${endpoint}/cut-composition/styles`) || [] }
    catch { message.warning('保存成功，列表信息刷新失败，请稍后重新打开页面') }
    creating.value = false
    savedOverview.value = JSON.parse(JSON.stringify(saved)) as Structure
    Modal.confirm({ title: '保存成功', content: '是否查看本款完整的裁剪构成？', okText: '查看构成', cancelText: '继续编辑', onOk: () => { overviewOpen.value = true } })
  } catch (error) {
    const text = foundationError(error)
    message.error(text)
    if (text.includes('其他人员修改')) await loadStructure()
  } finally {
    saving.value = false
  }
}

/** 保存后仅刷新目录展示值，避免重新加载而覆盖刚回读的关系树。 */
async function loadBaseCatalogs() {
  try {
    const [partRows, typeRows, pieceRows] = await Promise.all([
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/part`),
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/cutType`),
      foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/piece`),
    ])
    catalogs.value = { part: partRows || [], cutType: typeRows || [], piece: pieceRows || [] }
  } catch (error) { message.error(foundationError(error)) }
}

/** 切换款式前先加载新构成；款式身份由选择器确定，不能通过名称拼接推断。 */
async function changeStyle() {
  structure.value = undefined
  await loadStructure()
}

/** 删除已保存草稿，服务端再次锁定并检查状态、修订及引用约束。 */
function deleteDocument(row: StyleOption) {
  if (!row.documentRevision || !row.documentCode) { message.warning('请刷新列表后重试'); return }
  Modal.confirm({ title: '删除构成单', content: `确认删除 ${row.documentCode || row.styleCode} 的构成配置？部件、裁片和组合关系将被移除。`, okText: '删除', cancelText: '取消', okButtonProps: { danger: true }, async onOk() {
    try { await foundationRequest('delete', `${endpoint}/cut-composition/${row.id}?revision=${encodeURIComponent(row.documentRevision!)}&documentCode=${encodeURIComponent(row.documentCode!)}`); message.success('构成单已删除'); await loadBase() }
    catch (error) { message.error(foundationError(error)); throw error }
  } })
}

/** 审核以列表中的单号和修订进行并发检查，失败不改变本地状态。 */
function reviewDocument(row: StyleOption) {
  if (!row.documentCode || !row.documentRevision) { message.warning('请刷新列表后重试'); return }
  Modal.confirm({ title: '审核构成单', content: `确认审核 ${row.documentCode}？审核后不能直接编辑或删除。`, okText: '审核', cancelText: '取消', async onOk() {
    try { await foundationRequest('post', `${endpoint}/cut-composition/${row.id}/review?revision=${encodeURIComponent(row.documentRevision!)}&documentCode=${encodeURIComponent(row.documentCode!)}`); message.success('审核成功'); await loadBase() }
    catch (error) { message.error(foundationError(error)); throw error }
  } })
}

/** 从列表进入指定款式，重新读取服务端构成。 */
async function openStyle(id: string) {
  if (!editing.value) creating.value = false
  styleId.value = id
  viewCutType.value = undefined
  packageTypeId.value = undefined
  packagePartId.value = undefined
  editing.value = true
  await changeStyle()
}

/** 新增时切换款式前保护本地已经配置的内容。 */
function selectNewStyle(value: unknown) {
  if (typeof value !== 'string' || value === styleId.value) return
  if (structure.value?.parts.length) {
    Modal.confirm({ title: '切换款式', content: '当前未保存的部件和裁片配置将丢失，确定切换吗？', onOk: () => openStyle(value) })
  } else void openStyle(value)
}

/** 返回前提示用户保存尚未提交的配置。 */
function backToList() {
  const close = () => { editing.value = false; structure.value = undefined; styleId.value = undefined; savedDraftSnapshot.value = '' }
  if (!structure.value || JSON.stringify(structure.value) === savedDraftSnapshot.value) { close(); return }
  Modal.confirm({ title: '放弃未保存的修改？', content: '返回列表后，本次未保存的修改将丢失。', okText: '放弃并返回', cancelText: '继续编辑', onOk: close })
}

// 批量配置先作为独立草稿；取消弹窗不改变当前款式构成。
const batchOpen = ref(false)
const batchType = ref<string>()
const batchTypes = ref<string[]>([])
const typeDrafts = ref<Record<string, {parts: string[]; pieces: Record<string, string[]>}>>({})
const batchParts = computed<string[]>({ get: () => batchType.value ? (typeDrafts.value[batchType.value]?.parts || []) : [], set: value => { if (batchType.value) { typeDrafts.value[batchType.value] ||= {parts: [], pieces: {}}; typeDrafts.value[batchType.value]!.parts = value } } })
const batchPieces = computed<Record<string, string[]>>({ get: () => batchType.value ? (typeDrafts.value[batchType.value]?.pieces || {}) : {}, set: value => { if (batchType.value) { typeDrafts.value[batchType.value] ||= {parts: [], pieces: {}}; typeDrafts.value[batchType.value]!.pieces = value } } })
/** 类型切换只改变当前页，分别保留每个类型的待添加内容。 */
function updateBatchTypes(ids: string[]) { batchTypes.value = ids; for (const id of ids) typeDrafts.value[id] ||= {parts: [], pieces: {}}; if (!batchType.value || !ids.includes(batchType.value)) batchType.value = ids[0] }
const typePickerOpen = ref(false)
const typePickerSelected = ref<string[]>([])
/** 已在单据中的类型不再作为新增项；从部件栏进入时保留本次正在配置的类型。 */
const availableBatchTypeItems = computed(() => {
  const used = new Set(configuredTypes.value.map(type => type.value))
  return catalogPickerItems(catalogs.value.cutType.filter(type => type.status === '0' && (!used.has(type.id) || batchTypes.value.includes(type.id))))
})
/** 已有草稿的类型移除前确认，取消时保留原选择与配置。 */
function confirmTypes(ids: string[]) {
  const removed = batchTypes.value.filter(id => !ids.includes(id) && (typeDrafts.value[id]?.parts.length || 0) > 0)
  const apply = () => { for (const id of batchTypes.value.filter(id => !ids.includes(id))) delete typeDrafts.value[id]; updateBatchTypes(ids) }
  if (removed.length) Modal.confirm({ title: '移除裁剪类型', content: '移除后该类型尚未添加的部件和裁片选择会丢失，确定移除吗？', onOk: apply })
  else apply()
}
function openTypePicker() { typePickerSelected.value = [...batchTypes.value]; typePickerOpen.value = true }
function typeStatus(id: string) { const d = typeDrafts.value[id]; return !d?.parts.length ? '待配置' : d.parts.every(part => (d.pieces[part]?.length || 0) > 0) ? '已配置' : '配置中' }
const completedTypes = computed(() => batchTypes.value.filter(id => typeStatus(id) === '已配置').length)
const partPickerOpen = ref(false)
const piecePickerOpen = ref(false)
const catalogPickerSelected = ref<string[]>([])
const piecePickerPartId = ref('')
const quickPieceOpen = ref(false)
const quickPieceName = ref('')
const quickPieceCode = ref('')
const quickPieceSaving = ref(false)
let quickPieceSelect: ((ids: string[]) => void) | undefined
/** 快速创建同时要求构成编辑权、裁片目录读取权及独立新增权；新项随后仅进入当前选择器草稿。 */
const canCreatePiece = computed(() => can('rd:pattern-piece:list') && can('rd:pattern-piece:add') && canEdit.value)
function openQuickPiece(addSelected: (ids: string[]) => void) {
  quickPieceSelect = addSelected
  quickPieceName.value = ''
  quickPieceCode.value = ''
  quickPieceOpen.value = true
}
async function createQuickPiece() {
  const name = quickPieceName.value.trim()
  if (!name) { message.warning('请填写裁片名称'); return }
  if (quickPieceSaving.value) return
  quickPieceSaving.value = true
  let createdId = ''
  try {
    createdId = await foundationRequest<string>('post', `${endpoint}/catalog/piece`, { name, code: quickPieceCode.value.trim() || undefined, mnemonicCode: '', sortOrder: 0, remark: '' })
    const pieces = await foundationRequest<CatalogOption[]>('get', `${endpoint}/catalog-options/piece`)
    catalogs.value.piece = pieces || []
    await nextTick()
    if (!createdId || !catalogs.value.piece.some(piece => piece.id === createdId && piece.status === '0')) throw new Error('新增裁片未出现在可选列表中')
    quickPieceSelect?.([createdId])
    quickPieceOpen.value = false
    message.success('裁片已新增并选中')
  } catch (error) {
    if (createdId) {
      quickPieceOpen.value = false
      message.warning('裁片已新增，但列表刷新失败；请切换页面返回后重新选择')
    } else message.error(foundationError(error))
  } finally { quickPieceSaving.value = false }
}
const catalogPickerColumns = [{ title: '编码', dataIndex: 'code', key: 'code' }, { title: '助记码', dataIndex: 'mnemonicCode', key: 'mnemonicCode' }, { title: '名称', dataIndex: 'name', key: 'name' }]
/** 公共选择器用稳定 ID 匹配，并按数字编码、助记码和名称搜索。 */
function catalogPickerItems(rows: CatalogOption[]) {
  return rows.map(row => ({ id: row.id, orgId: '', code: row.code, mnemonicCode: row.mnemonicCode, name: row.name, searchText: `${row.code} ${row.mnemonicCode} ${row.name}` }))
}
function openPartPicker() { catalogPickerSelected.value = [...batchParts.value]; partPickerOpen.value = true }
function openPiecePicker(partId: string) { piecePickerPartId.value = partId; catalogPickerSelected.value = [...(batchPieces.value[partId] || [])]; piecePickerOpen.value = true }
function confirmBatchParts(ids: string[]) { batchParts.value = ids; for (const id of Object.keys(batchPieces.value)) if (!ids.includes(id)) delete batchPieces.value[id] }
function confirmBatchPieces(ids: string[]) { if (piecePickerPartId.value) batchPieces.value[piecePickerPartId.value] = ids }
/** 弹窗内移除类型时复用已有确认逻辑，并只操作此次尚未添加的选择。 */
function removeBatchType(id: string) { confirmTypes(batchTypes.value.filter(typeId => typeId !== id)) }
/** 移除部件同时清除该类型下部件的裁片选择，其他类型不受影响。 */
function removeBatchPart(partId: string) {
  const typeId = batchType.value
  if (!typeId) return
  const draft = typeDrafts.value[typeId]
  if (!draft) return
  const apply = () => {
    const current = typeDrafts.value[typeId]
    if (!current) return
    current.parts = current.parts.filter(id => id !== partId)
    delete current.pieces[partId]
  }
  if (draft.pieces[partId]?.length) Modal.confirm({ title: '移除部件', content: '移除后，该部件已选择的裁片也会从本次配置中移除。', okText: '移除', cancelText: '取消', onOk: apply })
  else apply()
}
/** 仅从当前类型和部件的临时选择中移除裁片，不删除裁片基础资料。 */
function removeBatchPiece(partId: string, pieceId: string) {
  if (!batchType.value) return
  const draft = typeDrafts.value[batchType.value]
  if (draft) draft.pieces[partId] = (draft.pieces[partId] || []).filter(id => id !== pieceId)
}
const batchAvailableParts = computed(() => catalogs.value.part.filter(item => item.status === '0' && !structure.value?.parts.find(p => p.componentId === item.id)?.cutTypes.some(t => t.cutTypeId === batchType.value)))
/** 先选裁剪类型，再选择该类型下需要配置的部件与裁片。 */
function addComponent() {
  batchType.value = undefined
  batchTypes.value = []
  typeDrafts.value = {}
  batchOpen.value = true
}
/** 从当前类型继续添加部件；沿用多选部件和裁片的配置流程。 */
function addPartsForCurrentType() {
  const id = overviewTypeId.value
  if (!id) return
  addComponent(); updateBatchTypes([id]); batchType.value = id
}
const directPieceOpen = ref(false)
const directPieceSelection = ref<string[]>([])
const directPieceType = ref<CutTypeRow>()
const directPiecePart = ref<PartRow>()
const directPieceOptions = computed(() => {
  const used = new Set(directPieceType.value?.bundles.flatMap(bundle => bundle.pieces.map(piece => piece.pieceId)) || [])
  return catalogPickerItems(catalogs.value.piece.filter(piece => piece.status === '0' && !used.has(piece.id)))
})
/** 追加裁片时锁定当前部件和类型，每张新裁片默认独立分包。 */
function openDirectPiecePicker() {
  directPiecePart.value = overviewPart.value
  directPieceType.value = overviewPart.value?.cutTypes.find(type => type.cutTypeId === overviewTypeId.value)
  directPieceSelection.value = []
  if (directPieceType.value) directPieceOpen.value = true
}
function addDirectPieces(ids: string[]) {
  const type = directPieceType.value
  const part = directPiecePart.value
  if (!type || !part || !structure.value?.parts.includes(part) || !part.cutTypes.includes(type)) { message.warning('当前部件已变化，请重新选择'); return }
  const used = new Set(type.bundles.flatMap(bundle => bundle.pieces.map(piece => piece.pieceId)))
  const selected = ids.map(id => catalogs.value.piece.find(piece => piece.id === id && piece.status === '0' && !used.has(id)))
  if (selected.some(piece => !piece) || new Set(ids).size !== ids.length) { message.warning('裁片已变化，请重新选择'); return }
  for (const piece of selected) if (piece) type.bundles.push({ localKey: newLocalKey(), name: '', sortOrder: type.bundles.length, pieces: [{ localKey: newLocalKey(), pieceId: piece.id, code: piece.code, name: piece.name, status: piece.status, quantity: 1, sortOrder: 0 }] })
}

/** 批量添加默认每个裁片独立成组；用户可在画布中拖动合组。 */
function applyBatch() {
  const tree = structure.value
  if (!tree || !batchTypes.value.length) { message.warning('请至少选择一个裁剪类型'); return }
  // 先检查所有类型，任何一项不完整时不修改已有构成。
  for (const typeId of batchTypes.value) {
    const type = catalogs.value.cutType.find(item => item.id === typeId && item.status === '0')
    const draft = typeDrafts.value[typeId]
    if (!type || !draft?.parts.length) { message.warning(`请为“${type?.name || '裁剪类型'}”选择部件`); batchType.value = typeId; return }
    for (const partId of draft.parts) {
      if (!catalogs.value.part.some(item => item.id === partId && item.status === '0') || tree.parts.find(p => p.componentId === partId)?.cutTypes.some(t => t.cutTypeId === typeId)) { message.warning('部件或裁剪类型已发生变化，请重新选择'); batchType.value = typeId; return }
      if (!draft.pieces[partId]?.length || draft.pieces[partId]!.some(id => !catalogs.value.piece.some(piece => piece.id === id && piece.status === '0'))) { message.warning(`请为“${type.name}”的每个部件选择有效裁片`); batchType.value = typeId; return }
    }
  }
  for (const typeId of batchTypes.value) {
    const type = catalogs.value.cutType.find(item => item.id === typeId)!
    const draft = typeDrafts.value[typeId]!
    for (const partId of draft.parts) {
      const source = catalogs.value.part.find(item => item.id === partId)!
      let part = tree.parts.find(item => item.componentId === partId)
      if (!part) { part = { localKey: newLocalKey(), componentId: source.id, code: source.code, name: source.name, status: source.status, sortOrder: tree.parts.length, cutTypes: [] }; tree.parts.push(part) }
      const bundles = (draft.pieces[partId] || []).map((id, index) => {
        const piece = catalogs.value.piece.find(item => item.id === id)!
        return { localKey: newLocalKey(), name: '', sortOrder: index, pieces: [{ localKey: newLocalKey(), pieceId: piece.id, code: piece.code, name: piece.name, status: piece.status, quantity: 1, sortOrder: 0 }] }
      })
      part.cutTypes.push({ localKey: newLocalKey(), cutTypeId: type.id, code: type.code, name: type.name, status: type.status, sortOrder: part.cutTypes.length, bundles })
    }
  }
  batchOpen.value = false
}

/** 从当前款式移除该裁剪类型及其下全部构成；不影响基础资料或其他类型。 */
function removeOverviewType(typeId: string, name: string) {
  const affected = (structure.value?.parts || []).filter(part => part.cutTypes.some(type => type.cutTypeId === typeId))
  const pieceCount = affected.reduce((total, part) => total + (part.cutTypes.find(type => type.cutTypeId === typeId)?.bundles.reduce((n, bundle) => n + bundle.pieces.length, 0) || 0), 0)
  confirmLocalRemove('移除裁剪类型', `将从本款移除“${name}”及其 ${affected.length} 个部件、${pieceCount} 种裁片和分包关系，保存后生效。`, () => {
    const parts = structure.value?.parts
    if (!parts) return
    for (const part of [...parts]) {
      const index = part.cutTypes.findIndex(type => type.cutTypeId === typeId)
      if (index >= 0) part.cutTypes.splice(index, 1)
      if (!part.cutTypes.length) parts.splice(parts.indexOf(part), 1)
    }
    if (viewCutType.value === typeId) viewCutType.value = undefined
    if (packageTypeId.value === typeId) { packageTypeId.value = undefined; packagePartId.value = undefined; selectedPackagePieces.value = [] }
  })
}

/** 移除某裁剪类型的部件关系；其他类型保持原样。 */
function removeTypePart(part: PartRow, typeId: string) {
  confirmLocalRemove('移除部件配置', `将移除此类型下“${part.name || '该部件'}”的裁片配置，保存后生效。`, () => {
    const parts = structure.value?.parts
    if (!parts) return
    const index = part.cutTypes.findIndex(type => type.cutTypeId === typeId)
    if (index >= 0) part.cutTypes.splice(index, 1)
    if (!part.cutTypes.length) parts.splice(parts.indexOf(part), 1)
  })
}

/** 移除当前部件类型下的裁片；末种裁片移除时一并移除空类型和空部件关系。 */
function removeOverviewPiece(part: PartRow, typeId: string, piece: PieceRow) {
  const type = part.cutTypes.find(item => item.cutTypeId === typeId)
  const bundle = type?.bundles.find(item => item.pieces.includes(piece))
  if (!type || !bundle) return
  const last = type.bundles.reduce((count, item) => count + item.pieces.length, 0) === 1
  const detail = last ? `移除“${piece.name || '该裁片'}”后，此部件在当前裁剪类型下将没有裁片，该类型下的部件配置也会移除。保存后生效。` : `将从当前部件和裁剪类型中移除“${piece.name || '该裁片'}”，其分包组合会随之调整。保存后生效。`
  confirmLocalRemove('移除裁片', detail, () => {
    bundle.pieces.splice(bundle.pieces.indexOf(piece), 1)
    if (!bundle.pieces.length) type.bundles.splice(type.bundles.indexOf(bundle), 1)
    if (!type.bundles.length) part.cutTypes.splice(part.cutTypes.indexOf(type), 1)
    const parts = structure.value?.parts
    if (!part.cutTypes.length && parts) parts.splice(parts.indexOf(part), 1)
    selectedPackagePieces.value = selectedPackagePieces.value.filter(id => id !== pieceKey(piece))
  })
}

/** 将裁片移动到同一裁剪类型的另一组合组；保留关系ID以便服务器稳定更新。 */
function movePiece(type: CutTypeRow, piece: PieceRow, destination: BundleRow) {
  const source = type.bundles.find(bundle => bundle.pieces.includes(piece))
  if (!source || source === destination) return
  source.pieces.splice(source.pieces.indexOf(piece), 1)
  piece.sortOrder = destination.pieces.length
  destination.pieces.push(piece)
  // 原组合不再含裁片时移除空组合，避免留下无法保存的空卡片。
  if (!source.pieces.length) type.bundles.splice(type.bundles.indexOf(source), 1)
}

// 裁片包步骤只定位已有的类型和部件；所有操作仍修改同一份构成草稿。
const packageTypeSearch = ref('')
const packagePartSearch = ref('')
const packageTypeId = ref<string>()
const packagePartId = ref<string>()
const packagePartOptions = computed(() => (structure.value?.parts || []).filter(part => part.cutTypes.some(type => type.cutTypeId === packageTypeId.value)).map(part => ({ value: part.componentId!, label: part.name || '未命名部件', pieceCount: part.cutTypes.find(type => type.cutTypeId === packageTypeId.value)?.bundles.reduce((count, bundle) => count + bundle.pieces.length, 0) || 0 })))
const visiblePackageTypes = computed(() => configuredTypes.value.filter(item => item.label.toLowerCase().includes(packageTypeSearch.value.trim().toLowerCase())))
const visiblePackageParts = computed(() => packagePartOptions.value.filter(item => item.label.toLowerCase().includes(packagePartSearch.value.trim().toLowerCase())))
const packageType = computed(() => structure.value?.parts.find(part => part.componentId === packagePartId.value)?.cutTypes.find(type => type.cutTypeId === packageTypeId.value))
const selectedPackagePieces = ref<string[]>([])
// 数据回读、首次添加或移除后，保持可见的有效类型和部件；已有有效选择不强制切换。
watch(configuredTypes, types => {
  if (!types.some(type => type.value === packageTypeId.value)) {
    packageTypeId.value = types[0]?.value
    packagePartId.value = undefined
    selectedPackagePieces.value = []
  }
}, { immediate: true })
watch(packagePartOptions, parts => {
  if (!parts.some(part => part.value === packagePartId.value)) {
    packagePartId.value = parts[0]?.value
    selectedPackagePieces.value = []
  }
}, { immediate: true })
// 按钮属于独立裁片栏，只统计当前仍独立分包的已选裁片。
const selectedIndependentPieces = computed(() => (packageType.value?.bundles || []).filter(bundle => bundle.pieces.length === 1).map(bundle => bundle.pieces[0]!).filter(piece => selectedPackagePieces.value.includes(pieceKey(piece))))
/** 类型变化时选择该类型的第一个部件，防止误操作上一个类型。 */
function changePackageType(value: unknown) { packageTypeId.value = typeof value === 'string' ? value : undefined; packagePartId.value = packagePartOptions.value[0]?.value; packagePartSearch.value = ''; selectedPackagePieces.value = [] }
function pieceKey(piece: PieceRow) { return piece.id || piece.localKey || '' }
function mergeSelectedPieces() {
  const type = packageType.value
  if (!type || selectedIndependentPieces.value.length < 2) { message.warning('请至少选择两张独立裁片'); return }
  const pieces = [...selectedIndependentPieces.value]
  if (pieces.length < 2) return
  const dest = type.bundles.find(b => b.pieces.includes(pieces[0]!))!
  for (const piece of pieces.slice(1)) movePiece(type, piece, dest)
  const mergedKeys = new Set(pieces.map(pieceKey))
  selectedPackagePieces.value = selectedPackagePieces.value.filter(key => !mergedKeys.has(key))
}
/** 将组内裁片拆回独立裁片，不修改用片数。 */
function splitPiece(type: CutTypeRow, piece: PieceRow) {
  const source = type.bundles.find(bundle => bundle.pieces.includes(piece))
  if (!source || source.pieces.length < 2) return
  const dest: BundleRow = { localKey: newLocalKey(), name: '', sortOrder: type.bundles.length, pieces: [] }
  type.bundles.push(dest); movePiece(type, piece, dest)
}
function openPackageSection() {
  if (!packageTypeId.value || !configuredTypes.value.some(type => type.value === packageTypeId.value)) changePackageType(configuredTypes.value[0]?.value)
  documentScroll('cut-packages')
}

/** 拖动被勾选的裁片时携带当前范围内全部勾选项；未勾选时只移动本张。 */
function draggedPieces(type: CutTypeRow) {
  const item = dragged.value
  if (!item || item.cutType !== type || !canEdit.value) return []
  return selectedPackagePieces.value.includes(pieceKey(item.piece))
    ? type.bundles.flatMap(bundle => bundle.pieces).filter(piece => selectedPackagePieces.value.includes(pieceKey(piece)))
    : [item.piece]
}
function dropPiece(type: CutTypeRow, destination: BundleRow) {
  const pieces = draggedPieces(type)
  dragged.value = undefined
  for (const piece of pieces) movePiece(type, piece, destination)
  if (pieces.length) selectedPackagePieces.value = []
}
/** 拖到右侧空白投放区时新建一包；至少两张，且先一次收集再修改源组合。 */
function dropToNewPackage(type: CutTypeRow) {
  const pieces = draggedPieces(type)
  dragged.value = undefined
  if (pieces.length < 2) { message.warning('请先勾选至少两种裁片，再拖到此处合包'); return }
  const destination: BundleRow = { localKey: newLocalKey(), name: '', sortOrder: type.bundles.length, pieces: [] }
  type.bundles.push(destination)
  for (const piece of pieces) movePiece(type, piece, destination)
  selectedPackagePieces.value = []
}

/** 删除当前裁剪构成节点前确认；保存后端成功前服务端仍保留原关系。 */
function confirmLocalRemove(title: string, detail: string, remove: () => void) {
  Modal.confirm({ title, content: detail, okText: '移除', cancelText: '取消', okButtonProps: { danger: true }, onOk: remove })
}

/** 左侧导航跳转到同一配置单的对应区域。 */
function documentScroll(id: string) { document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' }) }
onMounted(loadBase)
</script>

<template>
  <StandardListLayout>
    <template #filters>
      <template v-if="!editing"><label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" placeholder="搜索款号或名称" allow-clear style="width:320px" @press-enter="appliedKeyword=keyword.trim()" /></label></template>

    </template>

    <template #default>
      <FoundationTable v-if="!editing" storage-key="style_cut_composition" :columns="columns" :rows="configuredStyles" :loading="loading" :action-width="260">
        <template #actions><a-button v-if="canAdd" type="primary" @click="creating = true; editing = true; styleId = undefined; structure = undefined"><template #icon><PlusOutlined /></template>新增款式构成</a-button><a-button type="primary" @click="appliedKeyword=keyword.trim()">查询</a-button><a-button @click="keyword='';appliedKeyword=''">重置</a-button></template>
        <template #cell="{column,row}">{{ column.key==='documentStatus' ? (row.documentStatus==='draft' ? '草稿' : row.documentStatus==='approved' ? '已审核' : row.documentStatus) : (row[String(column.key)] ?? '—') }}</template>
        <template #action="{row}"><a-space><a-button type="primary" size="small" @click="openStyle(row.id)">{{ can('rd:style-cut-composition:edit') && row.documentStatus==='draft' ? '编辑' : '查看' }}</a-button><a-button v-if="canReview && row.documentStatus==='draft'" size="small" @click="reviewDocument(row)">审核</a-button><a-button v-if="canRemove" danger size="small" :disabled="row.documentStatus!=='draft'" @click="deleteDocument(row)">删除</a-button></a-space></template>
      </FoundationTable>
      <section v-if="editing" class="editor-shell">
      <div class="editor-layout"><aside class="editor-nav"><div class="nav-kicker">款式裁剪构成</div><strong>{{ creating ? '新增构成' : '编辑构成' }}</strong><p>按顺序选择款式并配置裁片。</p><button type="button" @click="documentScroll('cut-basic')"><b>01</b><span>款式信息<small>选择款式与填写备注</small></span></button><button type="button" @click="documentScroll('cut-config')"><b>02</b><span>部件与裁片<small>查看类型、部件与裁片</small></span></button><button type="button" @click="openPackageSection"><b>03</b><span>裁片包构成<small>调整独立分包与合包</small></span></button></aside>
      <div class="style-structure">
        <div class="editor-heading"><div><h2>{{ creating ? '新增款式部件裁剪构成' : '款式部件裁剪构成' }}</h2><p>选择款式，按部件配置裁剪类型与裁片，确认后保存。</p></div></div>
        <a-card id="cut-basic" title="款式信息" size="small" class="style-info">
          <div class="basic-row"><a-form layout="vertical" class="style-choice"><a-form-item label="款式 / 子款" required>
            <a-space><a-input :value="selectedStyle ? `${selectedStyle.styleCode} · ${selectedStyle.styleName}` : ''" readonly placeholder="请选择款式或子款" style="width:360px" /><a-button v-if="creating" @click="showStylePicker">{{ styleId ? '更换款式' : '选择款式' }}</a-button></a-space>
          </a-form-item></a-form>
          <div class="style-fields"><div><label>款号</label><span>{{ selectedStyle?.styleCode || '—' }}</span></div><div><label>款式名称</label><span>{{ selectedStyle?.styleName || '—' }}</span></div><div><label>款式分类</label><span>{{ selectedStyle?.categoryName || '—' }}</span></div><div><label>客户</label><span>{{ selectedStyle?.customerName || '—' }}</span></div></div></div>
          <div class="remark-field"><label>备注</label><a-textarea v-if="structureDraft" v-model:value="structureDraft.remark" :disabled="!canEdit" :maxlength="500" show-count :rows="2" placeholder="填写裁剪构成的说明（选填）" /><span v-else class="muted">选择款式后可填写备注</span></div>
        </a-card>
        <div v-if="!styleId" class="empty-state">请选择款式或套装子款，开始配置部件裁剪构成。</div>
        <template v-else-if="structureDraft">
          <div id="cut-config" class="structure-toolbar">
            <div class="section-heading"><strong>② 部件与裁片</strong><span class="muted">按裁剪类型和部件查看裁片，可调整用片数或移除。</span></div>
            <a-button :disabled="!canEdit" @click="addComponent"><template #icon><PlusOutlined /></template>选择类型并配置</a-button>
          </div>

          <div v-if="loading" class="empty-state">正在读取款式构成…</div>
          <div v-else-if="structureDraft.parts.length===0" class="start-panel"><strong>开始配置这款的裁剪构成</strong><p>先选择面布、里布等裁剪类型，再批量选择部件和裁片。</p><a-button type="primary" :disabled="!canEdit" @click="addComponent"><template #icon><PlusOutlined /></template>选择裁剪类型并配置</a-button></div>
          <div v-else class="three-cards">
            <section class="level-card"><header><div><small>01 / 类型</small><strong>裁剪类型</strong></div><a-button size="small" type="primary" ghost :disabled="!canEdit" @click="addComponent">＋ 添加</a-button></header><a-input v-model:value="overviewTypeSearch" allow-clear placeholder="搜索裁剪类型" /><div class="level-scroll"><div v-for="type in visibleOverviewTypes" :key="type.value" class="level-row" :class="{active: overviewTypeId===type.value}"><button type="button" class="level-select" @click="selectOverviewType(type.value)"><span>{{ type.label }}</span><small>{{ structureDraft.parts.filter(part=>part.cutTypes.some(t=>t.cutTypeId===type.value)).length }} 个部件</small></button><a-button type="text" danger size="small" :disabled="!canEdit" :aria-label="`移除${type.label}`" @click="removeOverviewType(type.value,type.label)">移除</a-button></div><a-empty v-if="!visibleOverviewTypes.length" description="没有匹配的类型" /></div></section>
            <section class="level-card"><header><div><small>02 / 部件</small><strong>部件</strong></div><a-button size="small" type="primary" ghost :disabled="!canEdit || !overviewTypeId" @click="addPartsForCurrentType">＋ 添加</a-button></header><a-input v-model:value="overviewPartSearch" allow-clear placeholder="搜索部件数字编码、助记码或名称" /><div class="level-scroll"><div v-for="part in visibleOverviewParts" :key="part.id||part.localKey" class="level-row" :class="{active: overviewPart===part}"><button type="button" class="level-select" @click="selectOverviewPart(part)"><span>{{ part.name }}</span><small>{{ part.cutTypes.find(t=>t.cutTypeId===overviewTypeId)?.bundles.reduce((n,b)=>n+b.pieces.length,0) }} 种裁片</small></button><a-button type="text" danger size="small" :disabled="!canEdit || !overviewTypeId" :aria-label="`移除${part.name || '部件'}`" @click="removeTypePart(part,overviewTypeId!)">移除</a-button></div><a-empty v-if="!visibleOverviewParts.length" description="没有匹配的部件" /></div></section>
            <section class="level-card piece-level"><header><div><small>03 / 裁片</small><strong>裁片</strong></div><a-button v-if="overviewPart && overviewTypeId" type="primary" ghost size="small" :disabled="!canEdit" @click="openDirectPiecePicker">＋ 添加裁片</a-button></header><div class="piece-context">{{ configuredTypes.find(t=>t.value===overviewTypeId)?.label || '—' }} <span> / </span> {{ overviewPart?.name || '—' }} <small>共 {{ overviewPieces.length }} 种裁片</small></div><a-input v-model:value="overviewPieceSearch" allow-clear placeholder="搜索裁片数字编码、助记码或名称" /><div class="level-scroll"><div v-if="overviewPart && overviewTypeId" class="piece-grid"><article v-for="piece in visibleOverviewPieces" :key="piece.id||piece.localKey" class="piece-level-item"><div class="piece-card-head"><strong>{{ piece.name || '未命名裁片' }}</strong><a-button type="text" danger size="small" :disabled="!canEdit" :aria-label="`移除${piece.name || '裁片'}`" @click="removeOverviewPiece(overviewPart!,overviewTypeId!,piece)">移除</a-button></div><div class="piece-meta"><span class="piece-quantity-label">单件用片</span><div class="piece-quantity-control"><a-input-number v-model:value="piece.quantity" size="small" :disabled="!canEdit" :min="1" :max="1000" :precision="0" :aria-label="`${piece.name || '裁片'}单件用片数`" /><span>片/件</span></div></div></article></div><a-empty v-if="!overviewPart || !visibleOverviewPieces.length" :description="overviewPart ? '没有匹配的裁片' : '请选择类型和部件'" /></div></section>
          </div>
          <section id="cut-packages" class="package-section"><div class="package-heading"><div><strong>③ 裁片包构成</strong><p>按裁剪类型和部件调整；独立裁片各自分包，拖到一起可合包。</p></div></div>
            <div class="three-cards package-layout"><section class="level-card"><header><div><small>01 / 类型</small><strong>裁剪类型</strong></div><span class="count-pill">{{ configuredTypes.length }}</span></header><a-input v-model:value="packageTypeSearch" allow-clear placeholder="搜索裁剪类型" /><div class="level-scroll"><button v-for="type in visiblePackageTypes" :key="type.value" type="button" class="level-item" :class="{active:packageTypeId===type.value}" @click="changePackageType(type.value)"><span>{{ type.label }}</span><small>{{ (structureDraft.parts.filter(part=>part.cutTypes.some(t=>t.cutTypeId===type.value))).length }} 个部件 ›</small></button><a-empty v-if="!visiblePackageTypes.length" description="没有匹配的类型" /></div></section>
            <section class="level-card"><header><div><small>02 / 部件</small><strong>部件</strong></div><span class="count-pill">{{ packagePartOptions.length }}</span></header><a-input v-model:value="packagePartSearch" allow-clear placeholder="搜索部件名称" /><div class="level-scroll"><button v-for="part in visiblePackageParts" :key="part.value" type="button" class="level-item" :class="{active:packagePartId===part.value}" @click="packagePartId=part.value;selectedPackagePieces=[]"><span>{{ part.label }}</span><small>{{ part.pieceCount }} 种裁片 ›</small></button><a-empty v-if="!visiblePackageParts.length" description="请先选择裁剪类型" /></div></section>
            <section class="level-card package-work"><header><div><small>03 / 分包</small><strong>裁片包</strong></div></header><div class="level-scroll">
            <div v-if="packageType" class="package-board"><div class="package-column"><div class="package-actions"><h4>独立裁片</h4><a-button size="small" type="primary" :disabled="!canEdit || selectedIndependentPieces.length<2" @click="mergeSelectedPieces">合包已选（{{ selectedIndependentPieces.length }}）</a-button></div><p class="muted">每种裁片单独分包；勾选多个后可合包，也可拖到其他裁片上。</p><div v-for="bundle in packageType.bundles.filter(b=>b.pieces.length===1)" :key="bundle.id||bundle.localKey" class="package-piece" @dragover.prevent @drop.stop="dropPiece(packageType!,bundle)"><a-checkbox :checked="selectedPackagePieces.includes(pieceKey(bundle.pieces[0]!))" :disabled="!canEdit" @change="(e:any)=>{const k=pieceKey(bundle.pieces[0]!);selectedPackagePieces=e.target.checked?[...selectedPackagePieces,k]:selectedPackagePieces.filter(x=>x!==k)}" /><span :draggable="canEdit" @dragstart="dragged={cutType:packageType!,piece:bundle.pieces[0]!}" @dragend="dragged=undefined">⋮⋮ {{ bundle.pieces[0]?.name || '未选择裁片' }}</span><small>{{ bundle.pieces[0]?.quantity }} 片/件</small></div><a-empty v-if="!packageType.bundles.some(b=>b.pieces.length===1)" description="暂无独立裁片" /></div>
            <div class="package-column package-drop-zone" @dragover.prevent @drop.prevent="dropToNewPackage(packageType!)"><h4>合包组合</h4><p class="muted">勾选多个后拖到空白处新建一包；拖到已有包可追加。</p><div class="package-drop-hint">将已勾选的裁片拖到这里，新建合包</div><div class="package-groups"><div v-for="(bundle,index) in packageType.bundles.filter(b=>b.pieces.length>1)" :key="bundle.id||bundle.localKey" class="package-group" @dragover.prevent @drop.stop="dropPiece(packageType!,bundle)"><div class="package-group-title"><strong>{{ bundle.name || `裁片包 ${index+1}` }}</strong><small>{{ bundle.pieces.length }} 种裁片</small></div><div class="package-piece-grid"><div v-for="piece in bundle.pieces" :key="piece.id||piece.localKey" class="package-piece"><a-checkbox :checked="selectedPackagePieces.includes(pieceKey(piece))" :disabled="!canEdit" @change="(e:any)=>{const k=pieceKey(piece);selectedPackagePieces=e.target.checked?[...selectedPackagePieces,k]:selectedPackagePieces.filter(x=>x!==k)}" /><span class="package-drag-handle" :title="`拖动${piece.name || '裁片'}到其他裁片包`" :draggable="canEdit" @dragstart="dragged={cutType:packageType!,piece}" @dragend="dragged=undefined">⋮⋮ {{ piece.name || '未命名裁片' }}</span><small>{{ piece.quantity }} 片/件</small><a-button type="link" size="small" :disabled="!canEdit" @click="splitPiece(packageType!,piece)">拆出</a-button></div></div></div></div><a-empty v-if="!packageType.bundles.some(b=>b.pieces.length>1)" description="暂无合包组合" /></div></div><a-empty v-else description="请选择裁剪类型和部件" /></div></section></div></section>
        </template>
        <div v-else class="empty-state">请选择款式后配置部件和裁剪构成。</div>
      </div></div>
      <footer class="editor-footer"><a-space><a-button :disabled="saving" @click="backToList">取消</a-button><a-button v-if="canEdit" type="primary" :disabled="!structureDraft || loading" :loading="saving" @click="saveStructure">保存</a-button></a-space></footer>
      </section>
    </template>
  </StandardListLayout>
    <a-modal v-model:open="overviewOpen" title="款式裁剪构成总览" :width="'min(1200px, 94vw)'" :footer="null" :body-style="{padding:'0'}">
      <div v-if="savedOverview" class="snapshot-view"><div class="snapshot-hero"><div><span>款式裁剪构成</span><h2>{{ savedOverview.style.styleCode }} · {{ savedOverview.style.styleName }}</h2><p>构成单号 {{ savedOverview.documentCode || '—' }} <template v-if="savedOverview.remark"> · {{ savedOverview.remark }}</template></p></div><div class="snapshot-total"><strong>{{ overviewGroups.length }}</strong><span>种裁剪类型</span></div></div>
        <div class="snapshot-content"><a-empty v-if="!overviewGroups.length" description="该款式暂无裁剪构成" /><section v-for="(type,typeIndex) in overviewGroups" :key="type.id" class="snapshot-type"><div class="snapshot-type-header"><div><span class="snapshot-number">{{ String(typeIndex+1).padStart(2,'0') }}</span><strong>{{ type.name }}</strong></div><small>{{ type.parts.length }} 个部件</small></div><div class="snapshot-parts"><article v-for="part in type.parts" :key="part.id" class="snapshot-part"><div class="snapshot-part-header"><strong>{{ part.name }}</strong><span>{{ part.bundles.length }} 个裁片包</span></div><div class="snapshot-bundles"><div v-for="(bundle,bundleIndex) in part.bundles" :key="bundle.id||bundle.localKey||bundleIndex" class="snapshot-bundle"><div class="snapshot-bundle-title"><span>{{ bundle.pieces.length>1 ? (bundle.name || `合包 ${bundleIndex+1}`) : '独立分包' }}</span><small>{{ bundle.pieces.length }} 种裁片</small></div><div class="snapshot-pieces"><span v-for="piece in bundle.pieces" :key="piece.id||piece.localKey||piece.pieceId" class="snapshot-piece">{{ piece.name || '未命名裁片' }} <small>× {{ piece.quantity }} 片/件</small></span></div></div></div></article></div></section></div>
        <div class="snapshot-footer"><a-button type="primary" @click="overviewOpen=false">关闭</a-button></div></div>
    </a-modal>
    <a-modal v-model:open="batchOpen" title="配置裁剪构成" :width="980" :mask-closable="false" ok-text="添加到构成" cancel-text="取消" @ok="applyBatch">
      <div class="batch-layout"><aside class="batch-sidebar"><div class="batch-side-head"><strong>裁剪类型</strong><a-button type="primary" ghost size="small" @click="openTypePicker">＋ 选择类型</a-button></div><p class="muted">一次选择本款需要的类型</p><div v-if="!batchTypes.length" class="batch-empty">请先选择裁剪类型</div><div v-for="id in batchTypes" :key="id" class="batch-type-entry" :class="{active: batchType===id}"><button type="button" class="batch-type-row" @click="batchType=id"><span>{{ catalogs.cutType.find(row=>row.id===id)?.name }}</span><small>{{ typeStatus(id) }}</small></button><a-button type="text" danger size="small" :aria-label="`移除${catalogs.cutType.find(row=>row.id===id)?.name || '裁剪类型'}`" @click="removeBatchType(id)">移除</a-button></div></aside>
      <main class="batch-main"><template v-if="batchType"><div class="batch-main-head"><div><strong>{{ catalogs.cutType.find(row=>row.id===batchType)?.name }}</strong><p>选择此类型使用的部件，并为每个部件选择裁片。</p></div><a-button type="primary" @click="openPartPicker">＋ 批量选择部件</a-button></div><a-empty v-if="!batchParts.length" description="尚未选择部件，请点击右上方按钮添加" /><div v-for="partId in batchParts" :key="partId" class="batch-part-row"><div><strong>{{ catalogs.part.find(row=>row.id===partId)?.name }}</strong><div class="batch-tags"><template v-if="batchPieces[partId]?.length"><a-tag v-for="id in batchPieces[partId]" :key="id" closable @close.prevent="removeBatchPiece(partId,id)">{{ catalogs.piece.find(row=>row.id===id)?.name }}</a-tag></template><span v-else class="muted">尚未选择裁片</span></div></div><a-space><a-button @click="openPiecePicker(partId)">{{ batchPieces[partId]?.length ? '修改裁片' : '选择裁片' }}</a-button><a-button danger @click="removeBatchPart(partId)">移除部件</a-button></a-space></div></template><a-empty v-else description="请先在左侧选择裁剪类型" /></main></div>
      <template #footer><div class="batch-footer"><span>已完成 {{ completedTypes }} / {{ batchTypes.length }} 种类型</span><a-space><a-button @click="batchOpen=false">取消</a-button><a-button type="primary" @click="applyBatch">添加到构成</a-button></a-space></div></template>
    </a-modal>
    <a-modal :open="quickPieceOpen" title="快速新增裁片" :z-index="1100" :mask-closable="false" :keyboard="false" :closable="!quickPieceSaving" :cancel-button-props="{ disabled: quickPieceSaving }" :confirm-loading="quickPieceSaving" @cancel="quickPieceOpen=false" @ok="createQuickPiece">
      <a-form layout="vertical"><a-form-item label="裁片编码"><a-input v-model:value="quickPieceCode" :maxlength="20" placeholder="自动编码时可留空，关闭自动编码须填写" /></a-form-item><a-form-item label="裁片名称" required><a-input v-model:value="quickPieceName" :maxlength="100" placeholder="输入裁片名称" @press-enter="createQuickPiece" /></a-form-item></a-form>
      <div class="muted">自动编码开启时可留空；助记码按名称生成，新增后自动选中。</div>
    </a-modal>
    <StandardPicker v-model:open="directPieceOpen" v-model="directPieceSelection" title="添加裁片" multiple hide-tree :tree="[]" :items="directPieceOptions" :columns="catalogPickerColumns" search-placeholder="搜索裁片数字编码、助记码或名称" :width="800" :page-size="20" :page-size-options="['10','20','50']" @confirm="addDirectPieces"><template #filters="{ addSelected }"><a-button v-if="canCreatePiece" size="small" type="primary" ghost style="margin-bottom:8px" @click="openQuickPiece(addSelected)">＋ 快速新增裁片</a-button><a-alert type="info" show-icon :message="`当前裁剪类型：${directPieceType?.name || '—'}　　当前部件：${directPiecePart?.name || '—'}`" /></template></StandardPicker>
    <StandardPicker v-model:open="typePickerOpen" v-model="typePickerSelected" title="选择裁剪类型" multiple hide-tree :tree="[]" :items="availableBatchTypeItems" :columns="catalogPickerColumns" search-placeholder="搜索裁剪类型数字编码、助记码或名称" :width="800" :page-size="20" :page-size-options="['10','20','50']" allow-empty @confirm="confirmTypes" />
    <StandardPicker v-model:open="partPickerOpen" v-model="catalogPickerSelected" title="选择部件" multiple hide-tree :tree="[]" :items="catalogPickerItems(batchAvailableParts)" :columns="catalogPickerColumns" search-placeholder="搜索部件数字编码、助记码或名称" :width="800" :page-size="20" :page-size-options="['10','20','50']" @confirm="confirmBatchParts"><template #filters><a-alert type="info" show-icon :message="`当前裁剪类型：${catalogs.cutType.find(row=>row.id===batchType)?.name || '—'}`" /></template></StandardPicker>
    <StandardPicker v-model:open="piecePickerOpen" v-model="catalogPickerSelected" title="选择裁片" multiple hide-tree :tree="[]" :items="catalogPickerItems(catalogs.piece.filter(row=>row.status==='0'))" :columns="catalogPickerColumns" search-placeholder="搜索裁片数字编码、助记码或名称" :width="800" :page-size="20" :page-size-options="['10','20','50']" @confirm="confirmBatchPieces"><template #filters="{ addSelected }"><a-button v-if="canCreatePiece" size="small" type="primary" ghost style="margin-bottom:8px" @click="openQuickPiece(addSelected)">＋ 快速新增裁片</a-button><a-alert type="info" show-icon :message="`当前裁剪类型：${catalogs.cutType.find(row=>row.id===batchType)?.name || '—'}　　当前部件：${catalogs.part.find(row=>row.id===piecePickerPartId)?.name || '—'}`" /></template></StandardPicker>
    <StandardPicker v-model:open="pickerOpen" v-model="pickerSelected" title="选择款式或子款" :width="'min(1150px, 94vw)'" :page-size="20" :page-size-options="['10','20','50']" :tree="pickerTree" :items="pickerItems" :columns="pickerColumns" tree-title="款式分类" search-placeholder="搜索款号、款式名称、客户或分类" dim-disabled-rows @confirm="ids => selectNewStyle(ids[0])">
      <template #filters><a-alert v-if="categoryInvalid" type="warning" show-icon message="默认款式分类无效或无权查看，请联系管理员。" /><a-alert v-else-if="categoryRestricted" type="info" show-icon message="仅显示有权查看的款式分类。" /></template>
    </StandardPicker>
</template>

<style scoped>
.snapshot-view{background:#f5f7fb}.snapshot-hero{display:flex;justify-content:space-between;gap:20px;align-items:center;padding:22px 26px;color:#fff;background:linear-gradient(120deg,#203d79,#3973c7)}.snapshot-hero span,.snapshot-hero p{color:#dbe8ff;font-size:12px}.snapshot-hero h2{color:#fff;font-size:20px;margin:5px 0}.snapshot-hero p{margin:0;white-space:pre-wrap;overflow-wrap:anywhere}.snapshot-total{display:flex;flex-direction:column;align-items:center;min-width:72px}.snapshot-total strong{font-size:26px}.snapshot-content{max-height:60vh;overflow:auto;padding:18px 22px}.snapshot-type{background:#fff;border:1px solid #e4eaf3;border-radius:10px;margin-bottom:14px;overflow:hidden}.snapshot-type-header,.snapshot-part-header,.snapshot-bundle-title{display:flex;align-items:center;justify-content:space-between;gap:10px}.snapshot-type-header{padding:12px 16px;background:#f2f6fd}.snapshot-type-header>div{display:flex;align-items:center;gap:10px}.snapshot-type-header small,.snapshot-part-header span,.snapshot-bundle-title small{color:#8794a8;font-size:12px}.snapshot-number{background:#dce9ff;color:#3269bc;border-radius:6px;padding:3px 7px}.snapshot-parts{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(320px,100%),1fr));gap:10px;padding:12px}.snapshot-part{border:1px solid #e8edf5;border-radius:8px;padding:12px;min-width:0}.snapshot-part-header{margin-bottom:10px}.snapshot-bundles{display:flex;flex-wrap:wrap;gap:8px}.snapshot-bundle{flex:1 1 180px;background:#f8faff;border:1px solid #e1eaf8;border-radius:7px;padding:8px;min-width:0}.snapshot-bundle-title{font-size:12px;color:#43608b;margin-bottom:7px}.snapshot-pieces{display:flex;flex-wrap:wrap;gap:5px}.snapshot-piece{display:inline-flex;align-items:center;gap:5px;max-width:100%;padding:4px 7px;border:1px solid #d9e7fc;border-radius:5px;background:#fff;color:#30465f;overflow-wrap:anywhere}.snapshot-piece small{color:#8794a8;white-space:nowrap}.snapshot-footer{display:flex;justify-content:flex-end;padding:12px 22px;background:#fff;border-top:1px solid #e7ebf2}.three-cards{height:max(420px,calc(100vh - 320px));min-height:0;display:grid;grid-template-columns:minmax(170px,220px) minmax(170px,220px) minmax(280px,1fr);gap:12px;align-items:stretch}.level-card{min-width:0;min-height:0;display:flex;flex-direction:column;border:1px solid #e5eaf2;border-radius:8px;background:#fff;padding:14px}.level-card header{margin-bottom:12px;display:flex;align-items:center;justify-content:space-between;gap:8px}.level-card header>div{display:flex;flex-direction:column;gap:2px}.level-card header small{color:#98a2b3;font-size:11px}.level-card header strong{font-size:15px;color:#263750}.level-card header span,.level-card p{color:#86909c;font-size:12px}.level-card p{margin:6px 0 12px}.level-scroll{overflow:auto;flex:1;min-height:0;margin-top:10px}.count-pill{padding:2px 8px;background:#f0f4fb;border-radius:12px}.piece-context{margin:-3px 0 10px;color:#345078;font-size:13px}.piece-context span,.piece-context small{color:#98a2b3}.piece-context small{margin-left:8px}.level-row{display:flex;align-items:center;gap:3px;border:1px solid #e9edf4;border-radius:6px;margin:6px 0;background:#fff}.level-row.active{border-color:#94b5ff;background:#eef4ff}.level-select{display:flex;justify-content:space-between;align-items:center;gap:4px;flex:1;min-width:0;border:0;background:transparent;text-align:left;padding:10px 5px 10px 8px;cursor:pointer}.level-select span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.level-select small{white-space:nowrap;color:#86909c}.level-row.active .level-select{color:#1e5eff}.level-row :deep(.ant-btn){padding-inline:4px;font-size:12px}.level-item{display:flex;justify-content:space-between;align-items:center;width:100%;border:1px solid #e9edf4;border-radius:6px;background:#fff;padding:10px;margin:6px 0;text-align:left;cursor:pointer}.level-item.active{border-color:#94b5ff;background:#eef4ff;color:#1e5eff}.level-item small{color:#86909c}.piece-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(145px,1fr));gap:8px;align-content:start}.piece-level-item{min-width:0;border:1px solid #dce8fa;border-left:3px solid #78a9ef;border-radius:7px;background:#f6f9ff;padding:7px 8px}.piece-level-item:nth-child(4n+2){background:#f4fbf8;border-color:#d7eee5;border-left-color:#68b79a}.piece-level-item:nth-child(4n+3){background:#fffbf3;border-color:#f4e8cf;border-left-color:#d9a95c}.piece-level-item:nth-child(4n){background:#faf7ff;border-color:#ebe2f6;border-left-color:#aa8bc9}.piece-level-item strong{font-size:13px;color:#334155;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.piece-level-item :deep(.ant-btn){padding-inline:2px;height:22px;font-size:12px}.piece-level-item .piece-card-head{display:flex;align-items:center;justify-content:space-between;gap:6px}.piece-level-item .piece-meta{display:flex;flex-direction:column;align-items:stretch;gap:4px;margin-top:6px;color:#738198;font-size:12px}.piece-quantity-label{line-height:18px;white-space:nowrap}.piece-quantity-control{display:flex;align-items:center;gap:6px;white-space:nowrap}.piece-quantity-control :deep(.ant-input-number){width:78px;min-width:78px}.piece-quantity-control>span{flex:none}@media(max-width:850px){.three-cards{height:auto;min-height:0;grid-template-columns:1fr}.piece-grid{grid-template-columns:repeat(auto-fill,minmax(145px,1fr))}}.composition-overview{display:flex;flex-direction:column;gap:12px}.overview-type{border:1px solid #e5eaf2;border-radius:8px;overflow:hidden}.overview-title,.overview-part-title{display:flex;align-items:center;justify-content:space-between;gap:12px}.overview-title{padding:10px 14px;background:#f4f7fc}.overview-part{padding:10px 14px;border-top:1px solid #edf0f5}.overview-pieces{display:flex;flex-wrap:wrap;gap:6px;margin-top:8px}.overview-piece{display:inline-flex;align-items:center;gap:6px;padding:4px 8px;border:1px solid #e5eaf2;border-radius:6px;background:#fff}.package-actions{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap}.package-actions h4{margin:0}.package-drop-hint{border:1px dashed #a8bff0;border-radius:6px;background:#f6f9ff;color:#5575aa;text-align:center;padding:10px;margin:8px 0;font-size:12px}.package-section{border-top:1px solid #edf0f5;margin-top:24px;padding-top:20px}.package-heading{display:flex;justify-content:space-between;gap:12px;align-items:center}.package-heading strong{font-size:16px}.package-heading p{font-size:12px;color:#86909c}.package-board{display:grid;grid-template-columns:minmax(200px,30%) minmax(0,1fr);gap:10px;margin-top:0;height:100%;min-height:0;align-items:stretch}.package-work .package-column{padding:10px;min-height:0;overflow:auto}.package-work .package-column p{line-height:1.4}.package-layout{margin-top:10px}.package-column{border:1px solid #e5eaf2;border-radius:8px;padding:14px;min-width:0}.package-column h4{margin:0 0 6px}.package-group-title{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:8px}.package-group-title small{color:#86909c;font-size:12px}.package-piece-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(180px,100%),1fr));gap:6px}.package-piece-grid .package-piece{min-width:0;flex-wrap:wrap;margin:0;padding:8px;background:#f6f9ff;border:1px solid #dce8fa;border-left:3px solid #78a9ef}.package-piece-grid .package-piece:nth-child(4n+2){background:#f4fbf8;border-color:#d7eee5;border-left-color:#68b79a}.package-piece-grid .package-piece:nth-child(4n+3){background:#fffbf3;border-color:#f4e8cf;border-left-color:#d9a95c}.package-piece-grid .package-piece:nth-child(4n){background:#faf7ff;border-color:#ebe2f6;border-left-color:#aa8bc9}.package-piece-grid .package-piece span{flex:1 1 90px;min-width:75px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;cursor:grab}.package-piece-grid .package-piece span:active{cursor:grabbing}.package-group:has(.package-piece[draggable=true]):hover{border-color:#91b5ff}.package-piece-grid .package-piece small{margin-left:24px}.package-piece-grid .package-piece :deep(.ant-btn){height:22px;padding:0 2px}.package-groups{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(250px,100%),1fr));gap:10px;align-items:start}.package-group{min-width:0;border:1px solid #c8d8ff;border-radius:6px;padding:10px;margin:0;background:#f8faff}.package-piece{display:flex;align-items:center;gap:8px;border:1px solid #e5eaf2;background:white;border-radius:6px;padding:8px;margin:6px 0}.package-piece span{flex:1;cursor:grab}.package-piece small{color:#86909c}@media(max-width:800px){.package-board{grid-template-columns:1fr;height:auto}.package-work .package-column{max-height:320px}}.type-view-filter{display:flex;align-items:center;gap:10px;margin:0 0 12px;flex-wrap:wrap}.batch-layout{display:grid;grid-template-columns:220px minmax(0,1fr);min-height:340px;border:1px solid #e5eaf2;border-radius:8px;overflow:hidden}.batch-sidebar{padding:14px;border-right:1px solid #e5eaf2;background:#fafbfe}.batch-side-head,.batch-main-head,.batch-part-row,.batch-footer{display:flex;align-items:center;justify-content:space-between;gap:12px}.batch-sidebar p{margin:6px 0 12px}.batch-empty{color:#98a2b3;padding:20px 0}.batch-type-row{width:100%;display:flex;justify-content:space-between;gap:8px;border:0;border-radius:6px;padding:10px;background:transparent;text-align:left;cursor:pointer}.batch-type-entry{display:flex;align-items:center;border-radius:6px}.batch-type-entry.active{background:#eaf1ff;color:#1e5eff}.batch-type-entry .batch-type-row{min-width:0;flex:1}.batch-type-entry .batch-type-row span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.batch-type-row small{color:#86909c}.batch-main{padding:16px;min-width:0}.batch-main-head p{color:#86909c;margin:4px 0 0}.batch-part-row{padding:14px 0;border-top:1px solid #edf0f5}.batch-main-head{padding-bottom:16px}.batch-footer{padding-top:4px;color:#738198}.compact-type{margin-top:12px;border:1px solid #e7ebf2;border-radius:8px;overflow:hidden}.compact-header{display:flex;align-items:center;gap:12px;padding:10px 14px;background:#f7f9fc}.compact-table{width:100%;border-collapse:collapse;text-align:left}.compact-table th,.compact-table td{padding:8px 14px;border-top:1px solid #edf0f5}.compact-table th{font-weight:500;color:#667085;background:#fcfcfd}.compact-table th:first-child{width:40%}.compact-table th:nth-child(2){width:20%}.batch-selection{margin-left:10px;color:#738198}.batch-tags{margin-top:8px;display:flex;flex-wrap:wrap;gap:6px}.editor-shell{height:100%;min-height:0;display:flex;flex-direction:column;background:#fff}.editor-layout{display:grid;grid-template-columns:190px minmax(0,1fr);flex:1;min-height:0}.editor-nav{padding:24px 14px;border-right:1px solid #edf0f5}.nav-kicker{color:#1e5eff;font-size:12px;margin-bottom:14px}.editor-nav>strong{font-size:16px}.editor-nav p{font-size:12px;color:#86909c;margin:12px 0 20px}.editor-nav button{display:flex;gap:12px;width:100%;padding:12px 8px;border:0;background:transparent;text-align:left;cursor:pointer;border-radius:6px}.editor-nav button:hover{background:#eef4ff}.editor-nav b{color:#1e5eff;background:#eaf1ff;padding:6px;border-radius:6px}.editor-nav button span{color:#344054}.editor-nav small{display:block;color:#98a2b3;margin-top:3px}.style-structure{min-height:0;overflow:auto;padding:18px 20px 28px}@media(max-width:760px){.editor-layout{grid-template-columns:1fr}.editor-nav{display:flex;gap:8px;padding:8px;border-right:0}.editor-nav p,.editor-nav>strong,.nav-kicker,.editor-nav small{display:none}.editor-nav button{width:auto}}.editor-footer{display:flex;justify-content:flex-end;align-items:center;flex:none;padding:12px 20px;background:#fff;border-top:1px solid #e6ebf2}.basic-row{display:flex;align-items:flex-start;gap:16px;flex-wrap:wrap;margin-bottom:12px}.style-choice{flex:1 1 330px;min-width:0}.style-choice :deep(.ant-form-item){margin-bottom:0}.style-choice :deep(.ant-space){display:flex}.style-choice :deep(.ant-space-item:first-child){flex:1;min-width:0}.style-choice :deep(.ant-input){width:100% !important}.style-fields{display:grid;flex:4 1 740px;grid-template-columns:repeat(4,minmax(120px,1fr));gap:12px 16px;padding:0}@media(max-width:1100px){.style-fields{grid-template-columns:repeat(auto-fit,minmax(160px,1fr))}}.style-fields div{display:flex;flex-direction:column;align-items:stretch;gap:4px;min-width:0}.style-fields label{color:#1d2939;font-size:14px;line-height:22px;white-space:nowrap}.style-fields span{display:block;box-sizing:border-box;min-width:0;height:32px;padding:4px 11px;border:1px solid #d9d9d9;border-radius:6px;background:#f5f5f5;color:#344054;line-height:22px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.remark-field label{color:#4e5969;font-size:13px}.remark-field label{display:block;margin-bottom:6px}.structure-toolbar{display:flex;align-items:center;justify-content:space-between;gap:16px;margin:0 0 12px}.structure-toolbar .section-heading{display:flex;flex-direction:column;gap:4px}.editor-heading{display:flex;justify-content:space-between;align-items:center;gap:16px;margin:0 0 18px}.editor-heading h2{font-size:20px;margin:0 0 4px;color:#1d2939}.editor-heading p,.start-panel p{color:#738198;margin:0}.style-info{margin-bottom:16px}.style-info :deep(.ant-form-item){margin-bottom:12px}.config-guide{display:flex;align-items:center;gap:8px;flex-wrap:wrap;padding:10px 14px;background:#f0f5ff;border:1px solid #d6e4ff;border-radius:6px;color:#244b8e}.config-guide span{font-weight:500}.config-guide i{font-style:normal;color:#91a7c6}.guide-note{margin:8px 0 12px;color:#738198;font-size:12px}.start-panel{background:#fff;border:1px dashed #b7c8ed;border-radius:10px;padding:48px 24px;text-align:center}.start-panel strong{display:block;font-size:16px;color:#344054}.start-panel p{margin:10px 0 20px}.muted,.canvas-footnote{color:#86909c;font-size:12px}.cut-hint{margin-bottom:12px}.part-list,.canvas-list{display:flex;flex-direction:column;gap:12px;padding-bottom:18px}.part-card,.canvas-part{border-color:#d9e4ff}.part-heading,.type-heading,.bundle-heading{display:flex;align-items:center;gap:10px;flex-wrap:wrap}.part-heading{margin-bottom:12px}.type-card,.canvas-type{margin-top:10px;background:#fafcff}.type-heading{margin-bottom:10px}.grow{flex:1}.nested-empty{padding:10px 0}.bundle-list{padding:10px 0;border-top:1px solid #edf0f5}.bundle-heading{margin-bottom:8px}.add-piece{margin-top:8px}.canvas-part :deep(.ant-card-head-title),.canvas-type :deep(.ant-card-head-title){display:flex;align-items:center;gap:10px}.canvas-node-label{white-space:nowrap;color:#52637a}.canvas-bundles{display:flex;align-items:stretch;gap:12px;overflow-x:auto;padding:4px 2px 12px;min-height:100px}.bundle-canvas{min-width:360px;max-width:500px;flex:1;background:#f8faff;border:1px dashed #9ab5ef}.piece-chip{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:8px;margin-bottom:8px;background:white;border:1px solid #d9e4ff;border-radius:6px;cursor:grab}.piece-chip:active{cursor:grabbing}.drop-placeholder{height:52px;display:grid;place-items:center;color:#86909c;border:1px dashed #c9d2e3;border-radius:4px}.canvas-footnote{padding-top:4px}.empty-state{padding:50px;text-align:center;color:#86909c}
</style>
