<!--
修改标记：ZY-ERP-20261221-生产工作台穿透与多张到料单
AI辅助工具：Codex
修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：本地回归范围和结果见生产计划任务记录
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
文件版本：1.30.0
文件用途：生产计划单列表及多 PO 订单计划表单。
功能目的：编制投产与独立分项，并在生产计划单汇总调度。
设计思路：投产、各分项及调度视图使用独立编号和入口。
实现方法：投产选用来源单据后带出投产范围。新增排期按投产范围带出可排 PO 和交付批次。调度概览读取各分项编号和保存状态。
关键约束：按订单新增，客户交期只读，未保存输入随标签保留。
依赖与引用：Docs/功能任务/ZY-ERP-20261207-生产计划.md；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java
初始开发人员：待确认
初始开发时间：2026-12-07
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
修改标记：ZY-ERP-20261219-自主订单统一投产，接入来源类型及生产款选择。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
既有文件头记录（仅供追溯）
-->
<!--
文件用途：生产计划单列表及多 PO 订单计划表单。
文件版本：1.30.0
功能目的：编制投产与独立分项，并在生产计划单汇总调度。
设计思路：投产、各分项及调度视图使用独立编号和入口。
实现方法：投产选用来源单据后带出投产范围。新增排期按投产范围带出可排 PO 和交付批次。调度概览读取各分项编号和保存状态。
关键约束：按订单新增，客户交期只读，未保存输入随标签保留。
依赖与引用：Docs/功能任务/ZY-ERP-20261207-生产计划.md；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java
初始开发人员、当前责任人、最近修改人员：待确认
初始开发时间：2026-12-07
最近修改时间：2026-12-12
AI辅助工具：Codex
修改标记：ZY-ERP-20261212-单据头备注及公共排期表；ZY-ERP-20261212-生产排期紧凑单据头、开工条件和逐工段提示
最近测试时间：2026-12-12；测试人员：待确认；AI辅助执行：Codex
测试状态：见生产计划任务文档。
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
本次业务选择器统一：JY（Codex 辅助），2026-12-09；测试与范围见 Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
-->
<script setup lang="ts">
// 新增模式下提供可发现的键盘录入提示。
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import { computed, nextTick, ref, useId, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { PlusOutlined, SearchOutlined } from '@ant-design/icons-vue'
import { DatePicker, message, Modal } from 'ant-design-vue'
import api from '../api'
import EditorSectionNav from '../components/EditorSectionNav.vue'
import FoundationTable, { type FoundationColumn } from '../components/FoundationTable.vue'
import ProductionPlanMaterialArrival from '../components/ProductionPlanMaterialArrival.vue'
import ProductionScheduleEditor, { type ScheduleSource, type ScheduleUpdate } from '../components/ProductionScheduleEditor.vue'
import ProductionDemandReference from '../components/ProductionDemandReference.vue'
import ProductionOrderPicker from '../components/ProductionOrderPicker.vue'
import StandardPicker from '../components/StandardPicker.vue'
import ReferenceSelectField from '../components/ReferenceSelectField.vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import { PRODUCTION_WORK, type ProductionWork } from '../config/modules'
import { can } from '../utils/perms'
import { focusFirstFormEntry } from '../utils/formKeyboard'
import { calculatePlanExtras, PLAN_LINE_QUANTITY_LIMIT, type PlanExtraMode, type PlanExtraRounding } from '../utils/productionPlanExtra'
import { calculatePlanCommitment, matchesSpecification, specificationOptions,
  type PlanSpecification, type SpecificationFilters } from '../utils/productionPlanSpecs'
import {
  carryMaterialStages, materialBatchesForDate, materialSupplyLabels, scheduledMaterials,
  type MaterialSupply, type MaterialArrangement, type PlanMaterialPreview,
  type PlanningMethod,type EstimatedSupply,type CapacityResult,
} from '../utils/productionPlanMaterials'

type SourceKey = { poNumber: string; deliveryIndex?: number | null; scopeKey?:string }
type Order = { orderId: string; orderNo: string; customerName: string; supply?:MaterialSupply; sourceType?:string; sourceOrderId?:string; companyName?:string; batch?:string }
type DemandBasis = {id:string;revision:number;planNo:string}
type DemandOption = DemandBasis & {sourceOrderNo:string;customerName:string;poNumbers?:string}
type DemandCapacity = CapacityResult & {
  materialLabels:Record<string,string>;demandBasis:DemandBasis
  shareOptions?:{key:string;label:string;pos:string[]}[]
}
type OrderSource = Order & {invalidSpecs?:string[];groups:Group[];stages:Stage[];demandBasis?:DemandBasis}
type StageDates = { key: string; start?: string; end?: string }
type Stage = StageDates & { name: string }
type Line = Omit<PlanSpecification,'children'> & {
  lineKey: string; styleName: string; styleId:string; productionGroupKey?:string; setSpecId?:string; productionMode?:string; styleCode?:string; skuCode?:string; supplementedSku?:{code:string}; setStyleName?:string; ordered:number; batchQuantity:number
  available?:number; orderAvailable?:number; committed?:number; extra?:number
  children?: (NonNullable<PlanSpecification['children']>[number] & {styleName:string;quantity:number})[]
}
type Outsourcing = { scope: string; stageKey?: string; operation?: string; lineKey?: string; quantity?: number; dispatchDate?:string; returnDate?:string }
type Summary = SourceKey & { dueDate: string; committedTotal?: number; productionTotal?: number
  materialDate?: string; shippingDate?: string; stages?: Stage[]; supply?:MaterialSupply }
type Group = Summary & { lines: Line[]; stageOverrides: StageDates[]; shippingOverride?: string; outsourcing: Outsourcing[] }
type Arrival = { date?: string; targets: SourceKey[] }
type PlanDocument = { groups: Group[]; stages: Stage[]; arrivalMode?: 'unified' | 'split'
  materialDate?: string; arrivals: Arrival[]; shippingDate?: string; remark: string
  planningMethod?:PlanningMethod; estimatedSupplies?:EstimatedSupply[]
  materialArrivals?:MaterialArrangement[]; materialPlan?:PlanMaterialPreview; materialBasis?:string
  materialDemand?:PlanMaterialPreview; workProgress?:WorkProgress; demandBasis?:DemandBasis; batch?:string }
type WorkProgress = Partial<Record<ProductionWork,{savedAt:string; savedBy:string}>>
type WorkDocument = {id:string;workNo:string;revision:number;savedAt:string;orderBased?:boolean;vendor?:string;targets?:SourceKey[]
  payload?:{remark?:string;vendor?:string;stages?:Stage[];shippingDate?:string;groups?:Array<SourceKey & Pick<Group,'stageOverrides'|'shippingOverride'|'outsourcing'>>}}
type Plan = Order & { id?: string; planNo?: string; outputNo?:string; orderBased?:boolean; referencePlanId?:string; status: string; revision?: number; document: PlanDocument
  workDocuments?:Partial<Record<ProductionWork,WorkDocument>>
  workDocumentsByKind?:Partial<Record<ProductionWork,WorkDocument[]>>
  workRecord?:WorkDocument
  sourceGroups?: Group[]; sourceProblem?: string; cancelReason?: string; outputConfirmedAt?:string }
type ListRow = Order & { id:string; planId?:string; planNo:string; outputNo:string; workId?:string; workNo?:string; workSavedAt?:string; vendor?:string; revision:number; status:string; dueDate:string; sourceSummary:Summary[]
  productionTotal:number; committedTotal:number; outputConfirmedAt?:string; workProgress?:WorkProgress }
type OrderOption = Order & { poCount: number }

const props=defineProps<{outputOnly?:boolean;work?:ProductionWork}>()
const route=useRoute(), router=useRouter()
const workPage=props.work ? PRODUCTION_WORK[props.work] : undefined
const pageRoute=workPage?.route ?? (props.outputOnly?'OutputPlanManage':'LegacyProductionPlanManage')
const pageTitle=workPage?.title ?? (props.outputOnly?'投产计划':'生产计划单')
const works=Object.entries(PRODUCTION_WORK) as [ProductionWork,(typeof PRODUCTION_WORK)[ProductionWork]][]
const showWork=(work:ProductionWork)=>props.work===work
const overview=!props.work && !props.outputOnly
const schedulePage=props.work==='schedule'
const base = '/production/plans'
const materialDateId = useId()
const scheduleScopeId = useId()
const permission = (action: string) => can(`production:plan:${action}`)
// 投产单与引用它的分项展示审核状态；调度总单仍保留其原有确认语义。
const labels: Record<string,string> = { draft:'草稿', confirmed:props.outputOnly || props.work?'已审核':'已确认', cancelled:'已取消' }
const statusOptions = Object.entries(labels).map(([value,label]) => ({ value, label }))
const scopes = [{ value:'route',label:'整批全工艺' },{ value:'stage',label:'整个工段' },{ value:'operation',label:'指定工序' }]
const allSections = [
  ...(overview?[{key:'overview',title:'调度概览',hint:'查看进度与分项入口'}]:[]),
  { key:'source', title:'订单来源', hint:'订单及承接范围' },
  { key:'quantity', title:'客户 PO', hint:'交付批次与投产明细' },
]
const sections=props.outputOnly?allSections.slice(0,2):allSections
const allColumns: FoundationColumn[] = [
  { key:'planNo', title:'生产计划单号', width:165 }, { key:'orderNo', title:'来源订单', width:150 },
  { key:'customerName', title:'客户', width:136 }, { key:'poNumber', title:'客户 PO', width:100 },
  { key:'batch', title:'交付批次', width:105 }, { key:'dueDate', title:'客户交期', width:147, serverSortable:true },
  { key:'productionDates', title:'预计开工至完成', width:180 }, { key:'productionTotal', title:'投产合计', width:90, numeric:true },
  { key:'status', title:'单据状态', width:96 }, { key:'risk', title:'交付风险', width:105 },
  { key:'createdByName', title:'创建人', width:100 }, { key:'createdAt', title:'创建时间', width:155 },
  { key:'materialDate', title:'预计齐料', defaultVisible:false }, { key:'cutDates', title:'裁剪预计起止', defaultVisible:false },
  { key:'sewDates', title:'缝制预计起止', defaultVisible:false }, { key:'finishDates', title:'后整预计起止', defaultVisible:false },
  { key:'shippingDate', title:'预计可发货', defaultVisible:false }, { key:'updatedByName', title:'最后修改人', defaultVisible:false },
  { key:'updatedAt', title:'最后修改时间', defaultVisible:false }, { key:'confirmedByName', title:'确认人', defaultVisible:false },
  { key:'confirmedAt', title:'确认时间', defaultVisible:false }, { key:'cancelledByName', title:'取消人', defaultVisible:false },
  { key:'cancelledAt', title:'取消时间', defaultVisible:false },
]
const columns:FoundationColumn[]=props.work ? [
  {key:'workNo',title:`${pageTitle}单号`,width:168},
  {key:'outputNo',title:'关联投产计划',width:168},
  ...(props.work==='outsourcing'?[{key:'vendor',title:'外协厂家',width:145}]:[]),
  ...allColumns.filter(column=>['orderNo','customerName','poNumber','dueDate','productionTotal'].includes(column.key)),
  {key:'status',title:'投产状态',width:105},
  {key:'workSavedAt',title:'最后保存时间',width:155},
] : props.outputOnly?allColumns
  .filter(column=>!['productionDates','risk','materialDate','cutDates','sewDates','finishDates','shippingDate','confirmedByName','confirmedAt'].includes(column.key))
  .flatMap(column=>{
    if(column.key==='planNo') return [{...column,key:'outputNo',title:'投产计划单号'}]
    if(column.key==='productionTotal') return [
      {key:'committedTotal',title:'承接合计',width:92,numeric:true},
      {key:'extraTotal',title:'加裁合计',width:92,numeric:true},column,
    ]
    return [column]
  }):allColumns
const form=ref<Plan>(), keyword=ref(''), status=ref<string>(), filters=ref<{ keyword:string; status?:string }>({ keyword:'' })
// 当前投产新单保存草稿后仍可连续录入；打开已有单据时重新判断权限与模式。
const createEntrySession=ref(false)
const listTable=ref<InstanceType<typeof FoundationTable>>()
let savedDocumentId: string | undefined
let returnHighlightId: string | undefined
const rows=ref<ListRow[]>([]), total=ref(0), page=ref(1), size=ref(20), loading=ref(false), busy=ref(false)
// 列表使用分项单自身的 ID，同一投产计划下的多张单据各自定位。
const tableRows=computed(()=>props.work ? rows.value.map(row=>({...row,planId:row.id,id:row.workId || row.id})) : rows.value)
const sortOrder=ref<'ascend'|'descend'>()
const sourceOpen=ref(false), sourceKeyword=ref(''), appliedSourceKeyword=ref('')
const sourceRows=ref<OrderOption[]>([]), sourcePage=ref(1), sourceTotal=ref(0), sourceLoading=ref(false)
const sourceError=ref('')
const canReadDemand=computed(()=>can('order:material-demand-plan:list'))
const outputSourceOpen=ref(false), outputSourceSelected=ref<string[]>([])
const outputSourceType=ref<'order'|'self'|'demand'>('order')
const switchingToDemand=computed(()=>outputSourceType.value==='demand')
const demandKeyword=ref('')
const demandChoices=ref<DemandOption[]>([]), demandPage=ref(1), demandTotal=ref(0)
const demandLoading=ref(false), demandError=ref('')
let demandSearchId=0
const demandItems=computed(()=>demandChoices.value.map(row=>({...row,name:row.planNo,orgId:''})))
const orderPickerItems=computed(()=>sourceRows.value.map(row=>({...row,id:String(row.sourceOrderId || row.orderId),orderId:String(row.sourceOrderId || row.orderId),name:row.orderNo,orgId:''})))
const orderPickerColumns=computed(()=>outputSourceType.value==='self' ? [{title:'自主订单',dataIndex:'orderNo',key:'orderNo',width:200},{title:'公司',dataIndex:'companyName',key:'companyName',width:180},{title:'目标日期',dataIndex:'targetDate',key:'targetDate',width:120}] : [
  {title:'客户订单',dataIndex:'orderNo',key:'orderNo',width:200},
  {title:'客户',dataIndex:'customerName',key:'customerName',width:180},
  {title:'客户 PO 数',dataIndex:'poCount',key:'poCount',width:120},
])
const demandColumns=[
  {title:'需求计划单号',dataIndex:'planNo',key:'planNo'}, {title:'来源订单',dataIndex:'sourceOrderNo',key:'sourceOrderNo'},
  {title:'客户',dataIndex:'customerName',key:'customerName'}, {title:'客户 PO',dataIndex:'poNumbers',key:'poNumbers'},
]
const outputReference=computed(()=>{
  const plan=form.value
  if(!plan?.orderId) return undefined
  const demand=plan.document.demandBasis
  return demand ? {id:demand.id,name:'物料需求计划 · '+demand.planNo}
    : {id:plan.orderId,name:(plan.sourceType==='SELF_ORDER'?'自主订单 · ':'客户订单 · ')+plan.orderNo}
})
const outputPickerLoading=computed(()=>switchingToDemand.value?demandLoading.value:sourceLoading.value)
const outputPickerError=computed(()=>switchingToDemand.value?demandError.value:sourceError.value)
const demandTrialOpen=ref(false), demandTrialLoading=ref(false), demandTrialError=ref('')
const demandTrial=ref<DemandCapacity>(), demandTrialApplied=ref(false)
const demandStrategy=ref<'priority'|'ratio'>('priority'), demandShortfall=ref<'release'|'retain'>('release')
const demandSharedMaterials=ref<string[]>([])
const demandShareChoices=ref<{value:string;label:string}[]>([])
const demandTrialPlan=ref<Plan>(), demandTrialSignature=ref('')
let demandTrialId=0
const selfStyleOpen=ref(false), selfStyle=ref<string>()
// 新建投产先确定生产款，客户来源只列所选 PO 中仍可承接的款式。
function productionKey(line:Line) {
  if(line.productionGroupKey) return line.productionGroupKey
  if(line.productionMode==='combined' || line.productionMode==='separate') return line.styleId+':'+line.productionMode
  return line.setSpecId && !line.productionMode?line.styleId+':unknown':line.styleId
}
const selfStyleOptions=computed(()=>{
  const source=pendingOrderSource.value
  const groups=source?.groups.filter(group=>source.sourceType==='SELF_ORDER' || sourcePoSelection.value.includes(group.poNumber)) || []
  const lines=groups.flatMap(group=>group.lines).filter(line=>(line.available||0)>0)
  return [...new Map(lines.map(line=>{
    const value=productionKey(line)
    const label=[line.setStyleName,line.styleCode || line.styleId,line.styleName,line.productionMode==='combined'?'合并生产':line.productionMode==='separate'?'分开生产':null].filter(Boolean).join(' · ')
    return [value,{value,label}] as const
  })).values()]
})
const pendingOrderSource=ref<OrderSource>(), sourcePoOpen=ref(false), sourcePoSelection=ref<string[]>([]), sourcePoKeyword=ref('')
let sourceRequestId=0
const sourceGroups=ref<Group[]>([]), addKeys=ref<string[]>([]), savedPayload=ref('')
const activeSection=ref('source'), activeKey=ref<string>()
const quantityTable=ref<HTMLDivElement>()
const lastBatchByPo=new Map<string,string>()
const quantityScrollByBatch=new Map<string,number>()
const cancelOpen=ref(false), cancelReason=ref('')
const materialLoading=ref(false), lastMaterialScope=ref(''), lastMaterialReview=ref('')
// 投产用料只作为当前草稿的预览，不写入需求单或覆盖任何已保存的物料计划。
const outputMaterialsOpen=ref(false), outputMaterialsLoading=ref(false)
const outputMaterials=ref<PlanMaterialPreview>(), outputMaterialsScope=ref(''), outputMaterialsError=ref('')
// 历史数据只存 BOM 主键；没有版本资料时明确提示，不把主键当成版本号。
function outputBomReferences(row:{bomVersions?:string[]}) {
  return (row.bomVersions || []).map(id => {
    const reference=outputMaterials.value?.bomReferences?.[id]
    const style=reference?.styleCode || reference?.styleName
    const version=reference?.version ? '版本 '+reference.version : '版本未记录'
    return {id, label:style ? style+' · '+version : version}
  })
}
let returningFromOutputBom=false
function openOutputBom(event:MouseEvent) {
  if(event.button===0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
    returningFromOutputBom=true
    outputMaterialsOpen.value=false
  }
}
const workSourceOpen=ref(false), workSourceKeyword=ref(''), workSourceRows=ref<ListRow[]>([])
const workSourceLoading=ref(false), workSourcePage=ref(1), workSourceTotal=ref(0)
const workSourceSelection=ref<string[]>([]), workSourceError=ref('')
const workSourceItems=computed(()=>workSourceRows.value.map(row=>({...row,id:String(row.id),name:row.outputNo,orgId:'',selectedLabel:[row.outputNo,row.customerName].filter(Boolean).join(' · ')})))
const workSourceColumns=[
  {title:'投产计划单号',dataIndex:'outputNo',key:'outputNo',width:170},
  {title:'来源订单',dataIndex:'orderNo',key:'orderNo',width:170},
  {title:'客户',dataIndex:'customerName',key:'customerName',width:150},
  {title:'投产数量',dataIndex:'productionTotal',key:'productionTotal',width:110},
]
watch(workSourceOpen, open => { if (open) workSourceSelection.value=[] })
const attachArrivalReference=ref(false)
let workSourceRequest=0
const currentWork=computed(()=>props.work ? form.value?.workRecord : undefined)
const scheduleRemark=ref('')
const scheduledKeys=ref<string[]>([])
const workVendor=ref('')
const arrivalFocusPo=ref<string>()
const arrivalEditorVersion=ref(0)
// 工段提示只用于到料。核对正式用量时比较真实需求与 BOM 版本，排期变更不产生用量差异。
const arrivalDemandMismatch=computed(()=>{
  const saved=form.value?.document.materialDemand, arrival=form.value?.document.materialPlan
  if(!saved || !arrival) return false
  const quantities=(preview:PlanMaterialPreview)=>JSON.stringify(preview.rows.map(({key,required,needs,bomVersions})=>
    [key,required,needs,bomVersions]))
  return !!arrival.issues.length || quantities(saved)!==quantities(arrival)
})
type QuantityScope = 'selected' | 'filtered' | 'batch' | 'po' | 'chosenPos' | 'plan'
const extraOpen=ref(false), extraMode=ref<PlanExtraMode>('percent'), extraScope=ref<QuantityScope>('po')
const chosenPoNumbers=ref<string[]>([]), chosenPoSearch=ref('')
const extraValue=ref<string>()
const extraRounding=ref<PlanExtraRounding>()
const extraRateFormat=new Intl.NumberFormat('zh-CN',{style:'percent',maximumFractionDigits:2})
const checkedLinesByGroup=ref<Record<string,string[]>>({})
// 未纳入规格仍保留来源行以便恢复，但保存时不占订单承接量。
const excludedLinesByGroup=ref<Record<string,string[]>>({})
const excludedSnapshots=new Map<string,Map<string,{committed:number;extra:number}>>()
const restoreLinesOpen=ref(false), restoreLineKeys=ref<string[]>([]), restoreKeyword=ref('')
const specificationFiltersByGroup=ref<Record<string,SpecificationFilters>>({})
const editable=computed(() => !!form.value && !overview && form.value.status==='draft' && !form.value.sourceProblem
  && permission(props.work?(currentWork.value?'edit':'add'):(form.value.id?'edit':'add')))
const quantityEditable=computed(()=>props.outputOnly && editable.value && !form.value?.outputConfirmedAt)
const groups=computed(() => form.value?.document.groups || [])
const scheduledGroups=computed(()=>groups.value.filter(group=>scheduledKeys.value.includes(groupKey(group))))
const scheduleOptions=computed(()=>form.value ? scheduleScopeOptions(form.value) : [])
// 新增默认范围和下拉候选共用同一规则。其他排期单已占用的交付范围显示单号，并禁止纳入。
function scheduleScopeOptions(plan:Plan) {
  const occupied=new Map<string,string>()
  for(const row of plan.workDocumentsByKind?.schedule || []) {
    if(row.id===plan.workRecord?.id) continue
    for(const target of row.targets || []) occupied.set(groupKey(target),row.workNo)
  }
  return plan.document.groups.map(group=>{
    const key=groupKey(group), owner=occupied.get(key)
    return {value:key,label:owner?`${groupLabel(group)}（${owner}）`:groupLabel(group),disabled:!!owner}
  })
}
const stages=computed(() => form.value?.document.stages || [])
// 新计划直接维护物料明细。仅历史单据继续按保存时的到料字段回读。
const detailedArrival=computed(() => !!form.value?.document.materialArrivals)
const arrivalDates=computed(() => [...new Set((form.value?.document.materialArrivals||[])
  .flatMap(row=>row.batches.flatMap(batch=>batch.date?[batch.date]:[])))].sort())
const materialScope=computed(() => JSON.stringify([
  groups.value.map(group=>[groupKey(group),group.lines.filter(line=>(line.committed||0)>0)
    .map(line=>[line.lineKey,line.committed||0,line.extra||0])]),
  stages.value.map(stage=>stage.key).sort(),
]))
// 用料基数和核对状态分开。只变更日期、工段时间或分配时保留物料明细，核对后刷新风险。
const materialStale=computed(() => !!form.value?.document.materialPlan &&
  (!form.value.document.materialBasis || lastMaterialScope.value!==materialScope.value))
const materialReview=computed(() => JSON.stringify([materialScope.value,form.value?.document.materialArrivals,stages.value,
  groups.value.map(group=>group.stageOverrides)]))
const reviewCurrent=computed(() => lastMaterialReview.value===materialReview.value)
const planReady=computed(() => {
  const dates=groups.value.filter(group=>group.lines.some(line=>productionQuantity(line)>0)).map(readyDate)
  return dates.length && dates.every((date):date is string=>!!date) ? [...dates].sort().at(-1) : undefined
})
const activeGroup=computed(() => groups.value.find(row => groupKey(row)===activeKey.value) || groups.value[0])
const scheduleEditorGroups=computed<ScheduleSource[]>(()=>scheduledGroups.value.map(scheduleSource))
const scheduleOverview=computed(()=>relatedWork('schedule').flatMap(record=>(record.targets || []).flatMap(target=>{
  const group=groups.value.find(row=>groupKey(row)===groupKey(target))
  return group ? [{record,group}] : []
})))
const poTabs=computed(() => {
  const byPo=new Map<string,Group[]>()
  for(const group of groups.value) {
    const batches=byPo.get(group.poNumber)
    if(batches) batches.push(group)
    else byPo.set(group.poNumber,[group])
  }
  return byPo
})
const activeBatches=computed(() => poTabs.value.get(activeGroup.value?.poNumber||'')||[])
const poNavigationKeyword=ref('')
const visiblePoNavigation=computed(()=>[...poTabs.value.keys()].filter(po=>po.toLowerCase().includes(poNavigationKeyword.value.trim().toLowerCase())))
// 同一 PO 可能有多个交付批次；引用时按 PO 选择，并纳入该 PO 的可承接批次。
const pendingPoGroups=computed(()=>{
  const result=new Map<string,Group[]>()
  for(const group of pendingOrderSource.value?.groups||[]) result.set(group.poNumber,[...(result.get(group.poNumber)||[]),group])
  return result
})
const visiblePendingPos=computed(()=>[...pendingPoGroups.value.keys()].filter(po=>po.toLowerCase().includes(sourcePoKeyword.value.trim().toLowerCase())))
const stageOptions=computed(() => stages.value.map(stage=>({ value:stage.key,label:stage.name||'未填写名称' })))
const groupOptions=computed(() => groups.value.map(group=>({ value:groupKey(group),label:groupLabel(group) })))
const addOptions=computed(() => sourceGroups.value.filter(group=>!groups.value.some(row=>groupKey(row)===groupKey(group)))
  .map(group=>({ value:groupKey(group),label:groupLabel(group) })))
// 外协规格只从当前仍有投产量的明细选择，已录外协超量由保存接口复核。
const lineOptions=computed(() => activeGroup.value?.lines.filter(line=>(line.committed||0)>0 && productionQuantity(line)>0)
  .map(line=>({value:line.lineKey,label:lineTitle(line)})) || [])
const dirty=computed(() => !!form.value && JSON.stringify(savePayload(form.value))!==savedPayload.value)
const committedTotal=computed(() => groups.value.reduce((sum,group)=>sum+committed(group),0))
const extraTotal=computed(() => groups.value.reduce((sum,group)=>sum+extraQuantity(group),0))
const specificationFilters=computed(() => specificationFiltersByGroup.value[activeGroup.value?groupKey(activeGroup.value):''] || {})
const hasSpecFilter=computed(() => !!(specificationFilters.value.color || specificationFilters.value.size))
const includedSpecifications=computed(()=>{
  const excluded=new Set(excludedLinesByGroup.value[activeGroup.value?groupKey(activeGroup.value):''] || [])
  return (activeGroup.value?.lines || []).filter(line=>!excluded.has(line.lineKey))
})
const excludedSpecifications=computed(()=>{
  const excluded=new Set(excludedLinesByGroup.value[activeGroup.value?groupKey(activeGroup.value):''] || [])
  return (activeGroup.value?.lines || []).filter(line=>excluded.has(line.lineKey))
})
const restoreOptions=computed(()=>excludedSpecifications.value.filter(line=>lineTitle(line).toLowerCase().includes(restoreKeyword.value.trim().toLowerCase())))
const visibleSpecifications=computed(() => includedSpecifications.value
  .filter(line=>matchesSpecification(line,specificationFilters.value)))
const colorOptions=computed(() => specificationOptions(includedSpecifications.value,'color'))
const sizeOptions=computed(() => specificationOptions(includedSpecifications.value,'size'))
// 等待承接的规格也能勾选；批量加裁的范围仍只取已有承接量的规格。
const selectableLines=computed(() => visibleSpecifications.value.filter(line=>canSetQuantity(line,'committed')))
const checkedLines=computed(() => {
  const key=activeGroup.value?groupKey(activeGroup.value):''
  const checked=new Set(checkedLinesByGroup.value[key])
  return selectableLines.value.filter(line=>checked.has(line.lineKey))
})
// 按 PO 和批次定位勾选，避免不同 PO 复用同一订单行键时串选。
const allCheckedLines=computed(() => groups.value.flatMap(group=>{
  const keys=new Set(checkedLinesByGroup.value[groupKey(group)] || [])
  return group.lines.filter(line=>keys.has(line.lineKey) && canSetQuantity(line,'committed'))
}))
const qualifiedSelections=computed(() => allCheckedLines.value.filter(line=>canSetQuantity(line,'extra')))
const visiblePoChoices=computed(()=>[...poTabs.value.keys()].filter(po=>po.toLowerCase().includes(chosenPoSearch.value.trim().toLowerCase())))
const filteredTargets=computed(() => visibleSpecifications.value.filter(line=>canSetQuantity(line,'extra')))
const extraScopes=computed<{value:QuantityScope;label:string}[]>(() => [
  ...(allCheckedLines.value.length?[{value:'selected' as const,label:`跨 PO 已勾选规格（适用 ${qualifiedSelections.value.length} 行）`}]:[]),
  ...(hasSpecFilter.value?[{value:'filtered' as const,label:`当前筛选结果（${filteredTargets.value.length} 行）`}]:[]),
  ...(activeGroup.value?.deliveryIndex!=null?[{value:'batch' as const,label:`当前批次全部规格 · ${groupLabel(activeGroup.value)}`}]:[]),
  {value:'po',label:`当前 PO 全部规格 · ${activeGroup.value?.poNumber||''}`},
  ...(poTabs.value.size>1?[{value:'chosenPos' as const,label:'指定多个 PO 的全部规格'}]:[]),
  {value:'plan',label:'整张生产计划单全部规格'},
])
const extraTargetLines=computed(() => {
  if(extraScope.value==='selected') return qualifiedSelections.value
  if(extraScope.value==='filtered') return filteredTargets.value
  const scope=extraScope.value==='plan'?groups.value:extraScope.value==='chosenPos'?groups.value.filter(group=>chosenPoNumbers.value.includes(group.poNumber)):extraScope.value==='batch' && activeGroup.value?[activeGroup.value]:activeBatches.value
  return scope.flatMap(group=>group.lines.filter(line=>canSetQuantity(line,'extra')))
})
const extraPreview=computed(() => {
  const committed=extraTargetLines.value.map(line=>line.committed||0)
  const total=committed.reduce((sum,quantity)=>sum+quantity,0)
  const previous=extraTargetLines.value.reduce((sum,line)=>sum+(line.extra||0),0)
  if(extraValue.value==null || extraValue.value==='') return {total,previous}
  // 比例模式由经办人明确取整方向，选择完成后才预览可应用的结果。
  if(extraMode.value==='percent' && !extraRounding.value) return {total,previous}
  try {
    const quantities=calculatePlanExtras(committed,extraMode.value,extraValue.value,extraRounding.value)
    // 汇总取整后的各行整数，按当前所选范围显示实际加裁比例。
    const next=quantities.reduce((sum,quantity)=>sum+quantity,0)
    const rate=next/total
    const actualRate=rate!==0 && Math.abs(rate)<0.0001
      ? (rate<0?'−0.01%～0%':'<0.01%') :extraRateFormat.format(rate)
    return {total,previous,quantities,next,actualRate}
  } catch(error) {
    return {total,previous,error:error instanceof Error?error.message:'无法计算加裁'}
  }
})

function groupKey(source:SourceKey) { return JSON.stringify([source.poNumber,source.deliveryIndex??null]) }
function batchLabel(row:SourceKey) { return row.scopeKey==='self'?'自主订单':row.deliveryIndex==null?'整 PO':`第 ${row.deliveryIndex+1} 批` }
function groupLabel(row:SourceKey) { return row.scopeKey==='self'?'自主订单':row.deliveryIndex==null?row.poNumber:`${row.poNumber} · ${batchLabel(row)}` }
function lineSpecification(line:Line) {
  return [line.colorName||line.setSpecColorName,line.sizeName||line.setSpecSizeName].filter(Boolean).join(' / ')
}
// 订单快照以“款号 · 款名”存储显示文本；旧快照若只有名称，不把内部 ID 冒充款号。
function styleParts(line:Line) {
  const label=(line.styleName||'').trim(), separator=' · ', index=label.indexOf(separator)
  return index<0 ? {code:line.styleCode || '—',name:label||'—'} : {code:label.slice(0,index).trim()||'—',name:label.slice(index+separator.length).trim()||'—'}
}
function lineTitle(line:Line) { return [line.styleName||line.styleId,lineSpecification(line)].filter(Boolean).join(' / ') }
function canSetQuantity(line:Line,field:'committed'|'extra') {
  return (line.committed||0)>0 || field==='committed' && (line.available||0)>0
}
function committed(group:Group) { return group.lines.reduce((sum,line)=>sum+(line.committed||0),0) }
function extraQuantity(group:Group) { return group.lines.reduce((sum,line)=>sum+(line.extra||0),0) }
function productionQuantity(line:Line) { return (line.committed||0)+(line.extra||0) }
/** 手工填写本行承接量，复用订单及交付批次上限校验；不把剩余需求计入加裁。 */
function applyLineCommitment(line:Line,input:HTMLInputElement) {
  if(!quantityEditable.value || !canSetQuantity(line,'committed')) return false
  try {
    const quantity=calculatePlanCommitment(input.value.trim(),[line],groups.value)
    const clearedExtra=quantity===0 && (line.extra||0)!==0
    line.committed=quantity
    // 零承接代表不纳入该规格，不能继续保留其加裁。
    if(quantity===0) line.extra=0
    input.value=String(quantity)
    if(clearedExtra) message.info('该规格承接量为 0，原加裁量已清除')
    return true
  } catch(error) {
    input.value=String(line.committed||0)
    message.warning(error instanceof Error?error.message:'承接量无效，请重新填写')
    return false
  }
}
function setLineCommitment(line:Line,event:Event) { applyLineCommitment(line,event.target as HTMLInputElement) }
// 快捷保存由表单指令稍后执行校验，避免提前恢复旧值后误保存。
function onCommitmentEnter(line:Line,event:KeyboardEvent) {
  if(!event.ctrlKey && !event.metaKey) setLineCommitment(line,event)
}
function setProductionQuantity(line:Line,quantity:number|null|undefined) {
  if(!quantityEditable.value || quantity==null || !Number.isInteger(quantity)
    || quantity<0 || quantity>PLAN_LINE_QUANTITY_LIMIT || !canSetQuantity(line,'committed')) return
  // 已占用的承接量继续独立管理。重新纳入零承接规格时，最多承接该规格的可用余量。
  const commitment=line.committed || Math.min(quantity,line.available||0)
  line.committed=commitment
  line.extra=quantity-commitment
}
/** 逐行修改加裁只改变当前行差额；投产量由承接量与加裁实时合计。 */
function setManualExtra(line:Line,quantity:number|null|undefined) {
  if(!quantityEditable.value || quantity==null || !Number.isInteger(quantity) || !canSetQuantity(line,'extra')) return
  const production=(line.committed||0)+quantity
  // 与保存接口使用相同边界，禁止负投产及超出上限的数量进入草稿。
  if(production<0 || production>PLAN_LINE_QUANTITY_LIMIT) return
  line.extra=quantity
}
// 输入框失焦或回车时会按整数和边界整理数值；超范围时提醒人员核对实际结果。
const manualExtraInputs=new WeakMap<Line,string>()
function rememberManualExtraInput(line:Line,value:string) { manualExtraInputs.set(line,value) }
function checkManualExtraInput(line:Line) {
  const raw=manualExtraInputs.get(line)
  manualExtraInputs.delete(line)
  if(raw==null) return
  const text=raw.trim(), value=Number(text), committed=line.committed||0
  if(!/^-?\d+$/.test(text) || !Number.isSafeInteger(value) || value < -committed || value > PLAN_LINE_QUANTITY_LIMIT-committed)
    message.warning('加裁须为整数，且投产量须在 0 到 1000 万之间；输入已整理，请核对当前数量。')
}
function response<T>(result:any):T {
  if(result.code!==200) throw new Error(result.msg||'操作失败')
  return result.data
}
function report(error:unknown) { message.error(error instanceof Error?error.message:'操作失败') }

async function load() {
  // 从详情返回时仅消耗一次记录主键，列表刷新失败或该行已被筛出时不延迟提示。
  const savedId=returnHighlightId
  returnHighlightId=undefined
  loading.value=true
  try {
    const sort=sortOrder.value==='ascend'?'dueAsc':sortOrder.value==='descend'?'dueDesc':undefined
    const result=response<{rows:ListRow[];total:number}>(await api.get(base,{params:{...filters.value,
      page:page.value,size:size.value,sort,outputView:props.outputOnly||undefined,work:props.work}}))
    rows.value=result.rows; total.value=result.total
    if (savedId && !form.value) void listTable.value?.highlightSavedRow?.(savedId)
  } catch(error) { report(error) } finally { loading.value=false }
}
function query() { filters.value={keyword:keyword.value.trim(),status:status.value}; page.value=1; void load() }
function reset() { keyword.value=''; status.value=undefined; sortOrder.value=undefined; query() }
function changePage(next:number,nextSize:number) { page.value=nextSize===size.value?next:1; size.value=nextSize; void load() }
function changeSort(_key:string,order?:'ascend'|'descend') { sortOrder.value=order; page.value=1; void load() }

function displayStatus(plan:{status:string;outputConfirmedAt?:string}) {
  return (props.outputOnly || props.work) && plan.status==='draft' && plan.outputConfirmedAt?'confirmed':plan.status
}
function canEditRow(row:ListRow) {
  return row.status==='draft' && permission('edit') && (!props.outputOnly || !row.outputConfirmedAt)
}
function canDeletePlan(row:ListRow) {
  return !props.work && permission('delete') && (row.status==='cancelled' || row.status==='draft' && !row.outputConfirmedAt)
}
function deletePlan(row:ListRow) {
  if(!canDeletePlan(row)) return
  Modal.confirm({
    title:`删除${pageTitle}`,
    content:`确认删除${pageTitle} ${row.planNo}？删除后单据将从列表移除。`,
    okText:'确认删除',cancelText:'取消',okButtonProps:{danger:true},
    onOk:async()=>{
      try {
        // 提交列表上的修订号，服务端可拦截确认弹窗打开后其他人改过的单据。
        response(await api.delete(`${base}/${row.id}`,{params:{revision:row.revision}}))
        message.success(`${pageTitle}已删除`)
        // 分页末尾删掉最后一行后，回到仍有数据的上一页。
        if(page.value>1 && rows.value.length===1 && rows.value[0]?.id===row.id) page.value--
        await load()
      } catch(error) {
        report(error)
        throw error
      }
    },
  })
}

function summaryText(list:Summary[],column:string) {
  if(list.some(group=>group.scopeKey==='self')) return column==='poNumber' ? '自主订单' : column==='batch' ? '—' : (list[0]?.dueDate || '未设交期')
  if(column==='poNumber') {
    const pos=[...new Set(list.map(group=>group.poNumber))]
    return pos.length>1?`${pos.length} 个 PO`:pos[0]||'—'
  }
  if(column==='batch') {
    const split=list.filter(group=>group.deliveryIndex!=null)
    const whole=list.length-split.length
    if(!split.length) return whole>1?`${whole} 个整 PO`:'整 PO'
    if(!whole) return split.length===1?batchLabel(split[0]!):`${split.length} 个批次`
    return `${whole} 个整 PO + ${split.length} 批`
  }
  const dates=[...new Set(list.map(group=>group.dueDate).filter(Boolean))].sort()
  return dates.length>1?`${dates[0]} 等 ${dates.length} 个`:dates[0]||'未设交期'
}
function dateSpan(values:(string|undefined)[]) {
  const present=values.filter((date):date is string=>!!date).sort()
  if(!present.length) return '待排期'
  const range=present[0]===present.at(-1)?present[0]:`${present[0]} ～ ${present.at(-1)}`
  return present.length===values.length?range:`部分已排 · ${range}`
}
function stageSummary(list:Summary[],key?:string) {
  const applicable=list.flatMap(group=>(group.stages||[]).filter(stage=>!key||stage.key===key))
  return applicable.length?dateSpan(applicable.flatMap(stage=>[stage.start,stage.end])):'—'
}
function lateSources(list:Summary[]) { return list.filter(row=>!!row.dueDate&&!!row.shippingDate&&row.shippingDate>row.dueDate) }
function formatTime(value:unknown) {
  if(!value) return '—'
  const date=new Date(String(value))
  return Number.isNaN(date.getTime())?String(value):date.toLocaleString('zh-CN',{hour12:false})
}
const timeFields=new Set(['createdAt','updatedAt','confirmedAt','cancelledAt'])
const stageFields:Record<string,string>={cutDates:'cut',sewDates:'sew',finishDates:'finish'}

function newPlan() {
  if(!props.outputOnly) {
    void router.push({name:'OutputPlanManage',query:{create:'1'}})
    return
  }
  createEntrySession.value=true
  demandTrialApplied.value=false
  pendingOrderSource.value=undefined
  outputSourceType.value='order'
  outputSourceOpen.value=false
  sourcePoOpen.value=false
  selfStyleOpen.value=false
  form.value={orderId:'',orderNo:'',customerName:'',status:'draft',
    document:{groups:[],stages:[],arrivals:[],materialArrivals:[],planningMethod:'quantity',remark:''}}
  sourceGroups.value=[]; clearEditorSelection()
  savedPayload.value=JSON.stringify(savePayload(form.value))
  // 新单清除上次查询结果，订单列表仅在打开选择弹窗后加载。
  sourceKeyword.value=''
  sourceRows.value=[]
  sourceTotal.value=0
}
function clearEditorSelection() {
  activeSection.value='source'; activeKey.value=undefined; addKeys.value=[]
  lastBatchByPo.clear(); quantityScrollByBatch.clear()
  checkedLinesByGroup.value={}; specificationFiltersByGroup.value={}; extraOpen.value=false
  excludedLinesByGroup.value={}; excludedSnapshots.clear(); restoreLinesOpen.value=false
  poNavigationKeyword.value=''
}
function setSpecificationFilter(filters:SpecificationFilters) {
  if(!activeGroup.value) return
  const key=groupKey(activeGroup.value)
  specificationFiltersByGroup.value[key]=filters
  // 改筛选后从第一条开始，清掉当前批次旧勾选，防止批量动作带上已隐藏规格。
  checkedLinesByGroup.value[key]=[]
  quantityScrollByBatch.delete(key)
  if(quantityTable.value) quantityTable.value.scrollTop=0
}
function setExtraSelection(keys:string[]) {
  if(activeGroup.value) checkedLinesByGroup.value[groupKey(activeGroup.value)]=keys
}
function toggleExtraLine(line:Line,checked:boolean) {
  const keys=checkedLines.value.map(item=>item.lineKey).filter(key=>key!==line.lineKey)
  if(checked) keys.push(line.lineKey)
  setExtraSelection(keys)
}
type GroupLine = {group:Group;line:Line}
/** 移出仅释放本单草稿中的承接，加裁一同清除；原值可在本次编辑中恢复。 */
function excludeLines(targets:GroupLine[]) {
  if(!quantityEditable.value) return
  for(const {group,line} of targets) {
    const key=groupKey(group), excluded=new Set(excludedLinesByGroup.value[key] || [])
    if(excluded.has(line.lineKey)) continue
    let snapshots=excludedSnapshots.get(key)
    if(!snapshots) { snapshots=new Map();excludedSnapshots.set(key,snapshots) }
    snapshots.set(line.lineKey,{committed:line.committed||0,extra:line.extra||0})
    line.committed=0;line.extra=0;excluded.add(line.lineKey)
    excludedLinesByGroup.value[key]=[...excluded]
    checkedLinesByGroup.value[key]=(checkedLinesByGroup.value[key]||[]).filter(id=>id!==line.lineKey)
  }
}
function confirmExcludeLines(targets:GroupLine[],onlyCurrent=false) {
  if(!quantityEditable.value || !targets.length) return
  Modal.confirm({title:onlyCurrent?'只承接当前范围勾选的规格？':'移出所选规格？',
    content:onlyCurrent
      ? `当前 ${activeGroup.value ? groupLabel(activeGroup.value) : 'PO／批次'} 的其余 ${targets.length} 个规格将移出（包含筛选隐藏的规格），其他 PO／批次不受影响。移出会清除本单承接和加裁，保存前可恢复原值。`
      : `将从本单移出 ${targets.length} 个规格，清除这些规格的本单承接量和加裁；保存后剩余数量可供后续计划使用，保存前可恢复原值。`,
    okText:'确认移出',cancelText:'取消',onOk:()=>excludeLines(targets)})
}
function retainCheckedInCurrentGroup() {
  const group=activeGroup.value
  if(!group || !checkedLines.value.length) return
  const selected=new Set(checkedLines.value.map(line=>line.lineKey))
  confirmExcludeLines(includedSpecifications.value.filter(line=>!selected.has(line.lineKey)).map(line=>({group,line})),true)
}
function removeCheckedSpecifications() {
  const targets=groups.value.flatMap(group=>{
    const keys=new Set(checkedLinesByGroup.value[groupKey(group)]||[])
    const excluded=new Set(excludedLinesByGroup.value[groupKey(group)]||[])
    return group.lines.filter(line=>keys.has(line.lineKey) && !excluded.has(line.lineKey)).map(line=>({group,line}))
  })
  confirmExcludeLines(targets)
}
/** 订单规格余量由其他计划与本单其他批次共同占用，恢复时先预扣后者。 */
function restorableQuantity(group:Group,line:Line) {
  const other=groups.value.filter(row=>row!==group && row.poNumber===group.poNumber)
    .flatMap(row=>row.lines.filter(item=>item.lineKey===line.lineKey)).reduce((sum,item)=>sum+(item.committed||0),0)
  return Math.max(0,Math.min(line.available||0,line.orderAvailable==null?Infinity:line.orderAvailable-other))
}
function openRestoreLines() { restoreLineKeys.value=[];restoreKeyword.value='';restoreLinesOpen.value=true }
function restoreSelectedLines() {
  const group=activeGroup.value
  if(!group || !quantityEditable.value) return
  const key=groupKey(group), excluded=new Set(excludedLinesByGroup.value[key]||[])
  let restored=0, skipped=0
  for(const line of group.lines.filter(item=>restoreLineKeys.value.includes(item.lineKey) && excluded.has(item.lineKey))) {
    const available=restorableQuantity(group,line), snapshot=excludedSnapshots.get(key)?.get(line.lineKey)
    const quantity=snapshot && snapshot.committed>0 ? snapshot.committed : available
    try {
      if(quantity<=0) throw new Error('无可承接余量')
      calculatePlanCommitment(String(quantity),[line],groups.value)
      line.committed=quantity;line.extra=snapshot?.committed===quantity?snapshot.extra:0
      if(productionQuantity(line)<0 || productionQuantity(line)>PLAN_LINE_QUANTITY_LIMIT) { line.committed=0;line.extra=0;throw new Error('投产量无效') }
      excluded.delete(line.lineKey);excludedSnapshots.get(key)?.delete(line.lineKey);restored++
    } catch { skipped++ }
  }
  excludedLinesByGroup.value[key]=[...excluded];restoreLinesOpen.value=false
  if(skipped) message.warning(`已重新纳入 ${restored} 个规格，${skipped} 个规格的承接余量不足，请刷新核对`)
  else if(restored) message.success(`已重新纳入 ${restored} 个规格`)
}
function openBatchQuantity() {
  // 勾选可跨 PO 保留；未勾选时默认仅影响当前 PO 或筛选结果。
  extraScope.value=allCheckedLines.value.length?'selected':hasSpecFilter.value?'filtered':'po'
  chosenPoNumbers.value=activeGroup.value?[activeGroup.value.poNumber]:[]; chosenPoSearch.value=''
  extraMode.value='percent'; extraValue.value=undefined; extraRounding.value=undefined; extraOpen.value=true
}
function applyBatchQuantity() {
  if(!editable.value) return
  const quantities=extraPreview.value.quantities
  if(!quantities) return
  // 批量结果进入当前草稿，和逐行修改相同；保存时仍由服务端核对投产量。
  extraTargetLines.value.forEach((line,index)=>{line.extra=quantities[index]!})
  extraOpen.value=false
  message.success(`已设定 ${quantities.length} 行规格的加裁量`)
}
/** PO 标签和外协下拉共用当前批次，返回某个 PO 时恢复上次选中的批次。 */
function selectBatch(key:string) {
  const group=groups.value.find(row=>groupKey(row)===key)
  if(!group) return
  activeKey.value=key
  lastBatchByPo.set(group.poNumber,key)
}
function selectPo(value:string|number) {
  const po=String(value)
  const batches=poTabs.value.get(po)
  const batch=batches?.find(row=>groupKey(row)===lastBatchByPo.get(po))||batches?.[0]
  if(batch) selectBatch(groupKey(batch))
}
// 每个批次独立记住滚动位置，避免切换到较短的规格表时从原批次的中间开始。
watch([() => form.value?.orderId, () => activeGroup.value && groupKey(activeGroup.value)], ([, key]) => {
  if(quantityTable.value) quantityTable.value.scrollTop=key?quantityScrollByBatch.get(key)||0:0
}, {flush:'post'})
function rememberQuantityScroll(event:Event) {
  if(event.currentTarget instanceof HTMLElement) {
    const key=event.currentTarget.dataset.batchKey
    if(key) quantityScrollByBatch.set(key,event.currentTarget.scrollTop)
  }
}
function chooseOrder() {
  // 更换订单时从完整列表开始，避免沿用上次搜索词只显示原订单。
  sourceKeyword.value=''
  sourceOpen.value=true
  searchSources()
}
function chooseOutputSource() {
  outputSourceOpen.value=true
  changeOutputSource(form.value?.document.demandBasis && canReadDemand.value?'demand':'order')
}

/** 两个页签共享一个单选弹窗；切换只改变候选，已带入的来源在确认 PO 前保持原样。 */
function changeOutputSource(type:string|number) {
  if(busy.value || type!=='order' && type!=='self' && type!=='demand' || type==='demand' && !canReadDemand.value) return
  outputSourceType.value=type
  outputSourceSelected.value=[]
  if(type==='demand') {
    demandChoices.value=[]
    demandTotal.value=0
    demandKeyword.value=''
    void loadDemandChoices(1)
  } else {
    sourceRows.value=[]
    sourceTotal.value=0
    resetSources()
  }
}

function setOutputSourceKeyword(keyword:string) {
  if(switchingToDemand.value) demandKeyword.value=keyword
  else sourceKeyword.value=keyword
}

function searchOutputSources() {
  if(switchingToDemand.value) void loadDemandChoices(1)
  else searchSources()
}

function resetOutputSources() {
  setOutputSourceKeyword('')
  searchOutputSources()
}

function loadOutputSources(page:number) {
  if(switchingToDemand.value) void loadDemandChoices(page)
  else void loadSources(page)
}

function pickOutputSource(ids:string[],records:{id:string;orderId?:string;planNo?:string}[]) {
  if(busy.value || !outputSourceOpen.value || !ids[0]) return
  const record=records.find(row=>row.id===ids[0])
  if(!record) return
  if(switchingToDemand.value) {
    if(canReadDemand.value && record.planNo) pickDemand(ids)
  } else if(record.orderId) {
    pickOrder({orderId:record.orderId})
  }
}
function searchSources() { appliedSourceKeyword.value=sourceKeyword.value.trim(); void loadSources(1) }
function resetSources() { sourceKeyword.value=''; searchSources() }
async function loadSources(next:number) {
  const requestId=++sourceRequestId
  sourcePage.value=next; sourceLoading.value=true
  sourceError.value=''
  try {
    const result=response<{rows:OrderOption[];total:number}>(await api.get(`${base}/order-options`,{params:{keyword:appliedSourceKeyword.value,page:next,sourceType:outputSourceType.value==='self'?'SELF_ORDER':'CUSTOMER_ORDER'}}))
    // 连续查询或切页时，以最后一次查询结果为准。
    if(requestId!==sourceRequestId) return
    sourceRows.value=result.rows; sourceTotal.value=result.total
  } catch(error) {
    if(requestId!==sourceRequestId) return
    sourceRows.value=[]; sourceTotal.value=0
    // 区分权限不足、服务端业务提示和网络异常，避免把失败误显示成空订单。
    const status=typeof error==='object' && error && 'response' in error
      ?(error as {response?:{status?:number}}).response?.status:undefined
    if(status===403) sourceError.value='没有查询客户订单的权限，请联系管理员'
    else sourceError.value=error instanceof Error && !/^(Network Error|Request failed|timeout)/i.test(error.message)
      ?error.message:'订单加载失败，请检查网络后重试'
  } finally {
    if(requestId===sourceRequestId) sourceLoading.value=false
  }
}
function initialGroup(group:Group):Group {
  return {...group,lines:group.lines.map(line=>({...line,committed:line.available||0,extra:0})),stageOverrides:[],outsourcing:[]}
}
async function selectOrder(row:Pick<OrderOption,'orderId'>,preferredPo?:string) {
  const draft=form.value
  const selfOrder=outputSourceType.value==='self'
  busy.value=true
  try {
    const source=response<OrderSource>(await api.get(`${base}/order-options/${row.orderId}`,{params:{sourceType:selfOrder?'SELF_ORDER':'CUSTOMER_ORDER'}}))
    if(form.value!==draft) return
    if(source.invalidSpecs?.length) {
      message.warning('以下历史规格的配套资料不完整，无法承接，请核对原单。'+source.invalidSpecs.join('、'))
      if(!source.groups.length) return
    } else if(!source.groups.length) { message.info('该订单已全部承接'); return }
    if(selfOrder) {
      source.orderId=String(source.sourceOrderId || row.orderId); source.sourceType='SELF_ORDER'
      source.customerName=source.companyName || ''
      source.groups.forEach(group=>{group.poNumber='自主批次'})
      pendingOrderSource.value=source; selfStyle.value=undefined; selfStyleOpen.value=true; outputSourceOpen.value=false
    } else if(props.outputOnly) chooseSourcePos(source,preferredPo)
    else applyOrderSource(source,source.groups.map(group=>group.poNumber))
  } catch(error) { report(error) } finally { busy.value=false }
}

/** 两种来源共用可承接 PO 选择；确认前保留原草稿。 */
function chooseSourcePos(source:OrderSource,preferredPo?:string) {
  pendingOrderSource.value=source
  sourcePoKeyword.value=''
  const choices=[...new Set(source.groups.map(group=>group.poNumber))]
  // 工作台选中的 PO 不再可承接时，留给经办人重新选范围，避免自动扩大到其他 PO。
  sourcePoSelection.value=preferredPo?choices.filter(po=>po===preferredPo):choices
  if(preferredPo && !sourcePoSelection.value.length) message.warning('所选 PO 已无可承接明细，请重新选择范围')
  sourceOpen.value=false
  outputSourceOpen.value=false
  sourcePoOpen.value=true
}

async function loadDemandChoices(page:number) {
  const requestId=++demandSearchId
  demandLoading.value=true
  demandPage.value=page
  demandError.value=''
  try {
    const result=response<{rows:DemandOption[];total:number}>(await api.get('/order/material-demand-plans/output-options',
      {params:{keyword:demandKeyword.value.trim(),pageNum:page,pageSize:10}}))
    if(requestId!==demandSearchId) return
    demandChoices.value=result.rows
    demandTotal.value=result.total
  } catch(error) {
    if(requestId!==demandSearchId) return
    demandChoices.value=[]
    demandTotal.value=0
    demandError.value=error instanceof Error?error.message:'读取物料需求计划失败'
  } finally {
    if(requestId===demandSearchId) demandLoading.value=false
  }
}

function pickDemand(ids:string[]) {
  if(!ids[0] || busy.value || !form.value || form.value.id) return
  if(form.value.document.demandBasis?.id===ids[0]) { outputSourceOpen.value=false; return }
  const select=async()=>{
    busy.value=true
    try {
      const source=response<OrderSource>(await api.get(`${base}/output-demand-options/${ids[0]}`))
      if(!source.groups.length) { message.info('该需求单的来源订单已全部承接');return }
      chooseSourcePos(source)
    } catch(error) { report(error) } finally { busy.value=false }
  }
  if(form.value.orderId && dirty.value)
    Modal.confirm({title:'更换引用单据？',content:'带入新来源后将替换当前草稿明细。',okText:'继续选择',cancelText:'返回',onOk:select})
  else void select()
}

function applyOrderSource(source:OrderSource,pos:string[]) {
  const selected=new Set(pos), selectedGroups=source.groups.filter(group=>selected.has(group.poNumber))
  if(!selectedGroups.length) { message.warning('请至少选择一个可承接的 PO');return }
  form.value={orderId:source.orderId,sourceOrderId:source.sourceOrderId || source.orderId,sourceType:source.sourceType || 'CUSTOMER_ORDER',orderNo:source.orderNo,customerName:source.customerName,supply:source.supply,batch:source.batch,status:'draft',
    document:{groups:selectedGroups.map(initialGroup),stages:source.stages,arrivals:[],materialArrivals:[],planningMethod:'quantity',
      demandBasis:source.demandBasis,remark:''}}
  demandTrialApplied.value=false
  sourceGroups.value=source.groups
  clearEditorSelection()
  savedPayload.value='';sourceOpen.value=false;sourcePoOpen.value=false;pendingOrderSource.value=undefined
}
function confirmSelfStyle() {
  const source=pendingOrderSource.value
  if(!source || !selfStyle.value) return
  const selected={...source,groups:source.groups.map(group=>({...group,lines:group.lines.filter(line=>(productionKey(line))===selfStyle.value)})).filter(group=>group.lines.length)}
  selfStyleOpen.value=false
  applyOrderSource(selected,source.sourceType==='SELF_ORDER'?['自主批次']:sourcePoSelection.value)
  if(source.demandBasis) openDemandTrial()
}
function confirmOrderPos() {
  const source=pendingOrderSource.value
  if(!source || !sourcePoSelection.value.length) return
  if(selfStyleOptions.value.length) {
    selfStyle.value=selfStyleOptions.value.length===1?selfStyleOptions.value[0].value:undefined
    if(selfStyle.value) confirmSelfStyle()
    else { sourcePoOpen.value=false; selfStyleOpen.value=true }
    return
  }
  applyOrderSource(source,sourcePoSelection.value)
  if(source.demandBasis) openDemandTrial()
}
function pickOrder(row:Pick<OrderOption,'orderId'>) {
  if(props.work==='arrival') {
    sourceOpen.value=false
    void router.replace({name:pageRoute,query:{create:'1',orderId:row.orderId}})
    return
  }
  if(form.value?.orderId===row.orderId && (form.value.sourceType || 'CUSTOMER_ORDER')===(outputSourceType.value==='self'?'SELF_ORDER':'CUSTOMER_ORDER') && !form.value.document.demandBasis) {
    sourceOpen.value=false
    outputSourceOpen.value=false
    return
  }
  if(form.value?.orderId && dirty.value) {
    Modal.confirm({title:'更换来源订单？',content:'更换后将清除当前单据尚未保存的内容。',okText:'更换订单',cancelText:'返回',onOk:()=>selectOrder(row)})
  } else void selectOrder(row)
}
function addGroups() {
  const doc=form.value?.document
  if(!doc) return
  doc.groups.push(...sourceGroups.value.filter(group=>addKeys.value.includes(groupKey(group))).map(initialGroup))
  addKeys.value=[]
}
function removeGroup(group:Group) {
  const doc=form.value?.document
  if(!doc) return
  const remove=()=>{
    const key=groupKey(group)
    const removingActive=!!activeGroup.value && groupKey(activeGroup.value)===key
    doc.groups=doc.groups.filter(row=>groupKey(row)!==groupKey(group))
    // 移除来源时同步清理到料范围，其他 PO 共用的到料批次继续保留。
    doc.arrivals=doc.arrivals.map(arrival=>({...arrival,targets:arrival.targets.filter(row=>groupKey(row)!==groupKey(group))}))
      .filter(arrival=>arrival.targets.length>0)
    for(const row of doc.materialArrivals||[]) for(const batch of row.batches) {
      batch.allocations=batch.allocations.filter(allocation=>groupKey(allocation.target)!==key)
    }
    quantityScrollByBatch.delete(key)
    delete checkedLinesByGroup.value[key]
    delete specificationFiltersByGroup.value[key]
    delete excludedLinesByGroup.value[key];excludedSnapshots.delete(key)
    if(lastBatchByPo.get(group.poNumber)===key) lastBatchByPo.delete(group.poNumber)
    if(removingActive) {
      const next=doc.groups.find(row=>row.poNumber===group.poNumber)||doc.groups[0]
      if(next) selectBatch(groupKey(next))
      else activeKey.value=undefined
    }
  }
  Modal.confirm({title:`移除 ${groupLabel(group)}？`,content:'本次草稿中该来源的数量和单独安排将一并移除。',okText:'移除',cancelText:'保留',onOk:remove})
}

function applyPlan(plan:Plan,preferredPo?:string) {
  let dueDateChanged=false
  if(plan.sourceType==='SELF_ORDER') {
    plan.orderId=String(plan.sourceOrderId || '')
    plan.customerName=plan.companyName || plan.customerName || ''
    plan.batch ||= plan.document.batch
    ;[...plan.document.groups,...(plan.sourceGroups||[])].forEach(group=>{group.poNumber='自主批次'})
  }
  const selectedKeys=new Set(plan.document.groups.flatMap(group=>group.lines.map(line=>productionKey(line))))
  const options=(plan.sourceGroups||[]).map(group=>props.outputOnly && selectedKeys.size===1 ? {...group,lines:group.lines.filter(line=>selectedKeys.has(productionKey(line)))} : group)
  const excludedAfterLoad:Record<string,string[]>={}
  // 历史计划按既有投产量编制口径展示和保存。
  plan.document.planningMethod||='quantity'
  for(const group of plan.document.groups) {
    group.stageOverrides ||= []
    group.outsourcing ||= []
    const current=options.find(option=>groupKey(option)===groupKey(group))
    group.supply ||= current?.supply
    if(!editableGroup(plan) || plan.outputConfirmedAt) continue
    // 未审核投产需复核新交期再保存，已审核的交期保留原快照。
    if(props.outputOnly && current?.dueDate && current.dueDate!==group.dueDate) {
      group.dueDate=current.dueDate
      dueDateChanged=true
    }
    const saved=new Map(group.lines.map(line=>[line.lineKey,line]))
    // 保存快照仅含已承接行；来源中缺席的行留作可重新纳入的候选。
    if(props.outputOnly && current) excludedAfterLoad[groupKey(group)]=current.lines.filter(line=>!saved.has(line.lineKey)).map(line=>line.lineKey)
    group.lines=(current?.lines||[]).map(line=>({...line,committed:saved.get(line.lineKey)?.committed??0,extra:saved.get(line.lineKey)?.extra??0}))
      .concat(group.lines.filter(line=>!current?.lines.some(candidate=>candidate.lineKey===line.lineKey))
        .map(line=>({...line,available:0,committed:line.committed??0,extra:line.extra??0})))
  }
  if(props.outputOnly) {
    excludedLinesByGroup.value=excludedAfterLoad;excludedSnapshots.clear()
    for(const [key,keys] of Object.entries(checkedLinesByGroup.value)) {
      const excluded=new Set(excludedAfterLoad[key]||[])
      checkedLinesByGroup.value[key]=keys.filter(id=>!excluded.has(id))
    }
  }
  if(editableGroup(plan) && permission('edit') && plan.document.shippingDate) {
    // 旧的整单默认日期先继承到未单独设置的 PO 行，后续按各行保存与调整。
    for(const group of plan.document.groups) group.shippingOverride ||= plan.document.shippingDate
    plan.document.shippingDate=undefined
  }
  loadOwnWork(plan,preferredPo)
  if(props.work==='arrival') {
    // 换单后独立核对新单的物料，上一单仍在途的核对结果不影响当前单据。
    materialRequest++
    materialLoading.value=false
  }
  form.value=plan; sourceGroups.value=options
  lastMaterialScope.value=materialScope.value
  lastMaterialReview.value=detailedArrival.value && !plan.document.materialBasis?'':materialReview.value
  savedPayload.value=dueDateChanged?'':JSON.stringify(savePayload(plan))
  if(dueDateChanged) message.warning('来源交期已调整，请复核投产数量和新交期，保存后再审核。')
}

// 调度快照包含所有分项，这里的编辑表单只取当前单据自己的范围、时间和数量。
function loadOwnWork(plan:Plan,preferredPo?:string) {
  scheduledKeys.value=[]
  workVendor.value=''
  const own=plan.workRecord?.payload
  if(props.work==='schedule') {
    scheduleRemark.value=own?.remark || ''
    // 将旧单的统一日期展开到原有范围，今后逐范围维护；新纳入的 PO 不继承旧单日期。
    plan.document.stages=plan.document.stages.map(stage=>({key:stage.key,name:stage.name}))
    plan.document.shippingDate=undefined
    for(const group of plan.document.groups) {
      const saved=own?.groups?.find(row=>groupKey(row)===groupKey(group))
      group.stageOverrides=saved ? plan.document.stages.flatMap(({key})=>{
        const dates=saved.stageOverrides?.find(stage=>stage.key===key) ?? own?.stages?.find(stage=>stage.key===key)
        return dates?.start || dates?.end ? [{key,start:dates.start,end:dates.end}] : []
      }) : []
      group.shippingOverride=saved ? saved.shippingOverride ?? own?.shippingDate : undefined
    }
    // 仅新增自动纳入。打开已有单据（包括已移出全部范围的单据）时按保存范围回读。
    if(plan.workRecord) scheduledKeys.value=(own?.groups || []).map(groupKey)
    else if(plan.status==='draft' && !plan.sourceProblem && permission('add')) {
      const available=new Set(scheduleScopeOptions(plan).filter(option=>!option.disabled).map(option=>option.value))
      scheduledKeys.value=plan.document.groups.filter(group=>!preferredPo || group.poNumber===preferredPo)
        .map(groupKey).filter(key=>available.has(key))
    }
  } else if(props.work==='outsourcing') {
    workVendor.value=own?.vendor || ''
    for(const group of plan.document.groups) {
      group.outsourcing=own?.groups?.find(row=>groupKey(row)===groupKey(group))?.outsourcing || []
    }
  }
}
function editableGroup(plan:Plan) { return plan.status==='draft' && !!plan.sourceGroups }
async function open(row:Pick<ListRow,'id'|'workId'>,section='source',preferredPo?:string) {
  busy.value=true
  try {
    const endpoint=props.work ? (row.workId?`${base}/work/${props.work}/${row.workId}`:`${base}/work/${props.work}/from-output/${row.id}`) : `${base}/${row.id}/${props.outputOnly?'output':'document'}`
    const plan=response<Plan>(await api.get(endpoint))
    if(props.work && !row.workId) {
      // 直接穿透和列表选用共同复核来源状态，排期沿用可纳入范围规则。
      if(plan.status!=='draft' || plan.sourceProblem) {
        message.warning(plan.sourceProblem || '该投产计划当前不可用于新增分项')
        return
      }
      if(preferredPo && !plan.document.groups.some(group=>group.poNumber===preferredPo)) {
        message.warning('所选 PO 不在当前投产计划范围，请返回工作台重新选择')
        if(!form.value) void load()
        return
      }
      if(props.work==='schedule' && !scheduleScopeOptions(plan).some(option=>!option.disabled)) {
        message.warning('该投产计划暂无可排期的 PO 或交付批次')
        return
      }
      if(props.work==='arrival') {
        // 调度快照带有合计到料信息。新单按同一投产范围重新核对 BOM，并从空批次开始。
        Object.assign(plan.document,{arrivalMode:undefined,materialDate:undefined,arrivals:[],
          materialArrivals:[],materialPlan:undefined,materialBasis:undefined})
      }
    }
    // 先清理上一单的勾选，再按已保存快照恢复未纳入规格。
    const sameSavedWork=!!row.workId && row.workId===currentWork.value?.id
    clearEditorSelection()
    applyPlan(plan,row.workId?undefined:preferredPo)
    if(!sameSavedWork) focusNewWorkPo(row.workId?undefined:preferredPo)
    createEntrySession.value=false
    if(props.work && !row.workId && route.name===pageRoute && route.query.planId===row.id)
      await router.replace({name:pageRoute})
    if(section==='schedule' && overview) { await nextTick(); goToSection('overview') }
    else if(section!=='source') { await nextTick(); goToSection(section) }
  }
  catch(error) { report(error) } finally { busy.value=false }
}
async function openOrderArrival(orderId:string,preferredPo?:string) {
  busy.value=true
  try {
    const plan=response<Plan>(await api.get(`${base}/work/arrival/for-order/${orderId}`))
    if(preferredPo && !plan.document.groups.some(group=>group.poNumber===preferredPo)) {
      message.warning('所选 PO 不在到料来源，请返回工作台重新选择')
      if(!form.value) void load()
      return
    }
    clearEditorSelection()
    applyPlan(plan)
    focusNewWorkPo(preferredPo)
    if(route.name===pageRoute && route.query.orderId===orderId) await router.replace({name:pageRoute})
  } catch(error) { report(error) } finally { busy.value=false }
}

function focusNewWorkPo(preferredPo?:string) {
  if(props.work==='arrival') {
    arrivalFocusPo.value=preferredPo
    arrivalEditorVersion.value++
  } else if(props.work==='outsourcing' && preferredPo) selectPo(preferredPo)
  else if(props.work==='schedule' && preferredPo && !scheduledKeys.value.length)
    message.warning('所选 PO 暂无可排期批次，请核对范围后再保存')
}

function goRelatedPlan() {
  const id=form.value?.id || form.value?.referencePlanId
  if(!id) return
  void router.push({name:props.outputOnly||props.work?'ProductionPlanManage':'OutputPlanManage',query:{planId:id}})
}
function openWork(work:ProductionWork,workId?:string) {
  const plan=form.value
  if(!plan?.id) return
  void router.push({name:PRODUCTION_WORK[work].route,query:workId?{workId}:{create:'1',planId:plan.id}})
}

function relatedWork(work:ProductionWork) {
  const plan=form.value
  const legacy=plan?.workDocuments?.[work]
  return plan?.workDocumentsByKind?.[work] ?? (legacy?[legacy]:[])
}

function canStartRelatedWork(work:ProductionWork) {
  if(!permission('add') || form.value?.status!=='draft') return false
  if(work==='schedule') return relatedWork(work).reduce((count,row)=>count+(row.targets?.length || 0),0)<groups.value.length
  return true
}

function startWork() {
  if(props.work==='arrival') chooseOrder()
  else chooseWorkSource()
}

function chooseWorkSource(link=false) {
  attachArrivalReference.value=link
  workSourceOpen.value=true
  workSourceKeyword.value=''
  void loadWorkSources(1)
}

// 补关联的候选项允许已有投产到料单，订单内查询仍由服务端分页。
async function loadWorkSources(page:number) {
  const request=++workSourceRequest
  workSourceLoading.value=true
  workSourceRows.value=[]
  workSourceError.value=''
  workSourcePage.value=page
  try {
    const result=response<{rows:ListRow[];total:number}>(await api.get(base,{params:{
      keyword:workSourceKeyword.value.trim(),availableFor:attachArrivalReference.value?undefined:props.work,
      sourceOrderId:props.work==='arrival'?form.value?.orderId:undefined,
      activeOnly:attachArrivalReference.value || undefined,page,size:10,
    }}))
    if(request!==workSourceRequest) return
    workSourceRows.value=result.rows
    workSourceTotal.value=result.total
  } catch(error) {
    if(request===workSourceRequest) {
      workSourceTotal.value=0
      const status=typeof error==='object' && error && 'response' in error ? (error as {response?:{status?:number}}).response?.status : undefined
      workSourceError.value=status===403 ? '没有查询投产计划的权限，请联系管理员' : '投产计划加载失败，请重试'
      report(error)
    }
  } finally {
    if(request===workSourceRequest) workSourceLoading.value=false
  }
}

async function selectWorkSource(row:ListRow) {
  workSourceOpen.value=false
  if(attachArrivalReference.value) await saveArrivalReference(row.id)
  else void router.replace({name:pageRoute,query:{planId:row.id}})
}

// 从公共选择器取回完整候选行，沿用原有的路由跳转或到料关联处理。
function confirmWorkSource(ids:string[], records:any[]) {
  const row=records.find(item=>item.id===ids[0])
  if(row) void selectWorkSource(row as ListRow)
}

async function saveArrivalReference(planId:string|null) {
  const record=currentWork.value
  if(!record || dirty.value || busy.value) return
  busy.value=true
  try {
    // 关联只更新引用，服务端保留原订单数量和已保存的批次分配。
    applyPlan(response(await api.put(`${base}/work/arrival/${record.id}/output-reference`,{
      workRevision:record.revision,planId,
    })))
    message.success(planId?'已关联投产计划':'已解除投产引用')
  } catch(error) { report(error) } finally { busy.value=false }
}

function openListRow(row:ListRow) {
  if(props.work && row.workId) void router.replace({name:pageRoute,query:{workId:row.workId}})
  else void open(row)
}

function savePayload(plan:Plan) {
  if(props.work==='schedule') return {revision:plan.revision,remark:scheduleRemark.value,stages:plan.document.stages,shippingDate:plan.document.shippingDate,
    groups:plan.document.groups.filter(group=>scheduledKeys.value.includes(groupKey(group)))
      .map(({poNumber,deliveryIndex,shippingOverride,stageOverrides})=>({poNumber,deliveryIndex,shippingOverride,stageOverrides}))}
  if(props.work==='outsourcing') return {revision:plan.revision,vendor:workVendor.value.trim(),
    groups:plan.document.groups.map(({poNumber,deliveryIndex,outsourcing})=>({poNumber,deliveryIndex,outsourcing}))}
  if(props.work==='arrival') {
    const doc=plan.document
    return doc.materialArrivals ? {revision:plan.revision,materialArrivals:doc.materialArrivals,materialBasis:doc.materialBasis}
      : {revision:plan.revision,arrivalMode:doc.arrivalMode,materialDate:doc.materialDate,arrivals:doc.arrivals}
  }
  if(!props.outputOnly) return payload(plan)
  // 投产入口只提交承接范围、交期快照和色码数量。调度信息从服务端快照继承。
  return {revision:plan.revision,
    demandBasis:plan.document.demandBasis,
    groups:payload(plan).groups.map(({poNumber,deliveryIndex,dueDate,lines})=>
    ({poNumber:plan.sourceType==='SELF_ORDER'?null:poNumber,deliveryIndex,dueDate,lines,scopeKey:plan.sourceType==='SELF_ORDER'?'self':undefined}))}
}
function payload(plan:Plan) {
  const doc=plan.document
  // 旧单沿用原保存口径，物料明细单由服务端根据明细识别，无需提交到料方式。
  const arrival=doc.materialArrivals
    ? {materialArrivals:doc.materialArrivals,materialBasis:doc.materialBasis}
    : {arrivalMode:doc.arrivalMode,materialDate:doc.materialDate,arrivals:doc.arrivals}
  return {
    revision:plan.revision, stages:doc.stages, shippingDate:doc.shippingDate, remark:doc.remark, ...arrival,
    planningMethod:doc.planningMethod||'quantity',
    estimatedSupplies:doc.planningMethod==='material'?doc.estimatedSupplies:undefined,
    groups:doc.groups.map(group=>({
      poNumber:group.poNumber,deliveryIndex:group.deliveryIndex,dueDate:group.dueDate,
      shippingOverride:group.shippingOverride,stageOverrides:group.stageOverrides,outsourcing:group.outsourcing,
      // 加裁有正负。保留承接为 0 但仍有调整量的明细，便于校验并提示修正。
      lines:group.lines.filter(line=>(line.committed||0)>0||(line.extra||0)!==0)
        .map(line=>({lineKey:line.lineKey,committed:line.committed||0,extra:line.extra||0})),
    })),
  }
}

let materialRequest=0
async function refreshMaterials(reload:boolean,initial=false) {
  const plan=form.value
  if(!plan?.orderId || !detailedArrival.value || !editable.value || materialLoading.value) return
  const scope=materialScope.value, review=materialReview.value
  const request=++materialRequest
  const workId=currentWork.value?.id
  materialLoading.value=true
  try {
    const materialArrivals=reload?[]:plan.document.materialArrivals
    const result=response<PlanMaterialPreview>(await (plan.orderBased
      ?api.post(`${base}/work/arrival/for-order/${plan.orderId}/preview`,{revision:plan.revision,materialArrivals,workId},{timeout:60_000})
      :api.post(`${base}/work/arrival/from-output/${plan.id}/preview`,{...payload(plan),materialArrivals},{params:{workId},timeout:60_000})))
    // 防止晚回的请求覆盖换单或试算期间修改的投产范围。
    if(request!==materialRequest || form.value!==plan || materialScope.value!==scope) return
    const cleanNewSheet=initial && !workId && !dirty.value
    const doc=plan.document
    if(reload && !doc.materialPlan && doc.arrivalMode==='unified' && doc.materialDate && !doc.materialArrivals?.length) {
      // 旧整单日期可作为每种物料的预计日期；分批旧单没有物料范围，不能自动分摊。
      const date=doc.materialDate
      doc.materialArrivals=result.rows.map(row=>({key:row.key,batches:materialBatchesForDate(row.needs,date)}))
    } else if(reload && doc.materialPlan && doc.materialArrivals?.length) {
      // 重新带出时，让新出现的色规继承该物料原先统一设置的工段。
      doc.materialArrivals=carryMaterialStages(doc.materialPlan.rows,result.rows,doc.materialArrivals)
    }
    plan.document.materialPlan=result
    plan.document.materialBasis=result.basis
    lastMaterialScope.value=scope
    // 重新带出请求没有提交到料安排，结果也没有核对已填的工段和批次。
    lastMaterialReview.value=reload && doc.materialArrivals?.some(row=>row.stageKey || row.batches.length)?'':review
    // 初次自动核对只带回算料依据。保持表单干净，避免把系统字段变化当成用户填写的批次。
    if(cleanNewSheet) savedPayload.value=JSON.stringify(savePayload(plan))
  } catch(error) { if(request===materialRequest) report(error) }
  finally { if(request===materialRequest) materialLoading.value=false }
}

/** 按当前承接和加裁试算用料；请求期间发生数量或来源变化时丢弃旧结果。 */
async function previewOutputMaterials() {
  const plan=form.value
  if(!props.outputOnly || !quantityEditable.value || !plan?.orderId || outputMaterialsLoading.value) return
  const scope=materialScope.value
  outputMaterialsOpen.value=true; outputMaterials.value=undefined; outputMaterialsError.value=''; outputMaterialsLoading.value=true
  try {
    const result=response<PlanMaterialPreview>(await api.post(`${base}/${plan.sourceType==='SELF_ORDER'?'from-self-order':'from-order'}/${plan.orderId}/materials`,payload(plan),{params:{planId:plan.id},timeout:60_000}))
    if(form.value!==plan || materialScope.value!==scope) { outputMaterialsError.value='投产范围或数量已变化，请重新试算。'; return }
    outputMaterials.value=result; outputMaterialsScope.value=scope
  } catch(error:any) {
    outputMaterialsError.value=error?.response?.data?.msg || error?.message || '读取本次投产用料失败'
  } finally { outputMaterialsLoading.value=false }
}

const demandTrialCurrent=computed(()=>{
  const plan=form.value
  return plan && demandTrialPlan.value===plan
    && demandTrialSignature.value===JSON.stringify([payload(plan),demandStrategy.value,plan.document.demandBasis,demandSharedMaterials.value])
    ? demandTrial.value : undefined
})
const suggestedProduction=computed(()=>demandTrialCurrent.value?.lines.reduce((sum,line)=>sum+line.production,0) || 0)
const demandSuggestionColumns=[
  {title:'客户 PO／批次',key:'source',width:145},
  {title:'款式／颜色尺码',dataIndex:'label',key:'label'},
  {title:'原投产目标',dataIndex:'targetQuantity',key:'targetQuantity',width:110},
  {title:'建议投产量',dataIndex:'production',key:'production',width:110},
]

function openDemandTrial() {
  demandShortfall.value='release'
  demandSharedMaterials.value=[]
  demandShareChoices.value=[]
  demandTrialOpen.value=true
  void calculateDemandTrial()
}

function closeDemandTrial() {
  demandTrialId++
  demandTrialOpen.value=false
  demandTrialLoading.value=false
  demandTrial.value=undefined
  demandTrialPlan.value=undefined
}

async function calculateDemandTrial() {
  const plan=form.value
  const basis=plan?.document.demandBasis
  if(!plan || !basis || !quantityEditable.value || !canReadDemand.value) return
  const request=++demandTrialId
  const planInput=payload(plan)
  const strategy=demandStrategy.value
  const sharedMaterialKeys=[...demandSharedMaterials.value]
  demandTrial.value=undefined
  demandTrialError.value=''
  demandTrialLoading.value=true
  try {
    const data=response<DemandCapacity>(await api.post(`${base}/from-order/${plan.orderId}/demand-capacity`,
      {demandBasis:basis,plan:planInput,strategy,sharedMaterialKeys},{params:{planId:plan.id},timeout:60_000}))
    if(request!==demandTrialId || form.value!==plan) return
    demandTrialPlan.value=plan
    demandTrialSignature.value=JSON.stringify([planInput,strategy,basis,sharedMaterialKeys])
    demandShareChoices.value=(data.shareOptions||[]).map(option=>({
      value:option.key,label:[option.label,'PO '+option.pos.join('、')].join(' · '),
    }))
    demandTrial.value=data
  } catch(error) {
    if(request===demandTrialId)
      demandTrialError.value=error instanceof Error?error.message:'投产试算失败'
  } finally {
    if(request===demandTrialId) demandTrialLoading.value=false
  }
}

/** 经办人应用前再次核对输入，试算本身只读。释放差额则留下后续可承接的订单数量。 */
function applyDemandTrial() {
  const plan=form.value, trial=demandTrialCurrent.value
  if(!plan || !trial || !suggestedProduction.value || !quantityEditable.value) return
  const suggestions=new Map(trial.lines.map(line=>[JSON.stringify([groupKey(line.target),line.lineKey]),line]))
  for(const group of groups.value) {
    for(const line of group.lines) {
      const suggestion=suggestions.get(JSON.stringify([groupKey(group),line.lineKey]))
      if(!suggestion) continue
      if(demandShortfall.value==='release' && suggestion.production<suggestion.targetQuantity)
        line.committed=Math.min(line.committed||0,suggestion.production)
      line.extra=suggestion.production-(line.committed||0)
    }
  }
  if(demandShortfall.value==='release')
    plan.document.groups=groups.value.filter(group=>committed(group)>0)
  plan.document.demandBasis=trial.demandBasis
  demandTrialApplied.value=true
  closeDemandTrial()
  message.success('建议投产量已应用到草稿')
}
watch([form,detailedArrival],() => {
  if(!showWork('arrival')) return
  if(detailedArrival.value && !form.value?.document.materialPlan) void refreshMaterials(true,true)
  // 旧草稿的物料快照没有单位选项，打开编辑时从现有到料试算接口补齐。
  else if(detailedArrival.value && !form.value?.document.materialPlan?.units) void refreshMaterials(false)
})

const schedulePreviewOpen=ref(false)
const schedulePreview=ref<any[]>([])
const schedulePreviewLoading=ref(false)
async function previewSchedule() {
  const plan=form.value
  if(!plan?.id || schedulePreviewLoading.value) return
  schedulePreviewLoading.value=true
  try {
    const record=currentWork.value
    const endpoint=record?`${base}/work/schedule/${record.id}/preview`:`${base}/work/schedule/from-output/${plan.id}/preview`
    const result=response<{groups:any[]}>(await api.post(endpoint,{input:savePayload(plan),workRevision:record?.revision}))
    schedulePreview.value=result.groups || []
    schedulePreviewOpen.value=true
  } catch(error) { report(error) } finally { schedulePreviewLoading.value=false }
}
async function save() {
  const plan=form.value
  if(!plan?.orderId || busy.value || !editable.value) return
  if(props.outputOnly && plan.document.demandBasis && !plan.id && !demandTrialApplied.value) {
    message.warning('请先核对并应用需求单试算结果')
    return
  }
  // 快捷保存会在输入框失焦前触发，先提交当前承接输入，校验失败时停止保存。
  const active=document.activeElement
  if(props.outputOnly && active instanceof HTMLInputElement && active.classList.contains('production-commitment-input')) {
    const key=active.closest<HTMLTableRowElement>('tr')?.dataset.lineKey
    const line=activeGroup.value?.lines.find(item=>item.lineKey===key)
    if(line && !applyLineCommitment(line,active)) return
  }
  if(props.work==='schedule' && !currentWork.value && !scheduledKeys.value.length) { message.warning('请至少保留一个 PO 或交付批次'); return }
  if(props.work==='outsourcing' && (!workVendor.value.trim() || (!currentWork.value && !groups.value.some(group=>group.outsourcing.length)))) {
    message.warning('请填写外协厂家和至少一行外协安排'); return
  }
  if(plan.document.groups.some(group=>!group.lines.some(line=>(line.committed||0)>0))) {
    message.warning('请移出无承接量的 PO／批次，或补齐本次承接数量')
    return
  }
  if(showWork('arrival') && detailedArrival.value && (!plan.document.materialBasis || materialStale.value)) {
    message.warning(plan.orderBased?'请先从 BOM 带出当前订单用料':'请先从 BOM 带出当前投产范围的物料')
    return
  }
  // 用户可在填写负加裁后再改承接量，保存前应重新核对当下的投产数量。
  for(const group of plan.document.groups) {
    const invalid=group.lines.find(line=>productionQuantity(line)<0 || productionQuantity(line)>PLAN_LINE_QUANTITY_LIMIT)
    if(invalid) {
      message.error(`${groupLabel(group)} · ${lineTitle(invalid)} 的投产量须在 0 到 1000 万之间，请核对承接量和加裁量`)
      return
    }
  }
  busy.value=true
  try {
    const input=savePayload(plan)
    if(plan.orderBased) {
      const record=currentWork.value
      const body={...input,workId:record?.id,workRevision:record?.revision}
      // 保存会在来源锁内重算 BOM，使用与到料试算相同的等待时间。
      const result=record ? await api.put(`${base}/work/arrival/${record.id}/order-arrival`,body,{timeout:60_000})
        : await api.post(`${base}/work/arrival/from-customer-order/${plan.orderId}`,body,{timeout:60_000})
      applyPlan(response(result))
      await replaceWithWorkRoute()
      message.success('到料计划已保存')
    } else if(props.work && plan.id) {
      const record=currentWork.value
      const body={input,workRevision:record?.revision,vendor:props.work==='outsourcing'?workVendor.value.trim():undefined}
      const result=record ? await api.put(`${base}/work/${props.work}/${record.id}`,body)
        : await api.post(`${base}/work/${props.work}/from-output/${plan.id}`,body)
      applyPlan(response(result))
      await replaceWithWorkRoute()
      message.success(`${pageTitle}已保存`)
    } else {
      const result=plan.id?await api.put(`${base}/${plan.id}/output`,input)
        :await api.post(`${base}/${plan.sourceType==='SELF_ORDER'?'from-self-order':'from-order'}/${plan.orderId}/output`,input)
      applyPlan(response(result))
      message.success(`${pageTitle}草稿已保存`)
    }
    savedDocumentId=props.work ? currentWork.value?.id : form.value?.id
  } catch(error) { report(error) } finally { busy.value=false }
}

async function replaceWithWorkRoute() {
  const id=currentWork.value?.id
  if(id && route.name===pageRoute && route.query.workId!==id) await router.replace({name:pageRoute,query:{workId:id}})
}

function saveNewPlanFromKeyboard() {
  if(groups.value.length) return save()
  message.warning('请先选择订单并纳入客户 PO')
}

/** 投产当前 PO／批次录完后进入下一批，最后一批才保存草稿。 */
async function nextOutputEntryGroup() {
  const current=activeGroup.value
  const index=current ? groups.value.findIndex(group=>groupKey(group)===groupKey(current)) : -1
  const next=groups.value[index+1]
  if(next && index>=0) {
    selectBatch(groupKey(next))
    await nextTick()
    await focusFirstFormEntry(quantityTable.value)
  } else await saveNewPlanFromKeyboard()
}

async function transition(action:'confirm'|'cancel') {
  const plan=form.value
  if(!plan?.id||busy.value) return
  busy.value=true
  try {
    if(props.outputOnly && action==='confirm') {
      const updated=response<Plan>(await api.post(`${base}/${plan.id}/output/confirm`,{revision:plan.revision}))
      applyPlan(updated)
      message.success('投产计划审核通过')
      return
    }
    response(await api.post(`${base}/${plan.id}/${action}`,{revision:plan.revision,reason:action==='cancel'?cancelReason.value.trim():undefined}))
    const updated=response<Plan>(await api.get(`${base}/${plan.id}/${props.outputOnly?"output":"document"}`))
    applyPlan(updated); cancelOpen.value=false
    message.success(action==='confirm'?'生产计划已确认':'生产计划已取消')
  } catch(error) { report(error) } finally { busy.value=false }
}

function effectiveStage(group:Group,stage:Stage) { return group.stageOverrides.find(item=>item.key===stage.key)||stage }
function scheduleDateSpan({start,end}:StageDates) {
  if(!start && !end) return '待排期'
  if(start===end) return start
  return `${start || '待定'} ～ ${end || '待定'}`
}
function editableScheduleGroup(key:string) {
  return editable.value && !busy.value ? scheduledGroups.value.find(group=>groupKey(group)===key) : undefined
}
function setScheduleStageDate(key:string,stageKey:string,field:'start'|'end',value?:string) {
  const group=editableScheduleGroup(key), stage=stages.value.find(row=>row.key===stageKey)
  if(!group || !stage) return
  const {start,end}=effectiveStage(group,stage)
  const dates={key:stageKey,start,end,[field]:value}
  group.stageOverrides=group.stageOverrides.filter(row=>row.key!==stageKey)
  if(dates.start || dates.end) group.stageOverrides.push(dates)
}
function setScheduleShippingDate(key:string,date?:string) {
  const group=editableScheduleGroup(key)
  if(group) group.shippingOverride=date
}
function applyScheduleDates(update:ScheduleUpdate) {
  const group=editableScheduleGroup(update.key)
  if(!group) return
  group.stageOverrides=update.stages.filter(dates=>dates.start || dates.end)
  group.shippingOverride=update.shippingDate
}
function copyScheduleDates(sourceKey:string,targets:string[]) {
  const source=editableScheduleGroup(sourceKey)
  if(!source?.dueDate) return
  const dates=stages.value.map(stage=>effectiveStage(source,stage)).filter(row=>row.start || row.end)
  if(!source.shippingOverride && !dates.length) return
  // 按弹窗确认的范围复制整套日期，包含暂未填写的字段；每个目标保留自己的排期数据。
  for(const key of targets) {
    const target=editableScheduleGroup(key)
    if(!target || key===sourceKey || target.dueDate!==source.dueDate) continue
    target.stageOverrides=dates.map(({key,start,end})=>({key,start,end}))
    target.shippingOverride=source.shippingOverride
  }
}
function scheduleSource(group:Group):ScheduleSource {
  const doc=form.value!.document
  const validPlan=doc.materialPlan && !materialStale.value ? doc.materialPlan : undefined
  const material=detailedArrival.value && validPlan ? scheduledMaterials(validPlan,doc.materialArrivals||[],group) : []
  const legacyReady=!detailedArrival.value ? readyDate(group) : undefined
  const arrivalIssues=(validPlan?.issues || []).filter(issue=>groupKey(issue.target)===groupKey(group)).map(issue=>issue.message)
  const unmapped=material.filter(row=>!stages.value.some(stage=>stage.key===row.stageKey))
  if(unmapped.length) arrivalIssues.push(`有 ${unmapped.length} 项物料待指定使用工段，请到到料计划核对。`)
  return {
    key:groupKey(group),poNumber:group.poNumber,label:groupLabel(group),quantity:group.lines.reduce((sum,line)=>sum+productionQuantity(line),0),
    dueDate:group.dueDate,shippingDate:shippingDate(group),
    stages:stages.value.map((stage,index)=>{
      const rows=material.filter(row=>row.stageKey===stage.key)
      // 取该工段全部物料中最晚的预计齐料日；有未安排的需求，先显示待安排提示。
      const waitingMaterials=[...new Set(rows.filter(row=>!row.readyDate).map(row=>row.name))]
      const limiting=rows.filter(row=>row.readyDate).sort((a,b)=>a.readyDate!.localeCompare(b.readyDate!)).at(-1)
      return {name:stage.name,...effectiveStage(group,stage),waitingMaterials,
        readyDate:waitingMaterials.length ? undefined : limiting?.readyDate || (index===0 ? legacyReady : undefined),
        limitingMaterial:limiting?.name}
    }),
    arrivalIssues,arrivalPending:detailedArrival.value ? !validPlan : !legacyReady,
    outsourcingRisk:hasOutsourcingRisk(group,shippingDate(group)),
  }
}
function readyDate(group:Group) {
  const doc=form.value?.document
  if(!doc) return undefined
  if(detailedArrival.value) return reviewCurrent.value?materialSchedule(group)?.ready:undefined
  if(doc.arrivalMode==='unified') return doc.materialDate
  const dates=doc.arrivals.filter(arrival=>arrival.targets.some(row=>groupKey(row)===groupKey(group))).map(row=>row.date)
  return dates.length && dates.every(Boolean)?dates.filter(Boolean).sort().at(-1):undefined
}
function materialSchedule(group:Group) {
  return form.value?.document.materialPlan?.schedules.find(row=>groupKey(row.target)===groupKey(group))
}
function shippingDate(group:Group) { return group.shippingOverride||form.value?.document.shippingDate }
// 预计回厂超出发货窗口，或与下一工段的开工日期冲突时提醒排期员。
function hasOutsourcingRisk(group:Group,shipping?:string) {
  return group.outsourcing.some(row=>{
    const date=row.returnDate
    if(!date) return false
    if((shipping && date>shipping) || (group.dueDate && date>group.dueDate)) return true
    if(row.scope==='route') return false
    const index=stages.value.findIndex(stage=>stage.key===row.stageKey)
    const start=index>=0 && stages.value.slice(index+1).map(stage=>effectiveStage(group,stage).start).find(Boolean)
    return !!start && date>start
  })
}
function groupRisk(group:Group) {
  const ready=readyDate(group), shipping=shippingDate(group)
  if(!detailedArrival.value && ready && stages.value.some(stage=>{
    const start=effectiveStage(group,stage).start
    return !!start && start<ready
  })) return '齐料晚于开工'
  if(hasOutsourcingRisk(group,shipping)) return '外协回厂风险'
  if(shipping && group.dueDate && shipping>group.dueDate) return '预计迟交'
  return ''
}
function confirm() {
  if(props.outputOnly) {
    Modal.confirm({title:'审核投产计划？',content:form.value?.sourceType==='SELF_ORDER'?'审核通过后锁定本单的承接范围和规格投产量。':'审核通过后锁定本单的承接范围和色码投产量。可继续在生产计划单安排到料、排期和外协。',
      okText:'审核通过',cancelText:'返回',onOk:()=>transition('confirm')})
    return
  }
  const late=groups.value.filter(row=>{ const ship=shippingDate(row); return !!ship&&!!row.dueDate&&ship>row.dueDate })
  Modal.confirm({title:'确认生产计划？',content:late.length?`${late.length} 项预计晚于客户交期，请核对。确认后计划内容锁定。`:'确认后计划内容锁定。',
    okText:'确认计划',cancelText:'返回',onOk:()=>transition('confirm')})
}
function close() {
  const back=()=>{
    // 子单据列表按各自的工作单 ID 定位，投产列表按投产单 ID 定位。
    const activeId=props.work ? currentWork.value?.id : form.value?.id
    returnHighlightId=savedDocumentId===activeId ? savedDocumentId : undefined
    savedDocumentId=undefined
    createEntrySession.value=false
    form.value=undefined
    clearEditorSelection()
    if(route.query.planId || route.query.workId || route.query.orderId || route.query.create) void router.replace({name:pageRoute})
    else void load()
  }
  if(dirty.value) Modal.confirm({title:'放弃本次未保存的编辑？',okText:'放弃并返回',cancelText:'继续编辑',onOk:back})
  else back()
}
function setArrivalTargets(arrival:Arrival,keys:string[]) {
  arrival.targets=groups.value.filter(group=>keys.includes(groupKey(group)))
    .map(({poNumber,deliveryIndex})=>({poNumber,deliveryIndex}))
}
function useMaterialArrivals() {
  const doc=form.value?.document
  if(!doc) return
  const apply=()=>{doc.materialArrivals=[]}
  if(doc.arrivalMode==='split' && doc.arrivals.length) Modal.confirm({title:'改用物料到料明细？',content:'原批次只记录 PO 和日期。改用物料明细后，请按原到料安排填写各物料的日期和分配量。',
    okText:'按物料安排',cancelText:'返回',onOk:apply})
  else apply()
}
function goToSection(key:string) {
  activeSection.value=key
  document.getElementById(`production-plan-${key}`)?.scrollIntoView({behavior:'smooth',block:'start'})
}
// 工作台穿透与列表选择共用编辑入口。按分项 ID 回读旧单，按来源 ID 准备新单。
function documentId(value:unknown): value is string {
  return typeof value==='string' && /^\d+$/.test(value)
}
watch(()=>route.name===pageRoute?[route.query.planId,route.query.create,route.query.workId,route.query.orderId,route.query.sourceType,route.query.poNumber]:undefined,selection=>{
  if(!selection) return
  // 从 BOM 标签返回沿用本页缓存的投产草稿，不重新执行创建或覆盖未保存的数量。
  if(returningFromOutputBom){returningFromOutputBom=false;return}
  const [id,create,workId,orderId,sourceType,poNumber]=selection
  const preferredPo=typeof poNumber==='string' && poNumber?poNumber:undefined
  const validOrder=props.work==='arrival' && documentId(orderId)
  const validWork=!!props.work && documentId(workId)
  const newOutput=props.outputOnly && create==='1' && !documentId(id)
  if(!documentId(id) && !validWork && !validOrder && !newOutput) {
    if(!form.value) void load()
    return
  }
  if(validWork && workId===currentWork.value?.id && (busy.value || dirty.value)) return
  if(!props.work && dirty.value && documentId(id) && id===form.value?.id) return
  if((newOutput || props.work && !validWork) && !permission('add')) {
    message.warning(`没有新增${pageTitle}的权限`)
    if(!form.value) void load()
    return
  }
  const continueToPlan=async()=>{
    if(validWork) await open({id:'',workId})
    else if(documentId(id)) await open({id},'source',preferredPo)
    else if(validOrder) await openOrderArrival(orderId,preferredPo)
    else if(newOutput) {
      newPlan()
      outputSourceType.value=sourceType==='SELF_ORDER'?'self':'order'
      await router.replace({name:pageRoute})
      if(documentId(orderId) && (sourceType===undefined || sourceType==='CUSTOMER_ORDER' || sourceType==='SELF_ORDER'))
        await selectOrder({orderId},preferredPo)
    }
  }
  if(dirty.value) Modal.confirm({title:'放弃本次未保存的编辑？',okText:'放弃并继续',cancelText:'继续编辑',
    onOk:continueToPlan,onCancel:()=>router.replace({name:pageRoute,
      query:currentWork.value?{workId:currentWork.value.id}:!props.work && form.value?.id?{planId:form.value.id}:{}})})
  else void continueToPlan()
},{immediate:true})
</script>

<template>
  <StandardListLayout v-if="!form">
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear placeholder="单号、订单号、PO 或客户" @press-enter="query" /></label>
      <label class="zy-filter-field"><span>{{ work?'来源状态':'状态' }}</span><a-select v-model:value="status" :options="statusOptions" allow-clear placeholder="全部状态" style="width:132px" /></label>
    </template>
    <FoundationTable ref="listTable" page-toolbar :storage-key="work?'production_work_'+work:outputOnly?'production_output_plan':'production_plan'" :columns="columns" :rows="tableRows" :loading="loading || busy" :server-total="total"
      :server-page="page" :server-page-size="size" :server-sort="{key:'dueDate',order:sortOrder}" :action-width="126" @page-change="changePage" @sort-change="changeSort">
      <template #actions>
        <a-button v-if="!work && permission('add')" type="primary" @click="newPlan"><template #icon><PlusOutlined /></template>新增</a-button>
        <a-button v-if="work && permission('add')" type="primary" @click="startWork"><template #icon><PlusOutlined /></template>新增</a-button>
        <a-button type="primary" :loading="loading" @click="query"><template #icon><SearchOutlined /></template>查询</a-button>
        <a-button @click="reset">重置</a-button>
      </template>
      <template #cell="{column,row}">
        <a v-if="column.key==='planNo' || column.key==='workNo' || (outputOnly && column.key==='outputNo')" @click="openListRow(row)">{{ row[column.key] }}</a>
        <RouterLink v-else-if="column.key==='outputNo' && row.outputNo" :to="{name:'OutputPlanManage',query:{planId:row.planId ?? row.id}}">{{ row.outputNo }}</RouterLink>
        <template v-else-if="column.key==='orderNo'">
          <!-- 穿透沿用客户订单查看权限和订单详情路由，按来源 ID 定位单据。 -->
          <RouterLink v-if="row.orderId && row.orderNo && can('order:customer-order:list')"
            :to="{name:'CustomerOrderManage',query:{orderId:row.orderId}}">{{ row.orderNo }}</RouterLink>
          <span v-else>{{ row.sourceType==='SELF_ORDER' ? '自主 · ' : '' }}{{ row.orderNo || '—' }}</span>
        </template>
        <a-tag v-else-if="column.key==='status'" :color="displayStatus(row)==='confirmed'?'green':row.status==='draft'?'orange':undefined">{{ labels[displayStatus(row)] }}</a-tag>
        <span v-else-if="column.key==='workSavedAt'">{{ formatTime(row.workSavedAt) }}</span>
        <a-popover v-else-if="['poNumber','batch','dueDate'].includes(column.key)" title="交付来源明细" :trigger="['hover','focus','click']">
          <template #content><div class="source-popover"><table>
            <thead><tr><th>{{ row.sourceType==='SELF_ORDER' ? '来源' : '客户 PO' }}</th><th>{{ row.sourceType==='SELF_ORDER' ? '范围' : '交付批次' }}</th><th>{{ row.sourceType==='SELF_ORDER' ? '目标日期' : '客户交期' }}</th><th>承接量</th><th>投产量</th></tr></thead>
            <tbody><tr v-for="group in row.sourceSummary" :key="groupKey(group)">
              <td>{{ group.scopeKey==='self' ? '自主订单' : group.poNumber }}</td><td>{{ group.scopeKey==='self' ? '—' : batchLabel(group) }}</td><td>{{ group.dueDate || '未设交期' }}</td>
              <td>{{ group.committedTotal ?? '—' }}</td><td>{{ group.productionTotal ?? '—' }}</td>
            </tr></tbody>
          </table></div></template>
          <button type="button" class="summary-trigger">{{ summaryText(row.sourceSummary,column.key) }}</button>
        </a-popover>
        <span v-else-if="column.key==='productionDates'">{{ stageSummary(row.sourceSummary) }}</span>
        <span v-else-if="stageFields[column.key]">{{ stageSummary(row.sourceSummary,stageFields[column.key]) }}</span>
        <span v-else-if="column.key==='materialDate' || column.key==='shippingDate'">{{ dateSpan(row.sourceSummary.map((group:Summary)=>column.key==='materialDate'?group.materialDate:group.shippingDate)) }}</span>
        <a-tooltip v-else-if="column.key==='risk' && lateSources(row.sourceSummary).length" :title="lateSources(row.sourceSummary).map(groupLabel).join('、')">
          <button type="button" class="summary-trigger" @click="open(row,'schedule')"><a-tag color="orange">{{ lateSources(row.sourceSummary).length }} 项迟交风险</a-tag></button>
        </a-tooltip>
        <span v-else-if="column.key==='risk'">—</span>
        <span v-else-if="column.key==='extraTotal'">{{ row.productionTotal - row.committedTotal }}</span>
        <span v-else-if="timeFields.has(column.key)">{{ formatTime(row[column.key]) }}</span>
        <span v-else>{{ row[column.key] || (column.numeric ? 0 : '—') }}</span>
      </template>
      <template #action="{row}">
        <a-space :size="6">
          <a-button size="small" :type="!overview && canEditRow(row)?'primary':'default'" @click="openListRow(row)">
            {{ !overview && canEditRow(row)?'编辑':'查看' }}
          </a-button>
          <a-button v-if="canDeletePlan(row)" size="small" danger @click="deletePlan(row)">删除</a-button>
        </a-space>
      </template>
    </FoundationTable>
  </StandardListLayout>

  <section v-else class="plan-editor" :class="{'output-editor':outputOnly || schedulePage, 'schedule-page':schedulePage}">
    <header class="plan-toolbar" :class="{'output-toolbar':outputOnly || schedulePage}">
      <a-space wrap><a-button v-if="!outputOnly && !schedulePage" @click="close">返回列表</a-button><strong>{{ work ? currentWork?.workNo || '新增'+pageTitle : (outputOnly?form.outputNo:form.planNo) || '新增'+pageTitle }}</strong>
        <a-tag v-if="!work" :color="displayStatus(form)==='confirmed'?'green':form.status==='draft'?'orange':undefined">{{ labels[displayStatus(form)] }}</a-tag>
        <a-tag v-else-if="form.status==='cancelled'">来源已取消</a-tag>
        <a-tag v-else-if="!currentWork" color="orange">待保存</a-tag>
        <a-tag v-if="!outputOnly && form.outputConfirmedAt && form.status==='draft'" color="green">投产已审核</a-tag>
      </a-space>
      <StandardFormKeyboardHint v-if="outputOnly && createEntrySession && editable && quantityEditable" action="保存草稿" />
      <a-space v-if="!outputOnly && !schedulePage" wrap>
        <a-button v-if="form.sourceType!=='SELF_ORDER' && (form.id || form.referencePlanId)" :disabled="dirty || busy" @click="goRelatedPlan">{{ outputOnly || work ? '打开生产计划单':'打开投产计划' }}</a-button>
        <a-button v-if="outputOnly && form.id && can('order:material-demand-plan:add') && can('order:material-demand-plan:list')"
          :disabled="dirty || busy" @click="router.push({name:'MaterialDemandPlanManage',query:{openOutput:form.id,sourceOrderId:form.orderId}})">物料需求计划</a-button>
        <a-button v-if="editable && (!outputOnly || quantityEditable)" :type="work || !form.id?'primary':'default'"
          :disabled="!groups.length || (!!work && ((!!currentWork && !dirty) || materialLoading))" :loading="busy" @click="save">{{ work ? '保存'+pageTitle : '保存草稿' }}</a-button>
        <a-button v-if="!work && form.id && form.status==='draft' && !form.sourceProblem && permission('confirm') && (!outputOnly || !form.outputConfirmedAt)"
          type="primary" :disabled="dirty || busy" @click="confirm">{{ outputOnly?'审核':'确认计划' }}</a-button>
        <a-button v-if="!work && form.id && form.status!=='cancelled' && permission('cancel')" danger :disabled="busy" @click="cancelReason=''; cancelOpen=true">取消计划</a-button>
      </a-space>
    </header>
    <div class="plan-layout" :class="{'output-layout':outputOnly || work, 'standalone-output':outputOnly, 'standalone-schedule':schedulePage}"
      v-business-form-keyboard="{ enabled: createEntrySession && !work && editable && (!outputOnly || quantityEditable) && !busy, submit: saveNewPlanFromKeyboard, onEnd: nextOutputEntryGroup }">
      <EditorSectionNav v-if="overview" eyebrow="生产" :title="pageTitle" description="按订单安排投产、到料与工段。"
        :sections="sections" :active="activeSection" @select="goToSection" />
      <div v-if="outputOnly" class="output-source-pin">
      <!-- 投产单只引用一张来源单据；物料需求对应的客户订单作为只读关联展示。 -->
        <section id="production-plan-source" class="output-source">
          <div class="output-source-heading">
            <h2>引用单据</h2>
          </div>
          <div class="output-source-fields">
            <div class="output-source-order">
              <div class="output-source-caption">
                <span class="output-source-label">来源单据</span>
                <RouterLink v-if="form.sourceType!=='SELF_ORDER' && form.orderId && can('order:customer-order:list') && (!form.id || form.document.demandBasis)"
                  :to="{name:'CustomerOrderManage',query:{orderId:form.orderId}}" :title="form.orderNo">
                  {{ form.document.demandBasis ? '来源订单 '+form.orderNo : '查看订单' }}
                </RouterLink>
                <span v-else-if="form.document.demandBasis && form.orderNo" class="output-source-related" :title="form.orderNo">来源订单 {{ form.orderNo }}</span>
              </div>
              <ReferenceSelectField v-if="quantityEditable && !form.id" label="来源单据" placeholder="请选择一张来源单据"
                :items="outputReference ? [outputReference] : []" :disabled="busy" :clearable="false" field-clickable @choose="chooseOutputSource" />
              <div v-else class="output-source-readonly ant-input">
                <RouterLink v-if="canReadDemand && form.document.demandBasis"
                  :to="{name:'MaterialDemandPlanManage',query:{planId:form.document.demandBasis.id}}">{{ outputReference?.name }}</RouterLink>
                <RouterLink v-else-if="form.sourceType!=='SELF_ORDER' && !form.document.demandBasis && form.orderId && can('order:customer-order:list')"
                  :to="{name:'CustomerOrderManage',query:{orderId:form.orderId}}">{{ outputReference?.name }}</RouterLink>
                <span v-else>{{ outputReference?.name || '—' }}</span>
              </div>
            </div>
            <div><span class="output-source-label">{{ form.sourceType==='SELF_ORDER' ? '公司' : '客户' }}</span><a-input :value="form.customerName || ''" readonly placeholder="选择订单后带出" /></div>
            <div><span class="output-source-label">订单默认供料</span><a-input :value="form.supply ? materialSupplyLabels[form.supply] : ''" readonly placeholder="选择订单后带出" /></div>
            <div v-if="form.sourceType==='SELF_ORDER'"><span class="output-source-label">生产批次</span><a-input :value="form.batch || '—'" readonly /></div>
            <div><span class="output-source-label">{{ form.sourceType==='SELF_ORDER' ? '目标日期' : '客户交期' }}</span><a-input :value="form.orderId ? dateSpan(groups.map(group=>group.dueDate)) : ''" readonly placeholder="选择订单后带出" /></div>
            <div class="output-source-total"><span class="output-source-label">整单承接</span><a-input :value="form.orderId ? committedTotal : ''" readonly placeholder="—" /></div>
            <div class="output-source-total"><span class="output-source-label">整单加裁</span><a-input :value="form.orderId ? extraTotal : ''" readonly placeholder="—" /></div>
            <div class="output-source-total"><span class="output-source-label">整单投产</span><a-input :value="form.orderId ? committedTotal+extraTotal : ''" readonly placeholder="—" /></div>
          </div>
        </section>
      </div>
      <div v-else-if="schedulePage" class="output-source-pin">
        <section id="production-plan-source" class="output-source">
          <div class="output-source-heading"><h2>引用单据</h2></div>
          <div class="output-source-fields">
            <div class="output-source-order"><span class="output-source-label">客户订单</span><div class="output-source-readonly ant-input">
              <RouterLink v-if="form.sourceType!=='SELF_ORDER' && form.orderId && can('order:customer-order:list')" :to="{name:'CustomerOrderManage',query:{orderId:form.orderId}}">{{ form.orderNo }}</RouterLink><span v-else>{{ form.orderNo || '—' }}</span>
            </div></div>
            <div class="output-source-order"><span class="output-source-label">关联投产计划</span><div class="output-source-readonly ant-input">
              <RouterLink v-if="form.outputNo" :to="{name:'OutputPlanManage',query:{planId:form.id}}">{{ form.outputNo }}</RouterLink><span v-else>—</span>
            </div></div>
            <div><span class="output-source-label">{{ form.sourceType==='SELF_ORDER' ? '公司' : '客户' }}</span><a-input :value="form.customerName || '—'" readonly /></div>
            <div><span class="output-source-label">订单默认供料</span><a-input :value="form.supply ? materialSupplyLabels[form.supply] : '—'" readonly /></div>
            <div><span class="output-source-label">排期范围</span><a-select v-if="editable" :id="scheduleScopeId" v-model:value="scheduledKeys" mode="multiple" :options="scheduleOptions" :max-tag-count="2" :disabled="busy" placeholder="重新纳入 PO 或批次" /><a-input v-else :value="scheduledKeys.length + ' 个 PO / 批次'" readonly /></div>
            <div><span class="output-source-label">备注</span><a-input v-model:value="scheduleRemark" :readonly="!editable" :disabled="busy" :maxlength="500" placeholder="填写排期备注（选填）" /></div>
          </div>
        </section>
      </div>
      <div class="plan-content">
        <StandardFormKeyboardHint v-if="createEntrySession && !work && editable && !outputOnly" action="保存草稿" />
        <a-alert v-if="form.sourceProblem || form.cancelReason" :type="form.sourceProblem?'warning':'info'" show-icon :message="form.sourceProblem||form.cancelReason" />
        <ProductionScheduleEditor v-if="schedulePage" v-model:scope="scheduledKeys" :groups="scheduleEditorGroups"
          :options="scheduleOptions" :editable="editable" :busy="busy"
          @stage-date="setScheduleStageDate" @shipping-date="setScheduleShippingDate"
          @apply-dates="applyScheduleDates" @copy-dates="copyScheduleDates" />
        <section v-if="overview && form.id" id="production-plan-overview" class="plan-section">
          <div class="section-heading">
            <h2>调度概览</h2>
            <a-space wrap>
              <span>预计齐料 {{ planReady || '待核对' }}</span>
              <span>预计可发货 {{ dateSpan(groups.map(shippingDate)) }}</span>
              <a-tag v-if="groups.some(group=>groupRisk(group))" color="orange">{{ groups.filter(group=>groupRisk(group)).length }} 项交付或工段风险</a-tag>
            </a-space>
          </div>
          <div class="work-links">
            <ProductionDemandReference v-if="can('order:material-demand-plan:list')" :plan-id="form.id" :order-id="form.orderId"
              :cancelled="form.status==='cancelled'" @revision-change="form.revision=$event" />
            <div v-for="[key,item] in works" :key="key" class="work-link">
              <div class="work-link-heading">
                <strong>{{ item.title }} · {{ relatedWork(key).length }} 张</strong>
                <a-button v-if="canStartRelatedWork(key)"
                  size="small" :disabled="busy" @click="openWork(key)">新增</a-button>
              </div>
              <div v-for="record in relatedWork(key)" :key="record.id" class="work-link-row">
                <div><strong>{{ record.workNo }}</strong>
                  <span v-if="record.orderBased">订单口径</span>
                  <span v-if="record.vendor">{{ record.vendor }}</span>
                  <span v-if="record.targets?.length">{{ record.targets.map(groupLabel).join('、') }}</span>
                  <span v-else>暂无安排范围</span>
                </div>
                <a-button size="small" :disabled="busy" @click="openWork(key,record.id)">打开</a-button>
              </div>
              <span v-if="!relatedWork(key).length">待建单</span>
            </div>
          </div>
          <div v-if="scheduleOverview.length" class="table-scroll overview-schedule">
            <h3>PO / 批次排期</h3>
            <table>
              <thead><tr><th>PO / 批次</th><th>客户交期</th><th v-for="stage in stages" :key="stage.key">{{ stage.name }}</th>
                <th>预计可发货日</th><th>排期单</th></tr></thead>
              <tbody><tr v-for="{group,record} in scheduleOverview" :key="groupKey(group)">
                <td>{{ groupLabel(group) }}</td><td>{{ group.dueDate || '—' }}</td>
                <td v-for="stage in stages" :key="stage.key">{{ scheduleDateSpan(effectiveStage(group,stage)) }}</td>
                <td>{{ shippingDate(group) || '—' }}</td>
                <td><a-button size="small" type="link" @click="openWork('schedule',record.id)">{{ record.workNo }}</a-button></td>
              </tr></tbody>
            </table>
          </div>
        </section>
        <section v-if="!outputOnly && !schedulePage" id="production-plan-source" class="plan-section">
          <div class="section-heading">
            <h2>订单来源</h2>
            <a-button v-if="editable && !form.id && !currentWork" type="primary"
              :disabled="busy" @click="chooseOrder">{{ form.orderId?'更换订单':'选择订单' }}</a-button>
          </div>
          <a-empty v-if="!form.orderId" description="选择已审核客户订单后带入可承接的 PO 和批次" />
          <template v-else>
            <dl class="source-grid">
              <div><dt>客户订单</dt><dd><RouterLink v-if="form.sourceType!=='SELF_ORDER' && form.orderId && can('order:customer-order:list')"
                :to="{name:'CustomerOrderManage',query:{orderId:form.orderId}}">{{ form.orderNo }}</RouterLink><span v-else>{{ form.orderNo }}</span></dd></div>
              <div><dt>关联投产计划</dt><dd>
                <a-space wrap>
                  <RouterLink v-if="form.outputNo" :to="{name:'OutputPlanManage',query:{planId:form.id || form.referencePlanId}}">{{ form.outputNo }}</RouterLink>
                  <span v-else>未关联</span>
                  <a-button v-if="editable && form.id && !currentWork && !form.orderBased" size="small"
                    :disabled="busy || materialLoading" @click="chooseWorkSource()">更换投产计划</a-button>
                  <a-button v-if="form.orderBased && currentWork && editable" size="small" :disabled="dirty || busy || materialLoading"
                    @click="chooseWorkSource(true)">{{ form.referencePlanId?'更换引用':'补关联' }}</a-button>
                  <a-button v-if="form.orderBased && form.referencePlanId && editable" size="small" :disabled="dirty || busy || materialLoading"
                    @click="saveArrivalReference(null)">解除引用</a-button>
                </a-space>
              </dd></div>
              <div v-if="form.orderBased"><dt>到料口径</dt><dd>
                <a-space wrap><span>按订单数量</span>
                  <a-button v-if="permission('add')" size="small" :disabled="busy || materialLoading"
                    @click="chooseWorkSource()">按投产另建</a-button>
                </a-space>
              </dd></div>
              <div><dt>客户</dt><dd>{{ form.customerName||'—' }}</dd></div>
              <div><dt>订单默认供料</dt><dd>{{ form.supply ? materialSupplyLabels[form.supply] : '—' }}</dd></div>
            </dl>
          </template>
        </section>

        <!-- 投产计划先展示完整填单结构；未选订单时显示待带入状态并锁住数量操作。 -->
        <template v-if="(form.orderId || outputOnly) && !schedulePage">
          <section v-if="!work" id="production-plan-quantity" class="plan-section">
            <!-- PO 导航仅切换当前明细；每个 PO／批次的未保存数据和勾选各自保留。 -->
            <aside v-if="outputOnly && groups.length" class="output-po-sidebar" aria-label="客户 PO 导航">
              <div class="output-po-sidebar-heading"><strong>{{ form.sourceType==='SELF_ORDER' ? '来源范围' : '客户 PO' }}</strong><span>{{ poTabs.size }}</span></div>
              <a-input v-if="poTabs.size>5" v-model:value="poNavigationKeyword" allow-clear size="small" placeholder="搜索 PO" aria-label="搜索客户 PO" data-form-keyboard-ignore />
              <nav class="output-po-list" aria-label="切换客户 PO">
                <button v-for="po in visiblePoNavigation" :key="po" type="button" class="output-po-item"
                  :class="{active:activeGroup?.poNumber===po}" :aria-current="activeGroup?.poNumber===po?'page':undefined" @click="selectPo(po)">
                  <strong>{{ form.sourceType==='SELF_ORDER' ? '自主订单' : po }}</strong><span>投产 {{ (poTabs.get(po)||[]).reduce((sum,group)=>sum+committed(group)+extraQuantity(group),0) }}</span>
                </button>
                <span v-if="!visiblePoNavigation.length" class="muted">没有匹配的 PO</span>
              </nav>
            </aside>
            <div :class="{'output-detail-pane':outputOnly}">
            <div v-if="outputOnly" class="output-po-navigation" aria-label="客户 PO 切换">
              <div class="output-po-heading"><h2>投产明细</h2></div>
              <div v-if="activeGroup || (quantityEditable && addOptions.length)" class="output-po-context">
                <div v-if="activeGroup" class="output-po-current">
                  <strong>{{ form.sourceType==='SELF_ORDER' ? '自主订单' : '当前 PO：'+activeGroup.poNumber }}</strong>
                  <template v-if="activeBatches.length>1">
                    <span>交付批次</span><a-select :value="groupKey(activeGroup)" :options="activeBatches.map(batch=>({value:groupKey(batch),label:batchLabel(batch)}))"
                      data-form-keyboard-ignore aria-label="当前交付批次" @change="value=>selectBatch(String(value))" />
                  </template>
                  <span v-else-if="activeGroup.deliveryIndex!=null">{{ batchLabel(activeGroup) }}</span>
                  <span>{{ form.sourceType==='SELF_ORDER'?'目标日期':'交期' }} {{ activeGroup.dueDate || '未设交期' }}</span>
                  <span v-if="form.sourceType!=='SELF_ORDER'">供料 {{ activeGroup.supply ? materialSupplyLabels[activeGroup.supply] : '—' }}</span>
                  <span>本次承接 {{ committed(activeGroup) }}</span><span>加裁 {{ extraQuantity(activeGroup) }}</span>
                  <strong class="output-po-total">投产 {{ committed(activeGroup)+extraQuantity(activeGroup) }}</strong>
                </div>
                <a-space v-if="quantityEditable" wrap class="output-po-range">
                  <a-select v-if="addOptions.length" data-form-keyboard-ignore v-model:value="addKeys" :options="addOptions" mode="multiple" placeholder="选择 PO 或批次" style="min-width:170px" />
                  <a-button v-if="addOptions.length" size="small" :disabled="!addKeys.length" @click="addGroups">纳入本单</a-button>
                  <a-button v-if="activeGroup" size="small" danger @click="removeGroup(activeGroup)">{{ form.sourceType==='SELF_ORDER'?'移除来源':activeGroup.deliveryIndex==null?'移除 PO':'移除批次' }}</a-button>
                </a-space>
              </div>
              <span v-else-if="!form.orderId" class="muted">选用来源单据后带出 PO 和投产明细</span>
            </div>
            <div class="output-quantity-controls">
            <div v-if="!outputOnly" class="section-heading"><h2>客户 PO</h2>
              <div class="totals"><span>整单承接 {{ form.orderId ? committedTotal : '—' }}</span><span>整单加裁 {{ form.orderId ? extraTotal : '—' }}</span><strong>整单投产 {{ form.orderId ? committedTotal+extraTotal : '—' }}</strong></div>
            </div>
            <a-tabs v-if="!outputOnly && (groups.length || (quantityEditable && addOptions.length))" class="po-tabs" :active-key="activeGroup?.poNumber" @change="selectPo">
              <a-tab-pane v-for="po in poTabs.keys()" :key="po" :tab="po" />
              <template v-if="quantityEditable && addOptions.length" #rightExtra>
                <a-space wrap>
                  <a-select data-form-keyboard-ignore v-model:value="addKeys" :options="addOptions" mode="multiple" placeholder="选择 PO 或批次" style="min-width:170px" />
                  <a-button :disabled="!addKeys.length" @click="addGroups">纳入本单</a-button>
                </a-space>
              </template>
            </a-tabs>
            <template v-if="activeGroup || (outputOnly && !form.orderId)">
              <div v-if="activeGroup && !outputOnly" class="po-details">
                <div v-if="activeBatches.length>1" class="po-batches">
                  <span>交付批次</span>
                  <a-radio-group :value="groupKey(activeGroup)" button-style="solid" @change="event=>selectBatch(String(event.target.value))">
                    <a-radio-button v-for="batch in activeBatches" :key="groupKey(batch)" :value="groupKey(batch)">{{ batchLabel(batch) }}</a-radio-button>
                  </a-radio-group>
                </div>
                <div class="section-heading">
                  <div class="po-facts" role="group" :aria-label="groupLabel(activeGroup)">
                    <div v-if="activeBatches.length<=1"><span>交付批次</span><strong>{{ batchLabel(activeGroup) }}</strong></div>
                    <div><span>客户交期</span><strong>{{ activeGroup.dueDate || '未设交期' }}</strong></div>
                    <div><span>PO 供料</span><strong>{{ activeGroup.supply ? materialSupplyLabels[activeGroup.supply] : '—' }}</strong></div>
                    <div><span>{{ activeGroup.deliveryIndex==null ? '本 PO 承接' : '本批承接' }}</span><strong>{{ committed(activeGroup) }}</strong></div>
                    <div><span>加裁量</span><strong>{{ extraQuantity(activeGroup) }}</strong></div>
                    <div><span>计划投产</span><strong class="po-production">{{ committed(activeGroup)+extraQuantity(activeGroup) }}</strong></div>
                  </div>
                  <a-button v-if="quantityEditable" size="small" danger @click="removeGroup(activeGroup)">{{ form.sourceType==='SELF_ORDER'?'移除来源':activeGroup.deliveryIndex==null?'移除 PO':'移除批次' }}</a-button>
                </div>
              </div>
              <div v-if="!outputOnly || quantityEditable" class="section-heading">
                <h3 v-if="!outputOnly" class="po-quantity-heading">投产明细</h3>
                <a-space v-if="quantityEditable" wrap>
                  <span v-if="allCheckedLines.length" class="muted">已勾选 {{ allCheckedLines.length }} 个规格（可跨 PO）</span>
                  <a-button v-if="allCheckedLines.length" size="small" type="link" @click="checkedLinesByGroup={}">清空勾选</a-button>
                  <a-button size="small" :disabled="!checkedLines.length || checkedLines.length===includedSpecifications.length" @click="retainCheckedInCurrentGroup">只承接当前勾选</a-button>
                  <a-button size="small" danger :disabled="!allCheckedLines.length" @click="removeCheckedSpecifications">移出已勾选</a-button>
                  <a-button v-if="excludedSpecifications.length" size="small" @click="openRestoreLines">重新纳入（{{ excludedSpecifications.length }}）</a-button>
                  <a-button size="small" :disabled="!committedTotal" @click="openBatchQuantity()">批量设定加裁</a-button>
                  <a-button v-if="form.document.demandBasis && canReadDemand" size="small" :disabled="!committedTotal || busy" @click="openDemandTrial">按计划备料量试算</a-button>
                  <a-button v-if="outputOnly && form.sourceType!=='SELF_ORDER'" size="small" :disabled="!committedTotal || busy" :loading="outputMaterialsLoading" @click="previewOutputMaterials">试算本次用料</a-button>
                </a-space>
              </div>
              <div class="specification-filters" data-form-keyboard-ignore>
                <span>筛选规格</span>
                <a-select :value="specificationFilters.color" :options="colorOptions" :disabled="!activeGroup" allow-clear show-search option-filter-prop="label"
                  placeholder="全部颜色" aria-label="按颜色筛选"
                  @update:value="value=>setSpecificationFilter({...specificationFilters,color:typeof value==='string'?value:undefined})" />
                <a-select :value="specificationFilters.size" :options="sizeOptions" :disabled="!activeGroup" allow-clear show-search option-filter-prop="label"
                  placeholder="全部尺码" aria-label="按尺码筛选"
                  @update:value="value=>setSpecificationFilter({...specificationFilters,size:typeof value==='string'?value:undefined})" />
                <a-button v-if="hasSpecFilter" size="small" type="link" @click="setSpecificationFilter({})">清除筛选</a-button>
                <small v-if="hasSpecFilter && activeGroup" class="muted">显示 {{ visibleSpecifications.length }} / {{ activeGroup.lines.length }} 个规格</small>
                <small v-if="activeGroup?.lines.some(line=>line.children?.length)" class="muted">套装按子款配套筛选</small>
              </div>
            </template>
            </div>
            <template v-if="activeGroup || (outputOnly && !form.orderId)">
              <div :key="form.orderId + (activeGroup ? groupKey(activeGroup) : '')" ref="quantityTable" :data-batch-key="activeGroup ? groupKey(activeGroup) : undefined"
                class="table-scroll quantity-table" @scroll.passive="rememberQuantityScroll"><table>
              <thead><tr>
                <th v-if="quantityEditable" class="extra-check"><a-checkbox aria-label="全选当前筛选结果" :disabled="!selectableLines.length"
                  :checked="!!selectableLines.length && checkedLines.length===selectableLines.length"
                  :indeterminate="checkedLines.length>0 && checkedLines.length<selectableLines.length"
                  @change="event=>setExtraSelection(event.target.checked?selectableLines.map(line=>line.lineKey):[])" /></th>
                <template v-if="outputOnly"><th>款号</th><th>款名</th><th>颜色</th><th>尺码</th><th v-if="form.sourceType==='SELF_ORDER'">SKU</th></template><template v-else><th>款式</th><th>颜色尺码 / 套装配套</th></template><th>订单数量</th><th v-if="activeGroup?.deliveryIndex!=null">交付批次数量</th><th v-if="quantityEditable">可承接</th>
                <th><a-tooltip v-if="quantityEditable" title="直接填写本单承接数量；剩余数量可用于后续投产计划">本单承接</a-tooltip><span v-else>本单承接</span></th>
                <th>加裁</th>
                <th><a-tooltip v-if="quantityEditable" title="与本单承接量的差额自动记为加裁，减产时为负数">计划投产量</a-tooltip><span v-else>计划投产量</span></th><th v-if="quantityEditable">操作</th>
              </tr></thead>
              <tbody><tr v-for="line in visibleSpecifications" :key="line.lineKey" :data-line-key="line.lineKey">
                <td v-if="quantityEditable" class="extra-check"><a-checkbox :aria-label="'选择 '+lineTitle(line)" :disabled="!canSetQuantity(line,'committed')"
                  :checked="checkedLines.includes(line)" @change="event=>toggleExtraLine(line,!!event.target.checked)" /></td>
                <template v-if="outputOnly"><td>{{ styleParts(line).code }}</td><td>{{ styleParts(line).name }}</td></template>
                <td v-else>{{ line.styleName||line.styleId }}</td>
                <td>{{ outputOnly ? line.colorName || line.setSpecColorName || '—' : lineSpecification(line)||'—' }}<div v-if="line.children?.length && !line.colorName && !line.sizeName" class="muted">{{ line.children.map(child=>[child.styleName,child.colorName,child.sizeName,'×'+child.quantity].filter(Boolean).join(' ')).join('、') }}</div></td>
                <td v-if="outputOnly">{{ line.sizeName || line.setSpecSizeName || '—' }}</td><td v-if="outputOnly && form.sourceType==='SELF_ORDER'">{{ line.skuCode || line.supplementedSku?.code || '—' }}<a-tag v-if="!line.skuCode && line.supplementedSku">后补</a-tag></td>
                <td>{{ line.ordered }}</td><td v-if="activeGroup?.deliveryIndex!=null">{{ line.batchQuantity }}</td><td v-if="quantityEditable">{{ line.available }}</td>
                <td><a-input v-if="quantityEditable" class="production-commitment-input" :value="line.committed || 0" :disabled="!canSetQuantity(line,'committed')"
                  :aria-label="'本单承接量 '+lineTitle(line)" inputmode="numeric" @blur="event=>setLineCommitment(line,event)" @press-enter="event=>onCommitmentEnter(line,event)" /><span v-else>{{ line.committed || 0 }}</span></td>
                <td>
                  <a-input-number v-if="quantityEditable" class="production-extra-input" :aria-label="'加裁量 '+lineTitle(line)"
                    :value="line.extra || 0" :disabled="!canSetQuantity(line,'extra')" :min="-(line.committed||0)"
                    :title="canSetQuantity(line,'extra') ? undefined : '请先设置本单承接量'"
                    :max="PLAN_LINE_QUANTITY_LIMIT-(line.committed||0)" :precision="0" :controls="false"
                    @input="value=>rememberManualExtraInput(line,String(value))" @blur="checkManualExtraInput(line)" @press-enter="checkManualExtraInput(line)"
                    @update:value="value=>setManualExtra(line,typeof value==='number'?value:null)" />
                  <span v-else>{{ line.extra || 0 }}</span>
                </td>
                <td>
                  <a-input-number v-if="quantityEditable" class="production-quantity-input"
                    :aria-label="'计划投产量 '+lineTitle(line)" :value="productionQuantity(line)"
                    :disabled="!canSetQuantity(line,'committed')" :min="0" :max="PLAN_LINE_QUANTITY_LIMIT" :precision="0"
                    @update:value="value=>setProductionQuantity(line,typeof value==='number'?value:null)" />
                  <strong v-else>{{ productionQuantity(line) }}</strong>
                </td>
                <td v-if="quantityEditable"><a-button size="small" danger :aria-label="'移出 '+lineTitle(line)" @click="activeGroup && confirmExcludeLines([{group:activeGroup,line}])">移出</a-button></td>
              </tr></tbody>
            </table></div>
              <!-- 空状态放在横向滚动区域之外，窄屏下无需滚动即可读完整提示。 -->
              <div v-if="!visibleSpecifications.length" class="quantity-empty">
                <a-empty :description="!activeGroup ? '选用来源单据后带出款式、颜色尺码和可承接数量' : !includedSpecifications.length ? '当前 PO／批次没有纳入的规格，可重新纳入或移除 PO／批次' : '没有符合筛选条件的规格'" :image-style="{height:'48px'}" />
              </div>
            </template>
            <a-empty v-else description="暂无纳入本单的 PO 或交付批次" />
            </div>
          </section>

          <section v-if="showWork('arrival')" id="production-plan-arrival" class="plan-section">
            <div class="section-heading">
              <h2>物料到料</h2>
              <span v-if="detailedArrival">
                <a-tag v-if="arrivalDates.length===1" color="blue">同日到料 · {{ arrivalDates[0] }}</a-tag>
                <a-tag v-else-if="arrivalDates.length>1" color="blue">已排 {{ arrivalDates.length }} 个到料日期</a-tag>
                <span v-else class="muted">待填到料日期</span>
              </span>
            </div>
            <a-alert v-if="work==='arrival' && arrivalDemandMismatch"
              class="work-notice" type="warning" show-icon message="当前到料用量与已保存的投产物料需求不同，请核对 BOM 和正式需求。" />
            <a-form v-if="!detailedArrival" layout="vertical" class="arrival-settings">
              <a-form-item v-if="form.document.arrivalMode==='unified'" label="原预计到料日" :html-for="editable ? materialDateId : undefined" class="arrival-date">
                <DatePicker v-if="editable" :id="materialDateId" v-model:value="form.document.materialDate" value-format="YYYY-MM-DD" />
                <strong v-else>{{ form.document.materialDate||'—' }}</strong>
              </a-form-item>
              <template v-if="editable">
                <a-button v-if="form.document.arrivalMode==='split'" @click="form.document.arrivals.push({targets:[]})">新增到料批次</a-button>
                <a-button type="primary" @click="useMaterialArrivals">改用物料到料明细</a-button>
              </template>
            </a-form>
            <ProductionPlanMaterialArrival v-if="detailedArrival && form.document.materialArrivals" :key="arrivalEditorVersion" v-model="form.document.materialArrivals"
              :preview="form.document.materialPlan" :stages="stageOptions" :editable="editable" :loading="materialLoading"
              :stale="materialStale" :reviewed="reviewCurrent" :initial-po="arrivalFocusPo" @refresh="refreshMaterials" />
            <div v-if="form.document.arrivalMode==='split' && !detailedArrival && form.document.arrivals.length" class="table-scroll"><table>
                <thead><tr><th>到料批次</th><th>预计到料日</th><th>覆盖的 PO 或交付批次</th><th v-if="editable">操作</th></tr></thead>
                <tbody><tr v-for="(arrival,index) in form.document.arrivals" :key="index">
                  <td>第 {{ index+1 }} 批</td>
                  <td><DatePicker v-if="editable" v-model:value="arrival.date" value-format="YYYY-MM-DD" /><span v-else>{{ arrival.date||'—' }}</span></td>
                  <td><a-select v-if="editable" :value="arrival.targets.map(groupKey)" :options="groupOptions" mode="multiple"
                    style="width:100%;min-width:200px" placeholder="选择覆盖范围" @change="(value:any)=>setArrivalTargets(arrival,value)" />
                    <span v-else>{{ arrival.targets.map(groupLabel).join('、') }}</span></td>
                  <td v-if="editable"><a-button size="small" danger @click="form.document.arrivals.splice(index,1)">移除</a-button></td>
                </tr></tbody>
            </table></div>
          </section>

          <section v-if="showWork('outsourcing')" id="production-plan-outsourcing" class="plan-section">
            <div class="section-heading"><h2>外协安排</h2><a-button v-if="editable" :disabled="!lineOptions.length" @click="activeGroup?.outsourcing.push({scope:'operation',quantity:1,lineKey:lineOptions[0]?.value})">新增外协安排</a-button></div>
            <label class="work-field inline-tools"><span>外协厂家</span>
              <a-input v-if="editable" v-model:value="workVendor" aria-label="外协厂家" :maxlength="120" placeholder="填写本单委托的厂家名称" />
              <span v-else>{{ workVendor || '历史单据未填写' }}</span>
            </label>
            <a-select data-form-keyboard-ignore v-if="groups.length" class="inline-tools" :value="activeGroup && groupKey(activeGroup)" :options="groupOptions" style="min-width:180px" @change="(value:any)=>selectBatch(String(value))" />
            <div v-if="activeGroup?.outsourcing.length" class="table-scroll"><table>
              <thead><tr><th>外协范围</th><th>工段 / 工序</th><th>投产规格</th><th>外协量</th><th>预计发出</th><th>预计回厂</th><th v-if="editable">操作</th></tr></thead>
              <tbody><tr v-for="(item,index) in activeGroup.outsourcing" :key="index">
                <td><a-select v-if="editable" v-model:value="item.scope" :options="scopes" style="width:128px" /><span v-else>{{ scopes.find(scope=>scope.value===item.scope)?.label }}</span></td>
                <td><a-space v-if="editable && item.scope!=='route'" wrap>
                  <a-select v-model:value="item.stageKey" :options="stageOptions" placeholder="选择工段" style="width:140px" />
                  <a-input v-if="item.scope==='operation'" v-model:value="item.operation" :maxlength="100" placeholder="工序名称" />
                </a-space><span v-else>{{ [stageOptions.find(stage=>stage.value===item.stageKey)?.label,item.operation].filter(Boolean).join(' / ')||'—' }}</span></td>
                <td><a-select v-if="editable" v-model:value="item.lineKey" :options="lineOptions" show-search option-filter-prop="label" style="width:100%;min-width:160px" />
                  <span v-else>{{ lineOptions.find(line=>line.value===item.lineKey)?.label }}</span></td>
                <td><a-input-number v-if="editable" v-model:value="item.quantity" :min="1" :precision="0" /><span v-else>{{ item.quantity }}</span></td>
                <td><DatePicker v-if="editable" v-model:value="item.dispatchDate" value-format="YYYY-MM-DD" aria-label="预计发出日" /><span v-else>{{ item.dispatchDate || '—' }}</span></td>
                <td><DatePicker v-if="editable" v-model:value="item.returnDate" value-format="YYYY-MM-DD" aria-label="预计回厂日" /><span v-else>{{ item.returnDate || '—' }}</span></td>
                <td v-if="editable"><a-button size="small" danger @click="activeGroup.outsourcing.splice(index,1)">移除</a-button></td>
              </tr></tbody>
            </table></div>
            <a-empty v-else description="暂无外协安排" />
          </section>
          <section v-if="overview && (editable || form.document.remark)" class="plan-section">
            <h2>计划备注</h2><a-textarea v-if="editable" v-model:value="form.document.remark" :maxlength="500" :rows="2" /><p v-else>{{ form.document.remark }}</p>
          </section>
        </template>
      </div>
    </div>
    <!-- 独立投产页操作固定在底部；调度及其他分项沿用各自操作栏。 -->
    <footer v-if="outputOnly" class="output-footer" aria-label="投产单据操作">
      <a-space wrap>
        <a-button :disabled="busy" @click="close">返回列表</a-button>
        <a-button v-if="form.sourceType!=='SELF_ORDER' && (form.id || form.referencePlanId)" :disabled="dirty || busy" @click="goRelatedPlan">打开生产计划单</a-button>
        <a-button v-if="form.sourceType!=='SELF_ORDER' && form.id && can('order:material-demand-plan:add') && can('order:material-demand-plan:list')" :disabled="dirty || busy"
          @click="router.push({name:'MaterialDemandPlanManage',query:{openOutput:form.id,sourceOrderId:form.orderId}})">物料需求计划</a-button>
        <a-button v-if="editable && quantityEditable" type="primary" :disabled="!groups.length || !!form.document.demandBasis && !form.id && !demandTrialApplied" :loading="busy" @click="save">保存草稿</a-button>
        <a-button v-if="form.id && form.status==='draft' && !form.sourceProblem && permission('confirm') && !form.outputConfirmedAt"
          type="primary" :disabled="dirty || busy" :loading="busy" @click="confirm">审核</a-button>
        <a-button v-if="form.id && form.status!=='cancelled' && permission('cancel')" danger :disabled="busy" @click="cancelReason=''; cancelOpen=true">取消计划</a-button>
      </a-space>
    </footer>
    <footer v-else-if="schedulePage" class="output-footer" aria-label="排期单据操作">
      <a-space wrap>
        <a-button :disabled="busy" @click="close">返回列表</a-button>
        <a-button :disabled="dirty || busy" @click="goRelatedPlan">打开生产计划单</a-button>
        <a-button v-if="editable" :loading="schedulePreviewLoading" @click="previewSchedule">预览改期影响</a-button>
        <a-button v-if="editable" type="primary" :loading="busy"
          :disabled="currentWork ? !dirty : !scheduledKeys.length" @click="save">保存生产排期</a-button>
      </a-space>
    </footer>
  </section>

  <a-modal v-model:open="schedulePreviewOpen" title="排期影响预览" :footer="null" width="800px">
    <p>以下为当前填写内容的预览，保存后才生效。</p>
    <a-empty v-if="!schedulePreview.length" description="暂无影响范围" />
    <section v-for="(group,index) in schedulePreview" :key="index">
      <strong>{{ group.target?.poNumber || group.scopeKey || '自主批次' }}</strong>
      <p>交期 {{ group.dueDate || '待定' }} · 预计齐料 {{ group.beforeReady || '待核实' }} → {{ group.afterReady || '待核实' }} · 预计发货 {{ group.beforeShipping || '待排' }} → {{ group.afterShipping || '待排' }}</p>
      <p v-for="stage in group.stages" :key="stage.key">{{ stage.name }}：{{ stage.beforeStart || '待排' }}～{{ stage.beforeEnd || '待排' }} → {{ stage.afterStart || '待排' }}～{{ stage.afterEnd || '待排' }}</p>
      <p v-for="(item,i) in group.outsourcing" :key="i">外协 {{ item.workNo || '—' }} · {{ item.vendor || '厂家待定' }} · {{ item.operation || item.stageKey || '工序待定' }} · 数量 {{ item.quantity ?? '待定' }} · 预计回厂 {{ item.returnDate || '待定' }} · 需回厂日期 {{ item.beforeRequiredDate || '待核实' }} → {{ item.afterRequiredDate || '待核实' }}</p>
      <a-alert v-for="(risk,i) in group.risks" :key="i" type="warning" :message="typeof risk === 'string' ? risk : risk.message" />
    </section>
  </a-modal>
  <a-modal v-model:open="outputMaterialsOpen" title="本次投产用料试算" :width="'min(1050px, calc(100vw - 32px))'" :footer="null">
    <p class="output-material-help">这里根据当前投产数量和已审核 BOM 试算基础用量，仅供核对，不会生成物料需求计划。<br />正式算料请先保存并审核投产计划，再到「物料需求计划」手动做单，选择该投产计划进行计算。</p>
    <a-spin :spinning="outputMaterialsLoading">
      <a-alert v-if="outputMaterialsError" type="warning" show-icon :message="outputMaterialsError"><template #action><a-button size="small" @click="previewOutputMaterials">重新试算</a-button></template></a-alert>
      <template v-else-if="outputMaterials">
        <a-alert v-if="materialScope!==outputMaterialsScope" type="warning" show-icon message="投产数量已变化，请重新试算。"><template #action><a-button size="small" @click="previewOutputMaterials">重新试算</a-button></template></a-alert>
        <a-alert v-for="(issue,index) in outputMaterials.issues" :key="index" type="warning" show-icon :message="[issue.target?.poNumber,issue.message].filter(Boolean).join(' · ')" />
        <a-table size="small" bordered row-key="key" :data-source="outputMaterials.rows" :pagination="{pageSize:10}" :scroll="{x:760}"
          :columns="[{title:'物料',dataIndex:'material',key:'material'},{title:'颜色',dataIndex:'color',key:'color'},{title:'规格',dataIndex:'spec',key:'spec'},{title:'单位',dataIndex:'unit',key:'unit'},{title:'基础用量',dataIndex:'required',key:'required'},{title:'来源 PO',key:'sourcePo'},{title:'BOM 版本',key:'bomVersions'}]">
          <template #bodyCell="{column,record}">
            <span v-if="column.key==='bomVersions'">
              <template v-for="(entry,index) in outputBomReferences(record)" :key="entry.id">
                <span v-if="index">、</span><RouterLink v-if="/^\d+$/.test(entry.id) && can('rd:bom:list')" :to="{name:'StyleBomManage',query:{bomId:entry.id}}" @click="openOutputBom">{{ entry.label }}</RouterLink><span v-else>{{ entry.label }}</span>
              </template><span v-if="!record.bomVersions?.length">—</span>
            </span>
            <span v-else-if="column.key==='sourcePo'">{{ [...new Set((record.needs || []).map((need:any)=>need.target?.poNumber).filter(Boolean))].join('、') || '—' }}</span>
          </template>
        </a-table>
      </template>
    </a-spin>
  </a-modal>

  <StandardPicker v-model:open="workSourceOpen" v-model="workSourceSelection"
    title="选择关联投产计划"
    :width="'min(760px, calc(100vw - 32px))'" :tree="[]" :items="workSourceItems" :columns="workSourceColumns" :table-scroll-x="600"
    :page-size="10" :remote-keyword="workSourceKeyword" :remote-page="workSourcePage" :remote-total="workSourceTotal" :items-loading="workSourceLoading" :remote-error="workSourceError" :confirm-disabled="workSourceLoading || !!workSourceError"
    remote hide-tree row-select show-selected-filter keep-open-on-confirm ok-text="选用" search-placeholder="搜索投产单号、订单号、PO 或客户"
    @update:remote-keyword="workSourceKeyword=$event" @search="loadWorkSources(1)" @reset="workSourceKeyword='';loadWorkSources(1)"
    @page-change="loadWorkSources" @retry="loadWorkSources(workSourcePage)" @confirm="confirmWorkSource">
  </StandardPicker>

  <ProductionOrderPicker v-if="!outputOnly" v-model:open="sourceOpen" v-model:keyword="sourceKeyword" :rows="sourceRows" :page="sourcePage" :total="sourceTotal"
    :loading="sourceLoading" :busy="busy" :error="sourceError" @search="searchSources" @reset="resetSources"
    @change-page="loadSources" @select="pickOrder" />
  <StandardPicker v-if="outputOnly" v-model:open="outputSourceOpen" v-model="outputSourceSelected" title="选择引用单据"
    :selection-scope="outputSourceType" :width="'min(860px, calc(100vw - 32px))'" :tree="[]"
    :items="switchingToDemand ? demandItems : orderPickerItems" :columns="switchingToDemand ? demandColumns : orderPickerColumns"
    :table-scroll-x="620" :page-size="switchingToDemand ? 10 : 15"
    :remote-keyword="switchingToDemand ? demandKeyword : sourceKeyword" :remote-page="switchingToDemand ? demandPage : sourcePage"
    :remote-total="switchingToDemand ? demandTotal : sourceTotal" :items-loading="outputPickerLoading"
    :remote-error="outputPickerError" :confirm-disabled="busy || outputPickerLoading || !!outputPickerError" :close-disabled="busy"
    :search-placeholder="switchingToDemand ? '搜索需求单号、订单号、客户或 PO' : outputSourceType==='self' ? '搜索订单号、公司或批次' : '搜索订单号、客户或 PO'"
    :empty-description="switchingToDemand ? '没有可引用的订单物料需求计划' : outputSourceType==='self' ? '没有可引用的已审核自主订单' : '没有可引用的已审核客户订单'"
    remote hide-tree row-select show-selected-filter keep-open-on-confirm ok-text="选用"
    @update:remote-keyword="setOutputSourceKeyword" @search="searchOutputSources" @reset="resetOutputSources"
    @page-change="loadOutputSources" @retry="loadOutputSources(switchingToDemand ? demandPage : sourcePage)" @confirm="pickOutputSource">
    <template #before-search>
      <a-tabs :active-key="outputSourceType" size="small" @change="changeOutputSource">
        <a-tab-pane key="order" tab="客户订单" :disabled="busy" />
        <a-tab-pane key="self" tab="自主订单" :disabled="busy" />
        <a-tab-pane v-if="canReadDemand" key="demand" tab="物料需求计划" :disabled="busy" />
      </a-tabs>
    </template>
  </StandardPicker>
  <a-modal :open="demandTrialOpen" title="按计划备料量试算投产" :width="'min(900px, calc(100vw - 32px))'"
    :mask-closable="false" :keyboard="false" @cancel="closeDemandTrial">
    <p class="muted">按需求计划 {{ form?.document.demandBasis?.planNo }} 的计划备料量和已审核 BOM 估算。实际齐料以到料和库存核对为准。</p>
    <p class="muted">各 PO 默认只使用自己的备料量。确实可以调剂的物料，可选为跨 PO 共用后重新试算。</p>
    <a-select v-if="demandShareChoices.length" v-model:value="demandSharedMaterials" :options="demandShareChoices"
      mode="multiple" allow-clear show-search option-filter-prop="label" :disabled="demandTrialLoading"
      class="demand-shared-materials" placeholder="选择允许跨 PO 共用的物料（选填）" aria-label="允许跨 PO 共用的物料" />
    <a-space wrap class="demand-trial-tools">
      <a-radio-group v-model:value="demandStrategy" aria-label="分配方式" :disabled="demandTrialLoading" @change="calculateDemandTrial">
        <a-radio value="priority">按 PO 顺序</a-radio><a-radio value="ratio">按目标比例</a-radio>
      </a-radio-group>
      <strong v-if="demandTrialCurrent">建议投产 {{ suggestedProduction }} 件／套</strong>
    </a-space>
    <a-alert v-if="demandTrialError" show-icon type="warning" :message="demandTrialError" />
    <a-spin :spinning="demandTrialLoading">
      <template v-if="demandTrialCurrent">
        <a-table :columns="demandSuggestionColumns" :data-source="demandTrialCurrent.lines" size="small" :scroll="{x:590}"
          :pagination="{pageSize:8,hideOnSinglePage:true}" :row-key="row=>JSON.stringify([groupKey(row.target),row.lineKey])">
          <template #bodyCell="{column,record}">
            <span v-if="column.key==='source'">{{ groupLabel(record.target) }}</span>
          </template>
        </a-table>
        <a-collapse v-if="demandTrialCurrent.shortages.length">
          <a-collapse-panel key="shortages" :header="'目标用量不足的物料（'+demandTrialCurrent.shortages.length+' 项）'">
            <ul class="demand-trial-shortages">
              <li v-for="gap in demandTrialCurrent.shortages" :key="gap.key">
                {{ demandTrialCurrent.materialLabels[gap.key] }}
                <span v-if="gap.customer!=='0'"> · 客供缺 {{ gap.customer }}</span>
                <span v-if="gap.purchase!=='0'"> · 自采缺 {{ gap.purchase }}</span>
                <span v-if="gap.mixed!=='0'"> · 混合供料缺 {{ gap.mixed }}</span>
              </li>
            </ul>
          </a-collapse-panel>
        </a-collapse>
        <a-radio-group v-if="suggestedProduction && demandTrialCurrent.lines.some(row=>row.production<row.targetQuantity)"
          v-model:value="demandShortfall" class="demand-trial-tools" aria-label="投产差额处理">
          <a-radio value="release">减少承接，余量留给后续投产</a-radio>
          <a-radio value="retain">保留承接，本单减产</a-radio>
        </a-radio-group>
      </template>
    </a-spin>
    <template #footer>
      <a-button @click="closeDemandTrial">返回</a-button>
      <a-button :loading="demandTrialLoading" @click="calculateDemandTrial">重新试算</a-button>
      <a-button type="primary" :disabled="demandTrialLoading || !suggestedProduction" @click="applyDemandTrial">应用到草稿</a-button>
    </template>
  </a-modal>
  <a-modal v-model:open="selfStyleOpen" title="选择本次生产款" ok-text="带入投产明细" :ok-button-props="{disabled:!selfStyle}" @ok="confirmSelfStyle">
    <p>一张投产计划承接一个生产款，请选择本次生产的款式。</p>
    <a-select v-model:value="selfStyle" :options="selfStyleOptions" placeholder="选择生产款" style="width:100%" />
  </a-modal>
  <a-modal v-model:open="sourcePoOpen" :title="'选择本次承接的 PO · '+(pendingOrderSource?.orderNo||'')" :width="560"
    ok-text="带入投产明细" cancel-text="取消" :ok-button-props="{disabled:!sourcePoSelection.length}" @ok="confirmOrderPos" @cancel="pendingOrderSource=undefined">
    <p class="muted">从工作台进入时优先选中指定 PO，否则默认全选；所选 PO 的可承接交付批次会一并带入，未选 PO 后续仍可纳入。</p>
    <a-input v-if="pendingPoGroups.size>8" v-model:value="sourcePoKeyword" allow-clear placeholder="搜索 PO" aria-label="搜索待选择 PO" />
    <a-space><a-button size="small" type="link" @click="sourcePoSelection=[...pendingPoGroups.keys()]">全选</a-button><a-button size="small" type="link" :disabled="!sourcePoSelection.length" @click="sourcePoSelection=[]">清空</a-button><span class="muted">已选 {{ sourcePoSelection.length }} / {{ pendingPoGroups.size }} 个 PO</span></a-space>
    <a-checkbox-group v-model:value="sourcePoSelection" class="source-po-choices" aria-label="选择本次承接的 PO">
      <a-checkbox v-for="po in visiblePendingPos" :key="po" :value="po">{{ po }}<span class="muted"> · {{ pendingPoGroups.get(po)?.some(group=>group.deliveryIndex!=null) ? `${pendingPoGroups.get(po)?.length} 个交付批次` : '整 PO' }}</span></a-checkbox>
    </a-checkbox-group>
    <a-empty v-if="!visiblePendingPos.length" description="没有匹配的 PO" :image-style="{height:'40px'}" />
  </a-modal>
  <a-modal v-model:open="restoreLinesOpen" :title="'重新纳入规格 · '+(activeGroup ? groupLabel(activeGroup) : '')" :width="560"
    ok-text="重新纳入" cancel-text="取消" :ok-button-props="{disabled:!restoreLineKeys.length}" @ok="restoreSelectedLines">
    <p class="muted">本次尚未保存的移出会恢复原承接和加裁；已保存后重新纳入按当前可承接余量填写，加裁需重新设置。</p>
    <a-input v-model:value="restoreKeyword" allow-clear placeholder="搜索款号、款名、颜色或尺码" aria-label="搜索待纳入规格" />
    <a-space><a-button size="small" type="link" @click="restoreLineKeys=[...new Set([...restoreLineKeys,...restoreOptions.filter(line=>activeGroup && restorableQuantity(activeGroup,line)>0).map(line=>line.lineKey)])]">选择当前可用</a-button><a-button size="small" type="link" :disabled="!restoreLineKeys.length" @click="restoreLineKeys=[]">清空选择</a-button></a-space>
    <a-checkbox-group v-model:value="restoreLineKeys" class="restore-line-options" aria-label="选择重新纳入的规格">
      <a-checkbox v-for="line in restoreOptions" :key="line.lineKey" :value="line.lineKey" :disabled="!activeGroup || restorableQuantity(activeGroup,line)<=0">{{ lineTitle(line) }} · 可承接 {{ activeGroup ? restorableQuantity(activeGroup,line) : 0 }}</a-checkbox>
    </a-checkbox-group>
    <a-empty v-if="!restoreOptions.length" description="没有符合条件的规格" :image-style="{height:'40px'}" />
  </a-modal>
  <a-modal v-model:open="extraOpen" title="批量设定加裁"
    :width="520" :mask-closable="false" :keyboard="false" :body-style="{overflowX:'hidden',maxHeight:'68vh',overflowY:'auto'}"
    ok-text="应用到草稿" cancel-text="取消"
    :ok-button-props="{disabled:!extraPreview.quantities}"
    @ok="applyBatchQuantity">
    <a-form layout="vertical">
      <a-form-item label="应用范围"><a-select v-model:value="extraScope" :options="extraScopes" /></a-form-item>
      <a-form-item v-if="extraScope==='chosenPos'" label="选择 PO" :extra="`已选 ${chosenPoNumbers.length} 个 PO；包含所选 PO 纳入本单的全部交付批次和规格。`">
        <a-input v-if="poTabs.size>8" v-model:value="chosenPoSearch" allow-clear placeholder="搜索 PO" aria-label="搜索批量操作 PO" />
        <a-checkbox-group v-model:value="chosenPoNumbers" class="batch-po-options" aria-label="批量操作选择 PO">
          <a-checkbox v-for="po in visiblePoChoices" :key="po" :value="po">{{ po }}</a-checkbox>
        </a-checkbox-group>
        <span v-if="!visiblePoChoices.length" class="muted">没有匹配的 PO</span>
      </a-form-item>
      <p v-if="extraScope==='selected' && qualifiedSelections.length<allCheckedLines.length" class="muted">已勾选 {{ allCheckedLines.length }} 行，其中 {{ allCheckedLines.length-qualifiedSelections.length }} 行没有承接量，不参与加裁。</p>
      <a-form-item label="设定方式">
        <a-radio-group v-model:value="extraMode" @change="extraValue=undefined">
          <a-radio value="percent">按比例</a-radio><a-radio value="quantity">每个规格固定数量</a-radio>
        </a-radio-group>
      </a-form-item>
      <a-form-item :label="extraMode==='percent'?'加裁比例':'每个规格的加裁量'">
        <a-space wrap>
          <a-input-number v-model:value="extraValue" string-mode :precision="extraMode==='percent'?2:0"
            :placeholder="extraMode==='percent'?'输入比例':'输入数量'" />
          <span v-if="extraMode==='percent'">%</span>
          <span v-if="extraMode==='percent'" class="muted">参考 3%～5%，按实际填写</span>
        </a-space>
      </a-form-item>
      <a-form-item v-if="extraMode==='percent'" label="取整方式" required>
        <a-radio-group v-model:value="extraRounding" aria-label="取整方式">
          <a-radio value="up">向上取整</a-radio><a-radio value="down">向下取整</a-radio>
        </a-radio-group>
        <template #extra>
          <div>按本单承接量逐规格计算加裁，先逐行取整，再汇总。</div>
          <div>正数：0.3 件向上取整为 1 件，向下取整为 0 件。</div>
          <div>负数：−0.3 件向上取整为 0 件，向下取整为 −1 件。</div>
        </template>
      </a-form-item>
    </a-form>
    <a-alert v-if="extraPreview.error" type="warning" show-icon :message="extraPreview.error" />
    <div v-else class="extra-preview">
      <span>适用 {{ extraTargetLines.length }} 个规格</span><span>承接 {{ extraPreview.total }}</span>
      <template v-if="extraPreview.quantities">
        <span>加裁 {{ extraPreview.previous }} → {{ extraPreview.next }}</span>
        <span v-if="extraMode==='percent'">实际加裁 {{ extraPreview.actualRate }}</span>
        <strong>投产 {{ extraPreview.total+(extraPreview.next||0) }}</strong>
      </template>
    </div>
    <p class="muted extra-note">填负数减少投产量。应用后覆盖所选范围的原加裁量，可逐行调整。</p>
  </a-modal>
  <a-modal v-model:open="cancelOpen" title="取消生产计划" ok-text="确认取消" cancel-text="返回"
    :confirm-loading="busy" :ok-button-props="{danger:true,disabled:!cancelReason.trim()}" @ok="transition('cancel')">
    <a-textarea v-model:value="cancelReason" :maxlength="500" :rows="3" placeholder="请填写取消原因" />
  </a-modal>
</template>
<style scoped>
.plan-editor { box-sizing:border-box; width:100%; min-width:0; height:100%; min-height:0; display:flex; flex-direction:column; background:#f5f7fa; }
.output-editor { background:#fff; }
.plan-toolbar,.section-heading { display:flex; justify-content:space-between; align-items:center; gap:12px; flex-wrap:wrap; }
.plan-toolbar { padding:12px 16px; background:#fff; border-bottom:1px solid #e6ebf4; }
.output-toolbar { padding-block:8px; }
.output-toolbar :deep(.form-keyboard-hint) { margin:0; padding:0; border:0; background:transparent; }
.plan-layout { display:grid; grid-template-columns:190px minmax(0,1fr); flex:1; min-width:0; min-height:0; }
.output-layout { grid-template-columns:minmax(0,1fr); }
.standalone-output,.standalone-schedule { display:flex; flex-direction:column; }
.schedule-page .plan-toolbar { padding:9px 14px; }
.schedule-page .plan-toolbar strong { color:#172b4d; font-size:16px; }
.schedule-source { display:flex; flex:none; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:6px 18px; min-width:0; padding:6px 14px; background:#f8fafd; border-bottom:1px solid #e6ebf4; font-size:13px; }
.schedule-source-fields,.schedule-scope { display:flex; align-items:center; flex-wrap:wrap; gap:4px 14px; min-width:0; margin:0; }
.schedule-source-fields > div { display:flex; align-items:baseline; gap:5px; min-width:0; }
.schedule-source-fields dt,.schedule-scope > label { flex:none; color:#62748f; font-size:12px; }
.schedule-source-fields dd { min-width:0; margin:0; color:#253858; overflow-wrap:anywhere; }
.schedule-source-fields a { color:#1e54b7; font-weight:600; }
.schedule-scope { max-width:100%; min-height:28px; gap:7px; }
.schedule-scope :deep(.ant-select) { width:clamp(175px,20vw,260px); max-width:100%; }
.standalone-schedule .plan-content { padding:0; background:#fff; }
.overview-schedule { margin-top:12px; }
.output-layout .plan-section { border-radius:8px; }
/* 独立投产单的单据头与正文紧贴编辑区左右边界，保持与客户订单编辑区同宽。 */
.output-source-pin { flex:none; min-width:0; max-height:min(40vh,360px); overflow:auto; padding:8px 0 0; }
.output-source { box-sizing:border-box; display:flex; align-items:center; gap:14px; width:100%; padding:8px 12px 12px; background:#fff; border:0; border-bottom:1px solid #edf0f5; }
.output-footer { flex:none; display:flex; justify-content:flex-end; padding:10px 16px; background:#fff; border-top:1px solid #e6ebf4; }
.output-material-help { color:#62748f; margin:0 0 12px; }
.output-source-heading { display:flex; align-items:center; flex:none; }
.output-source-heading h2 { margin:0; font-size:14px; font-weight:600; color:#172b4d; }
.output-source-fields { display:flex; flex:1; min-width:0; flex-wrap:wrap; align-items:flex-start; gap:6px 12px; }
.output-source-fields > div { display:flex; flex:1 1 125px; flex-direction:column; gap:4px; min-width:125px; }
.output-source-fields > .output-source-order { flex:1.5 1 240px; min-width:220px; }
.output-source-fields > .output-source-total { flex:0.8 1 95px; min-width:85px; }
.output-source-fields :deep(.ant-input),.output-source-readonly { min-height:36px; }
.output-source-fields :deep(.ant-select-selector) { min-height:36px; display:flex; align-items:center; }
.output-source-order :deep(.reference-field) { box-sizing:border-box; height:36px; min-height:36px; }
.output-source-readonly { box-sizing:border-box; display:flex; align-items:center; overflow:hidden; width:100%; padding:4px 11px; border:1px solid #d9d9d9; border-radius:6px; background:#fff; font-size:14px; white-space:nowrap; }
.output-source-readonly a,.output-source-readonly span { min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.output-source-caption { display:flex; justify-content:space-between; align-items:center; gap:8px; }
.output-source-caption a, .output-source-related { min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; font-size:12px; }
.output-source-caption .output-source-label { flex:none; }
.demand-trial-tools { margin:6px 0 10px; }
.demand-shared-materials { width:100%; margin-bottom:6px; }
.demand-trial-shortages { max-height:180px; overflow:auto; margin:0; padding-left:20px; }
.output-source-label { color:#34445d; font-size:12px; }
.output-po-navigation { flex:none; min-width:0; padding-bottom:5px; }
.output-po-heading { display:flex; align-items:center; gap:8px; min-width:0; margin-bottom:4px; }
.output-po-heading h2 { margin:0; }
.output-po-context { grid-column:1 / -1; display:flex; align-items:center; gap:8px 16px; min-width:0; }
.output-po-current { display:flex; align-items:center; gap:12px; flex:1; min-width:0; overflow-x:auto; color:#62748f; font-size:12px; white-space:nowrap; }
.output-po-current :deep(.ant-select) { flex:none; min-width:100px; }
.output-po-total { color:#2059bb; }
.output-po-range { flex:none; }
.work-links { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(210px,100%),1fr)); gap:10px; margin-top:12px; }
.work-link { padding:9px 11px; border:1px solid #e4eaf4; border-radius:6px; }
.work-link-heading,.work-link-row { display:flex; align-items:center; justify-content:space-between; gap:8px; }
.work-link-row { margin-top:8px; border-top:1px solid #e4eaf4; padding-top:8px; }
.work-link strong,.work-link span { display:block; }
.work-link span { margin-top:3px; color:#62748f; font-size:12px; }
.work-field { display:flex; align-items:center; flex-wrap:wrap; gap:8px; }
.work-field :deep(.ant-select),.work-field :deep(.ant-input) { width:min(400px,100%); }
.work-notice { margin-top:10px; }
.plan-content { flex:1; min-height:0; overflow:auto; padding:16px; display:flex; flex-direction:column; gap:14px; }
.standalone-output .plan-content { padding:8px 0 16px; overflow:hidden; background:#fff; }
.standalone-output #production-plan-quantity { display:flex; flex-direction:row; gap:14px; flex:1; min-height:0; overflow:hidden; padding:10px 12px; border:0; border-radius:0; }
.output-po-sidebar { flex:0 0 164px; display:flex; flex-direction:column; gap:8px; min-width:0; min-height:0; padding-right:12px; border-right:1px solid #e8edf4; }
.output-po-sidebar-heading { display:flex; justify-content:space-between; align-items:center; color:#182d4a; }
.output-po-sidebar-heading span { color:#7b8a9f; font-size:12px; }
.output-po-list { display:flex; flex:1; flex-direction:column; gap:4px; min-height:0; overflow:auto; }
.output-po-item { flex:none; display:flex; flex-direction:column; gap:2px; width:100%; padding:8px 10px; border:1px solid transparent; border-radius:6px; background:transparent; color:#34445d; text-align:left; cursor:pointer; }
.output-po-item:hover { background:#f5f8ff; color:#1e5eff; }
.output-po-item.active { border-color:#d4e2ff; background:#edf3ff; color:#1e5eff; }
.output-po-item span { color:#71839a; font-size:12px; }
.output-detail-pane { display:flex; flex:1; flex-direction:column; min-width:0; min-height:0; overflow:hidden; }
.standalone-output .output-quantity-controls { display:flex; flex:0 1 auto; flex-wrap:wrap; justify-content:space-between; align-items:center; gap:6px 12px; min-height:34px; overflow:auto; }
.standalone-output .output-quantity-controls > .section-heading { order:2; margin-left:auto; }
.standalone-output .specification-filters { order:1; margin-top:0; }
.standalone-output .quantity-table { flex:1 1 0; min-height:70px; max-height:none; }
.plan-section { flex:none; background:#fff; border:1px solid #e5ebf5; border-radius:9px; padding:14px 16px; scroll-margin-top:16px; }
.plan-section h2 { margin:0; font-size:15px; color:#182d4a; }
.source-grid { margin:12px 0 0; display:grid; grid-template-columns:repeat(auto-fit,minmax(145px,1fr)); gap:12px; }
.source-grid dt,.muted { color:#62748f; }
.source-grid dd { margin:4px 0 0; font-weight:600; }
.totals { display:flex; flex-wrap:wrap; gap:12px 20px; align-items:center; }
.totals strong,.table-scroll td strong { color:#2059bb; }
.arrival-settings { display:flex; align-items:flex-end; flex-wrap:wrap; gap:8px 16px; margin-top:10px; padding:10px 12px; background:#f8fafd; border:1px solid #e4eaf4; border-radius:6px; }
.arrival-settings :deep(.ant-form-item) { margin:0; }
.arrival-settings :deep(.ant-form-item-label) { padding-bottom:4px; }
.arrival-date { flex:0 1 168px; min-width:0; }
.arrival-date :deep(.ant-picker) { width:100%; }
.table-scroll { overflow:auto; margin-top:10px; }
.table-scroll table { width:100%; min-width:590px; border-collapse:collapse; }
.table-scroll th,.table-scroll td { border:1px solid #e4eaf4; padding:7px 9px; text-align:left; }
.table-scroll th { background:#f0f4fa; white-space:nowrap; }
.table-scroll tr:nth-child(even) { background:#f8fafd; }
.table-scroll :deep(.ant-input-number) { width:95px; }
.table-scroll :deep(.production-commitment-input) { width:95px; }
.muted { margin-top:3px; font-size:12px; }
.source-popover { max-height:320px; max-width:min(620px,80vw); overflow:auto; }
.source-popover table { border-collapse:collapse; white-space:nowrap; }
.source-popover th,.source-popover td { padding:6px 12px; text-align:left; border-bottom:1px solid #e5ebf5; }
.source-popover th { background:#f4f7fb; }
.summary-trigger { border:0; background:transparent; color:#245eca; padding:0; cursor:pointer; }
.inline-tools,.subsection { margin-top:14px; }
.subsection h3 { margin:0; font-size:13px; color:#182d4a; }
.po-tabs { margin-top:8px; }
.po-tabs :deep(.ant-tabs-nav) { margin-bottom:12px; }
.po-pending { margin:10px 0 14px; padding:10px 12px; border-radius:6px; background:#f7f9fc; color:#62748f; font-size:13px; }
.po-details { margin:0 0 14px; }
.po-batches { display:flex; align-items:center; flex-wrap:wrap; gap:8px; margin-bottom:12px; font-size:13px; }
.po-facts { display:flex; flex-wrap:wrap; gap:10px 30px; font-size:13px; }
.po-facts > div { display:grid; gap:3px; }
.po-facts span { color:#62748f; }
.po-facts .po-production { color:#2059bb; }
.po-quantity-heading { margin:0; font-size:14px; color:#182d4a; }
.specification-filters { display:flex; flex-wrap:wrap; align-items:center; gap:8px; margin-top:10px; }
.specification-filters :deep(.ant-select) { width:145px; }
.quantity-table { max-height:min(440px,54vh); font-size:13px; }
.quantity-table th { position:sticky; top:0; z-index:1; }
.quantity-table .extra-check { width:42px; text-align:center; }
.production-quantity-input { width:110px; }
.quantity-empty { padding:8px 12px; border:1px solid #e4eaf4; border-top:0; }
.quantity-empty :deep(.ant-empty) { margin:0; }
.extra-preview { display:flex; flex-wrap:wrap; gap:8px 14px; background:#f5f8ff; padding:10px 12px; border-radius:6px; }
.extra-preview strong { color:#2059bb; }
.extra-note { margin:8px 0 0; }
.batch-po-options { display:flex; flex-wrap:wrap; gap:8px 14px; max-height:160px; overflow:auto; padding:8px 0; }
.restore-line-options { display:flex; flex-direction:column; gap:8px; max-height:280px; overflow:auto; padding:12px 2px; }
.source-po-choices { display:flex; flex-direction:column; gap:8px; max-height:260px; overflow:auto; padding:10px 2px; }
.dialog-actions { display:flex; justify-content:flex-end; margin-top:14px; }
.plan-section textarea,.plan-section p { margin-top:10px; margin-bottom:0; }
@media (max-width:760px) {
  .plan-layout { grid-template-columns:minmax(0,1fr); grid-template-rows:auto minmax(0,1fr); }
}
@media (min-width:761px) and (max-width:1400px) {
  /* 中等宽度优先将单据头排在一行，字段不足时仍允许换行。 */
  .output-source-fields > div { flex-basis:110px; min-width:105px; }
  .output-source-fields > .output-source-order { flex-basis:205px; min-width:200px; }
  .output-source-fields > .output-source-total { flex-basis:70px; min-width:70px; }
}
@media (max-height:700px) {
  /* 小屏时单据头可独立滚动；PO 标题与标签并排，留出明细表头及填写空间。 */
  .output-source-pin { max-height:23vh; padding-top:8px; }
  .output-source { padding:6px 10px; }
  .output-source-fields { flex-wrap:nowrap; overflow-x:auto; padding-bottom:4px; }
  .output-source-fields > div { flex:0 0 140px; }
  .output-source-fields > .output-source-order { flex:0 0 220px; }
  .output-source-fields > .output-source-total { flex:0 0 95px; }
  .output-source-fields :deep(.ant-input), .output-source-readonly { min-height:30px; }
  .output-source-order :deep(.reference-field) { height:30px; min-height:30px; padding-block:2px; }
  .standalone-output .plan-content { padding:8px 0; }
  .standalone-output #production-plan-quantity { padding:8px 10px; }
  .output-footer { padding-block:6px; }
  .output-po-context { grid-column:1 / -1; }
  .standalone-output .output-quantity-controls { min-height:35px; max-height:36px; }
}
@media (max-width:760px) {
  .standalone-output #production-plan-quantity { flex-direction:column; gap:8px; }
  .output-po-sidebar { flex:none; flex-direction:row; align-items:center; width:100%; padding:0 0 6px; border-right:0; border-bottom:1px solid #e8edf4; }
  .output-po-sidebar-heading { flex:none; gap:5px; white-space:nowrap; }
  .output-po-list { flex-direction:row; overflow-x:auto; }
  .output-po-item { width:auto; min-width:82px; padding:5px 8px; }
  .output-po-item span { display:none; }
}
@media (max-width:900px) and (max-height:700px) {
  /* 矮窄窗口分两行显示筛选和批量操作，避免新操作被挤出可视区。 */
  .standalone-output .output-quantity-controls { flex-direction:column; flex-wrap:nowrap; align-items:stretch; justify-content:flex-start; gap:4px; max-height:84px; }
  .standalone-output .output-quantity-controls > .section-heading { flex:none; flex-wrap:nowrap; margin-left:0; overflow-x:auto; }
  .standalone-output .output-quantity-controls > .section-heading :deep(.ant-space) { flex-wrap:nowrap !important; white-space:nowrap; }
  .standalone-output .specification-filters { flex:none; flex-wrap:nowrap; overflow-x:auto; white-space:nowrap; }
}
</style>
