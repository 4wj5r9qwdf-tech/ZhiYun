<!--
文件版本：1.0.0
文件用途：独立编制、审核发布及查阅款式工艺要求。
功能目的：逐条编排普通提示、松布控制和首件确认，按勾选范围批量设置松布，并反查工序引用。
设计思路：复用标准列表、选款、工段导航、有序明细、侧边录入和固定操作栏及本机草稿恢复。审核后只读、修订复制新草稿。
实现方法：复用标准列表、选款、工段导航、有序明细、侧边录入和固定操作栏及本机草稿恢复。审核后只读、修订复制新草稿。
关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
依赖与引用：StyleRequirementController、frontend/src/composables/useDocumentBackup.ts、frontend/src/components/OperationGuidance.vue、StandardFormDrawer、frontend/src/utils/styleRequirements.ts。
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：待确认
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
文件用途：独立编制、审核发布及查阅款式工艺要求。
功能目的：逐条编排普通提示、松布控制和首件确认，按勾选范围批量设置松布，并反查工序引用。
设计与实现：复用标准列表、选款、工段导航、有序明细、侧边录入和固定操作栏及本机草稿恢复。审核后只读、修订复制新草稿。
依赖：StyleRequirementController、frontend/src/composables/useDocumentBackup.ts、frontend/src/components/OperationGuidance.vue、StandardFormDrawer、frontend/src/utils/styleRequirements.ts。
维护责任 JY，Codex 辅助，2026-12-15。测试见款式工艺要求功能任务。
-->
<script setup lang="ts">
import { computed, onActivated, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Modal, message } from 'ant-design-vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import FoundationTable from '../components/FoundationTable.vue'
import StandardPicker from '../components/StandardPicker.vue'
import EditorSectionNav from '../components/EditorSectionNav.vue'
import StandardStatusBadge from '../components/StandardStatusBadge.vue'
import StandardEmptyState from '../components/StandardEmptyState.vue'
import DocumentRecovery from '../components/DocumentRecovery.vue'
import DocumentBackupStatus from '../components/DocumentBackupStatus.vue'
import OperationGuidance from '../components/OperationGuidance.vue'
import { useDocumentBackup } from '../composables/useDocumentBackup'
import { foundationError, foundationRequest } from '../utils/foundation'
import { can } from '../utils/perms'
import { processKey } from '../utils/styleProcessGraph'
import RequirementEntryDrawer from '../components/RequirementEntryDrawer.vue'
import StandardFormDrawer from '../components/StandardFormDrawer.vue'
import { PlusOutlined } from '@ant-design/icons-vue'
import { controlLabel,entryProblem,fabricBatchPreview,fabricLabel,fabricStates,firstPieceTrialLabel,materialOwners,newEntry,promptLabel,readDraft,requirementTypes,sewingInspectionLabel,typeLabel,type FabricBatch,
  type EntryEdit,type RequirementEntry,type RequirementDraft as Draft,type Material,type RequirementStage as Stage } from '../utils/styleRequirements'

type Style = {id:string; styleCode:string; styleName:string; categoryName?:string}
type Detail = {id:string; versionId:string; versionNo:number; revision:number; state:string; code:string; style:Style; bomId?:string; bomCode?:string; bomVersion?:number; document:Draft}
type Row = {id:string; versionId:string; state:string}
type Usage = {planId:string; planVersionId:string; planNo:string; planName:string; planVersionNo:number; state:string;
  requirementVersionNo:number; operationName:string; nodeKey:string; entryTitle:string; entryKey:string; componentName?:string; cutTypeName?:string}
