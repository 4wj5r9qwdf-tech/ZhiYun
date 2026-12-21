<!--
修改标记：ZY-ERP-20261221-自主投产物料需求，统一需求入口支持自主投产与原单追溯。
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
最近测试时间：2026-12-21
测试状态：productionDemandReference.vitest.js 定向回归通过。
修改标记：ZY-ERP-20261221-生产工作台按订单预填物料需求
文件用途：编制与维护引用客户订单或投产计划的物料需求单。
文件版本：1.2.1
功能目的：从客户订单或投产计划独立编制物料需求，按状态开放算料、调整与审批。
设计思路：选用来源后在同一物料表里算料和改量，首次保存前仅维护本地编辑数据。
实现方法：两种视图共用库存单位数量，首次保存复核算料依据并一次写入，已有草稿沿用原调整接口。
关键约束：仅预编制及草稿可编辑；保护待保存改量以及已经流转的计划。
依赖与引用：Docs/规划/系统与流程/生产流程规划.md；sql/物料需求计划_20261117.sql
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：待确认
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-12
修改标记：ZY-ERP-20261212-投产来源状态显示审核
最近测试时间：2026-12-12
测试人员：待确认；AI辅助执行：Codex
测试状态：前端构建及相关组件测试通过；投产来源的普通角色验证待完成
测试范围与记录位置：投产审核名称见 Docs/功能任务/ZY-ERP-20261207-生产计划.md
-->
<script setup lang="ts">
/** 管理按客户订单或投产计划编制的物料需求单。 */
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { PlusOutlined, SearchOutlined } from '@ant-design/icons-vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import api from '../api'
import StandardListLayout from '../components/StandardListLayout.vue'
import FoundationTable from '../components/FoundationTable.vue'
import StandardPicker from '../components/StandardPicker.vue'
import ReferenceSelectField from '../components/ReferenceSelectField.vue'
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import StandardStatusBadge from '../components/StandardStatusBadge.vue'
import StandardEmptyState from '../components/StandardEmptyState.vue'
import MaterialDemandWorkspace from '../components/MaterialDemandWorkspace.vue'
import { can } from '../utils/perms'

import { displayQuantityPrecision, defaultPrecision, readPrecision, precisionKey, sumDecimal } from '../utils/decimalDisplay'
const showFullPrecision = ref(false)
const displayRules = ref(defaultPrecision)
const base='/order/material-demand-plans'
type ApiResult<T> = {code:number;msg?:string;data:T}
const route=useRoute(),router=useRouter()
const permission=(action:string)=>can(`order:material-demand-plan:${action}`)
const statusLabels:Record<string,string>={draft:'草稿',submitted:'审批中',approved:'已审核',cancelled:'已取消'}
const calculationLabels:Record<string,string>={pending:'待算料',ready:'已完成',incomplete:'需核对',outdated:'来源已更新'}
const supplyLabels:Record<string,string>={customer:'客供',purchase:'自采',mixed:'客供＋自采'}
const columns=[
  {key:'planNo',title:'需求计划单号',width:190}, {key:'sourceOrderNo',title:'来源订单',width:170},
  {key:'sourceLabel',title:'引用类型',width:100}, {key:'outputNo',title:'投产计划',width:150},
  {key:'customerName',title:'客户 / 公司',width:150}, {key:'poNumbers',title:'客户 PO',width:180},
  {key:'lineCount',title:'物料需求行',width:115,numeric:true}, {key:'materialCount',title:'物料种类',width:105,numeric:true},
  {key:'calculationStatusLabel',title:'算料状态',width:110}, {key:'statusLabel',title:'单据状态',width:110},
  {key:'createdByName',title:'制单人',width:120}, {key:'createdAt',title:'制单时间',width:175}, {key:'updatedAt',title:'修改时间',width:175},
]
const listPage = ref(1), listPageSize = ref(20), listTotal = ref(0)
// 详情弹窗只显示当前行的调整记录，沿用整单历史字段。
const rowHistoryColumns=[
  {title:'时间',dataIndex:'changedAt',key:'changedAt',width:150},
  {title:'操作人',dataIndex:'changedByName',key:'changedByName',width:96},
  {title:'原计划量',dataIndex:'previousQuantity',key:'previousQuantity',width:90},
  {title:'新计划量',dataIndex:'plannedQuantity',key:'plannedQuantity',width:90},
  {title:'调整原因',dataIndex:'reason',key:'reason',width:220},
]
/** 切换每页条数后从第一页重新查询。 / Reload from page one when the page size changes. */
function changeListPage(page: number, size: number) {
  listPage.value = size === listPageSize.value ? page : 1
  listPageSize.value = size
  void load()
}
const listTable=ref<InstanceType<typeof FoundationTable>>()
let savedPlanId: string | undefined
const rows=ref<any[]>([]),loading=ref(false),busy=ref(false), form=ref<any>(), tableKeyword=ref(''),tableStatus=ref<string>(),tableCalcStatus=ref<string>(),tablePo=ref('')
const applied=ref({keyword:'',status:undefined as string|undefined,calculationStatus:undefined as string|undefined,poNumber:''})
type ReferenceType = 'customerOrder'|'outputPlan'
type SourceRow = {
  orderId:string;orderNo:string;customerName?:string;id?:string;outputNo?:string
  sourceType?:'CUSTOMER_ORDER'|'SELF_ORDER';sourceOrderId?:string;companyName?:string;targetDate?:string
  poCount?:number;productionTotal?:string|number;status?:string;outputConfirmedAt?:string
}
type SourceOption = SourceRow & {id:string;name:string;orgId:string}
const creating=ref(false), referenceType=ref<ReferenceType>('customerOrder')
const reference=ref<SourceOption>(), sourceOrderScope=ref<string>(), sourceOrderType=ref<SourceRow['sourceType']>()
const focusedPo=ref<string>()
const sourcePreview=ref<any>(), previewLoading=ref(false), previewError=ref('')
const detailDocument=computed(()=>creating.value?sourcePreview.value:form.value)
// 统计使用整张需求单的汇总和来源行，不受物料筛选影响。
const demandCounts=computed(()=>({materials:detailDocument.value?.summary?.length || 0, sources:detailDocument.value?.items?.length || 0}))
// 新来源缺 BOM 时不生成空单；历史待算料草稿仍可打开并在补齐后重新算料。
const missingBom=computed(()=>String(detailDocument.value?.calculationMessage || '').includes('缺少已审核 BOM'))
const selfDemand=computed(()=>creating.value?reference.value?.sourceType==='SELF_ORDER':form.value?.sourceType==='SELF_ORDER')
// 自主投产试算失败或无编辑权限时不能退回客户口径的空草稿入口。
const cannotSaveMissingBom=computed(()=>creating.value && !sourcePreview.value?.existingPlanId &&
  (selfDemand.value?!canSaveCalculation.value:missingBom.value))
const referenceTypes=computed(()=>[
  {value:'customerOrder',label:'客户订单'},
  ...(can('production:plan:list')?[{value:'outputPlan',label:'投产计划'}]:[]),
])
const outputReference=computed(()=>referenceType.value==='outputPlan')
const referenceLabel=computed(()=>outputReference.value?'投产计划':'客户订单')
const sources=ref<SourceRow[]>([]),sourceOpen=ref(false),sourceKeyword=ref(''),sourceLoading=ref(false)
const sourceSelected=ref<string[]>([]),sourcePage=ref(1),sourceTotal=ref(0),sourceError=ref('')
const backupOpen=ref(false), backupKeys=ref<string[]>([]), backupMode=ref<'rate'|'fixed'|'purchase'>('rate')
const backupValue=ref<string>(), backupReason=ref('')
const roundToPurchaseUnit=ref(false), purchaseUnitsByGroup=ref<Record<string,string>>({})
type RoundingUnit = {unitId:string;unitName:string;inventoryFactor:string}
type BackupSetting = {
  groupKeys:string[];mode:'rate'|'fixed'|'purchase';value?:string;reason:string
  roundToPurchaseUnit?:boolean;purchaseUnitsByGroup?:Record<string,string>;roundingGroupKeys?:string[]
}
const stagedBackups=ref<BackupSetting[]>([])
const hasStagedPreparation=computed(()=>stagedBackups.value.length>0)
let sourceRequestId=0
const sourceColumns=computed(()=>outputReference.value
  ?[{title:'投产计划',dataIndex:'outputNo',key:'outputNo'},{title:'来源订单',dataIndex:'orderNo',key:'orderNo'},
    {title:'客户 / 公司',dataIndex:'counterparty',key:'counterparty'},{title:'投产数量',dataIndex:'productionTotal',key:'productionTotal'},
    {title:'投产状态',dataIndex:'statusText',key:'statusText'}]
  :[{title:'客户订单',dataIndex:'orderNo',key:'orderNo'},{title:'客户',dataIndex:'customerName',key:'customerName'},
    {title:'PO 数量',dataIndex:'poCount',key:'poCount'}])

function sourceOption(row:SourceRow):SourceOption {
  return {...row,id:outputReference.value?String(row.id):row.orderId,
    name:outputReference.value?String(row.outputNo):row.orderNo,orgId:''}
}

const sourceItems=computed(()=>sources.value.map(row=>({...sourceOption(row),
  counterparty:row.sourceType==='SELF_ORDER'?row.companyName:row.customerName,
  statusText:row.outputConfirmedAt || row.status==='confirmed'?'已审核':'草稿',
})))
const calcLabel=computed(()=>form.value?.outputPlanId?'按投产计划算料':'按订单算料')
const orderPos=computed(() => form.value?.document?.pos || [])

// 部分历史快照的物料名称已有编码前缀。只在显示时去掉重复编码，保留快照原值。
function materialName(code:string|undefined,name:string|undefined) {
  if (!name || name===code) return ''
  if (!code || !name.startsWith(code)) return name
  return name.slice(code.length).match(/^\s+[·\-–—]\s+(.+)$/)?.[1] || name
}

