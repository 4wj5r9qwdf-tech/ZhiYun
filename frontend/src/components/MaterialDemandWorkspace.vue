<!--
修改标记：ZY-ERP-20261221-自主投产物料需求，自主需求展示投产规格与物料来源。
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
最近测试时间：2026-12-21
测试状态：productionDemandReference.vitest.js 定向回归通过。
修改标记：ZY-ERP-20261221-工作台预选 PO 查看需求明细
文件版本：1.0.0
文件用途：物料需求计划的新编制工作区。
功能目的：以物料规格颜色核对基础用量、填写计划准备总量，并按 PO 查看来源。
设计思路：主表展示基础用量和总加备量，取整增量按需查看；支持按库存或采购单位直接填写总量。
实现方法：从单据明细计算实时汇总；配置加备沿用单据服务，分配修改仍回写原始来源行。
关键约束：库存单位为权威数量；多 PO 分配之和即整组需求，禁止合并不同规格、颜色或供料方式。
依赖与引用：frontend/src/views/MaterialDemandPlanManage.vue；StandardColumnSettings.vue；frontend/src/utils/materialDemandAllocation.ts；物料需求计划功能任务。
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
文件用途：物料需求计划的新编制工作区。
功能目的：以物料规格颜色核对基础用量、填写计划准备总量，并按 PO 查看来源。
设计思路：主表展示基础用量和总加备量，取整增量按需查看；支持按库存或采购单位直接填写总量。
实现方法：从单据明细计算实时汇总；配置加备沿用单据服务，分配修改仍回写原始来源行。
关键约束：库存单位为权威数量；多 PO 分配之和即整组需求，禁止合并不同规格、颜色或供料方式。
依赖与引用：frontend/src/views/MaterialDemandPlanManage.vue；StandardColumnSettings.vue；frontend/src/utils/materialDemandAllocation.ts；物料需求计划功能任务。
初始开发人员、责任人：待确认；AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
-->
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import message from 'ant-design-vue/es/message'
import StandardColumnSettings from './StandardColumnSettings.vue'
import ColumnResizeGuide from './ColumnResizeGuide.vue'
import { useColumnResizeGuide } from '../composables/useColumnResizeGuide'
import { convertFixedUnitQuantity, displayQuantityPrecision, sumDecimal } from '../utils/decimalDisplay'
import { calculatePoPreparation, convertManualTotal, distributeDemandTotal } from '../utils/materialDemandAllocation'
import { isComposingKey } from '../utils/keyboard'
import { fitTableColumns } from '../utils/tableColumnLayout'

const props=defineProps<{document:any;editable:boolean;busy:boolean;canConfigure:boolean;fullPrecision:boolean;manualUnits?:Record<string,string>;initialPo?:string;selfDemand?:boolean}>()
const emit=defineEmits<{configure:[keys:string[]];manualPending:[pending:boolean];change:[updates:Map<string,string|null>,reason:string];manualUnit:[key:string,unitId:string];openCalculation:[id:string]}>()
const keyword=ref(''),po=ref(props.initialPo),supply=ref<string>(),selected=ref<string[]>([])
watch(()=>props.initialPo, value=>{po.value=value})
type ManualDraft={mode:'fixed'|'purchase';value:string;dirty:boolean;error?:string}
const manualDrafts=ref<Record<string,ManualDraft>>({}),selectedPurchase=ref<Record<string,string>>({})
const manualTotalGroups=ref<Set<string>>(new Set())
const allocateOpen=ref(false),allocateKey=ref<string>(),drafts=ref<Record<string,string|undefined>>({}),target=ref<string>()
const detailPo=ref<string>()
const poPreparation=ref<string>(),poPreparationMode=ref<'rate'|'fixed'>('rate'),poPreparationValue=ref<string>()
const poPreparationNotes=ref<string[]>([])
const labels:Record<string,string>={customer:'客供',purchase:'自采',mixed:'客供＋自采'}
const byId=computed(()=>new Map<string,any>((props.document?.items||[]).map((item:any)=>[String(item.itemId),item])))
const allGroups=computed(()=>(props.document?.summary||[]).map((group:any)=>{
  // 汇总只从当前来源行重新求和，让未保存的数量即时反映在整单与 PO 上。
  const sources=(group.sources||[]).map((item:any)=>byId.value.get(String(item.itemId))).filter(Boolean)
  const originalQuantity=sumDecimal(sources.map((item:any)=>item.originalQuantity))
  const plannedQuantity=sumDecimal(sources.map((item:any)=>item.plannedQuantity))
  const orders=new Map<string,any[]>()
  for(const item of sources){const key=String(item.poNumber||'未命名 PO');const list=orders.get(key)||[];list.push(item);orders.set(key,list)}
  const pos=[...orders].map(([number,lines])=>({number,lines,original:sumDecimal(lines.map(item=>item.originalQuantity)),planned:sumDecimal(lines.map(item=>item.plannedQuantity))}))
  return {...group,sources,originalQuantity,plannedQuantity,pos,unitPlaces:sources[0]?.unitPlaces,
    currentRounding:group.backupRounding && plannedQuantity===sumDecimal([group.backupRounding.roundedQuantity])?group.backupRounding:undefined}
}))
const poOptions=computed(()=>[...new Set<string>([props.initialPo,...(props.document?.items||[]).map((item:any)=>String(item.poNumber||''))].filter(Boolean))].map(value=>({value,label:value})))
const supplyOptions=computed(()=>[...new Set<string>((props.document?.items||[]).map((item:any)=>String(item.supplyMode||'')).filter(Boolean))].map(value=>({value,label:labels[value]||value})))
const groups=computed(()=>{
  const text=keyword.value.trim().toLowerCase()
  return allGroups.value.filter((group:any)=>(!po.value||group.pos.some((entry:any)=>entry.number===po.value)) && (!supply.value||group.supplyMode===supply.value) &&
    (!text||[group.materialCode,group.materialName,group.materialSpec,group.materialColorName,group.categoryName].some(value=>String(value||'').toLowerCase().includes(text))))
})
watch([keyword,po,supply],()=>{selected.value=[]})
const selection=computed(()=>props.editable?{selectedRowKeys:selected.value,preserveSelectedRowKeys:true,onChange:(keys:(string|number)[])=>{selected.value=keys.map(String)}}:undefined)
// 单位与换算放在同一列；基础量、计划量均按库存和采购上下排列，减少横向滚动。
const columns=[{title:'物料编码',key:'materialCode',width:100},{title:'物料名称',key:'materialName',width:130},{title:'物料分类',key:'materialCategory',width:120},
  {title:'颜色',key:'color',width:70},{title:'规格',key:'specification',width:95},{title:'单位与换算',key:'units',width:160},{title:'供料方式',key:'supply',width:90},
  {title:'基础用量',key:'original',width:145},{title:'加备量',key:'backup',width:90,align:'right' as const},
  {title:'计划准备总量',key:'planned',width:205},
  {title:'操作',key:'action',width:160,fixed:'right' as const}]