const endpoint='/rd/style-requirements'
const perm='rd:style-requirement:'
const route=useRoute()
const router=useRouter()
const empty=():Draft=>({name:'',remark:'',entries:[]})
const clone=<T,>(value:T):T=>JSON.parse(JSON.stringify(value))
const statusName=(value?:string)=>value==='published'?'已发布':'草稿'
const keyword=ref('')
const state=ref<string>()
const rows=ref<Row[]>([])
const listLoading=ref(false)
const editing=ref(false)
const detail=ref<Detail>()
const style=ref<Style>()
const bomId=ref<string>()
const stages=ref<Stage[]>([])
const stageError=ref('')
const edit=ref<EntryEdit>()
const preview=ref<RequirementEntry>()
const checked=ref<string[]>([])
const batch=ref<FabricBatch>()
// 只打开批量表单或勾选几行不产生异常备份。输入时长或改变判定后才纳入恢复。
const pendingBatch=computed(()=>!!batch.value && (batch.value.state!=='required' || batch.value.hours!=null))
const filterType=ref<string>()
const dragged=ref('')
const lookup=ref('')
const section=ref('all')
const pendingEdit=computed(()=>edit.value && (edit.value.original!==JSON.stringify(edit.value.row) || edit.value.bomId!==bomId.value))
const draft=ref<Draft>(empty())
const baseline=ref('')
const busy=ref(false)
const editMode=computed(()=>detail.value ? detail.value.state==='draft' && can(perm+'edit') : can(perm+'add'))
const fingerprint=()=>JSON.stringify([style.value?.id,bomId.value,draft.value])
const dirty=computed(()=>editing.value && (fingerprint()!==baseline.value || !!pendingEdit.value || pendingBatch.value))
// 工段只做分组，整款通用不依赖工段资料。历史单据保留当时的工段名称。
const groups=computed(()=>{
  const map=new Map<string,string>()
  if (editMode.value) for (const stage of stages.value) map.set(stage.id,stage.name)
  for (const item of draft.value.entries) if (item.stageId && !map.has(item.stageId)) map.set(item.stageId,item.stageName || '原工段')
  return [...map].map(([id,name])=>({id,name}))
})
const sections=computed(()=>[
  {key:'all',title:'全部要求',hint:draft.value.entries.length+' 条'},
  ...[{id:'general',name:'通用要求'},...groups.value].map(stage=>({key:stage.id,title:stage.name,
    hint:draft.value.entries.filter(item=>(item.stageId || 'general')===stage.id).length+' 条'})),
  ...(detail.value ? [{key:'uses',title:'引用记录',hint:'工艺方案及工序'}] : []),
])
const detailColumns=[
  {key:'title',title:'要求名称',width:175},{key:'type',title:'要求类型',width:106},
  {key:'stageName',title:'所属工段',width:100},{key:'content',title:'要求内容',width:295},
  {key:'prompt',title:'提示方式',width:120},{key:'files',title:'附件',width:70},
]
const visible=computed(()=>draft.value.entries.map((entry,index)=>({id:entry.key,entry,order:index+1})).filter(({entry})=>
  (section.value==='all' || section.value===(entry.stageId || 'general')) && (!filterType.value || filterType.value===entry.type)
  && [entry.title,entry.message,entry.quality,entry.attention,entry.materials.map(fabricLabel).join(' ')].join(' ').toLowerCase().includes(lookup.value.trim().toLowerCase())))
const controls=computed(()=>draft.value.entries.filter(item=>item.type==='fabric'))
// 表头全选可能包含普通提示。只允许当前筛选结果中被勾选的松布控制进入修改范围。
const checkedControls=computed(()=>{
  const keys=new Set(checked.value)
  return visible.value.filter(row=>row.entry.type==='fabric' && keys.has(row.id)).map(row=>row.id)
})
const batchPreview=computed(()=>batch.value && fabricBatchPreview(draft.value.entries,batch.value))
function openBatch() {
  if (!editMode.value || busy.value || !checkedControls.value.length) return
  // 固定打开时的条目键，不从某一条已填要求推断其他面料的静置时长。
  batch.value={keys:checkedControls.value,state:'required'}
}
function applyBatch() {
  const input=batch.value
  const plan=batchPreview.value
  if (!input || !plan || !editMode.value || busy.value) return
  if (!plan.rows.length || plan.rows.length!==input.keys.length) {
    message.warning('所选要求已变化，请重新勾选')
    return
  }
  if (plan.problem) {message.warning(plan.problem);return}
  if (!plan.changes.length) {message.info('所选松布要求无需修改');return}
  // 所有行通过校验后才更新两个控制字段。保留原行键及面料分组，仍由单据底部统一保存。
  for (const row of plan.changes) {
    row.state=input.state
    row.hours=plan.hours
  }
  batch.value=undefined
  checked.value=[]
  message.success('已更新 '+plan.changes.length+' 条松布要求，请保存草稿')
}
const resetFilters=()=>{checked.value=[];lookup.value='';filterType.value=undefined}
watch([lookup,filterType,section],()=>{checked.value=[]})
let stageRequest=0
async function refreshStages() {
  const ticket=++stageRequest
  try {
    const data=await foundationRequest<Stage[]>('get',endpoint+'/stages')
    if (ticket===stageRequest) { stages.value=data;stageError.value='' }
  } catch (error) { if (ticket===stageRequest) stageError.value=foundationError(error) }
}
const columns=[
  {key:'code',title:'要求单号',width:180}, {key:'styleCode',title:'款号',width:120},
  {key:'styleName',title:'款名',width:170}, {key:'name',title:'要求单名称',width:235},
  {key:'versionNo',title:'当前版本',width:110,numeric:true}, {key:'state',title:'状态',width:100},
  {key:'updatedAt',title:'更新时间',width:175},
]
const usageColumns=[
  {key:'requirementVersionNo',title:'要求版本',width:95},{key:'planNo',title:'方案及版本',width:225},
  {key:'operationName',title:'工序',width:185},{key:'entryTitle',title:'引用条目',width:240},
  {key:'state',title:'方案状态',width:100},
]
const picker=ref(false)
const selected=ref<string[]>([])
const styles=ref<Style[]>([])
const styleItems=computed(()=>styles.value.map(row=>({...row,name:row.styleName,orgId:'',
  selectedLabel:[row.styleCode,row.styleName].join(' · '),searchText:[row.styleCode,row.styleName,row.categoryName].join(' ')})))
const styleColumns=[{key:'styleCode',dataIndex:'styleCode',title:'款号',width:150},
  {key:'name',dataIndex:'name',title:'款名'},{key:'categoryName',dataIndex:'categoryName',title:'分类',width:160}]