function deliveryLabel(row:any) {
  return row.deliveryIndex==null?'—':`第 ${Number(row.deliveryIndex)+1} 批`
}

const adjustmentReason=ref('')
const allocationNotes=ref<string[]>([])
const manualTotalPending=ref(false)
// 只持久化已应用的采购单位；未应用的输入由行内状态单独保护。
const manualTotalUnits=ref<Record<string,string>>({}),savedManualTotalUnits=ref<Record<string,string>>({})
function unitChoicesKey(value:Record<string,string>){return JSON.stringify(Object.entries(value).sort(([a],[b])=>a.localeCompare(b)))}
// 需求单备注独立于订单快照备注，保存前保留原始基线以提示未保存内容。
const remarkValue=ref(''),savedRemark=ref('')
const calculationItemId=ref<string>()
const reasonOpen=ref(false),reasonText=ref(''),pendingAction=ref<{action:string;label:string}>()
const statusOptions=Object.entries(statusLabels).map(([value,label])=>({value,label}))
const calculationOptions=Object.entries(calculationLabels).map(([value,label])=>({value,label}))
const editable=computed(()=>!creating.value && !!form.value && form.value.status==='draft' && permission('edit'))
const canSaveCalculation=computed(()=>!!sourcePreview.value?.calculated && permission('add') && permission('edit'))
const draftAction=computed(()=>!canSaveCalculation.value && sourcePreview.value?.existingPlanId?'打开需求计划':'保存草稿')
// 物料汇总与 PO 分配共用来源明细，只保存与上次基线不同的行。
const canEditQuantities=computed(()=>creating.value ? canSaveCalculation.value : editable.value && form.value.calculationStatus==='ready')
const changedItems=computed(()=>(detailDocument.value?.items||[]).filter((item:any)=>
  sumDecimal([item.plannedQuantity])!==sumDecimal([item._savedQuantity])))
const hasChanges=computed(()=>changedItems.value.length>0)
const hasRemarkChanges=computed(()=>remarkValue.value.trim()!==savedRemark.value)
const hasPendingChanges=computed(()=>hasChanges.value || hasRemarkChanges.value || manualTotalPending.value || unitChoicesKey(manualTotalUnits.value)!==unitChoicesKey(savedManualTotalUnits.value))
const itemsById=computed(()=>new Map<string,any>((detailDocument.value?.items||[]).map((item:any)=>[item.itemId,item])))

function changeQuantity(itemId:string,value:string|number|null) {
  const item=itemsById.value.get(itemId)
  if (canEditQuantities.value && !busy.value && item) item.plannedQuantity=value
}

// PO 分配只传原始来源行 ID，整单与分配视图共享待保存明细。
function applyAllocationUpdates(updates:Map<string,string|null>,description?:string) {
  if(!canEditQuantities.value || busy.value) return
  for(const [itemId,value] of updates) changeQuantity(itemId,value)
  // 操作范围另行记录；保存后的业务原因必须由人员填写，不能用系统说明冒充。
  if(description) {
    allocationNotes.value.push(description)
  }
}
// 优先完整保留人工原因；多次分配的自动说明受长度限制，不让不可编辑的说明阻塞保存。
const fullAdjustmentReason=()=>{
  const reason=adjustmentReason.value.trim()
  const notes=[...new Set(allocationNotes.value)].join('；')
  if(!notes || reason.length>=500) return reason
  const prefix=reason?reason+'；':''
  return prefix+notes.slice(0,500-prefix.length)
}

/** 首次保存和草稿更新共用前端提示，服务端仍校验数值与调整原因。 */
function validateQuantityEdits() {
  if (!hasChanges.value) return true
  if (changedItems.value.some((item:any)=>item.plannedQuantity==null || item.plannedQuantity==='')) {
    message.warning('请填写计划需用量，实际不需用时填写 0')
    return false
  }
  if (!creating.value && !adjustmentReason.value.trim()) {
    message.warning('请填写计划数量调整原因')
    document.getElementById('mrp-adjustment-reason')?.focus()
    return false
  }
  if (fullAdjustmentReason().length>500) {
    message.warning('调整原因不能超过 500 字')
    document.getElementById('mrp-adjustment-reason')?.focus()
    return false
  }
  return true
}
const listRows=computed(()=>rows.value.map(row=>({...row,
  sourceLabel:row.outputPlanId?'投产计划':'客户订单',
  customerName:row.sourceType==='SELF_ORDER'?row.companyName:row.customerName,
  statusLabel:statusLabels[row.status]||row.status,calculationStatusLabel:calculationLabels[row.calculationStatus]||row.calculationStatus,
  createdAt:formatTime(row.createdAt),updatedAt:formatTime(row.updatedAt),
})))
const detailRows=computed(() => (detailDocument.value?.items || []).map((item:any) => ({
  ...item,id:item.itemId,deliveryLabel:deliveryLabel(item),supplyModeLabel:supplyLabels[item.supplyMode]||item.supplyMode,
  styleLabel:[...new Set([item.sourceStyleCode,item.childStyleCode].filter(Boolean))].join(' / '),
  styleSpec:[item.colorName,item.sizeName].filter(Boolean).join(' / '),
  materialVariant:[item.materialSpec,item.materialColorName].filter(Boolean).join(' / '),
  purchaseUnitLabel:(item.purchaseUnits||[]).map((unit:any)=>unit.unitName).filter(Boolean).join('、') || '未设置',
})))
// 单据头基于全部算料明细展示来源，不随下方筛选改变；多个 PO、款式及供料方式保留各自对应关系。
const sourceFacts=computed(()=>{
  const items:any[]=detailDocument.value?.items||[]
  const poEntries=new Set<string>(),bomEntries=new Map<string,{id:string;label:string}>(),supplies=new Set<string>()
  for(const item of items){
    poEntries.add([item.poNumber||'未命名 PO',item.deliveryIndex==null?'':deliveryLabel(item),item.poDueDate||'未设交期'].filter(Boolean).join(' · '))
    // 一个 BOM 可覆盖套装的多个子款；按实际 BOM 主键去重，不把子款误当成其他版本。
    const id=item.bomId==null?'':String(item.bomId)
    const label=[item.sourceStyleCode||item.sourceStyleName||'未知款式',item.bomVersion?`版本 ${item.bomVersion}`:'版本未记录'].join(' · ')
    bomEntries.set(id||label,{id,label})
    supplies.add(supplyLabels[item.supplyMode]||item.supplyMode||'未设置')
  }
  return {pos:[...poEntries],boms:[...bomEntries.values()],supplies:[...supplies]}
})
const calculationRow=computed(()=>detailRows.value.find((row:any)=>row.itemId===calculationItemId.value))
const calculationDelta=computed(()=>{
  const row=calculationRow.value
  // 库存数量以十进制文本相减，保留行级用量差额的准确精度。
  return row?sumDecimal([row.plannedQuantity,`-${row.originalQuantity}`]):null
})
const calculationHistory=computed(()=>(form.value?.adjustments||[])
  .filter((entry:any)=>entry.itemId===calculationItemId.value))
const backupGroups=computed(()=>(detailDocument.value?.summary||[]).filter((group:any)=>backupKeys.value.includes(group.key)))
// 色码行直接定位所属物料组，沿用汇总加备和整组包装取整规则。
const backupGroupByItem=computed(()=>{
  const keys=new Map<string,string>()
  for (const group of detailDocument.value?.summary||[])
    for (const item of group.sources) keys.set(item.itemId,group.key)
  return keys
})
const calculationGroup=computed(()=>(detailDocument.value?.summary||[])
  .find((group:any)=>calculationItemId.value && group.key===backupGroupByItem.value.get(calculationItemId.value)))
const roundingGroups=computed(()=>backupGroups.value.filter((group:any)=>group.roundingUnits?.length))
const ordinaryBackupCount=computed(()=>backupGroups.value.length-roundingGroups.value.length)
const multipleRoundingUnits=computed(()=>roundingGroups.value.filter((group:any)=>group.roundingUnits.length>1))
const roundingChoiceMissing=computed(()=>(roundToPurchaseUnit.value || backupMode.value==='purchase') &&
  multipleRoundingUnits.value.some((group:any)=>!purchaseUnitsByGroup.value[group.key]))
const directReview=computed(()=>permission('review') && ((form.value?.status==='submitted' && !form.value?.workflowInstanceId) || (form.value?.status==='draft' && !form.value?.approvalConfigured && !hasPendingChanges.value)))

/** 统一检查 API 响应并保留用户的当前编辑上下文。 / Normalize API response handling while retaining the active editing context. */
async function call(method:'get'|'post'|'put',path:string,payload?:any,params?:any,timeout?:number){
  const config={params,timeout}
  const result:any=method==='get'?await api.get(base+path,config)
    :method==='put'?await api.put(base+path,payload,config)
    :await api.post(base+path,payload,config)
  if(result.code!==200) throw Error(result.msg||'操作失败')
  return result.data
}
/** 将时间戳格式化为本地中文时间，无法解析时保留服务端文本。 / Format timestamps locally and preserve unparseable server values. */
function formatTime(value:any){if(!value)return '—';const date=new Date(value);return Number.isNaN(date.getTime())?String(value):date.toLocaleString('zh-CN',{hour12:false})}
/** 统一格式化汇总和明细的只读数量；完整精度开关不参与录入与保存。 */
function quantity(value:unknown, places?:number){return displayQuantityPrecision(value, places, showFullPrecision.value)}

