<!--
文件版本：1.0.0
文件用途：研发款式工艺方案列表、草稿编排及发布版本查询。
功能目的：按款式维护可复用的工序路线、执行和计价配置。
设计思路：工艺编排、整款总览和画布共用工序序列，节点顺序与显式前序分开维护。
实现方法：复用分区引导、标准列表、有序明细和选款组件，通过版本接口保存，已发布版本只读。
关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
依赖与引用：Docs/规划/系统与流程/生产流程规划.md；StyleProcessPlanController；frontend/src/components/StyleProcessCanvas.vue；frontend/src/components/StyleProcessOverview.vue；frontend/src/utils/styleProcessRoutes.ts。
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：JY；AI 辅助：Codex；修改时间：2026-12-15。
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
文件用途：研发款式工艺方案列表、草稿编排及发布版本查询。
功能目的：按款式维护可复用的工序路线、执行和计价配置。
设计思路：工艺编排、整款总览和画布共用工序序列，节点顺序与显式前序分开维护。
实现方法：复用分区引导、标准列表、有序明细和选款组件，通过版本接口保存，已发布版本只读。
依赖与引用：Docs/规划/系统与流程/生产流程规划.md；StyleProcessPlanController；frontend/src/components/StyleProcessCanvas.vue；frontend/src/components/StyleProcessOverview.vue；frontend/src/utils/styleProcessRoutes.ts。
维护责任：JY；AI 辅助：Codex；修改时间：2026-12-15。
最近修改：2026-12-15，Codex，接入公共本机备份与异常恢复。仅记录单据字段，恢复前核验当前来源。
依赖及测试：frontend/src/composables/useDocumentBackup.ts、frontend/src/components/DocumentRecovery.vue、frontend/src/components/DocumentBackupStatus.vue，见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。
2026-12-15，Codex 辅助：按适用对象提示裁剪类型来源，通过 StyleCutOverview 只读核对构成。测试见款式工艺方案功能任务。
2026-12-15，Codex 辅助：展示工段与工序业务关联，验证见生产业务关联设置功能任务。
2026-12-15，Codex 辅助：按版本和条目类型筛选引用，公共选择器展示松布范围、操作说明及现场预览。
-->
<script setup lang="ts">
import StyleCutOverview from '../components/StyleCutOverview.vue'
import type { Structure } from '../utils/styleCutStructure'
import DocumentBackupStatus from '../components/DocumentBackupStatus.vue'
import DocumentRecovery from '../components/DocumentRecovery.vue'
import { useDocumentBackup } from '../composables/useDocumentBackup'
import { computed, ref, toRaw, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { Modal, message } from 'ant-design-vue'
import { PlusOutlined } from '@ant-design/icons-vue'
import EditorSectionNav from '../components/EditorSectionNav.vue'
import StandardStatusBadge from '../components/StandardStatusBadge.vue'
import StandardEmptyState from '../components/StandardEmptyState.vue'
import StyleProcessOverview from '../components/StyleProcessOverview.vue'
import StyleProcessActions from '../components/StyleProcessActions.vue'
import { processRoutes, processBundles, type ProcessArea as Area } from '../utils/styleProcessRoutes'
import FoundationTable from '../components/FoundationTable.vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import StandardPicker from '../components/StandardPicker.vue'
import StyleProcessCanvas from '../components/StyleProcessCanvas.vue'
import { foundationError, foundationRequest } from '../utils/foundation'
import { can } from '../utils/perms'
import OperationGuidance from '../components/OperationGuidance.vue'
import { canUseEntry, controlLabel, entryLabel, fabricLabel, firstPieceTrialLabel, readEntry, sewingInspectionLabel, typeLabel, type RequirementEntry, type RequirementSummary, type RequirementVersion } from '../utils/styleRequirements'
import {
  areaLabel, graphError, processKey, sameRoute, transformNodes,
  type BusinessIdentity, type ProcessNode, type ProcessChange, type Price,
} from '../utils/styleProcessGraph'

type Style = { id: string; status?: string; styleCode: string; styleName: string; categoryName?: string }
type Composition = { code?: string; revision?: string; status?: string }
type CutTypeGroup = {id:string;name:string;enabled:boolean;areas:Area[]}
type View = 'list' | 'overview' | 'canvas'
type Operation = BusinessIdentity & { id: string; code: string; name: string; stageId: string; stageName: string; stageOrder: number; supportsTime: boolean; supportsCount: boolean }
type Options = { style: Style; composition: Composition; areas: Area[]; operations: Operation[] }
type Document = { name: string; capability: string; remark: string; nodes: ProcessNode[]; changes: ProcessChange[]; composition?: Composition; areas?: Area[]; requirementVersionId?: string; requirementVersion?: RequirementSummary; firstPieceRequirements?: RequirementEntry[]; sewingInspectionRequirements?: RequirementEntry[] }
type Summary = { id: string; planNo: string; styleId: string; styleCode: string; styleName: string; name: string; versionId: string; versionNo: number; state: string; publishedId?: string; publishedNo?: number; publishedName?: string; updateTime: string }
type Version = { id: string; versionNo: number; name: string; state: string; publishedTime?: string }
type Detail = { id: string; planNo: string; versionId: string; versionNo: number; state: string; revision: number; style: Style; document: Document; sourceId?: string; sourcePlanNo?: string; sourceVersionNo?: number }
const endpoint = '/rd/style-process'
const route = useRoute()
const router = useRouter()
const keyword = ref('')
const state = ref<string>()
const styles = ref<Style[]>([])
const styleFilter = ref<string>()
const rows = ref<Summary[]>([])
const listLoading = ref(false)
const busy = ref(false)
const editing = ref(false)
const style = ref<Style>()
const options = ref<Options>()
const detail = ref<Detail>()
const sourceId = ref<string>()
const baseline = ref('')
const view = ref<View>('list')
const stage = ref<string>()
const routeKey = ref('')
const bundlesOpen = ref(false)
const selection = ref<string[]>([])
const stylePicker = ref(false)
const pickerSelection = ref<string[]>([])
const historyOpen = ref(false)
const history = ref<Version[]>([])
const historyLoading = ref(false)
const copyOpen = ref(false)
const copyChoices = ref<Summary[]>([])
const copyVersion = ref<string>()
const draft = ref<Document>(freshDocument())
const columns = [
  { key: 'planNo', title: '方案编号', width: 145 },
  { key: 'styleCode', title: '款号', width: 125 },
  { key: 'styleName', title: '款名', width: 180 },
  { key: 'name', title: '方案名称', width: 210 },
  { key: 'versionNo', title: '当前版本', width: 115 },
  { key: 'state', title: '状态', width: 100 },
  { key: 'publishedNo', title: '最近发布版本', width: 135 },
  { key: 'updateTime', title: '更新时间', width: 165 },
]
const scopes = [{ value:'cut', label:'裁剪／布卷或裁床' }, { value:'component', label:'部件／裁剪类型' }, { value:'garment', label:'整衣／后整批次' }]
const bases = [{ value:'', label:'不限业务基准' }, { value:'received', label:'后道收货点数' }, { value:'inspection', label:'检验合格数' }]
const reportTargets = {cut:[{value:'roll',label:'布卷'},{value:'table',label:'裁床'},{value:'cutOrder',label:'实裁单'}],component:[{value:'workPackage',label:'部件作业包'}],garment:[{value:'garment',label:'整衣'},{value:'finishBatch',label:'后整批次'}]}
const executions = [{ value:'manual', label:'线下' }, { value:'hanger', label:'吊挂' }]
const accounting = [{ value:'person', label:'个人' }, { value:'team', label:'小组' }]
const stateLabel = (value: string) => value === 'published' ? '已发布' : '草稿'
const activeStyleId = computed(() => typeof route.query.styleId === 'string' ? route.query.styleId : undefined)
const editable = computed(() => detail.value ? detail.value.state === 'draft' && can('rd:style-process:edit') : can('rd:style-process:add'))
// 比较与备份共用可编辑字段，排除服务端附带的部件快照。恢复后撤销到原值也能识别。
function editableFields(doc: Document) {
  return { name: doc.name, capability: doc.capability, remark: doc.remark, nodes: doc.nodes, changes: doc.changes, requirementVersionId:doc.requirementVersionId }
}
const fingerprint = () => JSON.stringify([style.value?.id, sourceId.value, editableFields(draft.value)])
const dirty = computed(() => editing.value && baseline.value !== fingerprint())
const operationMap = computed(() => new Map((options.value?.operations ?? []).map(item => [item.id, item])))
const selectedNodes = computed(() => draft.value.nodes.filter(node => selection.value.includes(node.key)))
// 发布版优先显示当时保存的完整构成。旧发布版只能按当时的工序关系还原已知部件。
const areas = computed<Area[]>(() => {
  if (detail.value?.state !== 'published') return options.value?.areas ?? []
  if (draft.value.areas) return draft.value.areas
  const known = new Map<string,Area>()
  for (const node of draft.value.nodes) {
    if (node.scope !== 'component' || !node.relationId || !node.cutTypeId) continue
    known.set(node.relationId,{id:node.relationId,cutTypeId:node.cutTypeId,cutTypeName:node.cutTypeName || '裁剪类型',
      componentName:node.componentName || '部件',selectable:false,cutTypeEnabled:false})
  }
  return [...known.values()]
})
const areaById = computed(() => new Map(areas.value.map(area => [area.id,area])))
const cutTypes = computed(() => {
  const groups = new Map<string,CutTypeGroup>()
  for (const area of areas.value) {
    const group = groups.get(area.cutTypeId)
    if (group) group.areas.push(area)
    else groups.set(area.cutTypeId,{id:area.cutTypeId,name:area.cutTypeName,enabled:area.cutTypeEnabled,areas:[area]})
  }
  return [...groups.values()]
})
const nodeTypeId = (node: ProcessNode) => node.scope === 'component'
  ? areaById.value.get(node.relationId ?? '')?.cutTypeId ?? node.cutTypeId
  : node.cutTypeId
// 视图切换只影响显示，不切割草稿。总览与画布始终先呈现整款，以保留跨部件前序。
const structure = computed(()=>processRoutes(areas.value,draft.value.nodes))
const currentRoute = computed(()=>{
  if (routeKey.value==='all') return undefined
  const {routes,groups} = structure.value
  const first = groups[0]!.routes
  return routes.get(routeKey.value) ?? first.find(r=>r.area && r.nodes.length)
    ?? first.find(r=>r.area) ?? first.find(r=>r.nodes.length) ?? routes.get('garment')
})
// 初次选择款式时锁定默认路线，此后增删工序不会让当前部件随道数变化跳走。
watch(currentRoute, current=>{
  if (style.value && current && current.key!==routeKey.value) routeKey.value = current.key
})
const currentGroup = computed(()=>structure.value.owners.get(currentRoute.value?.key ?? ''))
const activeArea = computed(()=>currentRoute.value?.area)
const activeBundles = computed(()=>activeArea.value ? processBundles(activeArea.value) : [])
const sections = computed(()=>(currentGroup.value?.routes ?? []).map(r=>({
  key:r.key,title:r.title,hint:[r.area?.pieces ? r.area.pieces.length+' 种裁片' : '',r.nodes.length ? r.nodes.length+' 道工序' : '暂无工序'].filter(Boolean).join(' · '),
})))
const routeTitle = computed(()=>currentRoute.value ? currentGroup.value?.title+' / '+currentRoute.value.title : '全部工序')
const scopedNodes = computed(()=> view.value==='list' && currentRoute.value ? currentRoute.value.nodes : draft.value.nodes)
const routeColumns = [
  {key:'operationName',title:'工序',width:160,minWidth:120},
  {key:'stageName',title:'工段',width:90},
  {key:'area',title:'适用对象',width:178},
  {key:'minutes',title:'工时（分钟）',width:118},
  {key:'executionLabel',title:'执行',width:80},
  {key:'basis',title:'数量基准',width:112},
  {key:'previous',title:'前序工序',width:180},
  {key:'pricing',title:'计价',width:90},
]
const stageOptions = computed(() => [...new Map(
  scopedNodes.value.map(node => [node.stageId,{value:node.stageId,label:node.stageName,order:node.stageOrder}]),
).values()].sort((a,b) => a.order-b.order))
const visibleNodes = computed(() => scopedNodes.value.filter(node => !stage.value || node.stageId === stage.value))
const visibleOrder = computed(() => new Map(visibleNodes.value.map((node,index) => [node.key,index])))
// 单据内的勾选和拖动只针对可见行。切换视图后保留原来的编排位置。
function changeView(next:View) {
  view.value = next
  dragged.value = ''
  filterStage()
}
function locate(key:string) {
  routeKey.value = key
  changeView('list')
}
function selectGroup(key:string|number) {
  if (key==='all') { locate('all'); return }
  const group = structure.value.groups.find(item=>item.key===key)
  if (!group) return
  const previous = activeArea.value
  // 切换裁剪类型只延续同一部件资料的定位，不能复用上一个类型的部件关系或工序。
  const match = previous?.componentId && group.routes.find(r=>r.area?.componentId===previous.componentId)
  const target = match || (currentRoute.value?.typeId && !previous && group.routes.find(r=>r.typeId && !r.area))
    || group.routes.find(r=>r.area && r.nodes.length) || group.routes.find(r=>r.area)
    || group.routes.find(r=>r.nodes.length) || group.routes.find(r=>r.key==='garment') || group.routes[0]!
  locate(target.key)
}
function filterStage(id?: string) {
  stage.value = id
  // 更换筛选时清除跨范围勾选，防止批量操作波及另一个裁剪类型。
  selection.value = []
}
const orderMap = computed(() => new Map(draft.value.nodes.map((node,index) => [node.key,index+1])))
const composition = computed(() => detail.value?.state === 'published' ? draft.value.composition : options.value?.composition)
const styleItems = computed(() => styles.value.map(row => ({ ...row, name:row.styleName, orgId:'', searchText:[row.styleCode,row.styleName,row.categoryName].join(' '), selectedLabel:styleName(row) })))
const styleColumns = [{ title:'款号',dataIndex:'styleCode',key:'styleCode',width:150 },{ title:'款名',dataIndex:'name',key:'name' },{ title:'款式分类',dataIndex:'categoryName',key:'categoryName',width:160 }]
const styleName = (row?: Style) => row ? [row.styleCode,row.styleName].filter(Boolean).join(' · ') : ''
function freshDocument(): Document { return { name:'', capability:'', remark:'', nodes:[], changes:[] } }
function clone<T>(value: T): T { return JSON.parse(JSON.stringify(toRaw(value))) as T }
function error(error: unknown) { message.error(foundationError(error)) }

// 同一方案可能有多次修订。草稿绑定方案、版本及服务端修订，新增只使用一个固定位置。
type PlanBackup = {
  id?: string; versionId?: string; revision?: number; styleId?: string; sourceId?: string
  composition?: Composition; document: Document; view: View; routeKey: string
}
const backup = useDocumentBackup<PlanBackup>({
  feature: 'style-process', title: '款式工艺方案', version: 1,
  isOpen: () => editing.value,
  allowed: id => can('rd:style-process:list') && can(id === 'new' ? 'rd:style-process:add' : 'rd:style-process:edit'),
  capture() {
    if (!editable.value || !dirty.value) return
    const doc = draft.value
    // 不保留服务端的整套基础资料。画布连线、拆合、排序均由同一份节点数据还原。
    return {
      id: detail.value?.versionId ?? 'new',
      summary: [detail.value?.planNo, styleName(style.value), doc.name, doc.nodes.length + ' 道工序'].filter(Boolean).join(' · '),
      data: {
        id: detail.value?.id, versionId: detail.value?.versionId, revision: detail.value?.revision,
        styleId: style.value?.id, sourceId: sourceId.value, composition: composition.value,
        document: editableFields(doc),
        view: view.value, routeKey: routeKey.value,
      },
    }
  },
  async prepare(data, key) {
    if (!Array.isArray(data.document.nodes) || !Array.isArray(data.document.changes) ||
        (key === 'new' ? data.id || data.versionId : !data.id || data.versionId !== key)) throw new Error('工艺方案备份不完整')
    const server = data.id
      ? await foundationRequest<Detail>('get', endpoint+'/'+encodeURIComponent(data.id)+'/versions/'+encodeURIComponent(key))
      : undefined
    if (server && (server.state !== 'draft' || server.revision !== data.revision || server.style.id !== data.styleId ||
        server.id !== data.id || server.versionId !== data.versionId)) {
      throw new Error('方案已修改或已发布。已保留本机备份，请核对最新版本。')
    }
    const available = data.styleId ? await foundationRequest<Options>('get', endpoint+'/options/'+encodeURIComponent(data.styleId)) : undefined
    if (available?.style.status === '1' || available?.style.id !== data.styleId) throw new Error('款式已停用或不可访问')
    // 已复制的工艺仍须有权引用原版本，校验结果不能覆盖用户后续调整的节点。
    if (!server && data.sourceId && available) {
      await foundationRequest('get',endpoint+'/copy/'+encodeURIComponent(data.sourceId)+'?styleId='+encodeURIComponent(available.style.id))
    }
    const changed = available?.composition.code !== data.composition?.code ||
      available?.composition.revision !== data.composition?.revision || available?.composition.status !== data.composition?.status
    const inactive = data.document.nodes.some(node => !available?.operations.some(op => op.id === node.operationId && op.stageId === node.stageId)
      || (node.scope === 'component' && !available.areas.some(area => area.id === node.relationId && area.selectable)))
    return () => {
      clearView()
      options.value = available
      detail.value = server
      style.value = available?.style
      sourceId.value = data.sourceId
      // 差异基线必须来自服务器，恢复内容仍须手动保存，不能直接发布。
      baseline.value = server ? JSON.stringify([server.style.id, server.sourceId, editableFields(normalizeDocument(server.document))]) : JSON.stringify([null,null,freshDocument()])
      draft.value = data.document
      routeKey.value = data.routeKey
      view.value = data.view
      editing.value = true
      if (changed || inactive) message.warning('裁剪构成或工序资料有变化，请核对部件、工序和前序关系后保存。', 8)
    }
  },
})

let listRequest = 0
async function loadList() {
  const request = ++listRequest
  listLoading.value = true
  const params = new URLSearchParams({keyword:keyword.value.trim()})
  if (styleFilter.value) params.set('styleId',styleFilter.value)
  if (state.value) params.set('state',state.value)
  try {
    const result = await foundationRequest<Summary[]>('get', `${endpoint}?${params}`)
    if (request === listRequest) rows.value = result
  } catch (cause) { if (request === listRequest) error(cause) }
  finally { if (request === listRequest) listLoading.value = false }
}
async function loadStyles() {
  try { styles.value = await foundationRequest<Style[]>('get', `${endpoint}/styles`) }
  catch (cause) { error(cause) }
}
watch(activeStyleId, value => {
  styleFilter.value = value
  void loadList()
}, { immediate:true })
void loadStyles()

function resetFilters() { keyword.value = ''; styleFilter.value = undefined; state.value = undefined; void loadList() }
function clearView() { locate(''); bundlesOpen.value = false }
async function startNew() {
  if (backup.intercept('new')) return
  editing.value = true
  detail.value = undefined
  sourceId.value = undefined
  style.value = undefined
  options.value = undefined
  draft.value = freshDocument()
  clearView()
  baseline.value = fingerprint()
  if (styleFilter.value) await chooseStyle(styleFilter.value)
  else openStylePicker()
}
function openStylePicker() {
  pickerSelection.value = style.value ? [style.value.id] : []
  stylePicker.value = true
}
async function chooseStyle(id?: string) {
  if (!id || busy.value) return
  busy.value = true
  try {
    const available = await foundationRequest<Options>('get',`${endpoint}/options/${id}`)
    if (available.style.id !== style.value?.id) {
      sourceId.value = undefined
      draft.value = { ...draft.value, nodes:[], changes:[], requirementVersionId:undefined, requirementVersion:undefined, firstPieceRequirements:undefined, sewingInspectionRequirements:undefined }
      clearView()
    }
    options.value = available
    style.value = available.style
  } catch (cause) { error(cause) }
  finally { busy.value = false }
}
// 正常打开及恢复比较时统一处理空值，避免从服务端回读的 null 被误判为修改。
function normalizeDocument(document: Document) {
  const copy = clone(document)
  copy.requirementVersionId ??= undefined
  for (const node of copy.nodes) {
    node.relationId ??= undefined
    node.cutTypeId ??= undefined
    // 通用裁剪的类型名称可由接口返回 null，表单应用时则为 undefined。
    // 读取和恢复基线时统一空值，防止未改动就产生变更记录和本机备份。
    node.cutTypeName ??= undefined
    node.componentName ??= undefined
    node.standardMinutes ??= undefined
  }
  return copy
}
function loadDocument(result: Detail) {
  detail.value = result
  style.value = result.style
  sourceId.value = result.sourceId
  draft.value = normalizeDocument(result.document)
  baseline.value = fingerprint()
}
async function readVersion(id: string, version: string) {
  // 已发布版本只读，允许人员暂缓冲突备份后直接查看最新内容。
  if (!editing.value && rows.value.find(row => row.versionId === version)?.state === 'draft' && backup.intercept(version)) return
  busy.value = true
  try {
    const result = await foundationRequest<Detail>('get',`${endpoint}/${id}/versions/${version}`)
    // 历史版本可独立读取快照。只有草稿编排依赖当前基础资料。
    const available = result.state === 'draft' ? await foundationRequest<Options>('get',`${endpoint}/options/${result.style.id}`) : undefined
    clearView()
    options.value = available
    loadDocument(result)
    editing.value = true
    historyOpen.value = false
  } catch (cause) { error(cause) }
  finally { busy.value = false }
}
function discardChanges(action: () => void) {
  if (!dirty.value) { backup.clear(); action(); return }
  Modal.confirm({ title:'放弃未保存的修改？', okText:'放弃修改', cancelText:'继续编辑', onOk:() => { backup.clear(); action() } })
}
function returnToList() { discardChanges(() => { editing.value = false; void loadList() }) }
// 离开功能时先提交本机备份，切换标签保留编辑现场。只有明确放弃才清除。
onBeforeRouteLeave(() => { backup.flush() })
function validateSave() {
  if (!style.value) return '请先选择款式'
  if (!draft.value.name.trim()) return '请填写方案名称'
  if (draft.value.nodes.some(node => node.scope === 'component' && !areaById.value.get(node.relationId ?? '')?.selectable)) {
    return '请为部件工序补选本款有效的裁剪类型和部件'
  }
  if (draft.value.nodes.some(node => node.scope === 'cut' && node.cutTypeId &&
      !cutTypes.value.some(type => type.enabled && type.id === node.cutTypeId))) return '请为裁剪工序补选本款有效的裁剪类型'
  return graphError(draft.value.nodes)
}
async function save() {
  const problem = validateSave()
  if (problem) { message.warning(problem); return }
  if (busy.value || !style.value) return
  busy.value = true
  try {
    const current = detail.value
    const result = current
      ? await foundationRequest<Detail>('put',`${endpoint}/${current.id}/versions/${current.versionId}`,{revision:current.revision,document:draft.value})
      : await foundationRequest<Detail>('post',endpoint,{styleId:style.value.id,sourceId:sourceId.value,document:draft.value})
    backup.clear()
    loadDocument(result)
    message.success('草稿已保存')
  } catch (cause) { backup.flush(); error(cause) }
  finally { busy.value = false }
}
function confirmPublish() {
  const current = detail.value
  if (!current || busy.value || dirty.value) return
  Modal.confirm({title:'审核发布当前版本？',content:'发布后该版本保留为只读，可另建修订草稿。',okText:'审核发布',cancelText:'取消',onOk:async () => {
    busy.value = true
    try {
      loadDocument(await foundationRequest<Detail>('post',`${endpoint}/${current.id}/versions/${current.versionId}/publish`,{revision:current.revision}))
      selection.value = []
      message.success('审核发布成功')
    } catch (cause) { error(cause) }
    finally { busy.value = false }
  }})
}
async function readHistory() {
  if (!detail.value) return
  historyOpen.value = true
  historyLoading.value = true
  try { history.value = await foundationRequest<Version[]>('get',`${endpoint}/${detail.value.id}/versions`) }
  catch (cause) { error(cause) }
  finally { historyLoading.value = false }
}
function showHistoricalVersion(item: Version) {
  const id = detail.value?.id
  if (id) discardChanges(() => { void readVersion(id,item.id) })
}
async function revise() {
  if (!detail.value || busy.value) return
  busy.value = true
  try {
    const available = await foundationRequest<Options>('get',`${endpoint}/options/${detail.value.style.id}`)
    const result = await foundationRequest<Detail>('post',`${endpoint}/${detail.value.id}/revise`)
    options.value = available
    clearView()
    loadDocument(result)
    message.success('已打开修订草稿')
  } catch (cause) { error(cause) }
  finally { busy.value = false }
}
async function openCopy() {
  if (busy.value) return
  copyVersion.value = undefined
  copyOpen.value = true
  try {
    copyChoices.value = (await foundationRequest<Summary[]>('get',endpoint)).filter(row => row.publishedId)
  } catch (cause) { error(cause) }
}
async function copy() {
  if (!copyVersion.value || !style.value || busy.value) return
  busy.value = true
  try {
    const source = copyChoices.value.find(row => row.publishedId === copyVersion.value)
    const document = await foundationRequest<Document>('get',`${endpoint}/copy/${copyVersion.value}?styleId=${style.value.id}`)
    const currentOperations = operationMap.value
    // 跨款复制可能碰到已停用的档案或无法匹配的部件，保留节点供人工处理。
    draft.value = { ...document, name:draft.value.name || `${document.name}（复制）` }
    sourceId.value = copyVersion.value
    clearView()
    copyOpen.value = false
    if (source?.styleId !== style.value.id) message.info('已复制路线。请核定工时、工价并检查部件对应关系')
    if (document.nodes.some(node => !currentOperations.has(node.operationId))) message.warning('原方案有已停用工序，请替换或移除后保存')
  } catch (cause) { error(cause) }
  finally { busy.value = false }
}

// 工序弹窗编辑临时副本，应用后统一从列表和画布读取同一节点。
const nodeOpen = ref(false)
const nodeKey = ref('')
const nodeForm = ref<ProcessNode>()
const selectedOperation = computed(() => operationMap.value.get(nodeForm.value?.operationId ?? ''))
const requirementPickerOpen=ref(false)
const requirementLoading=ref(false)
const requirementChoices=ref<RequirementVersion[]>([])
const choicesStyle=ref('')
const chosenRequirement=ref<string>()
const currentRequirement=computed(()=> (choicesStyle.value===style.value?.id
  ? requirementChoices.value.find(item=>item.id===draft.value.requirementVersionId) : undefined)
  ?? draft.value.requirementVersion)
// 任务级要求由所选版本带出，已保存的方案使用服务端版本快照。
const taskRequirements=computed(()=>{
  const version=currentRequirement.value
  return version && 'entries' in version
    ? (version as RequirementVersion).entries.filter(item=>item.type==='first_piece' || item.type==='sewing_inspection')
    : [...(draft.value.firstPieceRequirements ?? []),...(draft.value.sewingInspectionRequirements ?? [])]
})
const requirementLabel=(item:RequirementSummary)=>`${item.code} · 版本 ${item.versionNo} · ${item.name}`
async function loadRequirements() {
  const id=style.value?.id
  if (!id || requirementLoading.value) return
  requirementLoading.value=true
  try {
    const data=await foundationRequest<RequirementVersion[]>('get',`${endpoint}/requirements/${id}`)
    if (style.value?.id===id) { requirementChoices.value=data; choicesStyle.value=id }
  } catch (cause) { error(cause) }
  finally { requirementLoading.value=false }
}
watch(()=>[style.value?.id,draft.value.requirementVersionId],()=>{
  // 本机恢复只保存版本 ID。此时重新读取同款已发布条目以还原标题及选择项。
  if (editable.value && draft.value.requirementVersionId && (choicesStyle.value!==style.value?.id
      || !requirementChoices.value.some(item=>item.id===draft.value.requirementVersionId))) void loadRequirements()
})
function openRequirementPicker() {
  chosenRequirement.value=draft.value.requirementVersionId
  requirementPickerOpen.value=true
  void loadRequirements()
}
function chooseRequirement() {
  if (requirementLoading.value || chosenRequirement.value===draft.value.requirementVersionId) {
    if (!requirementLoading.value) requirementPickerOpen.value=false
    return
  }
  const next=requirementChoices.value.find(item=>item.id===chosenRequirement.value)
  const sameDocument=!!currentRequirement.value && currentRequirement.value.requirementId===next?.requirementId
  const apply=()=>{
    // 同一单据修订保留仍存在的条目，切至别的单据清空旧工序引用。内容经服务端保存后冻结。
    draft.value.nodes=draft.value.nodes.map(node=>({...node,
      requirementKeys:sameDocument ? node.requirementKeys?.filter(key=>next?.entries.some(item=>
        item.key===key && canUseEntry(item,operationMap.value.get(node.operationId)?.businessAction?.key))) : undefined,
      requirements:undefined}))
    draft.value.requirementVersionId=next?.id
    draft.value.firstPieceRequirements=next?.entries.filter(item=>item.type==='first_piece') ?? []
    draft.value.sewingInspectionRequirements=next?.entries.filter(item=>item.type==='sewing_inspection') ?? []
    draft.value.requirementVersion=next && {id:next.id,requirementId:next.requirementId,code:next.code,
      versionNo:next.versionNo,name:next.name}
    requirementPickerOpen.value=false
  }
  if (draft.value.nodes.some(node=>node.requirementKeys?.length)) {
    Modal.confirm({title:'变更采用的工艺要求版本？',content:'有对应条目的工序将采用新版内容，其余工序须重新选择引用。',
      okText:'确认变更',onOk:apply})
  } else apply()
}
function openRequirement() {
  const current=currentRequirement.value
  if (!current || !can('rd:style-requirement:list')) return
  void router.push({name:'StyleRequirementManage',query:{requirementId:current.requirementId,versionId:current.id}})
}
const allowedEntries=computed(()=>{
  const version=currentRequirement.value
  if (!version || !('entries' in version)) return []
  const action=selectedOperation.value?.businessAction?.key
  return (version as RequirementVersion).entries.map(readEntry).filter(item=>canUseEntry(item,action))
})
const shownEntries=computed(()=>{
  const node=nodeForm.value
  if (!node) return []
  if (!editable.value || !currentRequirement.value || !('entries' in currentRequirement.value)) return node.requirements ?? []
  return allowedEntries.value.filter(item=>node.requirementKeys?.includes(item.key))
})
const entryPickerOpen=ref(false)
const entryOptions=computed(()=>allowedEntries.value.map(item=>{
  const scope=item.type==='fabric'?controlLabel(item)+' · '+item.materials.map(fabricLabel).join('、')
    : item.message || item.quality || item.attention || '详见附件'
  const name=entryLabel(item)
  return {id:item.key,name,orgId:'',kind:typeLabel(item),scope,stage:item.stageName || '通用',
    searchText:[name,scope,item.stageName,typeLabel(item)].join(' ')}
}))
const entryColumns=[{key:'name',dataIndex:'name',title:'要求名称',width:180},{key:'kind',dataIndex:'kind',title:'要求类型',width:110},
  {key:'stage',dataIndex:'stage',title:'所属工段',width:100},{key:'scope',dataIndex:'scope',title:'要求内容'}]
const guidanceOpen=ref(false)

// 编辑时跟随当前选项，查看正式版本只展示保存时的含义，避免把新设置误认为历史记录。
const businessHint = computed(() => {
  const info = editable.value ? selectedOperation.value : nodeForm.value
  const roles = info?.businessRoles?.map(item => item.name).join('、')
  const action = info?.businessAction
  return action ? [roles,action.name,action.usage].filter(Boolean).join(' · ') : roles
})
const availablePredecessors = computed(() => draft.value.nodes.slice(0,nodeKey.value ? draft.value.nodes.findIndex(node => node.key === nodeKey.value) : undefined))
const nodeModeLabels = { time:'计时', count:'计数' }
const nodeTypeOptions = computed(() => cutTypes.value.filter(type => type.enabled &&
  (nodeForm.value?.scope === 'cut' || type.areas.some(area => area.selectable))).map(type => ({value:type.id,label:type.name})))
const nodeAreaOptions = computed(() => (cutTypes.value.find(type => type.id === nodeForm.value?.cutTypeId)?.areas ?? [])
  .filter(area => area.selectable).map(area => ({value:area.id,label:area.componentName})))
// 裁剪可留空，部件必须有归属。选项不足时就地交代维护位置，避免把空列表当成通用工序。
const cutTypeHint = computed(() => {
  const cut = nodeForm.value?.scope === 'cut'
  if (!nodeTypeOptions.value.length) {
    return cut ? '本款暂无可用类型。留空表示整款通用，指定类型请先维护款式部件裁剪构成。'
      : '本款暂无可选部件，请先在款式部件裁剪构成中配置有效类型和部件。'
  }
  return cut ? '仅列出本款裁剪构成中的启用类型，留空表示整款通用。'
    : '仅列出本款裁剪构成中有可用部件的类型，请先选类型，再选部件。'
})

// 原工序弹窗保持挂载。单据检查使用构成单自身的查询权限，历史发布版不穿透到今天的构成。
const previewOpen = ref(false)
const previewBusy = ref(false)
const preview = ref<Structure>()
const canPreview = computed(() => editable.value && !!composition.value?.code && can('rd:style-cut-composition:list'))
async function previewComposition() {
  const current = nodeForm.value
  const id = style.value?.id
  if (!id || !current || !canPreview.value || previewBusy.value) return
  previewBusy.value = true
  try {
    const result = await foundationRequest<Structure>('get', '/rd/style-cut/cut-composition/' + encodeURIComponent(id))
    // 请求期间关闭、换工序或换款时丢弃迟到的响应，避免显示另一份构成。
    if (!nodeOpen.value || current !== nodeForm.value || id !== style.value?.id || !canPreview.value) return
    if (result.style.id !== id || result.documentCode !== composition.value?.code) {
      message.warning('本款裁剪构成单已变更，请核对最新单据后重新打开方案。')
      return
    }
    if (String(result.revision) !== String(composition.value?.revision)) {
      message.warning('裁剪构成已更新，以下为最新内容。请核对当前工序的类型和部件。')
    }
    preview.value = result
    previewOpen.value = true
  } catch (cause) { error(cause) }
  finally { previewBusy.value = false }
}
function changeScope() {
  const node = nodeForm.value
  if (!node) return
  node.reportTarget = undefined
  node.relationId = undefined
  if (node.scope === 'garment') node.cutTypeId = undefined
}
function operationNode(operation: Operation, comparable?: ProcessNode): ProcessNode {
  return {
    key:processKey(), operationId:operation.id, operationCode:operation.code, operationName:operation.name,
    stageId:operation.stageId, stageName:operation.stageName, stageOrder:operation.stageOrder,
    scope:comparable?.scope ?? 'garment', relationId:comparable?.relationId, componentName:comparable?.componentName,
    cutTypeId:comparable?.cutTypeId, cutTypeName:comparable?.cutTypeName, execution:comparable?.execution ?? 'manual', reportTarget:comparable?.reportTarget, quantityBasis:comparable?.quantityBasis ?? '',
    report:comparable?.report ?? true, accounting:comparable?.accounting ?? 'person',
    predecessors:[], prices:[], equipment:comparable?.equipment ?? '', instruction:'', quality:'',
  }
}
function openNode(node?: ProcessNode) {
  nodeKey.value = node?.key ?? ''
  const current = view.value==='list' ? currentRoute.value : undefined
  const area = current?.area
  const type = cutTypes.value.find(item=>item.id===current?.typeId)
  const scope = area ? 'component' : type || current?.key==='cut' ? 'cut' : current?.key==='garment' ? 'garment'
    : areas.value.some(item => item.selectable) ? 'component' : 'garment'
  nodeForm.value = node ? {...clone(node),cutTypeId:nodeTypeId(node)} : {
    key:'',operationId:'',operationCode:'',operationName:'',stageId:'',stageName:'',stageOrder:0,
    scope,cutTypeId:type?.id,relationId:area?.selectable ? area.id : undefined,execution:'manual',quantityBasis:'',
    report:true,accounting:'person',predecessors:[],prices:[],equipment:'',instruction:'',quality:'',
  }
  nodeOpen.value = true
  if (editable.value && draft.value.requirementVersionId && choicesStyle.value!==style.value?.id) void loadRequirements()
}
function changeOperation(id: unknown) {
  const op = typeof id === 'string' ? operationMap.value.get(id) : undefined
  if (!op || !nodeForm.value) return
  const replacement = operationNode(op)
  Object.assign(nodeForm.value,{operationId:replacement.operationId,operationName:replacement.operationName,operationCode:replacement.operationCode,
    stageId:replacement.stageId,stageName:replacement.stageName,stageOrder:replacement.stageOrder})
  // 换成非松布/拉布工序时，提示重新核对所引用条目，仍保留通用操作提示。
  // 新版要求键与物料无关。优先读当前版本的条目类型，加载期间回退到本节点的快照。
  const version=currentRequirement.value
  const entries=version && 'entries' in version ? (version as RequirementVersion).entries : nodeForm.value.requirements ?? []
  const forbidden=new Set(entries.filter(item=>!canUseEntry(item,op.businessAction?.key)).map(item=>item.key))
  if (nodeForm.value.requirementKeys?.some(key=>forbidden.has(key))) {
    nodeForm.value.requirementKeys=nodeForm.value.requirementKeys.filter(key=>!forbidden.has(key))
    nodeForm.value.requirements=nodeForm.value.requirements?.filter(item=>item.type!=='fabric')
    message.info('已移除此工序的面料松布引用，请核对操作提示')
  }
  nodeForm.value.prices = nodeForm.value.prices.filter(price => price.mode === 'time' ? op.supportsTime : op.supportsCount)
}
function priceFor(mode: Price['mode']) { return nodeForm.value?.prices.find(item => item.mode === mode) }
function setPrice(mode: Price['mode'], enabled: boolean) {
  const node = nodeForm.value
  if (!node) return
  if (enabled) node.prices.push({mode,unit:mode === 'time' ? '分钟' : '件',quantitySource:''})
  else node.prices = node.prices.filter(price => price.mode !== mode)
}
function recordChange(change: ProcessChange) { draft.value.changes.push(change) }
function applyNodes(nodes: ProcessNode[], change: ProcessChange) {
  const problem = graphError(nodes)
  if (problem) { message.warning(problem); return false }
  draft.value.nodes = nodes
  recordChange(change)
  if (stage.value && !scopedNodes.value.some(node => node.stageId === stage.value)) stage.value = undefined
  selection.value = selection.value.filter(key=>visibleOrder.value.has(key))
  return true
}
function applyNode() {
  const form = nodeForm.value
  if (!form || !selectedOperation.value) { message.warning('请选择启用的工序'); return }
  const type = cutTypes.value.find(item => item.id === form.cutTypeId && item.enabled)
  const area = form.scope === 'component' ? areaById.value.get(form.relationId ?? '') : undefined
  if (form.scope === 'component' && (!area?.selectable || area.cutTypeId !== type?.id)) {
    message.warning('请先选择本款裁剪类型，再选择所属部件'); return
  }
  if (form.scope === 'cut' && form.cutTypeId && !type) { message.warning('请重选本款有效的裁剪类型'); return }
  if (form.report && form.prices.some(price => !price.unit.trim() || !price.quantitySource.trim() || price.rate == null)) {
    message.warning('请填写启用计价方式的单位、工作量来源和工价'); return
  }
  const node = clone(form)
  if (!node.report) node.prices = []
  if (node.report && !node.reportTarget) { message.warning('请选择报工对象'); return }
  node.relationId = area?.id
  node.componentName = area?.componentName
  node.cutTypeId = node.scope === 'garment' ? undefined : type?.id
  node.cutTypeName = node.scope === 'garment' ? undefined : type?.name
  const existing = draft.value.nodes.find(item => item.key === nodeKey.value)
  if (!existing) node.key = processKey()
  if (existing && JSON.stringify(existing) === JSON.stringify(node)) { nodeOpen.value = false; return }
  const nodes = existing ? draft.value.nodes.map(item => item.key === existing.key ? node : item) : [...draft.value.nodes,node]
  const change = {action:existing ? '修改' : '添加', from:existing ? [existing.key] : [], to:[node.key], detail:node.operationName}
  if (applyNodes(nodes,change)) {
    nodeOpen.value = false
    // 从某个范围移出的工序转到对应的新范围，以便经办人核对。
    if (view.value==='list' && currentRoute.value &&
        !scopedNodes.value.some(item=>item.key===node.key)) {
      locate(node.relationId ? 'part:'+node.relationId : node.cutTypeId ? 'cut:'+node.cutTypeId : node.scope)
    } else if (stage.value && stage.value !== node.stageId) filterStage()
  }
}
function toggleSelected(key: string, checked: boolean) {
  selection.value = checked ? [...new Set([...selection.value,key])] : selection.value.filter(item => item !== key)
}
// 公共表格以 id 勾选；行保留原节点，避免将展示字段写入保存接口。
const routeRows = computed(()=>visibleNodes.value.map(node=>({
  id:node.key,node,operationName:node.operationName,stageName:node.stageName,area:areaLabel(node),
  minutes:node.standardMinutes ?? '待填',executionLabel:node.execution==='hanger'?'吊挂':'线下',
  basis:node.quantityBasis ? bases.find(item=>item.value===node.quantityBasis)?.label : '—',
  previous:node.predecessors.map(predecessorName).join('、') || '—',
  pricing:node.prices.map(price=>nodeModeLabels[price.mode]).join('、') || '—',
})))
function routeRowEvents(row:{id:string}) {
  return editable.value ? {onDragover:(event:DragEvent)=>event.preventDefault(),onDrop:()=>dropRow(row.id)} : {}
}
function predecessorName(key: string) {
  const node = draft.value.nodes[(orderMap.value.get(key) ?? 0)-1]
  return node ? `${orderMap.value.get(key)}. ${node.operationName}（${areaLabel(node)}）` : key
}
function moveNode(key: string, target: string, withinRoute = false) {
  const nodes = [...draft.value.nodes]
  const from = nodes.findIndex(node => node.key === key)
  const to = nodes.findIndex(node => node.key === target)
  const node = nodes[from]
  const destination = nodes[to]
  if (!node || !destination || from === to) return
  if (withinRoute && !sameRoute(node,destination)) { message.warning('画布内请在同一适用路线中拖动'); return }
  nodes.splice(from,1)
  nodes.splice(to,0,node)
  applyNodes(nodes,{action:'调整顺序',from:[key],to:[key],detail:`${node.operationName}由第 ${from+1} 道移到第 ${to+1} 道`})
}
function moveBy(node: ProcessNode, step: number) {
  const target = visibleNodes.value[(visibleOrder.value.get(node.key) ?? -1)+step]
  if (target) moveNode(node.key,target.key)
}
const dragged = ref('')
function dragRow(event: DragEvent, key: string) {
  dragged.value = key
  event.dataTransfer?.setData('text/plain',key)
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'move'
}
function dropRow(key: string) {
  if (editable.value && visibleOrder.value.has(dragged.value)) moveNode(dragged.value,key)
  dragged.value = ''
}
function addLink(from: string, to: string) {
  const target = draft.value.nodes.find(node => node.key === to)
  if (!target || target.predecessors.includes(from)) return
  const nodes = draft.value.nodes.map(node => node.key === to ? {...node,predecessors:[...node.predecessors,from]} : node)
  applyNodes(nodes,{action:'调整前序',from:[from],to:[to],detail:`${predecessorName(from)} → ${target.operationName}`})
}
const changeOpen = ref(false)
const changeMode = ref<'拆分'|'合并'|'替换'>('拆分')
const replacementIds = ref<string[]>([])
const changeReason = ref('')
const changeSource = computed(() => selectedNodes.value[0])
const replacementOptions = computed(() => [...operationMap.value.values()].filter(item => item.stageId === changeSource.value?.stageId).map(item => ({value:item.id,label:`${item.code} · ${item.name}` })))
function openTransform(mode: '拆分'|'合并'|'替换') {
  if (mode === '合并' && changeSource.value && selectedNodes.value.some(node => !sameRoute(changeSource.value!,node) || changeSource.value?.execution !== node.execution)) {
    message.warning('请勾选同一工段、适用对象和执行方式的工序'); return
  }
  changeMode.value = mode
  replacementIds.value = mode === '拆分' ? ['', ''] : ['']
  changeReason.value = ''
  changeOpen.value = true
}
function confirmTransform() {
  const first = changeSource.value
  const replacements = replacementIds.value.map(id => operationMap.value.get(id))
  if (!first || replacements.some(item => !item)) { message.warning('请选择所有新工序'); return }
  if (!changeReason.value.trim()) { message.warning('请填写调整原因'); return }
  const created = (replacements as Operation[]).map(item => operationNode(item,first))
  const old = selectedNodes.value
  const nodes = transformNodes(draft.value.nodes,old.map(node => node.key),created)
  const detailText = `${old.map(node => node.operationName).join('、')} → ${created.map(node => node.operationName).join('、')}。 ${changeReason.value.trim()}`
  if (applyNodes(nodes,{action:changeMode.value,from:old.map(node => node.key),to:created.map(node => node.key),detail:detailText.slice(0,500)})) {
    changeOpen.value = false
    selection.value = created.map(node => node.key)
  }
}
function removeSelected() {
  const old = selectedNodes.value
  const keys = old.map(node => node.key)
  const dependents = draft.value.nodes.filter(node => !keys.includes(node.key) && node.predecessors.some(key => keys.includes(key)))
  Modal.confirm({
    title:`移除选中的 ${old.length} 道工序？`,
    content:dependents.length ? `将去掉 ${dependents.map(node => node.operationName).join('、')} 对这些工序的前序引用。请核对剩余前序。` : '移除后从当前草稿的工艺路线中删去。',
    okText:'移除',okType:'danger',cancelText:'取消',
    onOk:() => { applyNodes(transformNodes(draft.value.nodes,keys,[]),{action:'删除',from:keys,to:[],detail:old.map(node => node.operationName).join('、').slice(0,450)}) },
  })
}
const predecessorOpen = ref(false)
const predecessorMode = ref<'specific'|'previous'>('previous')
const predecessorKey = ref<string>()
function openPredecessors() { predecessorMode.value = 'previous'; predecessorKey.value = undefined; predecessorOpen.value = true }
function applyPredecessors() {
  const nodes = draft.value.nodes
  const keys = new Set(selection.value)
  const ineligible: ProcessNode[] = []
  const updated = nodes.map((node,index) => {
    if (!keys.has(node.key)) return node
    const earlier = nodes.slice(0,index)
    const previous = predecessorMode.value === 'previous'
      ? [...earlier].reverse().find(item => sameRoute(item,node))
      : earlier.find(item => item.key === predecessorKey.value && sameRoute(item,node))
    if (!previous) { ineligible.push(node); return node }
    return {...node,predecessors:[previous.key]}
  })
  if (ineligible.length) { message.warning(`以下工序缺少同路线的可用前序：${ineligible.map(node => node.operationName).join('、')}`); return }
  if (applyNodes(updated,{action:'批量设置前序',from:predecessorKey.value ? [predecessorKey.value] : [],to:[...keys],detail:'覆盖选中工序现有前序'})) predecessorOpen.value = false
}
// 引用反查可直达准确版本及节点。现有草稿仍走离开确认和异常恢复。
watch(()=>[route.name,route.query.planId,route.query.versionId,route.query.nodeKey],([name,id,version,key])=>{
  if (name!=='StyleProcessPlanManage' || typeof id!=='string' || typeof version!=='string') return
  discardChanges(()=>{void readVersion(id,version).then(()=>{
    if (detail.value?.id!==id || detail.value?.versionId!==version || typeof key!=='string') return
    const node=draft.value.nodes.find(item=>item.key===key)
    if (node) openNode(node)
  })})
},{immediate:true})
</script>

<template>
  <DocumentRecovery :backup="backup" />
  <StandardListLayout v-if="!editing">
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear placeholder="方案编号、名称或款号" @press-enter="loadList" /></label>
      <label class="zy-filter-field"><span>款式</span><a-select v-model:value="styleFilter" allow-clear show-search option-filter-prop="label" placeholder="全部款式" style="width:220px" :options="styles.map(item=>({value:item.id,label:styleName(item)}))" @change="loadList" /></label>
      <label class="zy-filter-field"><span>状态</span><a-select v-model:value="state" allow-clear placeholder="全部状态" style="width:120px" :options="[{value:'draft',label:'草稿'},{value:'published',label:'已发布'}]" @change="loadList" /></label>
    </template>
    <FoundationTable storage-key="style_process_plan" :columns="columns" :rows="rows" :loading="listLoading" :action-width="120">
      <template #actions>
        <a-button v-if="can('rd:style-process:add')" type="primary" @click="startNew"><template #icon><PlusOutlined /></template>新增</a-button>
        <a-button type="primary" @click="loadList">查询</a-button>
        <a-button @click="resetFilters">重置</a-button>
      </template>
      <template #cell="{column,row}">
        <a-tag v-if="column.key==='state'" :color="row.state==='published' ? 'green' : 'orange'">{{ stateLabel(row.state) }}</a-tag>
        <span v-else-if="column.key==='versionNo' || column.key==='publishedNo'">{{ row[column.key] ? '版本 '+row[column.key] : '—' }}</span>
        <span v-else>{{ row[column.key] ?? '—' }}</span>
      </template>
      <template #action="{row}"><a-button size="small" @click="readVersion(row.id,row.versionId)">{{ row.state==='draft' && can('rd:style-process:edit') ? '编辑' : '查看' }}</a-button></template>
    </FoundationTable>
  </StandardListLayout>

  <section v-else class="process-document">
    <header class="document-title">
      <div class="title-content">
        <strong>{{ detail ? '款式工艺方案' : '新增款式工艺方案' }}</strong>
        <span v-if="detail">{{ detail.planNo }} · 版本 {{ detail.versionNo }}</span>
        <StandardStatusBadge :tone="detail?.state==='published' ? 'success' : 'warning'" :text="stateLabel(detail?.state ?? 'draft')" />
      </div>
      <a-button v-if="detail" size="small" @click="readHistory">历史版本</a-button>
    </header>
    <div class="document-fields">
      <label><span>款式 / 子款</span><a-input :value="styleName(style)" readonly placeholder="请选择款式或子款">
        <template v-if="!detail && !draft.nodes.length" #addonAfter><a-button size="small" type="link" :disabled="busy" @click="openStylePicker">选择</a-button></template>
      </a-input></label>
      <label><span>方案名称</span><a-input v-model:value="draft.name" :maxlength="120" :readonly="!editable" placeholder="填写方案名称" /></label>
      <label><span>适用车间能力</span><a-input v-model:value="draft.capability" :maxlength="200" :readonly="!editable" placeholder="如梭织、吊挂" /></label>
      <label><span>部件裁剪构成</span><a-input readonly :value="composition?.code ? composition.code+' · '+(composition.status==='approved' ? '已审核' : '草稿') : '—'" /></label>
      <label><span>备注</span><a-input v-model:value="draft.remark" :maxlength="500" :readonly="!editable" placeholder="选填" /></label>
      <div v-if="style" class="document-source">
        <span>工艺要求</span>
        <a-button v-if="currentRequirement && can('rd:style-requirement:list')" type="link" size="small" @click="openRequirement">{{ requirementLabel(currentRequirement) }}</a-button>
        <span v-else-if="currentRequirement">{{ requirementLabel(currentRequirement) }}</span>
        <span v-else>未引用</span>
        <a-button v-if="editable" size="small" :disabled="busy" @click="openRequirementPicker">{{ currentRequirement ? '更换版本' : '选择版本' }}</a-button>
        <a-tag v-for="item in taskRequirements" :key="item.key" color="blue">
          {{ item.title }} · {{ item.type==='first_piece' ? firstPieceTrialLabel(item) : sewingInspectionLabel(item) }}
        </a-tag>
      </div>
      <div v-if="(!detail && style && !draft.nodes.length) || detail?.sourcePlanNo" class="document-source">
        <a-button v-if="!detail" size="small" :disabled="busy" @click="openCopy">从已发布方案复制</a-button>
        <span v-if="detail?.sourcePlanNo">来源 {{ detail.sourcePlanNo }} · 版本 {{ detail.sourceVersionNo }}</span>
      </div>
    </div>

    <div class="view-bar">
      <a-radio-group :value="view" button-style="solid" aria-label="方案视图" @change="changeView($event.target.value)">
        <a-radio-button value="list">工艺编排</a-radio-button>
        <a-radio-button value="overview">整款总览</a-radio-button>
        <a-radio-button value="canvas">工艺画布</a-radio-button>
      </a-radio-group>
      <a-tabs v-if="view==='list'" class="type-tabs" size="small" :active-key="currentGroup?.key ?? 'all'" @change="selectGroup">
        <a-tab-pane v-for="group in structure.groups" :key="group.key">
          <template #tab>{{ group.title }} <span class="tab-count">{{ group.count }}</span></template>
        </a-tab-pane>
        <a-tab-pane key="all" :tab="'全部工序 ('+draft.nodes.length+')'" />
      </a-tabs>
      <span v-else class="view-hint">整款共 {{ draft.nodes.length }} 道工序 · {{ view==='overview' ? '按顺序展示，箭头表示已设置的直接前序' : '连线表示已设置的前序关系' }}</span>
    </div>
    <StandardEmptyState v-if="!style" title="请先选择款式或子款" action-text="选择款式" @action="openStylePicker" />
    <StyleProcessOverview v-else-if="view==='overview'" :groups="structure.groups" :order="orderMap"
      :editable="editable" :predecessor-name="predecessorName" @locate="locate" @edit="openNode" />
    <div v-else-if="view==='canvas'" class="route-main">
      <div class="route-toolbar">
        <a-select :value="stage" size="small" allow-clear aria-label="画布工段" placeholder="全部工段" class="stage-filter"
          :options="stageOptions" @update:value="value=>filterStage(typeof value==='string' ? value : undefined)" />
        <StyleProcessActions v-if="editable" :count="selection.length" :disabled="busy" @add="openNode()" @predecessors="openPredecessors" @transform="openTransform" @remove="removeSelected" />
      </div>
      <StyleProcessCanvas :nodes="visibleNodes" :selected="selection" :order="orderMap" :editable="editable"
        @edit="openNode" @select="toggleSelected" @move="(from,to)=>moveNode(from,to,true)" @link="addLink" />
    </div>
    <div v-else class="route-layout" :class="{'all-routes':!currentGroup}">
      <EditorSectionNav v-if="currentGroup" compact :title="currentGroup.routes.some(r=>r.area) ? '部件与裁剪' : currentGroup.title"
        :sections="sections" :active="currentRoute?.key ?? ''" @select="locate" />
      <main class="route-main">
        <div v-if="activeArea" class="area-pieces">
          <strong>单件裁片</strong>
          <div v-if="activeArea.pieces?.length" class="piece-tags">
            <a-tag v-for="piece in activeArea.pieces" :key="piece.id">{{ piece.name }} × {{ piece.quantity }} 片</a-tag>
          </div>
          <span v-else class="muted">{{ activeArea.pieces ? '该部件暂无裁片' : '此历史版本未记录裁片明细' }}</span>
          <a-button v-if="activeBundles.length" type="link" size="small" @click="bundlesOpen=true">查看分包（{{ activeBundles.length }}）</a-button>
          <span v-else-if="activeArea.pieces?.length" class="muted">此版本未记录分包</span>
        </div>
        <FoundationTable :key="currentRoute?.key ?? 'all'" storage-key="style_process_route" :columns="routeColumns" :rows="routeRows"
          compact-column-settings compact-column-widths ordered-rows :custom-row="routeRowEvents" :action-width="144" :action-min-width="140"
          :selected-keys="editable ? selection : undefined" @update:selected-keys="keys=>selection=keys">
          <template #actions>
            <strong class="route-title">{{ routeTitle }}</strong>
            <a-select :value="stage" size="small" allow-clear aria-label="筛选工段" placeholder="全部工段"
              :options="stageOptions" :disabled="!stageOptions.length" class="stage-filter" @update:value="value=>filterStage(typeof value==='string' ? value : undefined)" />
          </template>
          <template #toolbar-actions>
            <StyleProcessActions v-if="editable" :count="selection.length" :disabled="busy || currentRoute?.key==='unmatched'"
              @add="openNode()" @predecessors="openPredecessors" @transform="openTransform" @remove="removeSelected" />
          </template>
          <template #index="{row}">
            <button v-if="editable" type="button" class="drag-handle" draggable="true" title="拖动排序" :aria-label="'拖动排序 '+row.operationName" @dragstart="dragRow($event,row.id)" @dragend="dragged=''">⠿</button>{{ orderMap.get(row.id) }}
          </template>
          <template #cell="{column,row}">
            <template v-if="column.key==='operationName'"><strong>{{ row.operationName }}</strong><small class="muted node-code">{{ row.node.operationCode }}</small></template>
            <span v-else class="route-value">{{ row[column.key] }}</span>
          </template>
          <template #action="{row}">
            <a-space :size="5">
              <a-button size="small" @click="openNode(row.node)">{{ editable ? '编辑' : '查看' }}</a-button>
              <template v-if="editable">
                <a-button size="small" :disabled="visibleOrder.get(row.id)===0" :aria-label="'上移'+row.operationName" @click="moveBy(row.node,-1)">↑</a-button>
                <a-button size="small" :disabled="visibleOrder.get(row.id)===visibleNodes.length-1" :aria-label="'下移'+row.operationName" @click="moveBy(row.node,1)">↓</a-button>
              </template>
            </a-space>
          </template>
          <template #empty><StandardEmptyState :title="activeArea && !stage ? '该部件暂无工序，可留空' : '当前范围没有工序'" /></template>
        </FoundationTable>
      </main>
    </div>
    <a-modal v-model:open="bundlesOpen" :title="routeTitle+' · 裁片包'" :footer="null" :body-style="{maxHeight:'60vh',overflowY:'auto'}">
      <a-list :data-source="activeBundles">
        <template #renderItem="{item}"><a-list-item><a-space wrap><strong>{{ item.name }}</strong>
          <a-tag v-for="piece in item.pieces" :key="piece.id">{{ piece.name }} × {{ piece.quantity }} 片/件</a-tag>
        </a-space></a-list-item></template>
      </a-list>
    </a-modal>
    <footer class="document-footer">
      <DocumentBackupStatus :text="backup.status.value" />
      <a-button @click="returnToList">返回列表</a-button>
      <a-button v-if="editable" type="primary" :loading="busy" :disabled="!style" @click="save">保存草稿</a-button>
      <a-tooltip v-if="detail?.state==='draft' && can('rd:style-process:review')" :title="dirty ? '请先保存当前修改' : ''">
        <span><a-button type="primary" ghost :disabled="dirty || busy" @click="confirmPublish">审核发布</a-button></span>
      </a-tooltip>
      <a-button v-if="detail?.state==='published' && can('rd:style-process:edit')" type="primary" :loading="busy" @click="revise">修订最新发布版</a-button>
    </footer>
  </section>

  <StandardPicker v-model:open="stylePicker" v-model="pickerSelection" title="选择款式或子款" hide-tree row-select :tree="[]" :items="styleItems" :columns="styleColumns" search-placeholder="搜索款号、款名或分类" :width="780" @confirm="keys=>chooseStyle(keys[0])" />
  <a-modal v-model:open="historyOpen" title="历史版本" :footer="null" width="620px">
    <a-spin :spinning="historyLoading">
      <a-list :data-source="history">
        <template #renderItem="{item}"><a-list-item>
          <div class="history-row"><strong>版本 {{ item.versionNo }}</strong><a-tag :color="item.state==='published' ? 'green' : 'orange'">{{ stateLabel(item.state) }}</a-tag><span>{{ item.name }}</span><small>{{ item.publishedTime }}</small></div>
          <template #actions><a-button type="link" :disabled="busy" @click="showHistoricalVersion(item)">打开</a-button></template>
        </a-list-item></template>
      </a-list>
    </a-spin>
    <details v-if="draft.changes.length" class="change-log"><summary>当前版本的编排记录（{{ draft.changes.length }}）</summary>
      <ul><li v-for="(change,index) in draft.changes" :key="index">{{ change.action }} · {{ change.detail }}</li></ul>
    </details>
  </a-modal>
  <a-modal v-model:open="copyOpen" title="从已发布方案复制" ok-text="复制到草稿" :confirm-loading="busy" :ok-button-props="{disabled:!copyVersion}" @ok="copy">
    <a-select v-model:value="copyVersion" show-search option-filter-prop="label" placeholder="选择来源版本" style="width:100%"
      :options="copyChoices.map(row=>({value:row.publishedId!,label:`${row.planNo} · ${row.styleCode} · ${row.publishedName || row.name} · 版本 ${row.publishedNo}`}))" />
    <p class="modal-note">跨款复制会保留原路线和前序。工时、工价请按目标款重新核定。</p>
  </a-modal>
  <!-- 查询构成时保留尚未应用的输入，避免误触遮罩退出工序编辑。 -->
  <a-modal v-model:open="nodeOpen" centered :mask-closable="false" :keyboard="false"
    :body-style="{maxHeight:'68vh', overflowY:'auto', overflowX:'hidden'}" :title="nodeKey ? (editable ? '编辑工序' : '查看工序') : '添加工序'" ok-text="应用" width="760px" :footer="editable ? undefined : null" @ok="applyNode">
    <a-form v-if="nodeForm" layout="vertical" :disabled="!editable" class="node-form">
      <a-form-item label="工序" required>
        <a-select v-if="editable" :value="nodeForm.operationId || undefined" show-search option-filter-prop="label" placeholder="选择工序"
          :options="[...operationMap.values()].map(op=>({value:op.id,label:`${op.stageName} · ${op.code} · ${op.name}`}))" @change="changeOperation" />
        <a-input v-else :value="`${nodeForm.stageName} · ${nodeForm.operationName}`" readonly />
        <template v-if="businessHint" #extra>业务关联 · {{ businessHint }}</template>
      </a-form-item>
      <a-form-item label="适用对象" required><a-select v-model:value="nodeForm.scope" :options="scopes" @change="changeScope" /></a-form-item>
      <a-form-item v-if="nodeForm.scope!=='garment'" label="裁剪类型" :required="nodeForm.scope==='component'">
        <a-select v-if="editable" v-model:value="nodeForm.cutTypeId" show-search option-filter-prop="label"
          :allow-clear="nodeForm.scope==='cut'" :placeholder="nodeForm.scope==='cut' ? '整款通用（可选裁剪类型）' : '选择裁剪类型'"
          :options="nodeTypeOptions" @change="nodeForm.relationId=undefined" />
        <a-input v-else :value="nodeForm.cutTypeName || (nodeForm.scope==='cut' ? '整款通用' : '—')" readonly />
        <template v-if="editable" #extra>
          <div class="cut-type-hint" :class="{ 'needs-setup': !nodeTypeOptions.length }">
            {{ cutTypeHint }}
            <a-button v-if="canPreview" type="link" size="small" :loading="previewBusy" @click="previewComposition">查看裁剪构成</a-button>
          </div>
        </template>
      </a-form-item>
      <a-form-item v-if="nodeForm.scope==='component'" label="部件" required>
        <a-select v-if="editable" v-model:value="nodeForm.relationId" show-search option-filter-prop="label"
          :disabled="!nodeForm.cutTypeId" placeholder="选择该裁剪类型下的部件" :options="nodeAreaOptions" />
        <a-input v-else :value="nodeForm.componentName || '—'" readonly />
      </a-form-item>
      <a-form-item label="标准工时（分钟）"><a-input-number v-model:value="nodeForm.standardMinutes" string-mode :min="0" :max="99999999" :precision="8" style="width:100%" placeholder="发布前填写" /></a-form-item>
      <a-form-item label="执行方式"><a-select v-model:value="nodeForm.execution" :options="executions" /></a-form-item>
      <a-form-item label="数量基准"><a-select v-model:value="nodeForm.quantityBasis" :options="bases" /></a-form-item>
      <a-form-item label="核算对象"><a-select v-model:value="nodeForm.accounting" :options="accounting" /></a-form-item>
      <a-form-item label="报工"><a-checkbox v-model:checked="nodeForm.report">启用报工</a-checkbox></a-form-item>
      <a-form-item v-if="nodeForm.report" label="报工对象" required><a-select v-model:value="nodeForm.reportTarget" placeholder="选择报工对象" :options="reportTargets[nodeForm.scope]" /></a-form-item>
      <a-form-item class="span-full" label="前序工序"><a-select v-model:value="nodeForm.predecessors" mode="multiple" :options="availablePredecessors.map(item=>({value:item.key,label:predecessorName(item.key)}))" placeholder="选填，可选择多道前序" /></a-form-item>
      <div v-if="nodeForm.report" class="price-config span-full">
        <div v-for="mode in (['time','count'] as const)" :key="mode" class="price-line">
          <a-checkbox v-if="editable" :checked="!!priceFor(mode)" :disabled="mode==='time' ? !selectedOperation?.supportsTime : !selectedOperation?.supportsCount" @change="setPrice(mode,$event.target.checked)">{{ nodeModeLabels[mode] }}</a-checkbox>
          <strong v-else-if="priceFor(mode)">{{ nodeModeLabels[mode] }}</strong>
          <template v-for="price in nodeForm.prices.filter(item=>item.mode===mode)" :key="price.mode">
            <a-select v-if="mode==='time'" v-model:value="price.unit" aria-label="计时单位" :options="['秒','分钟','小时'].map(unit=>({value:unit,label:unit}))" />
            <a-input v-else v-model:value="price.unit" :maxlength="30" placeholder="如件、米、卷" aria-label="计数单位" />
            <a-input v-model:value="price.quantitySource" :maxlength="100" placeholder="工作量来源" aria-label="工作量来源" />
            <a-input-number v-model:value="price.rate" string-mode :min="0" :max="99999999" :precision="8" placeholder="工价" aria-label="工价" />
          </template>
        </div>
      </div>
      <a-form-item label="机台与站位"><a-input v-model:value="nodeForm.equipment" :maxlength="200" /></a-form-item>
      <a-form-item v-if="draft.requirementVersionId" label="引用工艺要求" class="span-full">
        <a-space wrap>
          <a-tag v-for="item in shownEntries" :key="item.key" :closable="editable"
            @close.prevent="nodeForm.requirementKeys=nodeForm.requirementKeys?.filter(key=>key!==item.key)">
            {{ entryLabel(item) }}{{ item.type==='fabric'?' · '+controlLabel(readEntry(item)):'' }}
          </a-tag>
          <a-button v-if="editable" size="small" :loading="requirementLoading" :disabled="!currentRequirement || !('entries' in currentRequirement)"
            @click="entryPickerOpen=true">选择要求</a-button>
          <span v-if="!shownEntries.length && !editable">未引用条目</span>
        </a-space>
      </a-form-item>
      <a-form-item label="质量要求"><a-input v-model:value="nodeForm.quality" :maxlength="500" /></a-form-item>
      <a-form-item class="span-full" label="工序补充说明"><a-textarea v-model:value="nodeForm.instruction" :maxlength="2000" :auto-size="{minRows:2,maxRows:4}" /></a-form-item>

    </a-form>
    <OperationGuidance v-if="!editable" :entries="shownEntries" :instruction="nodeForm?.instruction" :quality="nodeForm?.quality" />
    <a-button v-else-if="shownEntries.length || nodeForm?.instruction || nodeForm?.quality" size="small" @click="guidanceOpen=true">预览现场提示</a-button>
  </a-modal>
  <StandardPicker v-if="nodeForm && nodeOpen" v-model:open="entryPickerOpen" :model-value="nodeForm.requirementKeys ?? []"
    title="选择工艺要求" :tree="[]" hide-tree row-select multiple allow-empty show-selected-filter :width="940" :columns="entryColumns"
    :items="entryOptions" search-placeholder="搜索要求名称、工段、面料或内容" @confirm="keys=>{if(nodeForm)nodeForm.requirementKeys=keys}"
    description="来自本方案采用的工艺要求版本。只有已关联松布或拉布业务的工序可选松布控制。" empty-description="当前工序没有可引用的要求，请核对版本和工序的关联业务。" />
  <StyleCutOverview v-if="nodeOpen && canPreview && preview" v-model:open="previewOpen" :snapshot="preview" />
  <a-modal v-model:open="changeOpen" :title="changeMode+'工序'" ok-text="应用" @ok="confirmTransform">
    <p>源工序 {{ selectedNodes.map(node=>node.operationName).join('、') }}</p>
    <a-form layout="vertical">
      <a-form-item v-for="(_,index) in replacementIds" :key="index" :label="changeMode==='拆分' ? '新工序 '+(index+1) : '新工序'" required>
        <a-space style="display:flex"><a-select v-model:value="replacementIds[index]" show-search option-filter-prop="label" style="width:260px" :options="replacementOptions" />
          <a-button v-if="replacementIds.length>2" type="text" danger @click="replacementIds.splice(index,1)">移除</a-button></a-space>
      </a-form-item>
      <a-button v-if="changeMode==='拆分' && replacementIds.length<20" size="small" @click="replacementIds.push('')">增加一道</a-button>
      <a-alert v-if="selectedNodes.some(node=>node.requirementKeys?.length)" type="info" show-icon
        message="新工序建立后，请重新核对并引用适用的工艺要求。" />
      <a-form-item label="调整原因" required><a-textarea v-model:value="changeReason" :maxlength="280" :rows="2" /></a-form-item>
    </a-form>
    <p class="modal-note">{{ changeMode==='拆分' ? '新工序按填写顺序串联。原前序接第一道，原后序接最后一道。' : '新工序继承源工序的外部前序，原后序接新工序。' }} 请重新填写新工序的工时和工价。</p>
  </a-modal>
  <a-modal v-model:open="predecessorOpen" title="批量设置前序" ok-text="应用" @ok="applyPredecessors">
    <a-radio-group v-model:value="predecessorMode" class="predecessor-choices"><a-radio value="previous">分别继承同路线最近的前一道工序</a-radio><a-radio value="specific">统一指定同路线的一道工序</a-radio></a-radio-group>
    <a-select v-if="predecessorMode==='specific'" v-model:value="predecessorKey" show-search option-filter-prop="label" style="width:100%" placeholder="选择前序"
      :options="draft.nodes.filter(node=>!selection.includes(node.key)).map(node=>({value:node.key,label:predecessorName(node.key)}))" />
    <p class="modal-note">应用后覆盖已勾选工序原有的前序关系。</p>
  </a-modal>
  <a-modal v-model:open="requirementPickerOpen" title="选择本款已发布的工艺要求" centered :mask-closable="false" ok-text="应用"
    :confirm-loading="requirementLoading" @ok="chooseRequirement">
    <a-select v-model:value="chosenRequirement" show-search allow-clear option-filter-prop="label" style="width:100%"
      placeholder="选择工艺要求版本" :options="choicesStyle===style?.id ? requirementChoices.map(item=>({value:item.id,label:requirementLabel(item)})) : []" />
    <p v-if="!requirementChoices.length && !requirementLoading" style="margin:10px 0 0">本款暂无已发布的工艺要求。</p>
  </a-modal>
  <a-modal v-model:open="guidanceOpen" title="现场提示预览" centered :mask-closable="false" :footer="null"
    :body-style="{maxHeight:'65vh',overflowY:'auto'}">
    <OperationGuidance :entries="shownEntries" :instruction="nodeForm?.instruction" :quality="nodeForm?.quality" />
  </a-modal>
</template>

<style scoped>
.process-document{width:100%;height:100%;min-height:0;display:flex;flex-direction:column;background:var(--ant-color-bg-container,#fff);color:var(--ant-color-text,#172840)}
.document-title,.document-footer,.route-toolbar,.title-content,.toolbar-main,.history-row{display:flex;align-items:center;gap:10px}
.document-title{padding:10px 16px;justify-content:space-between;border-bottom:1px solid var(--ant-color-border-secondary,#e4e9f1)}
.title-content>strong{font-size:16px}
.document-fields{display:grid;grid-template-columns:minmax(185px,1.35fr) minmax(150px,1.2fr) repeat(3,minmax(125px,1fr));gap:8px 12px;padding:10px 16px;border-bottom:1px solid var(--ant-color-border-secondary,#e4e9f1)}
.document-fields>label{min-width:0;display:grid;gap:4px;font-size:13px}
.document-source{grid-column:1/-1;color:var(--ant-color-text-secondary,#53637a)}
.view-bar{display:flex;align-items:center;gap:22px;flex:none;padding:6px 16px;border-bottom:1px solid #e4e9f1}
.view-bar :deep(.ant-radio-group){flex:none}
.type-tabs{flex:1;min-width:0}
.type-tabs :deep(.ant-tabs-nav){margin:0}
.type-tabs :deep(.ant-tabs-nav::before){border:0}
.tab-count,.view-hint{font-size:12px;color:#60728a}
.tab-count{margin-left:4px}
.route-layout{display:grid;grid-template-columns:196px minmax(0,1fr);grid-template-rows:minmax(0,1fr);min-height:0;flex:1}
.route-layout.all-routes{grid-template-columns:minmax(0,1fr)}
.stage-filter{min-width:105px}
.area-pieces{flex:none;display:flex;gap:8px;align-items:baseline;padding:7px 9px;margin-bottom:8px;border:1px solid var(--ant-color-border-secondary,#e4e9f1);border-radius:6px;font-size:13px}
.area-pieces>strong{white-space:nowrap}
.piece-tags{display:flex;flex-wrap:wrap;gap:4px;max-height:84px;overflow:auto}
.piece-tags :deep(.ant-tag){margin:0}
.route-main{flex:1;min-width:0;min-height:0;padding:10px 16px 12px;display:flex;flex-direction:column}
.route-title{font-size:14px;overflow-wrap:anywhere}
.route-main :deep(.foundation-table){min-width:0;flex:1;height:auto}
.route-main :deep(.foundation-actions){margin-bottom:8px}
.route-value{white-space:normal;overflow-wrap:anywhere}
.route-toolbar{justify-content:space-between;flex-wrap:wrap;padding:4px 0 9px}
.drag-handle{border:0;background:transparent;cursor:grab;padding:3px 5px 3px 0;color:var(--ant-color-text-secondary,#53637a)}
.muted,.modal-note,.history-row small{color:var(--ant-color-text-secondary,#53637a)}
.node-code{display:block}
.document-footer{justify-content:flex-end;padding:9px 16px;border-top:1px solid var(--ant-color-border-secondary,#e4e9f1)}
.cut-type-hint{margin-top:4px;font-size:12px;line-height:18px;color:#586981}
.cut-type-hint.needs-setup{color:#a45404}
.cut-type-hint :deep(.ant-btn){padding:0;height:auto;line-height:inherit;font-size:inherit;vertical-align:baseline}
.node-form{display:grid;grid-template-columns:1fr 1fr;gap:0 14px}
.node-form :deep(.ant-form-item){margin-bottom:10px}
.span-full{grid-column:1/-1}
.price-line{display:grid;grid-template-columns:65px 1fr 1.6fr 1fr;gap:8px;align-items:center;margin:0 0 10px}
.price-line :deep(.ant-input-number){width:100%}
.modal-note{margin:12px 0 0}
.predecessor-choices{display:grid;gap:8px;margin-bottom:8px}
.change-log{margin-top:14px}
@media(max-width:1100px){.document-fields{grid-template-columns:repeat(3,minmax(0,1fr))}.route-layout{grid-template-columns:170px minmax(0,1fr)}}
@media(max-width:760px){.route-layout{grid-template-columns:minmax(0,1fr);grid-template-rows:auto minmax(0,1fr)}.route-layout.all-routes{grid-template-rows:minmax(0,1fr)}.view-bar{flex-wrap:wrap;gap:4px}.type-tabs{flex-basis:100%}}
@media(max-width:650px){.document-fields{grid-template-columns:repeat(2,minmax(0,1fr))}.route-main{padding-inline:8px}}
</style>