let listRequest=0
async function loadList() {
  const request=++listRequest
  listLoading.value=true
  try {
    const data=await foundationRequest<Row[]>('get',endpoint,{keyword:keyword.value,state:state.value})
    if (request===listRequest) rows.value=data
  } catch (error) {
    if (request===listRequest) message.error(foundationError(error))
  } finally { if (request===listRequest) listLoading.value=false }
}
void loadList()
const displayStyle=computed(()=>style.value ? [style.value.styleCode,style.value.styleName].join(' · ') : '')
function applyVersion(row:Detail) {
  batch.value=undefined
  detail.value=row
  style.value=row.style
  edit.value=undefined
  bomId.value=row.bomId || undefined
  draft.value=readDraft(clone(row.document))
  baseline.value=fingerprint()
  editing.value=true
  resetFilters()
  if (editMode.value) void refreshStages()
}
const loadMaterials=(styleId:string,id:string)=>foundationRequest<Material[]>('get',`${endpoint}/styles/${styleId}/boms/${id}/materials`)
// 只在草稿含松布规则时核对范围，不将遗漏面料生成草稿行，更不能将遗漏认定为无需松布。
const candidates=ref<Material[]>([])
const coverageError=ref('')
const remaining=computed(()=>{
  const owners=materialOwners(controls.value)
  return candidates.value.filter(item=>item.fabricCandidate && !owners.has(item.key))
})
let coverageRequest=0
async function checkCoverage() {
  const ticket=++coverageRequest
  coverageError.value=''
  candidates.value=[]
  if (!editMode.value || !editing.value || !style.value || !bomId.value) return
  try {
    const data=await loadMaterials(style.value.id,bomId.value)
    if (ticket===coverageRequest) candidates.value=data
  } catch (error) {if (ticket===coverageRequest) coverageError.value=foundationError(error)}
}
watch([bomId,editing,editMode],()=>{void checkCoverage()})
const fetchVersion=(id:string,versionId:string)=>foundationRequest<Detail>('get',`${endpoint}/${id}/versions/${versionId}`)

type BackupData={detail?:{id:string; versionId:string; revision:number}; style?:Style; bomId?:string; draft:Draft; edit?:EntryEdit; batch?:FabricBatch}
const backup=useDocumentBackup<BackupData>({
  feature:'style-requirement',title:'款式工艺要求',version:1,isOpen:()=>editing.value,
  allowed:id=>can(perm+'list') && can(perm+(id==='new'?'add':'edit')),
  capture:()=> {
    if (!dirty.value || !editMode.value) return
    const current=detail.value
    return {id:current?.versionId ?? 'new',summary:[current?.code,displayStyle.value,draft.value.name].filter(Boolean).join(' · '),
      data:{detail:current && {id:current.id,versionId:current.versionId,revision:current.revision},
        style:style.value,bomId:bomId.value,draft:draft.value,edit:pendingEdit.value?edit.value:undefined,
        batch:pendingBatch.value?batch.value:undefined}}
  },
  async prepare(data) {
    // 先验证服务端草稿修订号和 BOM，避免把本机内容覆盖到已经发布或被他人修改的版本。
    const before=data.detail && await fetchVersion(data.detail.id,data.detail.versionId)
    if (before && (before.state!=='draft' || before.revision!==data.detail?.revision)) throw new Error('要求单已修改或发布，请先核对最新版本')
    const restored=readDraft(data.draft)
    if (data.style && data.bomId) {
      const available=await loadMaterials(data.style.id,data.bomId)
      if ([...materialOwners(restored.entries).keys()].some(key=>!available.some(item=>item.key===key))) {
        throw new Error('原 BOM 中的面料已变化，请先核对来源')
      }
    }
    return ()=>{
      if (before) applyVersion(before)
      else {
        detail.value=undefined
        style.value=undefined
        bomId.value=undefined
        draft.value=empty()
        baseline.value=fingerprint()
      }
      style.value=before?.style ?? data.style
      bomId.value=data.bomId
      draft.value=restored
      edit.value=data.edit
      void refreshStages()
      section.value='all'
      // 恢复到待核对状态，不自动应用，也不重新选入原来混选的普通提示。
      batch.value=data.batch
      checked.value=data.batch?.keys ?? []
      editing.value=true
    }
  },
})

async function openPicker() {
  try {
    styles.value=await foundationRequest<Style[]>('get',endpoint+'/styles')
    selected.value=style.value ? [style.value.id] : []
    picker.value=true
  } catch (error) { message.error(foundationError(error)) }
}

function start() {
  if (backup.intercept('new')) return
  batch.value=undefined
  detail.value=undefined
  style.value=undefined
  edit.value=undefined
  resetFilters()
  void refreshStages()
  bomId.value=undefined
  draft.value=empty()
  section.value='all'
  baseline.value=fingerprint()
  editing.value=true
  void openPicker()
}