function openBackupDialog(keys:string[]) {
  if (manualTotalPending.value) {message.warning('请先完成或修正物料行中的计划准备总量');return}
  if (!keys.length || !canEditQuantities.value || busy.value || (!creating.value && hasChanges.value)) return
  backupKeys.value=keys
  backupMode.value='rate'
  backupValue.value=undefined
  backupReason.value=''
  // 每次备货独立决定是否取整。只有候选不唯一才要求操作员选单位。
  roundToPurchaseUnit.value=false
  purchaseUnitsByGroup.value={}
  backupOpen.value=true
}

async function saveBackup() {
  if (manualTotalPending.value) {message.warning('请先完成或修正物料行中的计划准备总量');return}
  if (busy.value || !canEditQuantities.value || (!creating.value && hasChanges.value) || roundingChoiceMissing.value) return
  const reason=backupReason.value.trim()
  if ((!creating.value && !reason) || backupValue.value==null) return
  // 同一组设置按选定的库存单位口径处理；只有显式勾选时才按采购单位取整。
  const settings:BackupSetting[]=[{groupKeys:backupKeys.value,mode:backupMode.value,value:backupValue.value,reason,
    roundToPurchaseUnit:roundToPurchaseUnit.value,
    roundingGroupKeys:roundToPurchaseUnit.value?roundingGroups.value.map((group:any)=>group.key):undefined,
    purchaseUnitsByGroup:roundToPurchaseUnit.value || backupMode.value==='purchase'?{...purchaseUnitsByGroup.value}:undefined}]
  busy.value=true
  try {
    if (creating.value) await stageBackup(settings)
    else {
      form.value=prepare(await call('put','/'+form.value.id+'/backup/batch',{backups:settings,revision:form.value.revision},undefined,60_000))
      message.success('加备设置已保存')
      await load()
    }
    backupOpen.value=false
  } catch(error:any) {
    message.error(error?.response?.data?.msg||error.message||'加备设置保存失败')
  } finally { busy.value=false }
}

// 备货只更新试算基线，已手改的行继续使用手工值，最终与备货一起保存。
async function stageBackup(settings:BackupSetting[]) {
  const selected=reference.value
  if (!selected) return
  const overrides=new Map<string,string|null>(changedItems.value.map((item:any)=>[item.itemId,item.plannedQuantity]))
  const groupKeys=new Set(settings.flatMap(setting=>setting.groupKeys))
  // 重设一部分物料时，同时从旧备货范围和旧取整范围移除重叠组。
  const backups=[...stagedBackups.value.map(previous=>({...previous,
    groupKeys:previous.groupKeys.filter(key=>!groupKeys.has(key)),
    roundingGroupKeys:previous.roundingGroupKeys?.filter(key=>!groupKeys.has(key))}))
    .filter(previous=>previous.groupKeys.length),...settings]
  const self=selected.sourceType==='SELF_ORDER'
  const path=self?'/self-output/'+selected.id+'/preview/backup':'/source-preview/'+selected.orderId+'/backup'
  const data=await call('post',path,{backups,calculationBasis:sourcePreview.value.calculationBasis},
    {outputPlanId:outputReference.value && !self?selected.id:undefined},60_000)
  const preview=prepare({...sourcePreview.value,...data})
  for (const item of preview.items)
    if (overrides.has(item.itemId)) item.plannedQuantity=overrides.get(item.itemId)
  sourcePreview.value=preview
  stagedBackups.value=backups
}

function confirmDiscardPreparation(action:()=>void) {
  if (!hasStagedPreparation.value && !hasPendingChanges.value) { action(); return }
  Modal.confirm({title:'放弃未保存的物料数量调整？',okText:'放弃修改',cancelText:'继续编辑',onOk:action})
}


/** 按功能模板筛选列表并显示所有匹配的当前用户可见计划。 / Apply template filters to the current visible plan set. */
async function load(){loading.value=true;try{const data=await call('get','/list',undefined,{...applied.value,pageNum:listPage.value,pageSize:listPageSize.value});rows.value=data.rows;listTotal.value=data.total}catch(error:any){message.error(error?.response?.data?.msg||error.message||'加载需求计划失败')}finally{loading.value=false}}
/** 应用当前筛选条件并重置到第一页，避免筛选后停留在无效页码。 / Apply current filters from the first page. */
function query(){listPage.value=1;applied.value={keyword:tableKeyword.value.trim(),status:tableStatus.value,calculationStatus:tableCalcStatus.value,poNumber:tablePo.value.trim()};void load()}
/** 清除列表筛选后重新查询。 / Clear all list filters and reload the result set. */
function reset(){tableKeyword.value='';tableStatus.value=undefined;tableCalcStatus.value=undefined;tablePo.value='';query()}

function canDeletePlan(row:{status:string}) {
  return row.status==='cancelled' && permission('delete')
}

function deletePlan(row:{id:string;planNo:string;status:string;revision:number}) {
  if (!canDeletePlan(row)) return
  Modal.confirm({
    title:'删除物料需求计划',
    content:`确认删除 ${row.planNo}？删除后单据将从列表移除，页面不提供恢复操作。`,
    okText:'确认删除',cancelText:'取消',okButtonProps:{danger:true},
    onOk:async()=>{
      try {
        // 使用当前列表修订号确认，避免删除弹窗打开后单据变更仍被提交。
        const result=await api.delete<unknown,ApiResult<unknown>>(`${base}/${row.id}`,{params:{revision:row.revision}})
        if (result.code!==200) throw Error(result.msg || '删除计划失败')
        message.success('物料需求计划已删除')
        if (listPage.value>1 && rows.value.length===1 && rows.value[0]?.id===row.id) listPage.value--
        await load()
      } catch(error:any) {
        message.error(error?.response?.data?.msg || error.message || '删除计划失败')
        throw error
      }
    },
  })
}

/** 从列表或深链打开计划；显示参数读取失败时回退默认值，不阻断单据查看。 / Open a listed or deep-linked plan without making it depend on the display-settings service. */
async function open(row:any,savedDocument?:any,preferredPo?:string){
  busy.value=true
  try{
    const [data,config]=await Promise.all([
      savedDocument ?? call('get','/'+row.id),
      api.get('/system/config/configKey/'+precisionKey).catch(()=>undefined)
    ])
    displayRules.value=readPrecision(config?.data)
    showFullPrecision.value=false
    form.value=prepare(data)
    focusedPo.value=preferredPo
    manualTotalUnits.value={...(form.value.document?.manualTotalUnits || {})};savedManualTotalUnits.value={...manualTotalUnits.value}
    remarkValue.value=String(form.value.document?.demandRemark || '')
    savedRemark.value=remarkValue.value
    creating.value=false
    sourceOpen.value=false
    calculationItemId.value=undefined
    adjustmentReason.value=''
    allocationNotes.value=[]
    manualTotalPending.value=false
    await router.replace({query:{planId:String(row.id)}})
  }catch(error:any){
    message.error(error?.response?.data?.msg||error.message||'读取需求计划失败')
  }finally{
    busy.value=false
  }
}
/** 把服务端十进制原值规范为字符串，并保存基线供编辑差异判断。 / Preserve exact decimal strings and record the baseline used for change detection. */
function prepare(data:any){const copy=structuredClone(data);copy.items=(copy.items||[]).map((item:any)=>({...item,originalQuantity:item.originalRaw ?? String(item.originalQuantity),plannedQuantity:item.plannedRaw ?? String(item.plannedQuantity),_savedQuantity:item.plannedRaw ?? String(item.plannedQuantity)}));return copy}
/** 关闭详情前保护未保存数量调整，确认后移除路由中的计划定位。 / Protect unsaved quantity edits before leaving the detail view. */
function close(){
  const leave=async()=>{
    // 列表在保存后已刷新，等详情卸载和列表重新挂载，再提示当前可见的对应行。
    const savedId=savedPlanId===String(form.value?.id) ? savedPlanId : undefined
    savedPlanId=undefined
    form.value=undefined
    await router.replace({query:{}})
    if (savedId && !form.value && !creating.value) void listTable.value?.highlightSavedRow?.(savedId)
  }
  if (hasPendingChanges.value) {
    Modal.confirm({title:'放弃未保存的计划调整？',okText:'放弃修改',cancelText:'继续编辑',onOk:leave})
    return
  }
  leave()
}

// 选用后先预览。保存时由服务端复核来源权限、订单范围和现行单据的唯一性。
function startCreate(type:ReferenceType='customerOrder',preselected?:SourceRow,orderScope?:string,preferredPo?:string) {
  creating.value=true
  remarkValue.value='';savedRemark.value='';allocationNotes.value=[]
  manualTotalUnits.value={};savedManualTotalUnits.value={}
  manualTotalPending.value=false
  calculationItemId.value=undefined
  changeReferenceType(type)
  sourceOrderScope.value=orderScope
  sourceOrderType.value=preselected?.sourceType
  // PO 用于定位算料明细，正式需求继续沿用整张来源及有效单唯一性。
  focusedPo.value=preferredPo
  if(preselected) reference.value=sourceOption(preselected)
}

// 切换来源会清空旧引用和上下文范围，迟到的候选请求不能覆盖新列表。
function changeReferenceType(type:ReferenceType) {
  referenceType.value=type
  reference.value=undefined
  sourceOrderScope.value=undefined
  sourceOrderType.value=undefined
  focusedPo.value=undefined
  sourceOpen.value=false
  sourceLoading.value=false
  sourceRequestId++
}

function closeCreate() {
  if(busy.value) return
  confirmDiscardPreparation(()=>{
    changeReferenceType('customerOrder')
    creating.value=false
    remarkValue.value=String(form.value?.document?.demandRemark || '');savedRemark.value=remarkValue.value
    if(route.query.openOutput || route.query.create==='1') void router.replace({query:form.value?{planId:String(form.value.id)}:{}})
  })
}

function openSources() {
  sourceSelected.value=reference.value?[reference.value.id]:[]
  sources.value=[]
  sourceTotal.value=0
  sourceKeyword.value=''
  sourceOpen.value=true
  void loadSources()
}