// 列偏好仅影响当前账号的显示；无效或陈旧配置不改变单据数据。
const columnPreferenceKey=()=>`material_demand_workspace_columns_v1:${localStorage.getItem('userId') || 'anon'}`
function restoreHiddenColumns():string[]{
  try{
    const saved=JSON.parse(localStorage.getItem(columnPreferenceKey()) || '[]')
    if(!Array.isArray(saved))return []
    const known=new Set(columns.map(column=>column.key))
    const hidden=[...new Set<string>(saved.filter((key:unknown):key is string=>typeof key==='string' && known.has(key)))]
    return hidden.length<columns.length?hidden:[]
  }catch{return []}
}
const hiddenColumns=ref<string[]>(restoreHiddenColumns())
const layoutKey=()=>`${columnPreferenceKey()}:layout`
const defaultOrder=()=>columns.map(column=>column.key)
const columnMin=(key:string)=>key==='planned'?180:key==='units'?145:key==='action'?150:key==='original'?125:70
function restoreLayout(){
  try{
    const saved=JSON.parse(localStorage.getItem(layoutKey()) || '{}')
    const valid=new Set(defaultOrder())
    const order=Array.isArray(saved.order)?[...new Set<string>(saved.order.filter((key:unknown):key is string=>typeof key==='string' && valid.has(key) && key!=='action'))]:[]
    for(const key of defaultOrder())if(key!=='action' && !order.includes(key))order.push(key)
    order.push('action')
    const widths:Record<string,number>={}
    if(saved.widths && typeof saved.widths==='object' && !Array.isArray(saved.widths))for(const [key,value] of Object.entries(saved.widths))
      if(valid.has(key) && typeof value==='number' && Number.isFinite(value))widths[key]=Math.max(columnMin(key),Math.min(1200,Math.round(value)))
    return {order,widths}
  }catch{return {order:defaultOrder(),widths:{}}}
}
const savedLayout=restoreLayout(),columnOrder=ref<string[]>(savedLayout.order),preferredWidths=ref<Record<string,number>>(savedLayout.widths)
const workspaceRoot=ref<HTMLElement>(),viewportWidth=ref(0),draggedColumn=ref('')
const { guide, startGuide, updateGuide, endGuide } = useColumnResizeGuide()
let resizeObserver:ResizeObserver|undefined,stopResize:(()=>void)|undefined
const orderedColumns=computed(()=>columnOrder.value.map(key=>columns.find(column=>column.key===key)).filter((column):column is typeof columns[number]=>!!column))
const visibleDefinitions=computed(()=>orderedColumns.value.filter(column=>!hiddenColumns.value.includes(column.key)))
const fittedWidths=computed(()=>{
  const definitions=visibleDefinitions.value
  const available=Math.max(0,viewportWidth.value-(selection.value?48:0)-2)
  if(!available)return Object.fromEntries(definitions.map(column=>[column.key,preferredWidths.value[column.key] ?? column.width]))
  return fitTableColumns(definitions.map(column=>({
    key:column.key,min:columnMin(column.key),preferred:preferredWidths.value[column.key] ?? column.width,
    grow:column.key!=='action',keepPreferred:Object.hasOwn(preferredWidths.value,column.key),
  })),available,Object.keys(preferredWidths.value).length===0)
})
const visibleColumns=computed(()=>visibleDefinitions.value.map(column=>({...column,width:fittedWidths.value[column.key],customHeaderCell:()=>({
  class:column.key==='action'?'ops-th':'demand-resizable-th',draggable:column.key!=='action',
  onMousedown:(event:MouseEvent)=>resizeColumn(column.key,event),
  onDragstart:()=>{draggedColumn.value=column.key},onDragover:(event:DragEvent)=>event.preventDefault(),
  onDrop:()=>{moveColumn(columnOrder.value.indexOf(draggedColumn.value),columnOrder.value.indexOf(column.key));draggedColumn.value=''},
})})))
const columnSettingsItems=computed(()=>orderedColumns.value.map(column=>({key:column.key,title:column.title,visible:!hiddenColumns.value.includes(column.key),width:preferredWidths.value[column.key] ?? fittedWidths.value[column.key] ?? column.width,moveLocked:column.key==='action'})))
const tableWidth=computed(()=>visibleColumns.value.reduce((sum,column)=>sum+(column.width||0),selection.value?48:0))
function persistLayout(){try{localStorage.setItem(layoutKey(),JSON.stringify({order:columnOrder.value,widths:preferredWidths.value}))}catch{/* 不影响当前视图。 */}}
function moveColumn(from:number,to:number){
  if(from<0 || to<0 || from>=columnOrder.value.length || to>=columnOrder.value.length || columnOrder.value[from]==='action' || columnOrder.value[to]==='action')return
  const [key]=columnOrder.value.splice(from,1);if(key)columnOrder.value.splice(to,0,key);persistLayout()
}
function adjustColumn(key:string,delta:number){
  const column=columns.find(item=>item.key===key);if(!column || hiddenColumns.value.includes(key))return
  preferredWidths.value={...preferredWidths.value,[key]:Math.max(columnMin(key),Math.min(1200,Math.round((preferredWidths.value[key] ?? fittedWidths.value[key] ?? column.width)+delta)))};persistLayout()
}
function resizeColumn(key:string,event:MouseEvent){
  const cell=event.currentTarget as HTMLElement;if(event.button!==0 || event.clientX<cell.getBoundingClientRect().right-14)return
  const column=columns.find(item=>item.key===key);if(!column)return
  const origin=event.clientX,width=fittedWidths.value[key] ?? column.width
  const onMove=(move:MouseEvent)=>{
    const next=Math.max(columnMin(key),Math.min(1200,Math.round(width+move.clientX-origin)))
    preferredWidths.value={...preferredWidths.value,[key]:next}
    updateGuide(next)
  }
  const onUp=()=>{document.removeEventListener('mousemove',onMove);document.removeEventListener('mouseup',onUp);stopResize=undefined;endGuide();persistLayout()}
  stopResize?.();stopResize=onUp;startGuide(cell,workspaceRoot.value,width);document.addEventListener('mousemove',onMove);document.addEventListener('mouseup',onUp);event.preventDefault();event.stopPropagation()
}
function autoColumns(){preferredWidths.value={};persistLayout()}
onMounted(()=>{if(workspaceRoot.value){viewportWidth.value=workspaceRoot.value.clientWidth;resizeObserver=new ResizeObserver(()=>{if(workspaceRoot.value)viewportWidth.value=workspaceRoot.value.clientWidth});resizeObserver.observe(workspaceRoot.value)}})
onBeforeUnmount(()=>{stopResize?.();resizeObserver?.disconnect()})
function setColumnVisible(key:string,visible:boolean){
  if(!columns.some(column=>column.key===key))return
  if(!visible && key==='planned' && Object.values(manualDrafts.value).some(draft=>draft.dirty)){
    message.warning('请先完成或修正计划准备总量，再隐藏该列');return
  }
  if(!visible && visibleColumns.value.length===1 && !hiddenColumns.value.includes(key)){
    message.warning('请至少保留一列');return
  }
  // 尚未修改的焦点草稿在隐藏输入列时丢弃，恢复列后从实际计划值重新显示。
  if(!visible && key==='planned')manualDrafts.value={}
  hiddenColumns.value=visible?hiddenColumns.value.filter(item=>item!==key):[...new Set([...hiddenColumns.value,key])]
  try{localStorage.setItem(columnPreferenceKey(),JSON.stringify(hiddenColumns.value))}catch{/* 偏好不可写时仍可使用本次显示设置。 */}
}
function resetColumns(){hiddenColumns.value=[];columnOrder.value=defaultOrder();preferredWidths.value={};try{localStorage.removeItem(columnPreferenceKey());localStorage.removeItem(layoutKey())}catch{/* 不影响当前视图。 */}}
function fmt(value:unknown,places?:number){return value==null?'—':displayQuantityPrecision(value,places,props.fullPrecision)}
function displayChange(value:string|null,unit:string,places?:number){return value==null?'未记录':value==='0'?'—':`${fmt(value,places)} ${unit||''}`}
/** 加备量直接比较最终计划与基础用量；负数标记为减少，不误写成加备。 */
function totalPreparation(group:any){
  const difference=sumDecimal([group.plannedQuantity,`-${group.originalQuantity}`])
  if(difference===null)return '未记录'
  if(difference==='0')return '—'
  const negative=difference.startsWith('-')
  return `${negative?'减少 ':''}${fmt(negative?difference.slice(1):difference,group.unitPlaces)} ${group.inventoryUnitName||''}`
}
/** 仅在当前计划仍等于取整时的结果时展示其中增量；手工改量后不猜测其归因。 */
function currentRoundingIncrement(group:any){
  if(!group.backupSetting?.rounded || sumDecimal([group.backupSetting.resultQuantity])!==sumDecimal([group.plannedQuantity]))return '—'
  const value=breakdown(group).rounding
  return value===null?'—':displayChange(value,group.inventoryUnitName,group.unitPlaces)
}
/** 取整明细保留在加备量提示中；计划已改动时不猜测旧增量的归属。 */
function roundingExplanation(group:any){
  const unchanged=sumDecimal([group.backupSetting?.resultQuantity])===sumDecimal([group.plannedQuantity])
  const value=unchanged?breakdown(group).rounding:null
  if(value==='0')return '本次采购单位取整未增加数量。'
  if(value===null)return '本物料设置过采购单位取整，当前数量变化或历史记录不足时不推测取整增量。'
  return `加备量中，采购单位取整增加 ${currentRoundingIncrement(group)}。`
}
/** 新快照能分开追溯，老单仅在有足够证据时拆分；其他差额绝不猜成加备或取整。 */
function breakdown(group:any){
  const base=sumDecimal([group.originalQuantity]),planned=sumDecimal([group.plannedQuantity]),setting=group.backupSetting
  if(base===null||planned===null)return {preparation:null,rounding:null,other:null,unclassified:true}
  const difference=sumDecimal([planned,`-${base}`])
  if(!setting){
    // 本次明确手填总量或行历史有对应操作时，差额可归为人工调整；其余旧单不推测。
    const manual=manualTotalGroups.value.has(group.key) || (group.sources||[]).some((item:any)=>String(item.adjustmentReason||'').includes(`${group.materialCode} 计划准备 `))
    return difference==='0' || manual?{preparation:'0',rounding:'0',other:difference}:{preparation:null,rounding:null,other:difference,unclassified:true}
  }
  const result=sumDecimal([setting.resultQuantity])
  if(setting.baseQuantity!=null && sumDecimal([setting.baseQuantity])===base && setting.preparationQuantity!=null && setting.roundingIncrement!=null && result!==null){
    const preparation=sumDecimal([setting.preparationQuantity]),rounding=sumDecimal([setting.roundingIncrement])
    if(preparation!==null && rounding!==null && sumDecimal([base,preparation,rounding])===result)
      return {preparation,rounding,other:sumDecimal([planned,`-${result}`])}
  }
  // 兼容已有快照：只有总量未再变化且取整增量确实保留时才拆分。
  if(result===planned && result!==null){
    const rounding=setting.rounded ? sumDecimal([group.backupRounding?.increment]) : '0'
    if(rounding!==null)return {preparation:sumDecimal([result,`-${base}`,`-${rounding}`]),rounding,other:'0'}
  }
  return {preparation:null,rounding:null,other:difference,unclassified:true}
}
function unitReference(group:any,unit:any){const value=convertFixedUnitQuantity(String(group.plannedQuantity),String(unit.inventoryFactor));return value?(value.approximate?'约 ':'')+value.value:'—'}
function baseUnitReference(group:any,unit:any){const value=convertFixedUnitQuantity(String(group.originalQuantity),String(unit.inventoryFactor));return value?(value.approximate?'约 ':'')+value.value:'—'}
function purchaseUnitId(group:any){
  const units=group.roundingUnits||[]
  const chosen=selectedPurchase.value[group.key] || props.manualUnits?.[group.key] || group.backupSetting?.purchaseUnitId
  return units.some((unit:any)=>unit.unitId===chosen)?chosen:units.length===1?units[0].unitId:undefined
}
function selectedPurchaseUnit(group:any){return (group.roundingUnits||[]).find((unit:any)=>unit.unitId===purchaseUnitId(group))}
function unavailablePurchaseUnits(group:any){
  const available=new Set((group.roundingUnits||[]).map((unit:any)=>String(unit.unitId)))
  return (group.purchaseUnits||[]).filter((unit:any)=>unit.unitId!=null && !available.has(String(unit.unitId)))
}
function selectPurchaseUnit(key:string,value:unknown){if(typeof value==='string')selectedPurchase.value[key]=value}
/** 两个框均展示当前计划值；采购单位除不尽时只标记近似值，不将显示值自动写回。 */
function purchaseReference(group:any){const unit=selectedPurchaseUnit(group);return unit?convertFixedUnitQuantity(String(group.plannedQuantity),String(unit.inventoryFactor)):null}
function manualValue(group:any,mode:'fixed'|'purchase'){
  const draft=manualDrafts.value[group.key]
  if(draft?.mode===mode)return draft.value
  return mode==='fixed'?String(group.plannedQuantity ?? ''):purchaseReference(group)?.value || ''
}
function beginManualTotal(group:any,mode:'fixed'|'purchase'){
  if(manualDrafts.value[group.key])return
  manualDrafts.value[group.key]={mode,value:manualValue(group,mode),dirty:false}
}
function editManualTotal(group:any,mode:'fixed'|'purchase',value:string){
  if(!manualDrafts.value[group.key])beginManualTotal(group,mode)
  const draft=manualDrafts.value[group.key]
  if(draft?.mode===mode){draft.value=value;draft.dirty=true;draft.error=undefined}
}
function cancelManualTotal(key:string){delete manualDrafts.value[key]}
function commitManualTotal(group:any){
  const draft=manualDrafts.value[group.key]
  if(!draft)return
  if(!draft.dirty){cancelManualTotal(group.key);return}
  const {value,mode}=draft
  const unit=mode==='purchase'?selectedPurchaseUnit(group):undefined
  try {
    if(mode==='purchase' && !unit)throw new Error('请先选择有固定换算的采购单位')
    // 采购单位总量先精确换回库存单位，再按当前来源比例分配；不触发采购单或自动取整。
    const places=mode==='purchase' && unit?.unitPlaces!=='' && unit?.unitPlaces!=null?Number(unit.unitPlaces):mode==='fixed'?group.unitPlaces:undefined
    const factor=mode==='purchase'?unit.inventoryFactor:'1'
    const total=convertManualTotal(value,factor,places,group.unitPlaces)
    const updates=distributeDemandTotal(group.sources,total)
    const name=mode==='purchase'?unit.unitName:group.inventoryUnitName
    const explanation=mode==='purchase'?`（1 ${name} = ${factor} ${group.inventoryUnitName}）`:''
    emit('change',updates,`${group.materialCode} 计划准备 ${value} ${name}${explanation}，折合 ${total} ${group.inventoryUnitName}`)
    if(mode==='purchase')emit('manualUnit',group.key,String(unit.unitId))
    manualTotalGroups.value=new Set([...manualTotalGroups.value,group.key])
    cancelManualTotal(group.key)
  } catch(error:any) {draft.error=error.message||'无法计算计划准备总量'}
}
/** 普通回车依次进入可编辑数量框，跳过禁用项；输入无效时停在当前框等待修正。 */
async function advanceManualTotal(event:KeyboardEvent,group:any,mode:'fixed'|'purchase'){
  if(event.key!=='Enter' || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey || event.repeat || isComposingKey(event))return
  const input=event.target
  if(!(input instanceof HTMLInputElement))return
  const table=input.closest('.demand-table')
  if(!table)return
  event.preventDefault();event.stopPropagation()
  commitManualTotal(group)
  if(manualDrafts.value[group.key]?.error)return
  await nextTick()
  // 计算后表格可能重新渲染，按组键和输入类型重新定位，不能持有旧 DOM 节点。
  const entries=[...table.querySelectorAll<HTMLInputElement>('input[data-demand-entry]')].filter(field=>!field.disabled && field.getClientRects().length>0)
  const index=entries.findIndex(field=>field.dataset.demandGroup===String(group.key) && field.dataset.demandMode===mode)
  const next=index<0?undefined:entries[index+1]
  if(next){next.focus();next.select()}
}
// 切换到另一张单据时清空尚未应用的行输入，避免误用于新来源。
watch(()=>props.document?.calculationBasis || props.document?.id,()=>{manualDrafts.value={};selectedPurchase.value={};manualTotalGroups.value=new Set()})
// 未结束或未通过校验的输入必须阻止保存和离开，即使输入框已被清空。
watch(manualDrafts,values=>emit('manualPending',Object.values(values).some(value=>value.dirty)),{deep:true,flush:'sync'})
function settingLabel(group:any){
  const setting=group.backupSetting
  if(!setting)return group.backupRate!=null?`历史加备 ${group.backupRate}%`:''
  const mode=setting.mode==='rate'?`加备 ${setting.value}%`:setting.mode==='purchase'?`加备 ${setting.value} ${setting.purchaseUnitName||'采购单位'}`:`加备 ${setting.value} ${group.inventoryUnitName||''}`
  const rounding=setting.rounded?` · 按${setting.unitName||'采购单位'}取整`:''
  const adjusted=sumDecimal([setting.resultQuantity])!==sumDecimal([group.plannedQuantity])?' · 数量已调整':''
  return mode+rounding+adjusted
}
// 部分历史快照将编码拼进名称；仅识别明确的“编码 + 分隔符”，避免裁掉名称本身。
function materialName(group:any){const code=String(group.materialCode||'').trim(),name=String(group.materialName||'').trim();if(!name || name===code)return '';if(!code || !name.startsWith(code))return name;return name.slice(code.length).match(/^\s+[·\-–—]\s+(.+)$/)?.[1] || name}
function materialLabel(group:any){return [group.materialCode,materialName(group)].filter(Boolean).join(' · ')}
const current=computed(()=>allGroups.value.find((group:any)=>group.key===allocateKey.value))
const allocationTotal=computed(()=>sumDecimal(Object.values(drafts.value)))
function openAllocation(group:any){
  if(manualDrafts.value[group.key]?.dirty){message.warning('请先完成或修正该物料的计划准备总量');return}
  allocateKey.value=group.key;drafts.value=Object.fromEntries(group.pos.map((entry:any)=>[entry.number,entry.planned]));target.value=group.plannedQuantity
  detailPo.value=po.value;poPreparation.value=undefined;poPreparationNotes.value=[];allocateOpen.value=true
}
function openPoPreparation(number:string){poPreparation.value=number;poPreparationMode.value='rate';poPreparationValue.value=undefined}
function applyPoPreparation(entry:any){
  if(!current.value || poPreparationValue.value==null)return
  try{
    // 明确按该 PO 的基础用量重算，不改动其他 PO 的目标数量。
    const next=calculatePoPreparation(entry.original,poPreparationMode.value,poPreparationValue.value,current.value.unitPlaces)
    const nextDrafts={...drafts.value,[entry.number]:next}
    const total=sumDecimal(Object.values(nextDrafts));if(total===null)throw new Error('请先填写所有 PO 数量')
    drafts.value=nextDrafts
    target.value=total
    poPreparationNotes.value.push(`${entry.number} 按基础用量加备 ${poPreparationValue.value}${poPreparationMode.value==='rate'?'%':' '+(current.value.inventoryUnitName||'')}`)
    poPreparation.value=undefined
  }catch(error:any){message.error(error.message||'无法计算 PO 加备')}
}
function distributeTarget(){
  if(!current.value || target.value==null)return
  try {
    // 先按当前 PO 数量分配整组目标，再在每个 PO 内按来源行分配；不跨物料单位。
    const virtual=current.value.pos.map((entry:any)=>({itemId:entry.number,originalQuantity:entry.original,plannedQuantity:drafts.value[entry.number],unitPlaces:current.value.unitPlaces}))
    drafts.value=Object.fromEntries(distributeDemandTotal(virtual,target.value))
  }catch(error:any){message.error(error.message||'无法按比例分配')}
}
function applyAllocation(){
  if(!current.value || !props.editable || props.busy)return
  try {
    const updates=new Map<string,string|null>()
    for(const entry of current.value.pos){
      const value=drafts.value[entry.number]
      if(value==null || value==='')throw new Error(`请填写 ${entry.number} 的计划需用量`)
      for(const [id,quantity] of distributeDemandTotal(entry.lines,value))updates.set(id,quantity)
    }
    const total=allocationTotal.value
    if(total===null)throw new Error('请填写有效的 PO 分配数量')
    if(target.value==null || target.value==='')throw new Error('请填写整单目标数量')
    if(sumDecimal([target.value])!==total)throw new Error('PO 合计与整单目标不一致，请先按比例分配或调整各 PO 数量')
    emit('change',updates,[`${current.value.materialCode} 调整 PO 分配，计划需用 ${total} ${current.value.inventoryUnitName||''}`,...poPreparationNotes.value].join('；'))
    allocateOpen.value=false
  }catch(error:any){message.error(error.message||'无法应用 PO 分配')}
}
</script>
<template>
  <div ref="workspaceRoot" class="demand-workspace">
    <div class="demand-controls">
      <a-input v-model:value="keyword" allow-clear placeholder="搜索物料、规格或颜色" aria-label="搜索物料" class="demand-search" />
      <a-select v-if="!selfDemand" v-model:value="po" allow-clear placeholder="全部 PO" aria-label="客户 PO" :options="poOptions" class="demand-filter" />
      <a-select v-model:value="supply" allow-clear placeholder="全部供料方式" aria-label="供料方式" :options="supplyOptions" class="demand-filter" />
      <span v-if="po" class="demand-note">筛选仅定位物料，数量仍为整单合计</span>
      <div class="demand-control-actions">
        <a-button v-if="editable" :disabled="busy || !selected.length || !canConfigure" @click="emit('configure',selected)">批量设置加备{{ selected.length ? `（${selected.length}）` : '' }}</a-button>
        <StandardColumnSettings compact :items="columnSettingsItems" @visible="setColumnVisible" @adjust="adjustColumn" @move="moveColumn" @auto="autoColumns" @reset="resetColumns" />
      </div>
    </div>
    <p v-if="hiddenColumns.includes('units') && groups.some((group:any)=>group.roundingUnits?.length>1 && !purchaseUnitId(group))" class="demand-note">部分物料需要选择采购单位，请在列设置中显示「单位与换算」。</p>
    <p v-if="editable" class="demand-note">填写库存或采购单位的计划总量，离开输入框即自动换算；加备量包含采购单位取整增加的数量。</p>
    <p v-if="editable && !canConfigure" class="demand-note">请先保存当前数量调整，再设置加备。</p>
    <ColumnResizeGuide :guide="guide" />
    <a-table v-if="groups.length" class="demand-table" size="middle" bordered row-key="key" :columns="visibleColumns" :data-source="groups" :row-selection="selection" :pagination="{pageSize:20,showSizeChanger:true,showTotal:(total:number)=>`共 ${total} 项`}" :scroll="{x:tableWidth}" :sticky="true">
      <template #bodyCell="{column,record}">
        <strong v-if="column.key==='materialCode'">{{ record.materialCode || '—' }}</strong>
        <span v-else-if="column.key==='materialName'" class="material-cell">{{ materialName(record) || '—' }}</span>
        <span v-else-if="column.key==='materialCategory'" class="material-cell">{{ record.categoryName || '未分类' }}</span>
        <span v-else-if="column.key==='specification'">{{ record.materialSpec || '—' }}</span>
        <span v-else-if="column.key==='color'">{{ record.materialColorName || '—' }}</span>
        <div v-else-if="column.key==='units'" class="units-cell">
          <div><span class="quantity-label">库存单位</span>{{ record.inventoryUnitName || '—' }}</div>
          <div><span class="quantity-label">采购单位</span>
            <template v-if="record.roundingUnits?.length">
              <a-select v-if="record.roundingUnits.length>1" :value="purchaseUnitId(record)" :disabled="!!manualDrafts[record.key]?.error" :aria-label="materialLabel(record)+' 采购单位'" placeholder="选择单位" size="small" class="purchase-unit-select" :options="record.roundingUnits.map((unit:any)=>({value:unit.unitId,label:unit.unitName}))" @update:value="value=>selectPurchaseUnit(record.key,value)" />
              <span v-else>{{ record.roundingUnits[0].unitName }}</span>
            </template>
            <span v-else>未设置固定换算</span>
          </div>
          <small v-if="selectedPurchaseUnit(record)" class="demand-sub">1 {{ selectedPurchaseUnit(record).unitName }} = {{ selectedPurchaseUnit(record).inventoryFactor }} {{ record.inventoryUnitName }}</small>
          <small v-if="unavailablePurchaseUnits(record).length" class="demand-sub">{{ unavailablePurchaseUnits(record).map((unit:any)=>unit.unitName).join('、') }}：无共同固定换算</small>
        </div>
        <a-tag v-else-if="column.key==='supply'">{{ labels[record.supplyMode] || record.supplyMode || '—' }}</a-tag>
        <div v-else-if="column.key==='original'" class="quantity-pair"><div><span class="quantity-label">库存单位</span>{{ fmt(record.originalQuantity,record.unitPlaces) }} {{ record.inventoryUnitName }}</div><div><span class="quantity-label">采购单位</span>{{ selectedPurchaseUnit(record) ? `${baseUnitReference(record,selectedPurchaseUnit(record))} ${selectedPurchaseUnit(record).unitName}` : '—' }}</div></div>
        <a-tooltip v-else-if="column.key==='backup' && record.backupSetting?.rounded" :title="roundingExplanation(record)" :trigger="['hover','focus']"><span class="rounding-detail" tabindex="0" :aria-label="`加备量 ${totalPreparation(record)}，查看取整说明`">{{ totalPreparation(record) }}</span></a-tooltip>
        <span v-else-if="column.key==='backup'">{{ totalPreparation(record) }}</span>
        <template v-else-if="column.key==='planned'">
          <small v-if="String(sumDecimal([record.plannedQuantity,`-${record.originalQuantity}`])).startsWith('-')" class="demand-shortage">低于基础需求，请核对</small>
          <div v-if="editable" key="manual-total" class="manual-total">
            <label><span class="quantity-label">库存单位</span><a-input size="small" inputmode="decimal" data-demand-entry data-form-entry-managed data-form-entry-select-all :data-demand-group="record.key" data-demand-mode="fixed" :disabled="busy || (!!manualDrafts[record.key]?.error && manualDrafts[record.key].mode!=='fixed')" :aria-label="materialLabel(record)+' 库存单位计划总量'" :value="manualValue(record,'fixed')" @focus="beginManualTotal(record,'fixed')" @input="editManualTotal(record,'fixed',($event.target as HTMLInputElement).value)" @blur="commitManualTotal(record)" @keydown="advanceManualTotal($event,record,'fixed')" @keydown.esc="cancelManualTotal(record.key)" /><span class="quantity-unit">{{ record.inventoryUnitName || '—' }}</span></label>
            <label><span class="quantity-label">采购单位<em v-if="purchaseReference(record)?.approximate">约</em></span><a-input size="small" inputmode="decimal" data-demand-entry data-form-entry-managed data-form-entry-select-all :data-demand-group="record.key" data-demand-mode="purchase" :disabled="busy || !selectedPurchaseUnit(record) || (!!manualDrafts[record.key]?.error && manualDrafts[record.key].mode!=='purchase')" :aria-label="materialLabel(record)+' 采购单位计划总量'" :value="manualValue(record,'purchase')" :placeholder="record.roundingUnits?.length ? '选择单位' : '无固定换算'" @focus="beginManualTotal(record,'purchase')" @input="editManualTotal(record,'purchase',($event.target as HTMLInputElement).value)" @blur="commitManualTotal(record)" @keydown="advanceManualTotal($event,record,'purchase')" @keydown.esc="cancelManualTotal(record.key)" /><span class="quantity-unit">{{ selectedPurchaseUnit(record)?.unitName || '—' }}</span></label>
          </div>
          <small v-show="!!manualDrafts[record.key]?.error" class="demand-shortage">{{ manualDrafts[record.key]?.error }}，可修改或按 Esc 撤销</small>
          <div v-if="!editable" class="quantity-pair"><div><span class="quantity-label">库存单位</span>{{ fmt(record.plannedQuantity,record.unitPlaces) }} {{ record.inventoryUnitName }}</div><div><span class="quantity-label">采购单位</span>{{ selectedPurchaseUnit(record) ? `${unitReference(record,selectedPurchaseUnit(record))} ${selectedPurchaseUnit(record).unitName}` : '—' }}</div></div>
          <small v-if="settingLabel(record)" class="demand-sub">{{ settingLabel(record) }}</small><small v-if="record.currentRounding" class="demand-sub">{{ record.currentRounding.purchaseQuantity }} {{ record.currentRounding.unitName }} · 当前整包装</small>
        </template>
        <!-- 一个入口同时查看 PO 来源和按需调整分配，避免表格重复展示同一操作。 -->
        <a-space v-else-if="column.key==='action'" :size="6"><a-button v-if="editable" size="small" :disabled="busy || !canConfigure" @click="emit('configure',[record.key])">设置加备</a-button><a-button size="small" @click="openAllocation(record)">{{ selfDemand?'投产规格明细':'PO 明细' }}</a-button></a-space>
      </template>
    </a-table>
    <a-empty v-else description="当前条件下没有物料需求" />
  <a-modal v-model:open="allocateOpen" :title="selfDemand?'投产规格需求明细':editable?'PO 需求明细与分配':'PO 需求明细'" :width="960" :body-style="{maxHeight:'70vh',overflowY:'auto'}" :ok-text="editable && !selfDemand?'应用分配':'关闭'" cancel-text="取消" @ok="editable && !selfDemand?applyAllocation():allocateOpen=false">
      <template v-if="current">
        <p class="allocation-material"><strong>{{ materialLabel(current) }}</strong> <span>{{ [current.materialSpec,current.materialColorName,current.inventoryUnitName].filter(Boolean).join(' / ') }}</span></p>
        <template v-if="!selfDemand">
        <p class="demand-note">调整各 PO 后合计必须等于整单目标；修改整单目标时，可按当前比例分配后再手工调整。</p>
        <div v-if="editable" class="allocation-target"><span>整单目标</span><a-input-number v-model:value="target" :min="0" string-mode aria-label="整单目标数量" /><span>{{ current.inventoryUnitName }}</span><a-button :disabled="target==null" @click="distributeTarget">按当前比例分配</a-button></div>
        <div class="allocation-head"><span>客户 PO</span><span>基础用量</span><span>计划需用</span></div>
        <div v-for="entry in current.pos" :key="entry.number" class="allocation-row"><strong>{{ entry.number }}</strong><span>{{ fmt(entry.original,current.unitPlaces) }} {{ current.inventoryUnitName }}</span><span><a-input-number v-if="editable" v-model:value="drafts[entry.number]" :min="0" string-mode :aria-label="entry.number+' 计划需用'" /><template v-else>{{ fmt(entry.planned,current.unitPlaces) }}</template> {{ current.inventoryUnitName }}
          <a-popover v-if="editable" :open="poPreparation===entry.number" trigger="click" placement="bottomRight" @open-change="value=>{if(value)openPoPreparation(entry.number);else poPreparation=undefined}">
            <template #content><div class="po-preparation"><strong>设置 {{ entry.number }} 加备</strong><span class="demand-note">按该 PO 的基础用量重新计算</span><a-radio-group v-model:value="poPreparationMode"><a-radio value="rate">比例</a-radio><a-radio value="fixed">固定数量</a-radio></a-radio-group><div><a-input-number v-model:value="poPreparationValue" :min="0" string-mode :aria-label="entry.number+' 加备数值'" /> {{ poPreparationMode==='rate'?'%':current.inventoryUnitName }}</div><a-button type="primary" size="small" :disabled="poPreparationValue==null" @click="applyPoPreparation(entry)">应用到此 PO</a-button></div></template>
            <a-button size="small">设置加备</a-button>
          </a-popover>
        </span></div>
        <div class="allocation-sum">PO 合计 <strong>{{ fmt(allocationTotal,current.unitPlaces) }} {{ current.inventoryUnitName }}</strong></div>
        </template>
        <!-- 同一弹窗直接展示全部 PO 色码来源，无需逐层展开；筛选只影响当前查看范围。 -->
        <div class="detail-heading"><strong>{{ selfDemand?'投产规格':'订单色码来源' }}</strong><a-select v-if="!selfDemand" v-model:value="detailPo" allow-clear placeholder="全部 PO" aria-label="筛选明细 PO" :options="current.pos.map((entry:any)=>({value:entry.number,label:entry.number}))" style="width:155px" /></div>
        <a-table class="allocation-details" size="small" :pagination="{pageSize:10,showSizeChanger:false,showTotal:(total:number)=>`共 ${total} 条`}" row-key="itemId" :data-source="current.sources.filter((line:any)=>!detailPo || String(line.poNumber||'未命名 PO')===detailPo)" :scroll="{x:720,y:260}">
          <a-table-column v-if="!selfDemand" title="客户 PO" data-index="poNumber" key="po" />
          <a-table-column title="款号 / 子款" key="style"><template #default="{record:line}">{{ [line.sourceStyleCode,line.childStyleCode].filter(Boolean).join(' / ') || '—' }}<small v-if="line.deliveryIndex!=null" class="demand-sub">第 {{ Number(line.deliveryIndex)+1 }} 批</small></template></a-table-column>
          <a-table-column title="成衣色码" key="spec"><template #default="{record:line}">{{ [line.colorName,line.sizeName].filter(Boolean).join(' / ') || '—' }}</template></a-table-column>
          <a-table-column title="基础用量" key="original"><template #default="{record:line}">{{ fmt(line.originalQuantity,line.unitPlaces) }} {{ line.inventoryUnitName }}</template></a-table-column>
          <a-table-column title="当前计划需用" key="planned"><template #default="{record:line}">{{ fmt(line.plannedQuantity,line.unitPlaces) }} {{ line.inventoryUnitName }}</template></a-table-column>
          <a-table-column title="操作" key="action"><template #default="{record:line}"><a-button size="small" @click="emit('openCalculation',String(line.itemId))">查看计算</a-button></template></a-table-column>
        </a-table>
        <p v-if="editable && !selfDemand" class="demand-note">调整分配后，色码来源中的计划数量将在点击“应用分配”后更新。</p>
      </template>
    </a-modal>
  </div>