function chooseStyle(key?:string) {
  const choice=styles.value.find(row=>row.id===key)
  if (!choice || choice.id===style.value?.id || busy.value) return
  // 已填的要求和附件属于当前款式，换款不允许静默挪用。
  const change=()=>{
    const previousName=style.value?.styleName+'工艺要求'
    if (!draft.value.name || draft.value.name===previousName) draft.value.name=(choice.styleName+'工艺要求').slice(0,120)
    style.value=choice
    bomId.value=undefined
    draft.value.entries=[]
    resetFilters()
    section.value='all'
  }
  if (!draft.value.entries.length) {change();return}
  Modal.confirm({title:'更换款式？',content:'更换将清空已填写的要求明细及其附件引用。',okText:'更换款式',onOk:change})
}

function openEntry(source?:RequirementEntry,copy=false,continued=false) {
  if (busy.value || !editMode.value || !style.value) return
  const row=source?clone(source):newEntry(processKey())
  if (!source) {
    row.stageId=stages.value.find(stage=>stage.id===section.value)?.id
    if (filterType.value==='fabric') { row.type='fabric';row.state='pending' }
    if (filterType.value==='first_piece' || filterType.value==='sewing_inspection') row.type=filterType.value
  }
  // 复制时沿用说明和参数，但不能让一项用料同时归属两条松布控制。
  if (copy) {row.key=processKey();row.materials=[]}
  edit.value={row,original:JSON.stringify(row),bomId:bomId.value,continued}
}
function applyEntry(entry:RequirementEntry,source:string|undefined,again:boolean,materials:Material[]) {
  if (!edit.value || !editMode.value) return
  const list=draft.value.entries
  const index=list.findIndex(item=>item.key===entry.key)
  // 同一单据只锁定一份 BOM，换版本时一起更新其他条目中仍然匹配的物料快照。
  if (entry.type==='fabric') {
    const byKey=new Map(materials.map(item=>[item.key,item]))
    for (const other of list) if (other.key!==entry.key && other.type==='fabric') {
      other.materials=other.materials.map(item=>byKey.get(item.key) ?? item)
    }
    bomId.value=source
  }
  if (index<0) list.push(clone(entry))
  else list.splice(index,1,clone(entry))
  if (!controls.value.length) bomId.value=undefined
  if (section.value!=='all' && (entry.stageId || 'general')!==section.value) section.value='all'
  if (filterType.value!==entry.type) filterType.value=undefined
  lookup.value=''
  edit.value=undefined
  checked.value=[]
  if (again) openEntry(entry,true,true)
}
function removeEntries(ids:string[]) {
  if (!ids.length || !editMode.value || busy.value) return
  const drop=new Set(ids)
  Modal.confirm({title:ids.length===1?'移除这条要求？':'移除勾选的 '+ids.length+' 条要求？',content:'仅修改当前草稿，已发布版本保留原有内容。',
    okText:'移除',okType:'danger',onOk:()=>{
      draft.value.entries=draft.value.entries.filter(item=>!drop.has(item.key))
      if (!controls.value.length) bomId.value=undefined
      checked.value=[]
    }})
}
// 拖动及上下移仅对当前筛选可见的位置调序，隐藏行的绝对位置保持不变。
function move(from:string,to?:string) {
  if (!editMode.value || busy.value || !to || from===to) return
  const positions=visible.value.map(row=>row.order-1)
  const ordered=visible.value.map(row=>row.entry)
  const a=ordered.findIndex(row=>row.key===from),b=ordered.findIndex(row=>row.key===to)
  if (a<0 || b<0) return
  ordered.splice(b,0,...ordered.splice(a,1))
  positions.forEach((pos,index)=>{draft.value.entries[pos]=ordered[index]!})
}
function rowEvents(row:{id:string}) {
  return {onDragover:(e:DragEvent)=>e.preventDefault(),onDrop:()=>move(dragged.value,row.id)}
}

const usages=ref<Usage[]>([])
const referencesLoading=ref(false)
const allVersions=ref(true)
let usageRequest=0
async function loadUses() {
  if (!detail.value || !can('rd:style-process:list')) return
  const request=++usageRequest
  referencesLoading.value=true
  usages.value=[]
  try {
    const data=await foundationRequest<Usage[]>('get',`${endpoint}/${detail.value.id}/references`,
      {versionId:allVersions.value ? undefined : detail.value.versionId})
    if (request===usageRequest) usages.value=data
  } catch (error) {
    if (request===usageRequest) message.error(foundationError(error))
  } finally { if (request===usageRequest) referencesLoading.value=false }
}
function goSection(key:string) {
  section.value=key
  resetFilters()
  if (key==='uses') void loadUses()
}
onActivated(()=>{if (editing.value && editMode.value) void refreshStages();if (section.value==='uses' && editing.value) void loadUses()})

async function openVersion(id:string,versionId:string,fromDraft:boolean) {
  if (busy.value || (fromDraft && backup.intercept(versionId))) return
  busy.value=true
  try {
    const row=await fetchVersion(id,versionId)
    applyVersion(row)
    section.value='all'
    historyOpen.value=false
  } catch (error) { message.error(foundationError(error)) }
  finally { busy.value=false }
}