async function loadSources(page=1) {
  const request=++sourceRequestId
  sourcePage.value=page
  sourceError.value=''
  sourceLoading.value=true
  const keyword=sourceKeyword.value.trim()
  try {
    if(outputReference.value) {
      // 投产计划已携带来源订单，可直接选用。由原订单进入时才限定在该订单下。
      const result=await api.get<unknown,ApiResult<{rows:SourceRow[];total:number}>>('/production/plans',{params:{
        sourceOrderId:sourceOrderScope.value,...(sourceOrderType.value?{sourceType:sourceOrderType.value}:{}),keyword,page,size:10,activeOnly:true,outputView:true,
      }})
      if(result.code!==200) throw Error(result.msg)
      if(request!==sourceRequestId) return
      sources.value=result.data.rows
      sourceTotal.value=result.data.total
    } else {
      const records:SourceRow[]=await call('get','/eligible-orders',undefined,{keyword,includeExisting:true})
      if(request!==sourceRequestId) return
      sourceTotal.value=records.length
      sources.value=records.slice((page-1)*10,page*10)
    }
  } catch(error:any) {
    if(request!==sourceRequestId) return
    sources.value=[]
    sourceTotal.value=0
    sourceError.value=error?.response?.data?.msg||error.message||'读取来源单据失败'
  } finally {
    if(request===sourceRequestId) sourceLoading.value=false
  }
}

function confirmSource(ids:string[],records:{id:string}[]) {
  const selected=records.find(row=>row.id===ids[0]) as SourceOption|undefined
  if(!selected) return
  sourceOpen.value=false
  // 原来源重新选用也刷新试算，便于解决并发修改导致的过期预览。
  confirmDiscardPreparation(()=>{
    if(reference.value?.id!==selected.id) focusedPo.value=undefined
    reference.value={...selected}
  })
}

// 用户清除来源、切换单据或离开新增时，迟到的预览结果不可覆盖当前表单。
let previewRequest=0
async function loadSourcePreview() {
  const request=++previewRequest
  const selected=reference.value
  sourcePreview.value=undefined
  previewError.value=''
  previewLoading.value=creating.value && !!selected
  if(!previewLoading.value || !selected) return
  try {
    const self=selected.sourceType==='SELF_ORDER'
    const path=self?'/self-output/'+selected.id+'/preview':'/source-preview/'+selected.orderId
    const data=await call('get',path,undefined,{outputPlanId:outputReference.value && !self?selected.id:undefined},60_000)
    if(request!==previewRequest) return
    sourcePreview.value=prepare(data)
    // 已有可编辑草稿时直接进入原单，减少选中后还要点一次打开的操作。
    if (data.existingStatus==='draft' && data.items?.length && !data.calculated && permission('edit')) {
      const pendingRemark=remarkValue.value
      await open({id:data.existingPlanId},undefined,focusedPo.value)
      if(pendingRemark.trim()) remarkValue.value=pendingRemark
    }
  } catch(error:any) {
    if(request===previewRequest) previewError.value=error?.response?.data?.msg||error.message||'读取用料预览失败'
  } finally {
    if(request===previewRequest) previewLoading.value=false
  }
}
watch([reference,referenceType],()=>{if(creating.value){manualTotalUnits.value={};savedManualTotalUnits.value={}}})
watch([reference,referenceType,creating],()=>{
  stagedBackups.value=[]
  adjustmentReason.value=''
  allocationNotes.value=[]
  manualTotalPending.value=false
  void loadSourcePreview()
})

/** 快捷保存时先结束当前数量输入；校验失败的输入仍保留并阻止保存。 */
async function finishFocusedTotal(){
  const active=document.activeElement
  if(active instanceof HTMLInputElement && active.closest('.manual-total')){active.blur();await nextTick()}
}

/** 首次保存只发起一次写入，算料或任意调整失败时保留当前输入供修正。 */
async function saveDraft() {
  const selected=reference.value
  if(!selected || !sourcePreview.value || busy.value || previewLoading.value || !permission('add') || cannotSaveMissingBom.value) return
  await finishFocusedTotal()
  if(busy.value || !creating.value || reference.value!==selected)return
  if(manualTotalPending.value){message.warning('请先完成或修正物料行中的计划准备总量');return}
  const existingId=sourcePreview.value?.existingPlanId
  if(canSaveCalculation.value) {
    if (!validateQuantityEdits()) return
    busy.value=true
    try {
      // 临时行号绑定本次算料依据，服务端复算后再关联正式明细。
      const self=selected.sourceType==='SELF_ORDER'
      const path=self?'/self-output/'+selected.id+'/prepared':'/generate/'+selected.orderId+'/prepared'
      const saved=await call('post',path,
        {calculationBasis:sourcePreview.value.calculationBasis,backups:stagedBackups.value,
          items:changedItems.value.map((item:any)=>({lineNo:item.lineNo,plannedQuantity:item.plannedQuantity})),
          reason:fullAdjustmentReason(),remark:remarkValue.value.trim(),manualTotalUnits:manualTotalUnits.value},
        {outputPlanId:outputReference.value && !self?selected.id:undefined,existingPlanId:existingId,
          existingRevision:sourcePreview.value?.existingRevision},60_000)
      await open(saved,saved,focusedPo.value)
      savedPlanId=String(saved.id)
      message.success('物料需求草稿已保存')
      await load()
    } catch(error:any) {
      message.error(error?.response?.data?.msg||error.message||'保存物料需求草稿失败')
    } finally { busy.value=false }
  } else if(existingId) {
    const pendingRemark=remarkValue.value
    await open({id:existingId},undefined,focusedPo.value)
    if(pendingRemark.trim()) remarkValue.value=pendingRemark
  }
  else if(selected.sourceType!=='SELF_ORDER') await generate(selected,outputReference.value?selected.id:undefined,focusedPo.value)
}

// 订单审核时可能已建需求草稿，先查现行单，省去重复写入及其操作记录。
async function openFromOrder(orderId:string) {
  busy.value=true
  try {
    const existing=await call('get','/by-order/'+orderId)
    if(existing?.id) await open(existing)
    else if(permission('add')) await generate({orderId})
    else message.warning('该订单暂无需求计划，请由有新增权限的人员生成')
  } catch(error:any) {
    message.error(error?.response?.data?.msg||error.message||'读取客户订单的需求计划失败')
  } finally {
    busy.value=false
  }
}

// 工作台的新增入口复用已审核订单选择条件。预填后只试算，由用户确认保存才写入。
async function prepareFromOrder(orderId:string,preferredPo?:string) {
  if(!permission('add')) { message.warning('没有新增物料需求计划的权限'); return }
  const options:SourceRow[]=await call('get','/eligible-orders',undefined,{includeExisting:true,orderId})
  const selected=options.find(row=>row.orderId===orderId)
  if(!selected) { message.warning('该客户订单当前不可用于编制需求计划'); return }
  if(route.name!=='MaterialDemandPlanManage' || route.query.create!=='1' || route.query.orderId!==orderId
    || (route.query.poNumber || undefined)!==preferredPo) return
  startCreate('customerOrder',selected,undefined,preferredPo)
  await router.replace({query:{}})
}

async function generate(row:{orderId:string},outputId?:string,preferredPo?:string) {
  busy.value=true
  try {
    const path='/generate/'+row.orderId+(outputId?'/from-output/'+outputId:'')
    const result=await call('post',path,{remark:creating.value?remarkValue.value.trim():''})
    await open(result,undefined,preferredPo)
    savedPlanId=String(result.id)
    await load()
  } catch(error:any) { message.error(error?.response?.data?.msg||error.message||'保存草稿失败') }
  finally { busy.value=false }
}

/** 已有草稿使用正式明细 ID 和单据修订号保存，数量和调整历史一并更新。 */
async function saveQuantities() {
  await finishFocusedTotal()
  if (busy.value || creating.value || !editable.value || !hasPendingChanges.value || !validateQuantityEdits()) return
  if(manualTotalPending.value){message.warning('请先完成或修正物料行中的计划准备总量');return}
  busy.value=true
  try {
    const payload={revision:form.value.revision,reason:hasChanges.value?fullAdjustmentReason():'',remark:remarkValue.value.trim(),manualTotalUnits:manualTotalUnits.value,
      items:changedItems.value.map((item:any)=>({itemId:item.itemId,plannedQuantity:item.plannedQuantity}))}
    form.value=prepare(await call('put','/'+form.value.id+'/draft',payload))
    savedPlanId=String(form.value.id)
    manualTotalUnits.value={...(form.value.document?.manualTotalUnits || {})};savedManualTotalUnits.value={...manualTotalUnits.value}
    savedRemark.value=String(form.value.document?.demandRemark || '');remarkValue.value=savedRemark.value
    adjustmentReason.value=''
    allocationNotes.value=[]
    message.success('需求计划草稿已保存')
    await load()
  } catch(error:any) {
    message.error(error?.response?.data?.msg||error.message||'保存计划失败')
  } finally { busy.value=false }
}

/** 执行单据状态操作并在成功后刷新列表和详情。 / Run a plan lifecycle action and reload the latest document after success. */
function transition(action:string,label:string){if(!form.value)return;if(['cancel','return','request_unapprove'].includes(action)){pendingAction.value={action,label};reasonText.value='';reasonOpen.value=true;return}void runTransition(action,label,'')}
async function runTransition(action:string,label:string,reason:string){if(!form.value)return;busy.value=true;try{form.value=prepare(await call('post','/'+form.value.id+'/transition',{revision:form.value.revision,action,reason}));message.success(label+'成功');await load()}catch(error:any){message.error(error?.response?.data?.msg||error.message||label+'失败')}finally{busy.value=false}}
/** 提交需要说明原因的单据动作；空原因时不执行状态变更。 / Confirm a reason-required action only after a nonblank explanation is supplied. */
function confirmReason(){if(!reasonText.value.trim()){message.warning('请填写操作原因');return}const action=pendingAction.value;if(!action)return;reasonOpen.value=false;void runTransition(action.action,action.label,reasonText.value.trim())}