</template>
<style scoped>
.demand-controls{display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin-bottom:12px;padding:10px;background:#f6f8fc;border:1px solid #e6edf6;border-radius:6px}.demand-search{width:220px}.demand-filter{width:145px}.demand-control-actions{margin-left:auto}.demand-note{color:#74859b;font-size:12px}.demand-sub{display:block;color:#8290a4;font-size:11px;margin-top:3px}.demand-total{color:#155be4}.demand-po-title{font-weight:600;margin:4px 0 10px;color:#263a57}.demand-po-title span{font-size:12px;font-weight:normal;color:#8492a5;margin-left:10px}.allocation-material{display:flex;gap:12px;flex-wrap:wrap;color:#283d59}.allocation-material span{color:#72849a}.allocation-target{display:flex;gap:8px;align-items:center;flex-wrap:wrap;padding:10px;background:#f6f9fe;border-radius:5px;margin:12px 0}.allocation-head,.allocation-row{display:grid;grid-template-columns:1fr 1fr 1.4fr;gap:12px;align-items:center;padding:9px;border-bottom:1px solid #e8edf5}.allocation-head{background:#f6f8fc;color:#72849a;font-size:12px}.allocation-row :deep(.ant-input-number){width:130px}.allocation-sum{text-align:right;padding:12px;color:#71839a}.allocation-sum strong{color:#155be4;margin-left:8px}@media(max-width:700px){.demand-control-actions{margin-left:0}.allocation-head,.allocation-row{grid-template-columns:1fr 1fr 1fr}.allocation-row :deep(.ant-input-number){width:85px}}
.po-preparation{display:grid;gap:8px;min-width:230px}.allocation-row :deep(.ant-btn){margin-left:6px}
.demand-control-actions{display:flex;gap:8px}
.detail-heading{display:flex;align-items:center;justify-content:space-between;gap:12px;margin:8px 0;color:#263a57}.allocation-details{margin-bottom:8px}
.units-cell,.quantity-pair{display:flex;flex-direction:column;gap:4px}.quantity-label{display:inline-block;flex:none;width:56px;color:#71839a;font-size:11px}.purchase-unit-select{width:88px}.manual-total{display:flex;flex-direction:column;gap:4px}.manual-total label{display:flex;align-items:center;gap:4px;min-width:0}.manual-total :deep(.ant-input){flex:0 1 100px;width:100px;min-width:0}.manual-total em{font-style:normal;color:#ad6800}.quantity-unit{width:22px;flex:none;white-space:nowrap}
.demand-table :deep(th.demand-resizable-th){position:relative}.demand-table :deep(th.demand-resizable-th::after){content:'';position:absolute;right:0;top:0;width:12px;height:100%;cursor:col-resize}
.rounding-detail{cursor:help;border-bottom:1px dashed #8da3bf}.rounding-detail:focus-visible{outline:2px solid #80a4ff;outline-offset:2px}
.material-cell{overflow-wrap:anywhere;line-height:1.45}
.demand-shortage{display:block;color:#cf1322;font-size:11px;margin-top:3px}
</style>