function discardThen(action:()=>void) {
  if (busy.value) return
  if (!dirty.value) { action(); return }
  Modal.confirm({title:'放弃未保存的修改？',okText:'放弃修改',cancelText:'继续编辑',
    onOk:()=>{backup.clear(); action()}})
}
const historyOpen=ref(false)
const versions=ref<{id:string;versionNo:number;state:string;name:string;publishedAt?:string}[]>([])
async function history() {
  if (!detail.value || busy.value) return
  try {
    versions.value=await foundationRequest('get',`${endpoint}/${detail.value.id}/versions`)
    historyOpen.value=true
  } catch (error) { message.error(foundationError(error)) }
}

async function save() {
  if (busy.value || !editMode.value) return
  if (!style.value || !draft.value.name.trim()) { message.warning('请选择款式并填写要求单名称'); return }
  const current=detail.value
  busy.value=true
  try {
    const row=await foundationRequest<Detail>(current?'put':'post',current?`${endpoint}/${current.id}/versions/${current.versionId}`:endpoint,{
      styleId:style.value.id,bomId:controls.value.length?bomId.value:undefined,revision:current?.revision,document:draft.value,
    })
    backup.clear()
    applyVersion(row)
    message.success('草稿已保存')
    void loadList()
  } catch (error) { message.error(foundationError(error)) }
  finally { busy.value=false }
}

function publish() {
  const current=detail.value
  if (!current || dirty.value || busy.value || !can(perm+'review')) return
  if (remaining.value.length) {goSection('all');message.warning('还有 '+remaining.value.length+' 种面料未明确是否松布');return}
  if (!draft.value.entries.length) {message.warning('请至少添加一条要求');return}
  for (const item of draft.value.entries) {
    const problem=entryProblem(item,draft.value.entries,true)
    if (problem) {message.warning('「'+item.title+'」'+problem);return}
  }
  Modal.confirm({title:'审核发布此版本？',content:'发布后可供款式工艺方案引用。修改标准需建立修订草稿。',
    okText:'审核发布',async onOk(){
      busy.value=true
      try {
        const row=await foundationRequest<Detail>('post',`${endpoint}/${current.id}/versions/${current.versionId}/publish`,{revision:current.revision})
        applyVersion(row)
        message.success('工艺要求已发布')
        void loadList()
      } catch (error) { message.error(foundationError(error)) }
      finally { busy.value=false }
    }})
}
async function revise() {
  if (!detail.value || busy.value) return
  busy.value=true
  try {
    const row=await foundationRequest<Detail>('post',`${endpoint}/${detail.value.id}/revise`)
    applyVersion(row)
    section.value='all'
    void loadList()
  } catch (error) { message.error(foundationError(error)) }
  finally { busy.value=false }
}
function openUsage(row:Usage) {
  void router.push({name:'StyleProcessPlanManage',query:{planId:row.planId,versionId:row.planVersionId,nodeKey:row.nodeKey}})
}
// 穿透只响应进入本功能时的链接，保留缓存中的工作草稿并提示确认。
watch([()=>route.name,()=>route.query.requirementId,()=>route.query.versionId,backup.checking],([name,id,version,checking])=>{
  // 深链刷新时先让本机恢复完成，避免服务器旧快照抢先打开，或覆盖刚恢复的批量输入。
  if (checking || backup.dialog.open || (editing.value && detail.value?.versionId===version)) return
  if (name==='StyleRequirementManage' && typeof id==='string' && typeof version==='string') {
    discardThen(()=>{void openVersion(id,version,true)})
  }
},{immediate:true})
</script>