// 统一处理同一标签上的来源穿透，切换前保护尚未保存的需求数量。
function documentId(value:unknown):value is string {
  return typeof value==='string' && /^\d+$/.test(value)
}
let returningFromBom=false
// 在系统标签内穿透后返回时，沿用缓存的编制状态，避免来源路由再次覆盖未保存数量。
function rememberBomNavigation(event:MouseEvent) {
  if (event.button===0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) returningFromBom=true
}
watch(()=>route.name==='MaterialDemandPlanManage'?[
  route.query.planId,route.query.orderId,route.query.openOutput,route.query.legacyWorkId,route.query.sourceOrderId,route.query.create,route.query.poNumber,
]:undefined,query=>{
  if(!query) return
  if(returningFromBom){returningFromBom=false;return}
  const [planId,orderId,outputId,legacyId,sourceOrder,create,poNumber]=query
  const preferredPo=typeof poNumber==='string' && poNumber?poNumber:undefined
  if(!creating.value && documentId(planId) && String(form.value?.id)===planId) return
  if(![planId,orderId,outputId,legacyId].some(documentId)) return
  const navigate=async()=>{
    try {
      if(documentId(planId)) await open({id:planId})
      else if(documentId(legacyId)) await open(await call('get','/by-legacy-work/'+legacyId))
      else if(documentId(outputId)) {
        if(!permission('add') || !can('production:plan:list')) {
          message.warning('请在物料需求列表查找该投产计划')
          return
        }
        const result=await api.get<unknown,ApiResult<SourceRow>>('/production/plans/'+outputId+'/output')
        if(result.code!==200) throw Error(result.msg)
        const self=result.data.sourceType==='SELF_ORDER'
        const sourceId=self?result.data.sourceOrderId:result.data.orderId
        if(documentId(sourceOrder) && sourceOrder!==sourceId) throw Error('投产计划归属已变化')
        if(!documentId(sourceId) || result.data.status==='cancelled') throw Error('该投产计划当前不可用于编制需求计划')
        if(route.name!=='MaterialDemandPlanManage' || route.query.openOutput!==outputId || route.query.poNumber!==poNumber) return
        startCreate('outputPlan',{...result.data,id:outputId},sourceId,self?undefined:preferredPo)
        await router.replace({query:{}})
      } else if(documentId(orderId)) {
        if(create==='1') await prepareFromOrder(orderId,preferredPo)
        else await openFromOrder(orderId)
      }
    } catch(error:any) { message.error(error?.response?.data?.msg || error.message || '读取物料需求计划失败') }
  }
  if(hasPendingChanges.value || creating.value && reference.value) Modal.confirm({title:'放弃未保存的内容？',okText:'放弃并继续',cancelText:'继续编辑',
    onOk:navigate,onCancel:()=>router.replace({query:!creating.value && form.value?{planId:String(form.value.id)}:{}})})
  else void navigate()
},{immediate:true})

// 只提交需求单修订，订单交付范围与有效 BOM 由后端读取。
async function recalculate(){
  if(!form.value || !editable.value || hasPendingChanges.value || busy.value) return
  busy.value=true
  try {
    // 多 PO、套装和色码较多时，逐规格算料可能超过普通查询的等待时间。
    form.value=prepare(await call('post','/'+form.value.id+'/calculate',{}, {revision:form.value.revision},60_000))
    message.success('物料需求已计算')
    await load()
  } catch(error:any) { message.error(error?.response?.data?.msg || error.message || '物料需求算料失败') }
  finally { busy.value=false }
}

onMounted(load)
</script>

