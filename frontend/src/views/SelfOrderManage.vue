<!--
文件用途：自主生产订单列表及录入工作区。
文件版本：1.3.2
功能目的：录入与查看自主生产订单，快速核对下单的款式、规格、品牌和计划数量。
设计思路：沿用客户订单的页内录入、分区导航、明细与底部操作。
实现方法：从订单接口取得快照和只读补充信息，列表按款式展开规格并分别计算件与套。
关键约束：历史品牌、规格和 SKU 优先使用快照，资料参考及后补编码仅供展示。
依赖与引用：frontend/src/components/OrderStyleDetailsPopover.vue；Docs/功能任务/ZY-ERP-20261217-自主订单.md
初始开发人员：JY；初始开发时间：2026-12-17；当前责任人：JY
最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-订单交期保护，反审核后保护已审交期及批次范围。
修改标记：ZY-ERP-20261217-自主订单，增加品牌、列表款式规格弹层及件套数量汇总。
修改标记：ZY-ERP-20261217-自主订单，接入提审、审核、反审核及审批中心穿透。
修改标记：ZY-ERP-20261219-历史代码首轮审查，预检规格行数，并按各行保存的生产方式独立呈现件、套及配套。
最近测试时间：2026-12-19；测试人员：待确认；测试状态：隔离工作树回归和构建结果见审查记录
测试范围与记录位置：规格上限、历史快照、审批状态和权限；Docs/项目记录/2026-12-19-历史代码首轮审查.md。
-->
<script setup lang="ts">
import { computed, onActivated, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import dayjs from 'dayjs'
import DatePicker from 'ant-design-vue/es/date-picker'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import FoundationTable from '../components/FoundationTable.vue'
import OrderProcessAction from '../components/OrderProcessAction.vue'
import OrderReverseApprovalDialog from '../components/OrderReverseApprovalDialog.vue'
import OrderSpecificationToolbar from '../components/OrderSpecificationToolbar.vue'
import OrderStyleDetailsPopover from '../components/OrderStyleDetailsPopover.vue'
import OrderStyleGroups from '../components/OrderStyleGroups.vue'
import SelfOrderSku from '../components/SelfOrderSku.vue'
import SpecificationQuantityMatrix from '../components/SpecificationQuantityMatrix.vue'
import { formatQuantitySummary, quantitySummary, matrixAxis, matchesDimensions, orderStyleModeKey } from '../utils/orderStyleGroups'
import OrderMaterialResults from '../components/OrderMaterialResults.vue'
import StandardListLayout from '../components/StandardListLayout.vue'
import OrderStyleSpecificationPicker from '../components/OrderStyleSpecificationPicker.vue'
import { foundationError, foundationRequest } from '../utils/foundation'
import { can } from '../utils/perms'

type Option = {value:string; label:string}
type BrandFields = { brandId?:string | null; brandName?:string | null }
type Style = BrandFields & { id:string; styleCode:string; styleName?:string; name?:string; label?:string; productionMode:string; categoryId?:string }
type ChildSpec = {childId:string;childCode:string;childName:string;colorId?:string;sizeId?:string;colorName:string;sizeName:string;quantity:number}
type Spec = BrandFields & { specKey:string; colorName:string; sizeName:string; skuId:string | null; skuCode:string | null; configuration?:ChildSpec[] }
type Line = Spec & { styleId:string; styleCode:string; styleName:string; productionMode:string; quantity:number | null;
  supplementedSku?:{id:string;code:string}; currentStyleBrandName?:string }
const statuses = { draft:'草稿', submitted:'待审核', approved:'已审核' }
type OrderStatus = keyof typeof statuses
type ApprovalState = { approvalConfigured:boolean; reverseApprovalConfigured:boolean }
type ReviewState = { approvedScheduleLocked?:boolean; status?:OrderStatus; canMaintain?:boolean; workflowManaged?:boolean; reverseApprovalPending?:boolean; reverseApprovalInstanceId?:string }
type Document = { date:string; batch:string; remark:string; companyName:string; lines:Line[]; reviewNote?:string }
type Form = Document & ReviewState & { id?:string; revision?:number; orderNo?:string; companyId?:string; targetDate?:string }
type Order = ReviewState & { id:string; revision:number; orderNo:string; companyId:string; targetDate:string; document:Document }
type ListRow = Pick<Order,'id'|'orderNo'|'targetDate'|'status'|'canMaintain'|'reverseApprovalPending'> & { companyName:string; batch:string; lineCount:number; lines?:Line[] }
type TransitionAction = 'submit'|'approve'|'return'|'unsubmit'
type DisplayListRow = ReturnType<typeof summarizeListRow>
type DemandResult = {lineKey:string;label:string;issue?:string;gaps?:string[]}

const base = '/order/self-orders'
const maxSpecifications = 500 // 与自主订单保存及试算接口的规格行数上限一致。
const route = useRoute()
const router = useRouter()
const linkedOrderId = computed(() => route.name === 'SelfOrderManage' && typeof route.query.orderId === 'string'
  && /^\d+$/.test(route.query.orderId) ? route.query.orderId : undefined)
const permissions = (action:string) => can('order:self-order:' + action)
const rows = ref<DisplayListRow[]>([])
const total = ref(0), page = ref(1), pageSize = ref(20)
const keyword = ref('')
const statusFilter = ref<OrderStatus>()
type PickerCategories = InstanceType<typeof OrderStyleSpecificationPicker>['$props']['categories']
const options = ref<Partial<ApprovalState> & {styles:Style[]; companies:Option[]; categories?:PickerCategories}>({styles:[],companies:[]})
const approvalState = ref<Partial<ApprovalState>>({})
const form = ref<Form>()
const baseline = ref('')
const busy = ref(false)
const returnReason = ref('')
const reverseOpen = ref(false)
const reverseReason = ref('')
const listTable = ref<InstanceType<typeof FoundationTable>>()
const infoSection = ref<HTMLElement>()
const specSection = ref<HTMLElement>()
const activeSection = ref('info')
const pickerOpen = ref(false)
const styleId = ref<string>()
const specs = ref<Spec[]>([])
const picked = ref<string[]>([])
const specLoading = ref(false)
const specError = ref('')
let request = 0
const demandOpen = ref(false)
const demandLoading = ref(false)
const demandError = ref('')
const demandView = ref<'summary'|'detail'>('summary')
const demandResults = ref<DemandResult[]>([])
const demandIssues = computed(()=>demandResults.value.filter(plan=>plan.issue || plan.gaps?.length).length)
let demandRequest = 0

const listColumns = [
  { key:'orderNo',title:'自主订单号',width:165 },{ key:'companyName',title:'归属公司',width:185 },
  { key:'batch',title:'生产批次',width:155 },{ key:'styles',title:'款式',width:175 },
  { key:'brandNames',title:'品牌',width:160 },{ key:'quantity',title:'计划数量',width:135 },
  { key:'lineCount',title:'规格数',width:92 },
  { key:'targetDate',title:'目标完工日期',width:135 },
  { key:'status',title:'状态',width:175 },
]
const statusOptions = Object.entries(statuses).map(([value,label])=>({value,label}))
const statusColors = { draft:'orange', submitted:'gold', approved:'green' }
const selectedStyle = computed(() => options.value.styles.find(style => style.id===styleId.value))
// 规格先于 SKU 存在，按款式和规格标识去重，多个未编码规格也有各自的行键。
function lineKey(line:Pick<Line,'styleId'|'specKey'>) {
  return `${line.styleId}/${line.specKey}`
}

// 生产方式随订单行保存，同款历史单款与新套装需要独立分组。
function groupLinesByStyleMode(lines:readonly Line[]) {
  const byStyle=new Map<string,Line[]>()
  for (const line of lines) {
    const key=orderStyleModeKey(line.styleId,line.productionMode)
    const group=byStyle.get(key) ?? []
    group.push(line)
    byStyle.set(key,group)
  }
  return [...byStyle]
}

// 已明确记录的空品牌继续显示未指定。早期没有品牌快照的旧行可显示资料参考。
function referenceBrand(line:Line) {
  return Object.hasOwn(line,'brandId') ? undefined : line.currentStyleBrandName || undefined
}
function brandLabel(line:Line) {
  const reference=referenceBrand(line)
  return line.brandName || (reference ? reference+'（资料参考）' : '未指定')
}

/** 从本单已保存的规格生成列表摘要；单款与套装按各自单位汇总。 */
function summarizeListRow(row:ListRow) {
  const lines=row.lines ?? []
  const brands=new Map<string,boolean>()
  for (const line of lines) {
    const name=line.brandName || referenceBrand(line)
    // 同名品牌只列一次，有订单快照时直接显示该名称。
    if (name) brands.set(name,Boolean(line.brandName) || Boolean(brands.get(name)))
  }
  const styles=groupLinesByStyleMode(lines).map(([key,styleLines])=>({
    key, code:styleLines[0]!.styleCode, name:styleLines[0]!.styleName || '未命名款式',
    productionMode:styleLines[0]!.productionMode, lines:styleLines,
    quantity:formatQuantitySummary(quantitySummary(styleLines)),
  }))
  const styleCount=new Set(lines.map(line=>line.styleId)).size
  return {...row, status:row.status ?? 'draft', styles,
    styleSummary:styleCount ? `${styleCount} 款式 · ${lines.length} 个规格` : '暂无款式',
    brandNames:[...brands].map(([name,snapshot])=>snapshot ? name : name+'（资料参考）').join('、'),
    quantity:formatQuantitySummary(quantitySummary(lines)),
  }
}

function specificationLabel(line:Line) {
  const isSet=line.productionMode!=='single'
  return `${isSet ? '套装配色' : '颜色'}：${line.colorName || '—'}　${isSet ? '套装尺码' : '尺码'}：${line.sizeName || '—'}`
}

// 展开套装时按已保存的子款配套及每套件数展示。
function childSpecLabel(child:ChildSpec) {
  return `${child.childCode} ${child.childName} · ${child.colorName} / ${child.sizeName} · ${child.quantity} 件/套`
}

const existingLineKeys = computed(() => new Set(form.value?.lines.map(lineKey)))
const pickerRows = computed(() => specs.value.map(spec=>({
  key:spec.specKey,colorName:spec.colorName,sizeName:spec.sizeName,skuCode:spec.skuCode,
  disabledReason:styleId.value && existingLineKeys.value.has(lineKey({styleId:styleId.value,specKey:spec.specKey}))
    ? '已加入订单' : undefined,
})))
const readonly = computed(() => form.value?.status !== 'draft' || form.value.canMaintain === false || !permissions(form.value.id ? 'edit' : 'add'))
const dirty = computed(() => !!form.value && JSON.stringify(form.value)!==baseline.value)
// 流程是否绑定决定草稿能提审还是由有权限的人员直接审核。审批中的单据交由工作台办理。
const showSubmit = computed(() => form.value?.status === 'draft' && approvalState.value.approvalConfigured === true
  && form.value.canMaintain !== false && permissions('submit') && (!form.value.id ? permissions('add') : !dirty.value || permissions('edit')))
const directSubmitted = computed(() => form.value?.status === 'submitted' && !form.value.workflowManaged)
const showDirectReview = computed(() => !!form.value?.id && permissions('review') && (directSubmitted.value
  || form.value.status === 'draft' && approvalState.value.approvalConfigured === false && !dirty.value))
const showReverse = computed(() => form.value?.status === 'approved' && permissions('unapprove')
  && !form.value.reverseApprovalPending && approvalState.value.reverseApprovalConfigured !== undefined)
const totals = computed(()=>quantitySummary(form.value?.lines ?? []))
const collapsed=ref<string[]>([])
const tabs=ref<Record<string,string>>({})
const focusKeys=ref<Record<string,string>>({})

const lineColorFilter=ref<string>()
const lineSizeFilter=ref<string>()
const batchSelection=ref<string[]>([])
const styleCount=computed(()=>new Set(form.value?.lines.map(line=>line.styleId)).size)

// 单款的规格键自带色码主键，套装从本单子款快照取得；缺少历史配套时仍可按套装名称查找。
function dimensions(line:Line) {
  if (line.configuration?.length) return line.configuration
  const [,color,size]=line.specKey.split(':')
  return [{colorId:line.productionMode==='single' ? color : undefined,sizeId:line.productionMode==='single' ? size : undefined,
    colorName:line.colorName,sizeName:line.sizeName}]
}
const dimensionsByLine=computed(()=>new Map((form.value?.lines ?? []).map(line=>[lineKey(line),dimensions(line).map(item=>({
  colorId:item.colorId ?? 'name:'+item.colorName,sizeId:item.sizeId ?? 'name:'+item.sizeName,
  colorName:item.colorName,sizeName:item.sizeName,
}))])))
function dimensionOptions(axis:'color'|'size') {
  const options=new Map<string,string>()
  for (const items of dimensionsByLine.value.values()) for (const item of items) {
    options.set(item[`${axis}Id`],item[`${axis}Name`] || '未指定')
  }
  return Array.from(options,([value,label])=>({value,label}))
}
const visibleKeys=computed(()=>new Set([...dimensionsByLine.value]
  .filter(([,items])=>matchesDimensions(items,lineColorFilter.value,lineSizeFilter.value)).map(([key])=>key)))
function clearFilters(){
  lineColorFilter.value=undefined
  lineSizeFilter.value=undefined
}
function applyBatchQuantity(quantity:number,hidden:number) {
  const order=form.value
  if (!order || readonly.value || busy.value) return
  const keys=new Set(batchSelection.value)
  const targets=order.lines.filter(line=>keys.has(lineKey(line)))
  if (!targets.length) return
  Modal.confirm({title:'批量设置计划数量',okText:'确认设置',cancelText:'取消',
    content:`将已勾选的 ${targets.length} 个规格${hidden ? '（含筛选外 '+hidden+' 项）' : ''}的计划数量各设置为 ${quantity}，原数量会被覆盖。`,
    onOk:()=>{
      if (form.value!==order || busy.value || readonly.value || targets.some(line=>!order.lines.includes(line))) return
      for (const line of targets) line.quantity=quantity
    }})
}

// 直接引用订单行，保存、试算与两个视图始终使用同一个数量。历史规格无需重新匹配当前档案。
const groups=computed(()=>{
  return groupLinesByStyleMode(form.value?.lines ?? []).map(([key,lines])=>{
    const visible=lines.filter(line=>visibleKeys.value.has(lineKey(line)))
    const first=lines[0]!
    const single=first.productionMode==='single'
    const occupied=new Set<string>()
    const cells=visible.map(line=>{
      const [,color,size]=line.specKey.split(':')
      const rowLabel=line.colorName || '—'
      const row=single && color ? color : rowLabel
      let column=single && size ? size : line.sizeName
      let columnLabel=line.sizeName || '—'
      // 同名套装配色尺码仍可能对应不同配套，给冲突的规格单独留格。
      const position=JSON.stringify([row,column])
      if (occupied.has(position)) {
        column=JSON.stringify([line.specKey])
        columnLabel+='（'+line.specKey+'）'
      }
      occupied.add(position)
      return {key:line.specKey,row,column,rowLabel,columnLabel}
    })
    return {key,lines,visible,styleCode:first.styleCode,styleName:first.styleName,single,productionMode:first.productionMode,
      brands:[...new Set(lines.map(brandLabel))],
      summary:quantitySummary(lines),cells,rows:matrixAxis(cells,'row'),columns:matrixAxis(cells,'column'),
      values:Object.fromEntries(lines.map(line=>[line.specKey,line.quantity])),
      focused:visible.find(line=>line.specKey===focusKeys.value[key]) ?? visible[0]!}
  }).filter(group=>group.visible.length)
})
function changeQuantity(lines:Line[],key:string,value:number|null) {
  if (readonly.value || busy.value) return
  const line=lines.find(item=>item.specKey===key)
  if (!line) return
  focusKeys.value[orderStyleModeKey(line.styleId,line.productionMode)]=key
  line.quantity=value || null
}

async function run(action:()=>Promise<void>) {
  if (busy.value) return
  busy.value = true
  try { await action() }
  catch (error) { message.error(foundationError(error)) }
  finally { busy.value = false }
}
async function load() {
  const params = new URLSearchParams({keyword:keyword.value,page:String(page.value),size:String(pageSize.value)})
  if (statusFilter.value) params.set('status',statusFilter.value)
  const result = await foundationRequest<{rows:ListRow[];total:number}>('get',base+'?'+params)
  rows.value = result.rows.map(summarizeListRow)
  total.value = result.total
}
onMounted(() => linkedOrderId.value ? openLinkedOrder(linkedOrderId.value) : void run(load))
watch(linkedOrderId, id => { if (id) openLinkedOrder(id) }, {flush:'post'})

let activated = false
onActivated(() => {
  if (!activated) { activated = true; return }
  // 审批中心可能已办理单据。返回标签时刷新已保存内容，保留尚未保存的录入。
  if (linkedOrderId.value || dirty.value) return
  if (form.value?.id) void open(form.value.id, true)
  else if (!form.value) void run(load)
})

function query() { page.value=1; void run(load) }
function changePage(next:number,size:number) {
  page.value = size===pageSize.value ? next : 1
  pageSize.value = size
  void run(load)
}
async function loadOptions() {
  options.value = await foundationRequest<typeof options.value>('get',base+'/options')
  approvalState.value = options.value
}
function resetSpecifications() {
  clearFilters()
  batchSelection.value=[]
  collapsed.value=[]
  tabs.value={}
  focusKeys.value={}
}
function setForm(next:Form) {
  if (!form.value) resetSpecifications()
  form.value = next
  baseline.value = JSON.stringify(next)
}
function hydrate(order:Order) {
  setForm({...order.document,id:order.id,revision:order.revision,orderNo:order.orderNo,
    companyId:order.companyId,targetDate:order.targetDate,status:order.status ?? 'draft',canMaintain:order.canMaintain,workflowManaged:order.workflowManaged,
    reverseApprovalPending:order.reverseApprovalPending,reverseApprovalInstanceId:order.reverseApprovalInstanceId,approvedScheduleLocked:order.approvedScheduleLocked === true})
  returnReason.value=''
}
function create() {
  void run(async()=>{
    await loadOptions()
    activeSection.value='info'
    setForm({status:'draft',date:dayjs().format('YYYY-MM-DD'),companyId:options.value.companies[0]?.value,
      batch:'',remark:'',companyName:'',lines:[]})
  })
}
function open(id:string, refreshing=false) {
  return run(async()=>{
    const order = await foundationRequest<Order>('get',base+'/'+encodeURIComponent(id))
    const pendingReason = refreshing && directSubmitted.value && order.revision === form.value?.revision ? returnReason.value : ''
    // 标签刷新保留当前单据的展开、视图、筛选和分区，切换到其他订单时清空。
    if (!refreshing && form.value?.id !== id) {
      activeSection.value = 'info'
      resetSpecifications()
      closeDemand()
    }
    hydrate(order)
    if (directSubmitted.value) returnReason.value=pendingReason
    approvalState.value = {}
    // 有编辑权的人员需要录入选项。单独承担审核的人员只读取绑定状态。
    if (order.canMaintain !== false && permissions('edit')) await loadOptions()
    else if (permissions('submit') || permissions('review') || permissions('unapprove'))
      approvalState.value = await foundationRequest<ApprovalState>('get',base+'/approval-state')
  })
}

function clearOrderLink() {
  if (!linkedOrderId.value) return
  const query = { ...route.query }
  delete query.orderId
  return router.replace({name:'SelfOrderManage',query})
}

/** 通过审批记录打开单据，切换前保护当前订单的未保存内容。 */
function openLinkedOrder(id:string) {
  if (busy.value) {
    // 当前保存或读取结束后再处理链接，确认参数仍指向同一张单据。
    const stop = watch(busy, value => {
      if (value) return
      stop()
      if (linkedOrderId.value === id) openLinkedOrder(id)
    }, {flush:'post'})
    return
  }
  if (!dirty.value) { void open(id); return }
  if (form.value?.id === id) return
  Modal.confirm({title:'打开审批关联的自主订单？',content:'切换后，本次未保存的修改将丢弃。',okText:'打开订单',cancelText:'留在当前订单',
    onOk:()=>linkedOrderId.value === id ? open(id) : undefined,onCancel:clearOrderLink})
}
function section(next:'info'|'spec') {
  activeSection.value = next
  const target = next==='info' ? infoSection.value : specSection.value
  target?.scrollIntoView({behavior:'smooth',block:'start'})
}
function openPicker() {
  pickerOpen.value=true
  void selectStyle(undefined)
}

/** 选款时清理上次的候选与选择，快速换款时忽略晚到的响应。 */
function closePicker() {
  request++
  pickerOpen.value=false
  specLoading.value=false
  picked.value=[]
}
function chooseStyle(id:string) {
  if (id===styleId.value) return
  if (picked.value.length) {
    Modal.confirm({title:'切换款式？',content:'当前勾选的规格尚未加入订单。',okText:'切换款式',cancelText:'继续选择',
      onOk:()=>selectStyle(id)})
  } else void selectStyle(id)
}
async function selectStyle(id:string | undefined) {
  const current = ++request
  styleId.value=id
  specs.value=[]
  picked.value=[]
  specError.value=''
  specLoading.value=!!id
  if (!id) return
  try {
    const result = await foundationRequest<Spec[]>('get',base+'/styles/'+id+'/specifications')
    if (current===request) specs.value=result
  } catch (error) {
    if (current===request) specError.value=foundationError(error)
  } finally {
    if (current===request) specLoading.value=false
  }
}

function addSelected() {
  const order=form.value
  const style=selectedStyle.value
  if (!order || !style || readonly.value || !pickerOpen.value) return

  // 按候选顺序选择实际新增的规格；同一规格只能处理一次，已有行连同数量原样保留。
  const selected=new Set(picked.value)
  const existing=existingLineKeys.value
  const additions=specs.value.filter(spec=>selected.delete(spec.specKey)
    && !existing.has(lineKey({styleId:style.id,specKey:spec.specKey})))
  if (!additions.length) return
  // 先算整批加入后的行数；超限时保留弹窗选择和原订单，允许调整勾选后重试。
  if (order.lines.length+additions.length>maxSpecifications) {
    message.warning(`自主订单最多 ${maxSpecifications} 条规格，当前还能加入 ${Math.max(0,maxSpecifications-order.lines.length)} 条`)
    return
  }

  clearFilters()
  const groupKey=orderStyleModeKey(style.id,style.productionMode)
  collapsed.value=collapsed.value.filter(key=>key!==groupKey)
  tabs.value[groupKey]='detail'
  for (const spec of additions) {
    // 选中时展示款式品牌，接口保存时记录当前品牌。规格响应明确为空时保留空值。
    const brand=Object.hasOwn(spec,'brandId') ? spec : style
    order.lines.push({...spec,styleId:style.id,styleCode:style.styleCode,
      styleName:style.styleName || style.name || style.label || '',productionMode:style.productionMode,quantity:null,
      brandId:brand.brandId,brandName:brand.brandName})
  }
  closePicker()
}
function removeLine(target:Line) {
  const order=form.value
  if (!order || readonly.value || busy.value) return
  const key=lineKey(target)
  Modal.confirm({title:'移除款式规格？',okText:'确认移除',cancelText:'保留',okButtonProps:{danger:true},
    content:`${target.styleCode} · ${target.styleName} · ${target.colorName} / ${target.sizeName}，计划 ${target.quantity ?? '待填写'} ${target.productionMode==='single' ? '件' : '套'}。保存草稿后生效。`,
    onOk:()=>{
      if (form.value!==order || busy.value || readonly.value || !order.lines.includes(target)) return
      order.lines.splice(order.lines.indexOf(target),1)
      batchSelection.value=batchSelection.value.filter(item=>item!==key)
      if (!visibleKeys.value.size) clearFilters()
    }})
}

/** 试算使用当前数量。已保存的订单直接按修订号取数，编辑中的规格只随只读请求提交。 */
async function previewDemand() {
  const order = form.value
  if (!order?.lines.length || demandLoading.value) return
  const lines = order.lines.map(({styleId,specKey,quantity})=>({styleId,specKey,quantity}))
  if (lines.some(line=>!line.quantity || !Number.isInteger(line.quantity) || line.quantity<1 || line.quantity>10000000)) {
    message.warning('请先填写各规格的有效计划数量')
    return
  }
  if (!demandOpen.value) demandView.value='summary'
  demandOpen.value=true
  demandLoading.value=true
  demandError.value=''
  demandResults.value=[]
  const current=++demandRequest
  try {
    const data=await foundationRequest<DemandResult[]>('post',base+'/demand/preview',{
      id:order.id,revision:order.revision,lines:order.id && !dirty.value ? undefined : lines,
    })
    if (current===demandRequest && form.value===order) demandResults.value=data
  } catch (error) {
    if (current===demandRequest) demandError.value=foundationError(error)
  } finally {
    if (current===demandRequest) demandLoading.value=false
  }
}
function closeDemand() {
  demandRequest++
  demandOpen.value=false
  demandLoading.value=false
}

/** 校验并保存当前草稿，提审使用保存返回的修订号。 */
async function save() {
  const value = form.value
  if (!value || readonly.value) return false
  if (!value.companyId || !value.date || !value.targetDate || value.targetDate<value.date) {
    section('info')
    message.warning('请填写归属公司、订单日期和目标完工日期，完工日期不能早于订单日期')
    return false
  }
  if (!value.lines.length || value.lines.some(line=>!line.quantity || !Number.isInteger(line.quantity) || line.quantity<1 || line.quantity>10000000)) {
    section('spec')
    message.warning('请选择规格并填写有效的计划数量')
    return false
  }
  const saved = await foundationRequest<Order>('post',base,{
    id:value.id,revision:value.revision,companyId:value.companyId,date:value.date,targetDate:value.targetDate,
    batch:value.batch,remark:value.remark,lines:value.lines.map(({styleId,specKey,skuId,skuCode,quantity})=>({
      styleId,specKey,skuId,skuCode,quantity,
    })),
  })
  hydrate(saved)
  return true
}
function saveDraft() {
  return run(async()=>{ if (await save()) message.success('自主订单已保存') })
}

/** 正审流转与草稿保存共用忙碌状态，后端成交后以返回状态回填。 */
function transition(action:TransitionAction) {
  return run(async()=>{
    if (action === 'submit' && (!form.value?.id || dirty.value) && !await save()) return
    const order = form.value
    if (!order?.id) return
    const reason = action === 'return' ? returnReason.value.trim() : undefined
    if (action === 'return' && !reason) return
    hydrate(await foundationRequest<Order>('post',`${base}/${order.id}/transition`,{revision:order.revision,action,reason}))
    message.success(({submit:'自主订单已提交审核',approve:'自主订单已审核',return:'自主订单已退回修改',unsubmit:'自主订单已反提交'})[action])
  })
}

function confirmUnsubmit() {
  Modal.confirm({title:'确认反提交？',content:'订单将退回草稿，可修改后重新提交。',okText:'确认反提交',cancelText:'取消',
    onOk:()=>transition('unsubmit')})
}

/** 有反审核流程时保留已审核状态，直接反审核以服务器返回的草稿为准。 */
function reverseApproval() {
  const order = form.value
  const reason = reverseReason.value.trim()
  if (!order?.id || !showReverse.value || !reason) return
  return run(async()=>{
    const result = await foundationRequest<Order>('post',`${base}/${order.id}/reverse-approval`,{revision:order.revision,reason})
    hydrate(result)
    reverseOpen.value=false
    reverseReason.value=''
    message.success(result.reverseApprovalPending ? '反审核申请已提交，审批通过前订单保持已审核' : '自主订单已反审核，现为草稿')
  })
}

function close() {
  const id=form.value?.id
  const returnToList = () => run(async()=>{
    form.value=undefined
    void clearOrderLink()
    await load()
    if (id) listTable.value?.highlightSavedRow?.(id)
  })
  if (!dirty.value) return void returnToList()
  Modal.confirm({title:'返回自主订单列表',content:'本次未保存的修改将丢弃。',okText:'返回列表',onOk:returnToList})
}
</script>

<template>
  <StandardListLayout v-if="!form">
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear placeholder="订单号、公司或生产批次" @press-enter="query" /></label>
      <label class="zy-filter-field"><span>订单状态</span><a-select v-model:value="statusFilter" allow-clear style="width:130px" :options="statusOptions" /></label>
    </template>
    <FoundationTable ref="listTable" page-toolbar storage-key="self_order_list" :columns="listColumns" :rows="rows"
      :server-total="total" :server-page="page" :server-page-size="pageSize" :loading="busy" :action-width="160" @page-change="changePage">
      <template #actions>
        <a-button v-if="permissions('add')" type="primary" @click="create">新增</a-button>
        <a-button type="primary" @click="query">查询</a-button>
        <a-button @click="keyword='';statusFilter=undefined;query()">重置</a-button>
      </template>
      <template #cell="{column,row}">
        <OrderStyleDetailsPopover v-if="column.key==='styles'" :summary="row.styleSummary" :styles="(row as DisplayListRow).styles">
          <template #default="{style}">
            <div class="self-order-style-specs">
              <div class="self-order-style-total"><strong>本款合计 {{ style.quantity || '—' }}</strong><span>{{ style.lines.length }} 个规格</span></div>
              <div v-for="line in style.lines" :key="lineKey(line)" class="self-order-list-spec">
                <div class="self-order-list-spec-heading">
                  <div>
                    <strong>{{ specificationLabel(line) }}</strong>
                    <small>品牌：{{ brandLabel(line) }}</small>
                    <small>成品 SKU：<SelfOrderSku :code="line.skuCode" :supplemented-code="line.supplementedSku?.code" /></small>
                  </div>
                  <strong class="self-order-list-quantity">{{ line.quantity }} {{ line.productionMode==='single' ? '件' : '套' }}</strong>
                </div>
                <div v-if="line.configuration?.length" class="self-order-list-children">
                  <span v-for="child in line.configuration" :key="child.childId">{{ childSpecLabel(child) }}</span>
                </div>
              </div>
            </div>
          </template>
        </OrderStyleDetailsPopover>
        <span v-else-if="column.key==='brandNames'" :title="row.brandNames">{{ row.brandNames || '未指定' }}</span>
        <span v-else-if="column.key==='quantity'">{{ row.quantity || '—' }}</span>
        <a-space v-else-if="column.key==='status'" :size="4" wrap>
          <a-tag :color="statusColors[(row as DisplayListRow).status]">{{ statuses[(row as DisplayListRow).status] }}</a-tag>
          <a-tag v-if="row.reverseApprovalPending" color="processing">反审核审批中</a-tag>
        </a-space>
        <span v-else :title="String(row[column.key] ?? '')">{{ row[column.key] ?? '—' }}</span>
      </template>
      <template #action="{ row }"><a-space><a-button v-if="row.status==='approved' && can('order:order-adjustment:list') && can('order:order-adjustment:add')" size="small" @click="router.push({name:'OrderAdjustmentManage',query:{sourceType:'SELF_ORDER',sourceId:String(row.id)}})">调整</a-button><a-button size="small" type="primary" :disabled="busy" @click="open(String(row.id))">{{ row.status === 'draft' && row.canMaintain !== false && permissions('edit') ? '编辑' : '查看' }}</a-button></a-space></template>
    </FoundationTable>
  </StandardListLayout>
  <section v-else class="self-order">
    <header class="self-order-header">
      <span>自主订单</span><strong>{{ form.orderNo || '新增订单' }}</strong>
      <a-tag :color="statusColors[form.status ?? 'draft']">{{ statuses[form.status ?? 'draft'] }}</a-tag>
      <a-tag v-if="form.reverseApprovalPending" color="processing">反审核审批中</a-tag>
      <router-link v-if="form.reverseApprovalPending && form.reverseApprovalInstanceId && can('approval:initiated:list')"
        :to="{name:'ApprovalInitiated',query:{instanceId:form.reverseApprovalInstanceId}}">查看反审核进度</router-link>
    </header>
    <div class="self-order-layout">
      <nav class="self-order-nav" aria-label="自主订单分区">
        <strong>维护自主订单</strong>
        <button type="button" :class="{active:activeSection==='info'}" @click="section('info')">订单信息</button>
        <button type="button" :class="{active:activeSection==='spec'}" @click="section('spec')">款式与规格</button>
      </nav>
      <main class="self-order-body">
        <section ref="infoSection" class="self-order-card">
          <h3>订单信息</h3>
          <a-form layout="vertical" class="self-order-form" :disabled="readonly || busy">
            <a-form-item label="订单号"><a-input :value="form.orderNo" placeholder="保存时自动生成" disabled /></a-form-item>
            <a-form-item required label="归属公司">
              <a-input v-if="readonly" :value="form.companyName" />
              <a-select v-else v-model:value="form.companyId" :options="options.companies" aria-label="归属公司" />
            </a-form-item>
            <a-form-item label="订单日期" html-for="self-order-date" required><DatePicker id="self-order-date" v-model:value="form.date" value-format="YYYY-MM-DD" /></a-form-item>
            <a-form-item label="目标完工日期" html-for="self-order-target-date" required><DatePicker id="self-order-target-date" v-model:value="form.targetDate" value-format="YYYY-MM-DD" :disabled="readonly || busy || form.approvedScheduleLocked" /></a-form-item>
            <a-form-item label="生产批次"><a-input v-model:value="form.batch" aria-label="生产批次" :maxlength="60" /></a-form-item>
            <a-form-item class="self-order-remark" label="备注"><a-input v-model:value="form.remark" :maxlength="500" /></a-form-item>
          </a-form>
          <a-alert v-if="form.approvedScheduleLocked" type="info" show-icon message="已审核目标完工日期受保护，改期请使用订单调整单；数量仍可修改。" />
          <a-alert v-if="form.reviewNote" type="info" message="最近处理意见" :description="form.reviewNote" />
        </section>
        <section ref="specSection" class="self-order-card">
          <div class="self-order-section"><h3>款式与规格</h3>
            <a-space wrap>
              <a-button class="self-order-material-preview" :disabled="busy || !form.lines.length" @click="previewDemand">用料试算</a-button>
              <a-button v-if="!readonly" type="primary" :disabled="busy" @click="openPicker">选择款式与规格</a-button>
            </a-space>
          </div>
          <OrderSpecificationToolbar v-if="form.lines.length" scope="整单" quantity-label="计划数量" :summary="totals"
            :style-count="styleCount" :line-count="form.lines.length" :colors="dimensionOptions('color')" :sizes="dimensionOptions('size')"
            :visible-keys="[...visibleKeys]" :readonly="readonly" :busy="busy" v-model:selection="batchSelection"
            v-model:color="lineColorFilter" v-model:size="lineSizeFilter" @apply="applyBatchQuantity" />
          <OrderStyleGroups v-if="groups.length" :groups="groups" v-model:collapsed="collapsed" v-model:tabs="tabs">
            <template #matrix="{group}">
              <div class="self-order-matrix">
                <p v-if="lineColorFilter || lineSizeFilter" class="matrix-filter-hint">矩阵小计仅统计筛选结果，款式和整单汇总仍统计全部规格。</p>
                <SpecificationQuantityMatrix :rows="group.rows" :columns="group.columns" :cells="group.cells"
                  :values="group.values" :disabled="readonly || busy" :unit="group.single ? '件' : '套'"
                  :row-title="group.single ? '颜色' : '套装配色'" :column-title="group.single ? '尺码' : '套装尺码'"
                  :max="10000000" :precision="0" quantity-label="计划数量"
                  @change="(key,value)=>changeQuantity(group.lines,key,value)" @focus="key=>focusKeys[group.key]=key" />
                <div v-if="!group.single" class="matrix-set-detail">
                  <strong>{{ group.focused.colorName }} / {{ group.focused.sizeName }} · {{ group.focused.quantity ?? '待填' }} 套</strong>
                  <div v-for="child in group.focused.configuration" :key="child.childId">
                    {{ childSpecLabel(child) }}
                    <template v-if="group.focused.quantity"> · 共 {{ group.focused.quantity * child.quantity }} 件</template>
                  </div>
                  <small v-if="!group.focused.configuration?.length">保存后可查看子款配套快照</small>
                </div>
              </div>
            </template>
            <template #detail="{group}">
              <a-table :data-source="group.visible" :row-key="lineKey" :pagination="false" size="small" bordered>
                <a-table-column v-if="!readonly" title="选择" width="54" align="center">
                  <template #default="{record}">
                    <a-checkbox :checked="batchSelection.includes(lineKey(record))"
                      @change="e=>batchSelection=e.target.checked ? [...batchSelection,lineKey(record)] : batchSelection.filter(key=>key!==lineKey(record))" :disabled="busy"
                      :aria-label="`选择 ${record.styleCode} ${record.colorName} ${record.sizeName}`" />
                  </template>
                </a-table-column>
                <a-table-column title="配色 / 颜色" data-index="colorName" />
                <a-table-column title="尺码">
                  <template #default="{record}">
                    <a-popover v-if="record.configuration?.length" title="套装配套" :trigger="['hover','focus','click']">
                      <template #content><div v-for="child in record.configuration" :key="child.childId">
                        {{ childSpecLabel(child) }}
                      </div></template>
                      <a-button type="link" size="small">{{ record.sizeName }}</a-button>
                    </a-popover>
                    <span v-else>{{ record.sizeName }}</span>
                  </template>
                </a-table-column>
                <a-table-column title="品牌">
                  <template #default="{record}">{{ brandLabel(record) }}</template>
                </a-table-column>
                <a-table-column title="成品 SKU">
                  <template #default="{record}">
                    <SelfOrderSku :code="record.skuCode" :supplemented-code="record.supplementedSku?.code" />
                  </template>
                </a-table-column>
                <a-table-column title="计划数量">
                  <template #default="{record}">
                    <a-input-number v-if="!readonly" v-model:value="record.quantity" :min="1" :max="10000000" :precision="0" :disabled="busy" aria-label="计划数量" placeholder="待填写" />
                    <span v-else>{{ record.quantity }}</span>
                    {{ record.productionMode==='single' ? '件' : '套' }}
                  </template>
                </a-table-column>
                <a-table-column v-if="!readonly" title="操作" width="80">
                  <template #default="{record}"><a-button size="small" danger :disabled="busy" @click="removeLine(record)">移除</a-button></template>
                </a-table-column>
              </a-table>
            </template>
          </OrderStyleGroups>
          <a-empty v-else :description="form.lines.length ? '当前筛选条件下没有规格' : '请选择款式与规格，再填写计划数量'" />
        </section>
        <a-space v-if="directSubmitted && permissions('review')" wrap>
          <a-input v-model:value="returnReason" aria-label="退回原因" placeholder="填写退回原因" :maxlength="500" :disabled="busy" />
          <a-button danger :disabled="!returnReason.trim() || busy" @click="transition('return')">退回修改</a-button>
        </a-space>
      </main>
    </div>
    <footer class="self-order-footer">
      <a-button :disabled="busy" @click="close">返回列表</a-button>
      <OrderProcessAction :lines="form.lines" :busy="busy" />
      <a-button v-if="!readonly" :type="showSubmit || showDirectReview ? 'default' : 'primary'" :loading="busy" @click="saveDraft">保存草稿</a-button>
      <a-button v-if="showSubmit" type="primary" :loading="busy" @click="transition('submit')">提交审核</a-button>
      <a-button v-if="showDirectReview" type="primary" :loading="busy" @click="transition('approve')">审核通过</a-button>
      <a-button v-if="directSubmitted && form.canMaintain !== false && permissions('submit')" :loading="busy" @click="confirmUnsubmit">反提交</a-button>
      <a-button v-if="showReverse" :disabled="busy" @click="reverseReason='';reverseOpen=true">反审核</a-button>
      <router-link v-if="form.workflowManaged && form.status === 'submitted' && can('approval:waiting:list')" :to="{name:'ApprovalWaiting'}">查看审批待办</router-link>
    </footer>
  </section>
  <OrderReverseApprovalDialog v-model:open="reverseOpen" v-model:reason="reverseReason" :busy="busy"
    :title="approvalState.reverseApprovalConfigured ? '申请自主订单反审核' : '自主订单反审核'"
    :message="approvalState.reverseApprovalConfigured ? '反审核需经过独立审批流程' : '确认反审核订单'"
    :description="approvalState.reverseApprovalConfigured ? '提交后订单保持已审核，审批通过后退回草稿。' : '确认后订单退回草稿，可修改后重新审核。'"
    :ok-text="approvalState.reverseApprovalConfigured ? '提交审批' : '确认反审核'" @submit="reverseApproval" />
  <OrderStyleSpecificationPicker :open="pickerOpen" :styles="options.styles" :categories="options.categories"
    :style-id="styleId" :rows="pickerRows" v-model:selected="picked" :loading="specLoading" :error="specError"
    show-sku show-brand ok-text="加入订单" @select-style="chooseStyle" @confirm="addSelected" @cancel="closePicker" />
  <a-modal :open="demandOpen" title="自主订单用料试算" :width="'min(1060px, calc(100vw - 32px))'" @cancel="closeDemand">
    <a-alert type="info" show-icon message="按订单数量和已审核 BOM 预估。正式用料在投产确认后从物料需求计划计算。" />
    <a-spin :spinning="demandLoading" class="self-order-demand">
      <a-alert v-if="demandError" type="error" show-icon :message="demandError" />
      <template v-else-if="demandResults.length">
        <div class="self-order-demand-controls">
          <span>本单 {{ demandResults.length }} 个规格<span v-if="demandIssues"> · {{ demandIssues }} 项有缺项，汇总仅含已算用量</span></span>
          <a-radio-group v-model:value="demandView" button-style="solid" size="small">
            <a-radio-button value="summary">按物料汇总</a-radio-button>
            <a-radio-button value="detail">按款式规格明细</a-radio-button>
          </a-radio-group>
        </div>
        <div class="self-order-demand-results">
          <OrderMaterialResults :plans="demandResults" :view="demandView" :label="plan=>plan.label" scope-label="当前范围为整张自主订单" />
        </div>
      </template>
    </a-spin>
    <template #footer>
      <a-button :loading="demandLoading" @click="previewDemand">重新试算</a-button>
      <a-button type="primary" @click="closeDemand">关闭</a-button>
    </template>
  </a-modal>
</template>

<style scoped>
.matrix-filter-hint { margin:0 0 8px; color:#70839b; font-size:12px; }
.self-order-matrix { padding:12px; }
.self-order-demand { display:block; min-height:54px; padding-top:12px; }
.self-order-demand-controls { display:flex; flex-wrap:wrap; justify-content:space-between; align-items:center; gap:8px; }
.self-order-demand-results { max-height:54vh; overflow:auto; margin-top:8px; }
.self-order-style-specs { margin-top:12px; border:1px solid #dce6f5; border-radius:8px; background:#fff; }
.self-order-style-total { position:sticky; top:0; z-index:1; display:flex; justify-content:space-between; align-items:baseline; gap:12px; padding:9px 10px; border-bottom:1px solid #dce6f5; border-radius:7px 7px 0 0; background:#f0f5fc; color:#234b80; }
.self-order-style-total span { flex:none; color:#647791; font-size:12px; }
.self-order-list-spec { margin:0 10px; padding:10px 2px; border-bottom:1px solid #f0f2f6; }
.self-order-list-spec:last-child { border-bottom:0; }
.self-order-list-spec-heading { display:flex; justify-content:space-between; align-items:flex-start; gap:18px; }
.self-order-list-spec-heading > div { display:flex; flex-direction:column; gap:3px; min-width:0; overflow-wrap:anywhere; }
.self-order-list-spec-heading small,.self-order-list-children { color:#647791; font-size:12px; }
.self-order-list-quantity { flex:none; text-align:right; color:#234b80; }
.self-order-list-children { display:grid; gap:2px; margin:8px 0 0 8px; padding:7px 9px; border-left:2px solid #dbe7ff; background:#f8faff; overflow-wrap:anywhere; }
.self-order { height:100%;min-height:0;display:flex;flex-direction:column;background:#fff; }
.self-order-header,.self-order-footer { display:flex;flex-wrap:wrap;gap:8px;align-items:center;padding:12px 18px;border-bottom:1px solid #e5ebf5; }
.self-order-header span { color:#536a87; }
.self-order-layout { flex:1;min-height:0;display:grid;grid-template-columns:180px minmax(0,1fr); }
.self-order-nav { padding:20px 12px;display:flex;flex-direction:column;gap:8px;border-right:1px solid #e5ebf5; }
.self-order-nav strong { margin:0 9px 8px;color:#203552; }
.self-order-nav button { padding:9px 11px;background:transparent;text-align:left;border:1px solid transparent;border-radius:7px;color:#405674;cursor:pointer; }
.self-order-nav button.active { background:#edf3ff;border-color:#cddfff;color:#1e5eff; }
.self-order-body { overflow:auto;background:#f3f6fb;padding:16px;min-width:0; }
.self-order-card { padding:16px 18px;background:white;border:1px solid #dee7f3;border-radius:9px;margin-bottom:12px; }
.self-order-card h3 { margin:0 0 14px;padding-left:8px;border-left:3px solid #1e5eff;font-size:15px;line-height:20px;color:#172d4a; }
.self-order-section { display:flex;align-items:center;justify-content:space-between;gap:10px;margin-bottom:14px; }
.self-order-section h3 { margin-bottom:0; }
.self-order-form { display:grid;grid-template-columns:repeat(auto-fit,minmax(180px,1fr));gap:2px 14px; }
.self-order-form :deep(.ant-picker) { width:100%; }
.self-order-remark { grid-column:span 2; }
.self-order-footer { justify-content:flex-end;border-top:1px solid #e5ebf5;border-bottom:0; }
@media (max-width:900px) { .self-order-layout { grid-template-columns:128px minmax(0,1fr); } .self-order-remark { grid-column:span 1; } }
</style>