<template>
  <DocumentRecovery :backup="backup" />
  <StandardListLayout v-if="!editing">
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear
        placeholder="要求单号、名称、款号或款名" @press-enter="loadList" /></label>
      <label class="zy-filter-field"><span>状态</span><a-select v-model:value="state" placeholder="全部状态" allow-clear
        :options="[{value:'draft',label:'草稿'},{value:'published',label:'已发布'}]" style="width:120px" @change="loadList" /></label>
    </template>
    <FoundationTable storage-key="style_requirements" :columns="columns" :rows="rows" :loading="listLoading" :action-width="110">
      <template #actions>
        <a-button v-if="can(perm+'add')" type="primary" @click="start">新增</a-button>
        <a-button @click="loadList">查询</a-button>
        <a-button @click="keyword='';state=undefined;loadList()">重置</a-button>
      </template>
      <template #cell="{column,row}">
        <StandardStatusBadge v-if="column.key==='state'" :tone="row.state==='published'?'success':'warning'" :text="statusName(row.state)" />
        <span v-else>{{ row[column.key] }}</span>
      </template>
      <template #action="{row}">
        <a-button size="small" @click="openVersion(row.id,row.versionId,row.state==='draft')">{{ row.state==='draft' && can(perm+'edit')?'编辑':'查看' }}</a-button>
      </template>
    </FoundationTable>
  </StandardListLayout>

  <section v-else class="requirement-document" :aria-busy="busy">
    <header class="section-line">
      <div class="section-line">
        <strong>{{ detail ? '款式工艺要求' : '新增款式工艺要求' }}</strong>
        <span v-if="detail">{{ detail.code }} · 版本 {{ detail.versionNo }}</span>
        <StandardStatusBadge :tone="detail?.state==='published'?'success':'warning'" :text="statusName(detail?.state)" />
      </div>
      <a-button v-if="detail" size="small" @click="history">历史版本</a-button>
    </header>
    <a-form layout="vertical" class="document-fields" :disabled="busy">
      <a-form-item label="款式 / 子款" required>
        <a-input :value="displayStyle" readonly placeholder="请选择款式">
          <template v-if="!detail && editMode" #addonAfter><a-button type="link" size="small" :disabled="busy" @click="openPicker">选择</a-button></template>
        </a-input>
      </a-form-item>
      <a-form-item label="要求单名称" required><a-input v-model:value="draft.name" :maxlength="120" :readonly="!editMode" placeholder="填写要求单名称" /></a-form-item>
      <a-form-item label="版本说明"><a-input v-model:value="draft.remark" :maxlength="500" :readonly="!editMode" placeholder="选填" /></a-form-item>
    </a-form>

    <div class="document-layout">
      <EditorSectionNav compact title="工艺要求" :sections="sections" :active="section" @select="goSection" />
      <main class="document-details">
        <template v-if="section!=='uses'">
          <a-alert v-if="stageError && editMode" type="warning" show-icon :message="'工段读取失败，'+stageError">
            <template #action><a-button size="small" @click="refreshStages">重新读取</a-button></template>
          </a-alert>
          <div v-if="remaining.length && editMode" class="coverage">
            <span>还有 {{ remaining.length }} 种面料待确认 · {{ remaining.slice(0,2).map(fabricLabel).join('、') }}{{ remaining.length>2?' 等':'' }}</span>
            <a-button size="small" type="link" :disabled="busy" @click="filterType='fabric';openEntry()">添加松布控制</a-button>
          </div>
          <div v-if="coverageError" class="coverage">核对面料失败，{{ coverageError }} <a @click="checkCoverage">重新核对</a></div>
          <FoundationTable :key="editMode?'edit':'read'" storage-key="style_requirement_entries" :columns="detailColumns" :rows="visible" ordered-rows
            :custom-row="rowEvents" :selected-keys="editMode?checked:undefined" @update:selected-keys="keys=>checked=keys"
            :action-width="editMode?224:90" :action-min-width="editMode?218:80" compact-column-settings>
            <template #actions>
              <strong class="entries-heading">要求明细 <small>{{ visible.length }} 条</small></strong>
              <a-button v-if="editMode" type="primary" :disabled="busy || !style" aria-label="添加要求" @click="openEntry()"><PlusOutlined />添加要求</a-button>
              <a-button v-if="editMode" :disabled="busy || !checkedControls.length" @click="openBatch"
                title="勾选松布控制后，统一设置是否松布和静置时长">批量设置松布{{ checkedControls.length?' ('+checkedControls.length+')':'' }}</a-button>
              <a-button v-if="editMode" danger :disabled="busy || !checked.length" @click="removeEntries(checked)">移除已选{{ checked.length?' ('+checked.length+')':'' }}</a-button>
              <a-select v-model:value="filterType" placeholder="全部类型" allow-clear style="width:125px"
                :options="requirementTypes" />
              <a-input v-model:value="lookup" allow-clear placeholder="搜索要求、内容或面料" style="width:210px" />
            </template>
            <template #empty>
              <StandardEmptyState v-if="!style" title="请选择款式或子款" action-text="选择款式" @action="openPicker" />
              <StandardEmptyState v-else-if="!draft.entries.length" title="还没有工艺要求" description="可先填写普通提示，设置松布控制时再选择适用面料。"
                :action-text="editMode?'添加第一条要求':''" @action="openEntry()" />
              <StandardEmptyState v-else title="当前筛选下没有要求" action-text="查看全部要求" @action="goSection('all')" />
            </template>
            <template #index="{row}">
              <button v-if="editMode" class="drag" draggable="true" :aria-label="'拖动排序 '+row.entry.title" title="拖动调整顺序"
                @dragstart="dragged=row.id" @dragend="dragged=''">⠿</button>{{ row.order }}
            </template>
            <template #cell="{column,row}">
              <button v-if="column.key==='title'" class="entry-link" title="查看现场提示" @click="preview=row.entry">{{ row.entry.title }}</button>
              <a-tag v-else-if="column.key==='type'" :color="row.entry.type==='fabric'?'blue':'default'">{{ typeLabel(row.entry) }}</a-tag>
              <span v-else-if="column.key==='stageName'">{{ row.entry.stageName || '通用' }}</span>
              <div v-else-if="column.key==='content'" class="entry-summary">
                <template v-if="row.entry.type==='fabric'">
                  <strong :class="{pending:row.entry.state==='pending' || (row.entry.state==='required' && !row.entry.hours)}">{{ controlLabel(row.entry) }}</strong>
                  <span>{{ row.entry.materials.map(fabricLabel).join('、') }}</span>
                </template>
                <template v-else-if="row.entry.type==='first_piece'">
                  <strong>{{ firstPieceTrialLabel(row.entry) }}</strong>
                  <span>{{ row.entry.message || row.entry.quality || row.entry.attention }}</span>
                </template>
                <template v-else-if="row.entry.type==='sewing_inspection'">
                  <strong>{{ sewingInspectionLabel(row.entry) }}</strong>
                  <span>{{ row.entry.message || row.entry.quality || row.entry.attention }}</span>
                </template>
                <span v-else>{{ row.entry.message || row.entry.quality || row.entry.attention || '详见附件' }}</span>
              </div>
              <span v-else-if="column.key==='prompt'">{{ promptLabel(row.entry) }}</span>
              <span v-else-if="column.key==='files'">{{ row.entry.attachments.length || '—' }}</span>
            </template>
            <template #action="{row}">
              <a-space v-if="editMode" :size="5">
                <a-button size="small" :disabled="busy" @click="openEntry(row.entry)">编辑</a-button>
                <a-button size="small" :disabled="busy" @click="openEntry(row.entry,true)">复制</a-button>
                <a-button size="small" danger :disabled="busy" @click="removeEntries([row.id])">移除</a-button>
                <a-button size="small" :aria-label="'上移'+row.entry.title" :disabled="busy || row.id===visible[0]?.id" @click="move(row.id,visible[visible.findIndex(item=>item.id===row.id)-1]?.id)">↑</a-button>
                <a-button size="small" :aria-label="'下移'+row.entry.title" :disabled="busy || row.id===visible.at(-1)?.id" @click="move(row.id,visible[visible.findIndex(item=>item.id===row.id)+1]?.id)">↓</a-button>
              </a-space>
              <a-button v-else size="small" @click="preview=row.entry">查看</a-button>
            </template>
          </FoundationTable>
        </template>
        <template v-else>
          <div class="section-line detail-heading"><strong>引用此要求的方案和工序</strong>
            <a-checkbox v-if="can('rd:style-process:list')" v-model:checked="allVersions" @change="loadUses">查看要求单的所有版本</a-checkbox>
          </div>
          <a-alert v-if="!can('rd:style-process:list')" type="info" message="查看引用记录需要款式工艺方案查询权限。" />
          <a-table v-else size="small" :loading="referencesLoading" :columns="usageColumns" :data-source="usages"
            :row-key="(row:Usage)=>[row.planVersionId,row.nodeKey,row.entryKey].join(':')" :scroll="{x:840}" :pagination="{pageSize:15}">
            <template #bodyCell="{column,record}">
              <template v-if="column.key==='planNo'">
                <a-button type="link" size="small" @click="openUsage(record as Usage)">{{ record.planNo }} · 版本 {{ record.planVersionNo }}</a-button>
                <small class="subtext">{{ record.planName }}</small>
              </template>
              <template v-else-if="column.key==='operationName'">{{ record.operationName }}
                <small class="subtext">{{ [record.cutTypeName,record.componentName].filter(Boolean).join(' / ') }}</small>
              </template>
              <span v-else-if="column.key==='state'">{{ statusName(record.state) }}</span>
              <span v-else>{{ record[String(column.key)] }}</span>
            </template>
          </a-table>
        </template>
      </main>
    </div>
    <footer class="section-line">
      <DocumentBackupStatus :text="backup.status.value" />
      <div class="section-line action-buttons">
        <a-button :disabled="busy" @click="discardThen(()=>{editing=false;loadList()})">返回列表</a-button>
        <a-button v-if="editMode" type="primary" :loading="busy" @click="save">保存草稿</a-button>
        <a-button v-if="detail?.state==='draft' && can(perm+'review')" type="primary" ghost :disabled="dirty || busy" @click="publish">审核发布</a-button>
        <a-button v-if="detail?.state==='published' && can(perm+'edit')" type="primary" :loading="busy" @click="revise">修订最新发布版</a-button>
      </div>
    </footer>
  </section>

  <StandardFormDrawer v-if="batch && batchPreview && editMode" open title="批量设置松布" keyboard-entry
    description="应用到明细后，请在单据底部保存草稿。"
    :dirty="pendingBatch" :loading="busy" submit-text="应用到明细" @update:open="batch=undefined" @submit="applyBatch">
    <a-form layout="vertical" class="batch-fields">
      <a-form-item label="是否松布" required>
        <a-radio-group v-model:value="batch.state" :options="fabricStates" option-type="button" button-style="solid"
          @change="batch.hours=undefined" />
      </a-form-item>
      <a-form-item v-if="batch.state==='required'" label="静置时长" required
        :validate-status="batch.hours!=null && batchPreview.problem?'error':undefined"
        :help="batch.hours!=null && batchPreview.problem || '每卷从松布作业完成确认时开始计算。'">
        <a-input-number v-model:value="batch.hours" string-mode addon-after="小时" style="width:100%" placeholder="请输入统一静置时长" />
      </a-form-item>
      <a-alert v-else type="warning" show-icon :message="batch.state==='skip'?'将清空原静置时长，标为无需松布。':'将清空原静置时长，发布前需重新确认是否松布。'" />
    </a-form>
    <div class="batch-scope">
      <strong>适用范围 · {{ batchPreview.rows.length }} 条要求，{{ batchPreview.rows.reduce((n,row)=>n+row.materials.length,0) }} 种面料</strong>
      <span v-if="checked.length>batch.keys.length">已跳过 {{ checked.length-batch.keys.length }} 条普通提示</span>
    </div>
    <div v-for="row in batchPreview.rows" :key="row.key" class="batch-row">
      <div>{{ row.title }}<small class="subtext">{{ row.materials.map(fabricLabel).join('、') }}</small></div>
      <span>{{ controlLabel(row) }}<template v-if="!batchPreview.problem"> → {{ batchPreview.changes.includes(row)?controlLabel({...row,state:batch.state,hours:batchPreview.hours}):'不变' }}</template></span>
    </div>
  </StandardFormDrawer>
  <RequirementEntryDrawer v-if="edit && style && editMode" :key="edit.row.key" :edit="edit" :entries="draft.entries" :style-id="style.id" :stages="stages"
    :bom-id="bomId" @apply="applyEntry" @close="edit=undefined" />
  <StandardPicker v-model:open="picker" v-model="selected" title="选择款式或子款" hide-tree row-select
    :tree="[]" :items="styleItems" :columns="styleColumns" search-placeholder="搜索款号、款名或分类" :width="780" @confirm="keys=>chooseStyle(keys[0])" />
  <a-modal v-model:open="historyOpen" title="工艺要求历史版本" centered :mask-closable="false" :footer="null" :body-style="{maxHeight:'65vh',overflow:'auto'}">
    <div class="section-line history-row" v-for="version in versions" :key="version.id">
      <div>版本 {{ version.versionNo }} · {{ version.name }}<small class="subtext">{{ statusName(version.state) }} {{ version.publishedAt }}</small></div>
      <a-button size="small" @click="discardThen(()=>detail && openVersion(detail.id,version.id,version.state==='draft'))">打开</a-button>
    </div>
  </a-modal>
  <a-modal :open="!!preview" title="现场提示预览" :body-style="{maxHeight:'68vh',overflowY:'auto',overflowX:'hidden'}" centered :mask-closable="false" :footer="null" @cancel="preview=undefined">
    <template v-if="preview">
      <p class="subtext">{{ typeLabel(preview) }} · {{ preview.stageName || '通用' }} · {{ promptLabel(preview) }}</p>
      <p v-if="preview.type==='fabric' && detail?.bomCode && detail.bomId===bomId" class="subtext">面料来源 {{ detail.bomCode }} · V{{ detail.bomVersion }}</p>
      <OperationGuidance :entries="[preview]" />
    </template>
  </a-modal>