<template>
  <StandardListLayout v-if="!form && !creating">
    <template #filters>
      <label class="zy-filter-field"><span>单号 / 客户</span><a-input v-model:value="tableKeyword" allow-clear placeholder="需求单号、订单号、投产单号或客户" @press-enter="query" /></label>
      <label class="zy-filter-field"><span>客户 PO</span><a-input v-model:value="tablePo" allow-clear placeholder="筛选 PO" @press-enter="query" /></label>
      <label class="zy-filter-field"><span>算料状态</span><a-select v-model:value="tableCalcStatus" allow-clear placeholder="全部状态" style="width:145px" :options="calculationOptions" /></label>
      <label class="zy-filter-field"><span>单据状态</span><a-select v-model:value="tableStatus" allow-clear placeholder="全部状态" style="width:130px" :options="statusOptions" /></label>
    </template>
    <FoundationTable ref="listTable" page-toolbar storage-key="material_demand_plan_list" :server-total="listTotal"
      :server-page="listPage" :server-page-size="listPageSize" @page-change="changeListPage"
      :columns="columns" :rows="listRows" :loading="loading" :action-width="110">
      <template #actions>
        <a-button v-if="permission('add')" type="primary" @click="startCreate()"><template #icon><PlusOutlined /></template>新增</a-button>
        <a-button type="primary" :loading="loading" @click="query"><template #icon><SearchOutlined /></template>查询</a-button>
        <a-button @click="reset">重置</a-button>
        <a-tooltip title="列表展示本账号有权查看的需求计划。找不到已知单据时，请核对物料分类权限。">
          <a-button type="link">可见范围说明</a-button>
        </a-tooltip>
      </template>
      <template #cell="{column,row}">
        <a-button v-if="column.key==='planNo'" class="mrp-row-link" type="link" size="small" @click="open(row)">{{ row.planNo }}</a-button>
        <RouterLink v-else-if="column.key==='sourceOrderNo' && row.selfOrderId && can('order:self-order:list')"
          :to="{name:'SelfOrderManage',query:{orderId:row.selfOrderId}}">{{ row.sourceOrderNo }}</RouterLink>
        <RouterLink v-else-if="column.key==='sourceOrderNo' && row.orderId && can('order:customer-order:list')"
          :to="{name:'CustomerOrderManage',query:{orderId:row.orderId}}">{{ row.sourceOrderNo }}</RouterLink>
        <RouterLink v-else-if="column.key==='outputNo' && row.outputPlanId && can('production:plan:list')"
          :to="{name:'OutputPlanManage',query:{planId:row.outputPlanId}}">{{ row.outputNo }}</RouterLink>
        <StandardStatusBadge v-else-if="column.key==='statusLabel'" :text="row.statusLabel"
          :tone="row.status==='approved'?'success':row.status==='submitted'?'info':row.status==='draft'?'warning':'neutral'" />
        <StandardStatusBadge v-else-if="column.key==='calculationStatusLabel'" :text="row.calculationStatusLabel"
          :tone="row.calculationStatus==='ready'?'success':row.calculationStatus==='pending'?'neutral':'warning'" />
        <span v-else>{{ row[column.key] ?? '—' }}</span>
      </template>
      <template #action="{row}">
        <a-space :size="6">
          <a-button size="small" :type="row.status==='draft' && permission('edit')?'primary':'default'" @click="open(row)">
            {{ row.status==='draft' && permission('edit')?'编辑':'查看' }}
          </a-button>
          <a-button v-if="canDeletePlan(row)" size="small" danger @click="deletePlan(row)">删除</a-button>
        </a-space>
      </template>
    </FoundationTable>
  </StandardListLayout>

  <div v-else class="mrp-editor"
    v-business-form-keyboard="{enabled:creating && !sourceOpen && !backupOpen && !calculationRow && !busy && permission('add'),submit:saveDraft}">
    <header class="mrp-toolbar">
      <a-space wrap>
        <h1 class="toolbar-title">{{ creating ? '新增物料需求计划' : '物料需求计划' }}</h1>
        <template v-if="!creating && form">
          <strong class="mrp-document-number">{{ form.planNo }}</strong>
          <StandardStatusBadge :text="statusLabels[form.status] || form.status"
            :tone="form.status==='approved'?'success':form.status==='submitted'?'info':form.status==='draft'?'warning':'neutral'" />
          <StandardStatusBadge :text="calculationLabels[form.calculationStatus] || form.calculationStatus"
            :tone="form.calculationStatus==='ready'?'success':form.calculationStatus==='pending'?'neutral':'warning'" />
          <StandardStatusBadge v-if="form.reverseApprovalPending" text="反审核审批中" tone="info" />
          <RouterLink v-if="form.reverseApprovalPending && form.reverseApproval?.instanceId"
            :to="{name:'ApprovalInitiated',query:{instanceId:form.reverseApproval.instanceId}}">查看反审核进度</RouterLink>
        </template>
      </a-space>
    </header>

    <!-- 引用单据与标题、底部操作栏同属固定区域；明细在独立滚动区内，表头自然吸附其顶部。 -->
    <div class="mrp-source-pin">
        <section class="mrp-source" aria-labelledby="mrp-source-title">
          <div class="mrp-source-heading">
            <h2 id="mrp-source-title" class="mrp-source-title">引用单据</h2>
            <div v-if="detailDocument?.items?.length" class="mrp-source-counts" aria-label="整单物料需求统计">
              <span><strong>{{ demandCounts.materials }}</strong> 项物料需求</span>
              <span><strong>{{ demandCounts.sources }}</strong> 条用料来源</span>
            </div>
            <div class="mrp-source-tools">
              <a-tooltip title="只影响显示，不改变保存的数量。"><a-checkbox v-model:checked="showFullPrecision">显示完整精度</a-checkbox></a-tooltip>
              <a-button v-if="!creating && editable" :disabled="hasPendingChanges" :loading="busy" @click="recalculate">{{ calcLabel }}</a-button>
            </div>
            <StandardFormKeyboardHint v-if="creating" :action="draftAction" />
          </div>
          <!-- 新增与保存后的来源信息沿用订单页的纵向表单，选择来源仍只改变本地数据。 -->
          <a-form class="mrp-source-form" layout="vertical">
            <div class="mrp-reference-fields">
              <a-form-item label="来源类型">
                <a-radio-group v-if="creating" :value="referenceType" :options="referenceTypes" option-type="button" button-style="solid"
                  :disabled="busy" aria-label="来源类型" @update:value="type=>confirmDiscardPreparation(()=>changeReferenceType(type))" />
                <a-input v-else :value="form?.outputPlanId ? '投产计划' : '客户订单'" readonly />
              </a-form-item>
              <a-form-item v-if="creating" class="mrp-reference-control" :label="referenceLabel" required>
                <ReferenceSelectField :label="referenceLabel" :items="reference ? [reference] : []" :placeholder="'请选择'+referenceLabel"
                  :disabled="busy" field-clickable @choose="openSources" @remove="confirmDiscardPreparation(()=>{reference=undefined})" />
              </a-form-item>
              <a-form-item v-else-if="form?.outputPlanId" label="投产计划" class="mrp-reference-control">
                <div class="mrp-readonly-field ant-input"><RouterLink v-if="can('production:plan:list')" :to="{name:'OutputPlanManage',query:{planId:form.outputPlanId}}">{{ form.outputNo || '—' }}</RouterLink><span v-else>{{ form.outputNo || '—' }}</span></div>
              </a-form-item>
              <a-form-item v-if="!creating || outputReference" label="来源订单" class="mrp-reference-control">
                <div v-if="!creating && form" class="mrp-readonly-field ant-input"><RouterLink v-if="form.selfOrderId && can('order:self-order:list')" :to="{name:'SelfOrderManage',query:{orderId:form.selfOrderId}}">{{ form.sourceOrderNo || '—' }}</RouterLink><RouterLink v-else-if="form.orderId && can('order:customer-order:list')" :to="{name:'CustomerOrderManage',query:{orderId:form.orderId}}">{{ form.sourceOrderNo || '—' }}</RouterLink><span v-else>{{ form.sourceOrderNo || '—' }}</span></div>
                <a-input v-else :value="reference?.orderNo || ''" readonly placeholder="选择来源后带出" />
              </a-form-item>
              <a-form-item v-if="selfDemand" label="公司"><a-input :value="(creating ? reference?.companyName : form?.document?.companyName) || ''" readonly /></a-form-item>
              <a-form-item v-else label="客户"><a-input :value="(creating ? reference?.customerName : form?.document?.customerName) || ''" readonly placeholder="选择来源后带出" /></a-form-item>
              <a-form-item v-if="(creating && outputReference) || selfDemand" label="计划投产量"><a-input :value="(creating ? reference?.productionTotal : form?.document?.productionTotal) ?? ''" readonly placeholder="选择来源后带出" /></a-form-item>
              <a-form-item v-else label="客户 PO">
                <a-popover v-if="!creating && orderPos.length" title="PO 交付与供料" trigger="click" placement="bottomLeft">
                  <template #content><ul class="mrp-po-list"><li v-for="(po,index) in orderPos" :key="index"><strong>{{ po.number || '未命名 PO' }}</strong><span>{{ po.due || '未设交期' }}</span><span>{{ supplyLabels[po.supply || form.document?.supply] || '待设置供料' }}</span></li></ul></template>
                  <a-button class="mrp-readonly-button">{{ orderPos.length }} 个 PO</a-button>
                </a-popover>
                <a-input v-else :value="creating && reference ? `${reference.poCount ?? '—'} 个` : ''" readonly placeholder="选择来源后带出" />
              </a-form-item>
              <a-form-item label="供料方式"><a-input :value="sourceFacts.supplies.join('、')" readonly placeholder="选择来源后带出" /></a-form-item>
              <!-- 多 PO 和多 BOM 在输入框式按钮内显示摘要，点击查看每个来源的对应关系。 -->
              <a-form-item v-if="selfDemand" label="目标日期"><a-input :value="(creating ? reference?.targetDate : form?.document?.targetDate) || ''" readonly /></a-form-item>
              <a-form-item v-else label="PO 交期">
                <a-popover v-if="sourceFacts.pos.length" title="PO 交期" trigger="click" placement="bottomLeft">
                  <template #content><ul class="mrp-po-list"><li v-for="entry in sourceFacts.pos" :key="entry">{{ entry }}</li></ul></template>
                  <a-button class="mrp-readonly-button">{{ sourceFacts.pos.length===1 ? sourceFacts.pos[0] : `${sourceFacts.pos.length} 项，查看交期` }}</a-button>
                </a-popover>
                <a-input v-else readonly placeholder="选择来源后带出" />
              </a-form-item>
              <a-form-item label="BOM 版本">
                <template v-if="sourceFacts.boms.length===1">
                  <div class="mrp-readonly-field ant-input"><RouterLink v-if="sourceFacts.boms[0]?.id && can('rd:bom:list')" :to="{name:'StyleBomManage',query:{bomId:sourceFacts.boms[0].id}}" @click="rememberBomNavigation">{{ sourceFacts.boms[0].label }}</RouterLink><span v-else>{{ sourceFacts.boms[0]?.label }}</span></div>
                </template>
                <a-popover v-else-if="sourceFacts.boms.length" title="款式 BOM 版本" trigger="click" placement="bottomLeft">
                  <template #content><ul class="mrp-po-list"><li v-for="entry in sourceFacts.boms" :key="entry.id || entry.label"><RouterLink v-if="entry.id && can('rd:bom:list')" :to="{name:'StyleBomManage',query:{bomId:entry.id}}" @click="rememberBomNavigation">{{ entry.label }}</RouterLink><span v-else>{{ entry.label }}</span></li></ul></template>
                  <a-button class="mrp-readonly-button">{{ sourceFacts.boms.length }} 项，查看版本</a-button>
                </a-popover>
                <a-input v-else readonly placeholder="选择来源后带出" />
              </a-form-item>
              <a-form-item label="备注" class="mrp-remark-control">
                <a-input v-model:value="remarkValue" :readonly="!creating && !editable" :disabled="busy" :maxlength="500" :allow-clear="creating || editable" placeholder="填写需求计划备注（选填）" aria-label="需求计划备注" />
              </a-form-item>
            </div>
          </a-form>
        </section>
    </div>
    <div class="mrp-content">
      <div class="mrp-workspace">
        <section class="mrp-detail-section" aria-label="物料需求编制">
          <h2 v-if="detailDocument?.items?.length" class="mrp-detail-title">物料需求</h2>
          <StandardEmptyState v-if="creating && !reference" title="选择引用单据"
            :description="'选择'+referenceLabel+'后显示物料需求'" :action-text="'选择'+referenceLabel" @action="openSources" />
          <p v-else-if="previewLoading" class="mrp-empty" role="status"><a-spin size="small" /> 正在读取用料，请稍候…</p>
          <a-alert v-else-if="previewError" type="warning" show-icon :message="previewError"><template #action><a-button size="small" @click="loadSourcePreview">重试</a-button></template></a-alert>
          <template v-else-if="detailDocument">
            <a-alert v-if="creating && detailDocument.calculationMessage" type="warning" show-icon class="mrp-alert" :message="detailDocument.calculationMessage">
              <template v-if="missingBom" #description>请先为缺失款式建立并审核 BOM，再返回这里重新读取。没有 BOM 权限时，请联系有权限的人员处理。</template>
              <template v-if="missingBom" #action><a-space><RouterLink v-if="can('rd:bom:list')" :to="{name:'StyleBomManage'}">前往款式 BOM</RouterLink><a-button size="small" @click="loadSourcePreview">重新读取</a-button></a-space></template>
            </a-alert>
            <a-alert v-if="!creating && form.legacyImported" type="info" show-icon class="mrp-alert" message="本单保留原投产需求的物料、用量及 PO 分配。" />
            <a-alert v-if="!creating && form.calculationStatus!=='ready'" type="warning" show-icon class="mrp-alert" :message="form.calculationMessage || '请先按来源算料。'">
              <template v-if="missingBom" #description>请先为缺失款式建立并审核 BOM，再返回本单重新算料。没有 BOM 权限时，请联系有权限的人员处理。</template>
              <template v-if="missingBom && can('rd:bom:list')" #action><RouterLink :to="{name:'StyleBomManage'}">前往款式 BOM</RouterLink></template>
            </a-alert>
            <div v-if="canEditQuantities && hasChanges" class="mrp-adjustment">
              <label for="mrp-adjustment-reason">{{ creating ? '调整说明（选填）' : '调整原因（必填）' }}</label>
              <a-input id="mrp-adjustment-reason" v-model:value="adjustmentReason" :disabled="busy" :maxlength="500" allow-clear :placeholder="creating?'可填写首次编制说明':'填写本次计划数量调整原因'" />
            </div>
            <MaterialDemandWorkspace v-if="detailDocument.items?.length" :document="detailDocument" :editable="canEditQuantities" :busy="busy"
              :can-configure="creating || !hasChanges" :full-precision="showFullPrecision" :manual-units="manualTotalUnits" :initial-po="focusedPo" :self-demand="selfDemand"
              @configure="keys=>openBackupDialog(keys)" @manual-pending="value=>manualTotalPending=value" @change="applyAllocationUpdates" @manual-unit="(key,id)=>manualTotalUnits={...manualTotalUnits,[key]:id}" @open-calculation="calculationItemId=$event" />
            <p v-else-if="!detailDocument.calculationMessage" class="mrp-empty">暂无物料需求明细</p>
          </template>
        </section>
      </div>

      <a-collapse v-if="!creating && form?.adjustments?.length" class="history-collapse"><a-collapse-panel key="history" :header="`数量调整记录（${form.adjustments.length}）`"><a-table size="small" bordered :pagination="{pageSize:10}" :data-source="form.adjustments" row-key="adjustmentId" :columns="[{title:'时间',dataIndex:'changedAt',key:'changedAt'},{title:'操作人',dataIndex:'changedByName',key:'changedByName'},...(!selfDemand?[{title:'客户 PO',dataIndex:'poNumber',key:'poNumber'}]:[]),{title:'物料',dataIndex:'materialName',key:'materialName'},{title:'物料规格',dataIndex:'materialSpec',key:'materialSpec'},{title:'原计划量',dataIndex:'previousQuantity',key:'previousQuantity'},{title:'新计划量',dataIndex:'plannedQuantity',key:'plannedQuantity'},{title:'调整原因',dataIndex:'reason',key:'reason'}]" /></a-collapse-panel></a-collapse>
    </div>
    <!-- 底部操作栏与单据滚动区分离，长明细滚动时操作保持可见。 -->
    <footer class="mrp-footer" aria-label="单据操作">
      <a-space wrap>
        <a-button :disabled="busy" @click="creating ? closeCreate() : close()">{{ creating && form ? '返回需求计划' : '返回列表' }}</a-button>
        <a-button v-if="creating" type="primary" :loading="busy" :disabled="!sourcePreview || previewLoading || cannotSaveMissingBom" @click="saveDraft">{{ draftAction }}</a-button>
        <template v-else-if="form">
          <a-popover title="单据信息" trigger="click" placement="topRight">
          <template #content>
            <a-descriptions class="mrp-meta" size="small" :column="1">
              <a-descriptions-item label="归属公司">{{ form.document?.companyName || '—' }}</a-descriptions-item>
              <a-descriptions-item label="订单日期">{{ form.document?.date || '—' }}</a-descriptions-item>
              <a-descriptions-item label="订单修订">{{ form.orderRevision == null ? '—' : 'R'+form.orderRevision }}</a-descriptions-item>
              <a-descriptions-item label="制单人">{{ form.createdByName || '—' }}</a-descriptions-item>
              <a-descriptions-item label="创建时间">{{ formatTime(form.createdAt) }}</a-descriptions-item>
              <a-descriptions-item label="修改时间">{{ formatTime(form.updatedAt) }}</a-descriptions-item>
            </a-descriptions>
          </template>
          <a-button>单据信息</a-button>
        </a-popover>
          <a-button v-if="form.status==='submitted'&&!form.workflowInstanceId&&permission('submit')" :loading="busy" @click="transition('unsubmit','撤回提交')">撤回</a-button>
          <a-button v-if="directReview && form.status==='submitted'" danger :loading="busy" @click="transition('return','退回')">退回</a-button>
          <a-button v-if="form.status==='draft' && permission('cancel')" danger ghost :disabled="hasPendingChanges" :loading="busy" @click="transition('cancel','取消计划')">取消计划</a-button>
          <a-button v-if="form.status==='approved' && permission('unapprove') && !form.reverseApprovalPending" danger :loading="busy" @click="transition('request_unapprove',form.reverseApprovalConfigured ? '申请反审核' : '反审核')">{{ form.reverseApprovalConfigured ? '申请反审核' : '反审核' }}</a-button>
          <a-button v-if="editable && hasPendingChanges" type="primary" :loading="busy" @click="saveQuantities">保存草稿</a-button>
          <a-button v-if="form.status==='draft' && form.approvalConfigured && permission('submit')" type="primary" :disabled="hasPendingChanges" :loading="busy" @click="transition('submit','提交审批')">提交审批</a-button>
          <a-button v-if="directReview" type="primary" :loading="busy" @click="transition('approve','审核通过')">审核通过</a-button>
        </template>
      </a-space>
    </footer>
  </div>

  <a-modal :open="!!calculationRow" title="本行用料计算" width="min(760px, calc(100vw - 32px))" :footer="null"
    @cancel="calculationItemId=undefined">
    <template v-if="calculationRow">
      <p class="mrp-backup-scope">
        <strong>{{ [calculationRow.materialCode,materialName(calculationRow.materialCode,calculationRow.materialName),calculationRow.materialVariant].filter(Boolean).join(' · ') }}</strong>
        <span>{{ [calculationRow.poNumber?'PO '+calculationRow.poNumber:'',calculationRow.deliveryIndex!=null?calculationRow.deliveryLabel:'',calculationRow.styleLabel,calculationRow.styleSpec].filter(Boolean).join(' · ') }}</span>
      </p>
      <a-descriptions size="small" bordered :column="{xs:1,sm:2}">
        <a-descriptions-item label="算料件数">{{ sumDecimal([calculationRow.orderQuantity]) ?? '—' }}</a-descriptions-item>
        <a-descriptions-item label="BOM 单耗">{{ quantity(calculationRow.usageRaw,displayRules.bomUsage) }}</a-descriptions-item>
        <a-descriptions-item label="BOM 版本">{{ calculationRow.bomVersion || '—' }}</a-descriptions-item>
        <a-descriptions-item label="供料方式">{{ calculationRow.supplyModeLabel || '—' }}</a-descriptions-item>
        <a-descriptions-item label="BOM 用量">{{ quantity(calculationRow.originalQuantity,calculationRow.unitPlaces) }} {{ calculationRow.inventoryUnitName }}</a-descriptions-item>
        <a-descriptions-item label="计划需用">
          <strong class="mrp-quantity">{{ quantity(calculationRow.plannedQuantity,calculationRow.unitPlaces) }} {{ calculationRow.inventoryUnitName }}</strong>
          <a-tag v-if="sumDecimal([calculationRow.plannedQuantity])!==sumDecimal([calculationRow._savedQuantity])" color="orange">待保存</a-tag>
        </a-descriptions-item>
        <a-descriptions-item label="本行与 BOM 差额">{{ calculationDelta==null?'—':quantity(calculationDelta,calculationRow.unitPlaces)+' '+calculationRow.inventoryUnitName }}</a-descriptions-item>
        <a-descriptions-item v-if="calculationGroup?.backupRate!=null" label="整组加备比例">{{ calculationGroup.backupRate }}%</a-descriptions-item>
      </a-descriptions>
      <section v-if="calculationHistory.length" class="mrp-row-history" aria-label="本行调整记录">
        <h3>本行调整记录</h3>
        <a-table size="small" bordered :columns="rowHistoryColumns" :data-source="calculationHistory" row-key="adjustmentId"
          :scroll="{x:646}" :pagination="calculationHistory.length>5?{pageSize:5}:false">
          <template #bodyCell="{column,record}">
            <span v-if="column.key==='changedAt'">{{ formatTime(record.changedAt) }}</span>
            <span v-else-if="column.key==='previousQuantity'">{{ quantity(record.previousQuantity,calculationRow.unitPlaces) }}</span>
            <span v-else-if="column.key==='plannedQuantity'">{{ quantity(record.plannedQuantity,calculationRow.unitPlaces) }}</span>
          </template>
        </a-table>
      </section>
    </template>
  </a-modal>

  <a-modal v-model:open="backupOpen" title="设置物料加备"
    :ok-text="creating?'应用到预览':'保存加备'" cancel-text="取消" :confirm-loading="busy"
    :ok-button-props="{disabled:(!creating && !backupReason.trim()) || backupValue==null || roundingChoiceMissing}" @ok="saveBackup">
    <a-form layout="vertical">
      <p>已选 {{ backupKeys.length }} 组物料。按 BOM 用量计算，并覆盖这些物料的现有加备和取整设置<span v-if="!creating">及已保存的手工数量调整</span>。</p>
      <p v-if="creating && hasChanges">已手工修改的明细保留手工值。</p>
        <a-form-item label="设定方式">
          <a-radio-group v-model:value="backupMode">
            <a-radio value="rate">按比例</a-radio><a-radio value="fixed">库存单位固定数量</a-radio><a-radio v-if="backupKeys.length===1 && roundingGroups.length" value="purchase">采购单位固定数量</a-radio>
          </a-radio-group>
        </a-form-item>
        <a-form-item :label="backupMode==='rate'?'加备比例（%）':backupMode==='purchase'?'加备数量（采购单位）':'加备数量（库存单位）'" required>
          <a-input-number v-model:value="backupValue" :aria-label="backupMode==='rate'?'加备比例':backupMode==='purchase'?'采购单位加备量':'每组加备量'"
            :min="0" :precision="8" string-mode style="width:100%" />
        </a-form-item>
        <a-form-item>
          <a-checkbox v-model:checked="roundToPurchaseUnit" :disabled="!roundingGroups.length">按采购单位向上取整</a-checkbox>
          <div v-if="!roundingGroups.length" class="mrp-preview-note">所选物料均缺少固定换算采购单位，将只计算备货量。</div>
          <div v-else-if="ordinaryBackupCount" class="mrp-preview-note">
            勾选后，{{ roundingGroups.length }} 组按采购单位取整，{{ ordinaryBackupCount }} 组因缺少固定换算只计算备货量。
          </div>
          <div v-else-if="roundToPurchaseUnit" class="mrp-preview-note">
            BOM 用量加备货后按整包装取整，折回库存单位计入计划需用。
            <span v-if="backupGroups.length===1 && !multipleRoundingUnits.length">
              1 {{ backupGroups[0].roundingUnits[0].unitName }} = {{ backupGroups[0].roundingUnits[0].inventoryFactor }} {{ backupGroups[0].inventoryUnitName }}
            </span>
          </div>
        </a-form-item>
        <template v-if="roundToPurchaseUnit || backupMode==='purchase'">
          <a-form-item v-for="group in multipleRoundingUnits" :key="group.key"
            :label="[group.materialCode,materialName(group.materialCode,group.materialName),group.materialSpec,group.materialColorName].filter(Boolean).join(' · ')" required>
            <a-select v-model:value="purchaseUnitsByGroup[group.key]" placeholder="请选择采购单位"
              :options="group.roundingUnits.map((unit:RoundingUnit)=>({value:unit.unitId,label:unit.unitName+'（1 '+unit.unitName+' = '+unit.inventoryFactor+' '+group.inventoryUnitName+'）'}))" />
          </a-form-item>
        </template>
      <a-form-item :label="creating?'加备说明（选填）':'调整原因'" :required="!creating">
        <a-input v-model:value="backupReason" aria-label="加备调整原因" :maxlength="500" :placeholder="creating?'可填写首次加备说明':'填写本次加备调整原因'" />
      </a-form-item>
    </a-form>
  </a-modal>

  <StandardPicker :key="referenceType" v-model:open="sourceOpen" v-model="sourceSelected" :title="'选择'+referenceLabel"
    :width="'min(820px, calc(100vw - 32px))'" :tree="[]" :items="sourceItems" :columns="sourceColumns"
    :remote-keyword="sourceKeyword" :remote-page="sourcePage" :remote-total="sourceTotal" :page-size="10"
    :items-loading="sourceLoading" :remote-error="sourceError" :confirm-disabled="sourceLoading || !!sourceError || sourceTotal===0"
    :empty-description="outputReference?'暂无可选投产计划':'没有符合条件的已审核客户订单'"
    remote hide-tree row-select ok-text="选用"
    :search-placeholder="outputReference?'搜索投产单号、订单号、PO 或客户':'搜索订单号或客户'"
    @update:remote-keyword="sourceKeyword=$event" @search="loadSources()" @reset="sourceKeyword='';loadSources()"
    @page-change="loadSources" @retry="loadSources(sourcePage)" @confirm="confirmSource" />
  <a-modal :open="reasonOpen" :title="pendingAction?.label || '填写操作原因'" :ok-text="pendingAction?.action==='request_unapprove' && form.reverseApprovalConfigured?'提交审批':'确认'" cancel-text="取消" :confirm-loading="busy" :mask-closable="false" @ok="confirmReason" @cancel="reasonOpen=false"><p v-if="pendingAction?.action==='request_unapprove'">{{ form.reverseApprovalConfigured ? '反审核将提交审批，通过后计划退回草稿。' : '反审核后计划将退回草稿。' }}原因将保留在操作记录中。</p><p v-else>操作原因会随需求计划保留，供后续追溯。</p><a-textarea v-model:value="reasonText" :maxlength="500" :rows="4" show-count :placeholder="pendingAction?.action==='request_unapprove'?'请填写反审核原因':'请填写原因'" /></a-modal>