</template>

<style scoped>
.requirement-document{display:flex;flex-direction:column;height:100%;min-height:0;min-width:0;background:#fff}
.section-line{display:flex;align-items:center;justify-content:space-between;gap:10px;flex-wrap:wrap}
header,footer{flex:none;padding:12px 16px}header{border-bottom:1px solid #e6edf5}footer{border-top:1px solid #e6edf5}
footer .action-buttons{margin-left:auto}
.document-fields{display:grid;grid-template-columns:minmax(210px,1fr) minmax(190px,1fr) minmax(200px,1.3fr);gap:10px;padding:12px 16px;border-bottom:1px solid #e6edf5}
.document-fields :deep(.ant-form-item){margin-bottom:0;min-width:0}
.document-layout{flex:1;min-height:0;display:grid;grid-template-columns:170px minmax(0,1fr)}
.document-details{min-height:0;min-width:0;display:flex;flex-direction:column;overflow:auto;padding:12px 14px}
.detail-heading{margin-bottom:10px}.detail-heading strong{font-size:15px}
.coverage{flex:none;display:flex;align-items:center;gap:10px;background:#fff8e8;color:#955500;padding:6px 10px;margin-bottom:8px;overflow-wrap:anywhere;font-size:13px}
.entries-heading{font-size:15px;color:#213756;margin-right:6px}.entries-heading small{color:#64748b;font-weight:400;margin-left:6px}
.entry-link,.drag{background:none;border:0;cursor:pointer;color:#245ec1;padding:0;text-align:left}
.entry-link{white-space:normal;overflow-wrap:anywhere;font-weight:500}.entry-link:hover{text-decoration:underline}
.drag{cursor:grab;margin-right:5px;color:#8295b1;font-size:16px}
.entry-summary{white-space:normal;overflow-wrap:anywhere;line-height:1.6}
.entry-summary strong{display:block;color:#245ec1}.entry-summary .pending{color:#aa6500}
.entry-summary span{display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.subtext{display:block;color:#64748b}.history-row{padding:10px 2px;border-bottom:1px solid #edf1f6}
.batch-fields{margin:16px 0 22px}
.batch-scope,.batch-row{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;padding:10px;border-bottom:1px solid #e6edf5}
.batch-scope{background:#f1f6ff;color:#213756}.batch-scope span{color:#955500}
.batch-row div{flex:1 1 190px;overflow-wrap:anywhere}.batch-row span{color:#245ec1;font-size:13px}
@media(max-width:950px){.document-fields{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:760px){.document-layout{grid-template-columns:minmax(0,1fr);grid-template-rows:auto minmax(0,1fr)}}
</style>