</template>

<style scoped>
.mrp-editor {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: #fff;
}
.mrp-toolbar {
  display: flex;
  flex: none;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 16px;
  min-height: 44px;
  padding: 8px 16px;
  background: #fff;
  border-bottom: 1px solid #e8edf4;
}
.mrp-footer {
  display: flex;
  flex: none;
  align-items: center;
  justify-content: flex-end;
  padding: 10px 16px;
  background: #fff;
  border-top: 1px solid #e8edf4;
}
.toolbar-title {
  margin: 0 2px;
  color: #172b4d;
  font-size: 16px;
  font-weight: 600;
}
.mrp-document-number {
  color: #526581;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}
.mrp-content {
  flex: 1;
  min-height: 0;
  overflow: auto;
  /* 明细卡片贴齐单据编辑区，内容仍在卡片内保留必要留白。 */
  padding: 0 0 24px;
}
.mrp-source-pin {
  flex: none;
  min-width: 0;
  max-height: min(40vh, 360px);
  overflow: auto;
  padding: 16px 0 0;
  background: #fff;
  position: relative;
  z-index: 2;
}
.mrp-workspace {
  display: grid;
  gap: 12px;
  min-width: 0;
  padding-top: 12px;
}
.mrp-source, .mrp-detail-section {
  min-width: 0;
  padding: 16px 18px;
  background: #fff;
}
.mrp-source {
  padding-block: 12px;
  border-bottom: 1px solid #edf0f5;
}
.mrp-detail-title { margin:0 0 10px; color:#172b4d; font-size:15px; font-weight:600; }
.mrp-source-heading { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 16px; margin-bottom: 8px; }
.mrp-source-title { margin: 0; font-size: 14px; font-weight: 600; color: #172b4d; white-space: nowrap; }
.mrp-source-counts { display:flex; flex-wrap:wrap; align-items:center; gap:6px 16px; color:#71839a; font-size:12px; }
.mrp-source-counts strong { margin-right:3px; color:#193c73; font-size:14px; font-variant-numeric:tabular-nums; }
.mrp-source-tools { display:flex; align-items:center; flex-wrap:wrap; gap:8px; margin-left:auto; }
.mrp-source-form { min-width: 0; }
.mrp-reference-fields { width: 100%; }
.mrp-section-heading {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 12px;
  margin-bottom: 12px;
  min-height: 28px;
}
.mrp-section-heading h2 {
  margin: 0;
  font-size: 15px;
  color: #172b4d;
  font-weight: 600;
}
.mrp-reference-fields {
  display: flex;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 8px 16px;
}
.mrp-reference-fields :deep(.ant-form-item) { flex: 1 1 135px; min-width: 135px; margin-bottom: 0; }
.mrp-reference-fields :deep(.ant-form-item-label) { padding: 0; }
.mrp-reference-fields :deep(.mrp-reference-control) { flex: 1.5 1 245px; min-width: 220px; }
.mrp-reference-fields :deep(.mrp-remark-control) { flex: 1.5 1 240px; min-width: 210px; }
.mrp-reference-fields :deep(.ant-input) { min-height: 36px; }
/* 带清除按钮的输入框由外层容器承担高度，内部 input 不能重复撑高容器。 */
.mrp-reference-fields :deep(.ant-input-affix-wrapper) { height: 36px; }
.mrp-reference-fields :deep(.ant-input-affix-wrapper > input.ant-input) { min-height: 0; height: auto; }
.mrp-reference-fields :deep(.ant-radio-button-wrapper) { height: 36px; line-height: 34px; }
.mrp-readonly-field { display: flex; align-items: center; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.mrp-readonly-button { width: 100%; height: 36px; overflow: hidden; text-align: left; text-overflow: ellipsis; white-space: nowrap; }
/* 长单号保持单行，清除按钮留在字段内，避免把引用区撑成两行。 */
.mrp-reference-control :deep(.reference-field) { box-sizing: border-box; height: 36px; min-height: 36px; }
.mrp-reference-control :deep(.reference-values) { flex-wrap: nowrap; }
.mrp-reference-control :deep(.clear-reference) { flex: none; }
.mrp-source :deep(.form-keyboard-hint) {
  justify-content: flex-start;
  gap: 4px 10px;
  margin: 0;
  padding: 0;
  border: none;
  background: transparent;
}
.mrp-meta { width: min(265px, 70vw); }
.mrp-po-list { max-height: 280px; margin: 0; padding: 0; overflow: auto; list-style: none; }
.mrp-po-list li { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 12px; padding: 4px 0; }

.mrp-detail-tools, .mrp-adjustment {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}
.mrp-detail-count { color: #75869c; font-size: 12px; }
.mrp-detail-tools {
  padding: 10px;
  border: 1px solid #e8edf4;
  border-radius: 6px;
  background: #f8fafc;
}
.mrp-preview-note { color: #526581; font-size: 12px; }
.mrp-backup-scope { display: grid; gap: 4px; overflow-wrap: anywhere; }
.mrp-detail-actions { display: flex; align-items: center; gap: 8px; margin-left: auto; flex-wrap: wrap; }
.mrp-detail-column-settings :deep(.foundation-actions) { margin-bottom: 0; }
.mrp-edit-quantity { display: flex; align-items: center; gap: 5px; white-space: nowrap; }
.mrp-edit-quantity :deep(.ant-input-number) { min-width: 0; flex: 0 1 94px; }
.mrp-detail-material { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.mrp-row-history { margin-top: 12px; }
.mrp-row-history h3 { margin: 0 0 6px; font-size: 13px; }
.mrp-summary-table :deep(.ant-tag) { margin-inline-end: 0; }
.mrp-summary-table :deep(.ant-table-row-expand-icon-cell) { width: 34px; }
.mrp-detail-filter { width: 126px; }
.mrp-detail-search { width: 208px; }
.mrp-row-link { padding-inline: 0; }
.mrp-alert { margin-bottom: 8px; padding-block: 6px; }
.mrp-adjustment {
  padding: 8px 10px;
  border: 1px solid #dbe8fe;
  border-radius: 6px;
  background: #f4f8ff;
}
.mrp-adjustment label { flex: none; }
.mrp-adjustment :deep(.ant-input-affix-wrapper) { flex: 1 1 220px; max-width: 480px; }
.mrp-empty {
  margin: 0;
  padding: 13px 10px;
  border: 1px dashed #dce5f0;
  border-radius: 6px;
  color: #61738b;
  font-size: 12px;
}
.mrp-material { color: #253650; font-weight: 600; }
.mrp-material-category { display: block; color: #61738b; font-size: 11px; }
.mrp-quantity { color: #205bb9; font-variant-numeric: tabular-nums; }
.mrp-quantity-input { width: 94px; }
.mrp-rate-input { width: 82px; }
.history-collapse { margin-top: 10px; background: #fff; }
@media (max-width: 600px) {
  .mrp-toolbar { padding-inline: 8px; }
  .mrp-source, .mrp-detail-section { padding-inline: 10px; }
  .mrp-reference-fields :deep(.mrp-reference-control) { flex-basis: 100%; min-width: 0; }
  .mrp-detail-actions { margin-left: 0; }
  .mrp-source-heading { flex-wrap: wrap; }
}
</style>
