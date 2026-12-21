<!--
修改标记：2026-12-17，与自主订单共用款式分组与双视图。
文件用途：维护客户订单及款式、PO、交期、规格配套和算料来源信息。
文件版本：1.4.2
功能目的：维护客户订单及款式、PO、交期、规格配套和算料来源信息。
设计思路：订单录入、服务端算料快照和审批状态分开处理，避免界面试算成为未经确认的采购事实。
实现方法：按订单状态加载表单和明细，校验款式/套装组合，调用订单接口保存或送审。
关键约束：套装子款颜色尺码配套须与订单数量对应；算料结果以服务端快照为准。
依赖与引用：Docs/规划/系统与流程/生产流程规划.md；Docs/API/API文档.md；sql/客户订单_20261114.sql
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯（不以补录时间代替原始开发时间）
当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
最近修改人员：JY
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-21
修改标记：ZY-ERP-20261208-客户订单缓存标签响应单据穿透；ZY-ERP-20261209-业务新增表单键盘录入
修改标记：ZY-ERP-20261216-正式打印模板，客户订单打印默认进入 pdfme 并带上当前订单。
修改标记：2026-12-16，款式与规格明细分列显示款号和款名。
修改标记：2026-12-16，工艺方案按整单提供统一入口。
修改标记：2026-12-16，重整订单录入与查看页面的分区布局。
修改标记：2026-12-16，订单及 PO 地址按国家、行政区、详细地址排列。
修改标记：2026-12-16，客户 PO 切换标签和 PO 操作集中布局。
修改标记：2026-12-16，PO 编辑时回显订单默认地址，明确规格与当前 PO 的归属。
修改标记：ZY-ERP-20261217-订单款式分组，当前 PO 件套分计及移除交付分配提醒。
修改标记：ZY-ERP-20261217-订单列表关联明细排版，统一 PO、款式和供料弹层。
修改标记：ZY-ERP-20261219-订单交期保护，反审核后保护所有 PO 默认交期及批次范围。
订单交期保护回归：2026-12-21；责任人：JY；Codex 执行 CustomerOrderBrandFlow 模拟接口测试 16 项通过。
修改标记：ZY-ERP-20261217-自主订单，两类订单共用款式弹层和列表件套汇总。
修改标记：ZY-ERP-20261217-自主订单，两类订单共用反审核原因弹窗。2026-12-18 前端全量回归和构建通过。
本次测试人员：待确认（Codex 辅助）；测试状态：待复测；本次范围：客户订单列表款式弹层、品牌及件套汇总，见自主订单任务记录。
本次业务选择器统一：JY（Codex 辅助），2026-12-09；测试与范围见 Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
最近测试时间：2026-12-09
测试人员：JY；AI辅助执行：Codex
测试状态：前端构建及模拟接口键盘测试通过；真实浏览器和业务验收待完成
测试范围与记录位置：来源订单穿透；Docs/功能任务/ZY-ERP-20261207-生产计划.md；Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
修改标记：ZY-ERP-20261217-PR1修复，订单行只读展示品牌。
修改标记：ZY-ERP-20261219-历史代码首轮审查，按各行保存的生产方式分别展示件套数量。
-->
<script setup lang="ts">
import { useBrandOptions } from '../utils/brands'

// 新增模式下提供可发现的键盘录入提示。
import StandardFormKeyboardHint from '../components/StandardFormKeyboardHint.vue'
import OrderMaterialResults from "../components/OrderMaterialResults.vue"
import { computed, nextTick, onActivated, onMounted, ref, watch } from 'vue'
import message from 'ant-design-vue/es/message'
import Modal from 'ant-design-vue/es/modal'
import DatePicker from 'ant-design-vue/es/date-picker'
import api from '../api'
import StandardListLayout from '../components/StandardListLayout.vue'
import FoundationTable from '../components/FoundationTable.vue'
import EditorSectionNav from '../components/EditorSectionNav.vue'
import OrderDestinationRegion from '../components/OrderDestinationRegion.vue'
import OrderProcessAction from '../components/OrderProcessAction.vue'
import OrderReverseApprovalDialog from '../components/OrderReverseApprovalDialog.vue'
import OrderSpecificationToolbar from '../components/OrderSpecificationToolbar.vue'
import OrderStyleDetailsPopover from '../components/OrderStyleDetailsPopover.vue'
import OrderStyleGroups from '../components/OrderStyleGroups.vue'
import { formatQuantitySummary, quantitySummary, matrixAxis, matchesDimensions, productionModeLabel, orderStyleModeKey } from '../utils/orderStyleGroups'
import SpecificationQuantityMatrix from '../components/SpecificationQuantityMatrix.vue'
import OrderStyleSpecificationPicker from '../components/OrderStyleSpecificationPicker.vue'
import { can } from '../utils/perms'
import { focusFirstFormEntry } from '../utils/formKeyboard'
import { useRoute, useRouter } from 'vue-router'

const base = '/order/customer-orders'
const listTable = ref<InstanceType<typeof FoundationTable>>()
let savedDraftId: string | undefined
const route = useRoute()
const router = useRouter()
// 缓存标签可从多个功能跳入，只处理当前客户订单路由上的合法来源 ID。
const linkedOrderId = computed(() => route.name==='CustomerOrderManage' && typeof route.query.orderId==='string'
  && /^\d+$/.test(route.query.orderId) ? route.query.orderId : undefined)
const linkedBrandId = computed(() => route.name === 'CustomerOrderManage' && typeof route.query.brandId === 'string'
  && /^\d+$/.test(route.query.brandId) ? route.query.brandId : undefined)
const brandFilter = ref<string | undefined>(linkedBrandId.value)
const permissions = (action: string) => can('order:customer-order:' + action)
const statuses: Record<string,string> = { draft:'草稿', submitted:'待审核', approved:'已审核', cancelled:'已取消' }
const supplyOptions = [{value:'customer',label:'客供'}, {value:'purchase',label:'自采'}, {value:'mixed',label:'客供＋自采',disabled:true}]
const orderSupplyOptions = [
  {value:'customer',label:'默认客供'},
  {value:'purchase',label:'默认自采'},
  {value:'mixed',label:'客供＋自采'},
]
const canViewPrice = computed(() => permissions('price:view'))
const canEditPrice = computed(() => canViewPrice.value && permissions('price:edit'))
const columns = computed(() => [
  {key:'orderNo',title:'订单号'}, {key:'customerName',title:'客户'}, {key:'poNames',title:'客户 PO'},
  {key:'styles',title:'款式'}, {key:'brandNames',title:'品牌'}, {key:'supplySummary',title:'订单默认供料'}, {key:'quantity',title:'订购数量'}, {key:'salesName',title:'业务员'},
  {key:'followerName',title:'跟单员'}, {key:'date',title:'订单日期'}, {key:'due',title:'最近交期'}, {key:'processingAmount',title:'加工金额'}, {key:'demandState',title:'算料状态'}, {key:'status',title:'状态'},
  {key:'updatedAt',title:'修改时间',defaultVisible:false},
].filter(column => column.key !== 'processingAmount' || canViewPrice.value))
const listPage = ref(1), listPageSize = ref(20), listTotal = ref(0)
/** 切换每页条数后从第一页重新查询。 / Reload from page one when the page size changes. */
function changeListPage(page: number, size: number) {
  listPage.value = size === listPageSize.value ? page : 1
  listPageSize.value = size
  void run(load)
}
const rows = ref<any[]>([])
const options = ref<any>({})
const destinationCountries = ref<any[]>([])
const { brandOptions, loadBrandOptions } = useBrandOptions()
const form = ref<any>()
const orderEntryForm = ref()
// 新单首次保存草稿后仍留在当前录入会话，直到返回列表或打开另一单。
const createEntrySession = ref(false)
const reverseApprovalOpen = ref(false)
const reverseApprovalReason = ref('')
const plans = ref<any[]>([])
const demandSaved = ref(false)
const demandView = ref<'summary'|'detail'>('summary')
const demandPoFilter = ref<string>()
// PO 选项来自当前试算快照，避免订单未保存修改造成筛选范围与结果不一致。
const demandPoOptions = computed(() => [...new Set<string>(plans.value.map((plan:any)=>String(plan.po || '')).filter(Boolean))].map(value=>({value,label:value})))
const filteredPlans = computed(() => demandPoFilter.value ? plans.value.filter((plan:any)=>String(plan.po || '')===demandPoFilter.value) : plans.value)
watch(demandPoOptions, items=>{ if (demandPoFilter.value && !items.some(item=>item.value===demandPoFilter.value)) demandPoFilter.value=undefined })
const keyword = ref('')
const status = ref<string>()
const active = ref('0')
const busy = ref(false)
const dirty = ref(false)
const reason = ref('')
const batchUnitPrice = ref<string>()
const batchSelection = ref<string[]>([])
const lineColorFilter = ref<string>()
const lineSizeFilter = ref<string>()
// 金额按分进行整数计算，避免浮点小数误差；空单价表示待填写。
function amountCents(line:any): bigint | null {
  const price = String(line.unitPrice ?? '').trim()
  if (!/^\d+(\.\d{1,2})?$/.test(price) || !Number.isInteger(Number(line.quantity)) || Number(line.quantity)<1) return null
  const [whole, fraction=''] = price.split('.')
  return (BigInt(whole) * 100n + BigInt(fraction.padEnd(2,'0'))) * BigInt(line.quantity)
}
/** 将整数分格式化为人民币两位小数，避免浮点误差。 / Format integer cents as two-decimal currency without floating-point arithmetic. */
function formatCents(value:bigint) { return `${value / 100n}.${String(value % 100n).padStart(2,'0')}` }
const orderAmount = computed(() => {
  const lines = form.value?.pos?.flatMap((p:any) => p.lines || []) || []
  const amounts = lines.map(amountCents)
  return { value:formatCents(amounts.reduce((sum:bigint, amount:bigint|null) => sum + (amount ?? 0n), 0n)), missing:amounts.filter((v:bigint|null)=>v===null).length, count:lines.length }
})
/** 只对勾选的颜色尺码批量写入加工单价。 / Apply a batch price only to the checked color-size lines. */
function applyBatchPrice() {
  if (batchUnitPrice.value == null || !/^\d+(\.\d{1,2})?$/.test(String(batchUnitPrice.value))) { message.warning('请填写有效加工单价'); return }
  const targetPo=po.value, keys=new Set(batchSelection.value), price=String(batchUnitPrice.value)
  const targets=(targetPo?.lines || []).filter((line:any)=>keys.has(line.key))
  if (!targets.length) { message.warning('请先勾选需要设置的规格'); return }
  Modal.confirm({ title:'批量设置加工单价', content:`将已勾选的 ${targets.length} 个规格的单价设置为 ${price}，原单价会被覆盖。`, okText:'确认设置', cancelText:'取消', onOk:()=>{
    for (const line of targetPo.lines) if (keys.has(line.key)) line.unitPrice=price
    touch()
  } })
}
/** 仅修改勾选规格；已分配的交付数量不得超过新订购量。 */
function applyBatchQuantity(quantity:number,hidden:number) {
  const targetPo = po.value
  const keys=new Set(batchSelection.value)
  const targets=(targetPo?.lines || []).filter((line:any)=>keys.has(line.key))
  if (!targets.length) { message.warning('请先勾选需要设置的规格'); return }
  const exceeds = targets.filter((line:any) => (targetPo.deliveries || []).reduce((sum:number, batch:any) => sum + Number(batch.allocations?.[line.key] || 0), 0) > quantity)
  if (exceeds.length) { message.warning(`有 ${exceeds.length} 个规格的已分配交付数量超过 ${quantity}，请先调整交付批次`); return }
  Modal.confirm({ title:'批量设置订购数量', content:`将已勾选的 ${targets.length} 个规格${hidden ? "（含筛选外 "+hidden+" 项）" : ""}的订购数量设置为 ${quantity}，原数量会被覆盖。`, okText:'确认设置', cancelText:'取消', onOk:()=>{
    // 再次校验弹窗打开期间的批次分配，避免覆盖后出现超量。
    if ((targetPo.lines || []).some((line:any) => keys.has(line.key) && (targetPo.deliveries || []).reduce((sum:number, batch:any) => sum + Number(batch.allocations?.[line.key] || 0),0) > quantity)) { message.warning('交付批次数量已变化，请先调整分配'); return }
    targetPo.lines.forEach((line:any) => { if (keys.has(line.key)) line.quantity=quantity }); touch()
  } })
}
function defaultOfflineDate(due:string) {
  if (!due) return undefined
  const date = new Date(`${due}T00:00:00Z`)
  if (Number.isNaN(date.getTime())) return undefined
  date.setUTCDate(date.getUTCDate() - (Number(options.value.offlineLeadDays) || 0))
  return date.toISOString().slice(0,10)
}
/** 将颜色或尺码主键解析为展示名称，并区分未设置与档案失效。 / Resolve a color or size ID and distinguish an unset value from a stale reference. */
function referenceName(source:any[] | undefined, id:any, emptyLabel:string, missingLabel:string) {
  if (id == null || id === '') return emptyLabel
  return source?.find(item=>String(item.value)===String(id))?.label || missingLabel
}
/** 将订单规格转换为可读摘要；单款明确展示色码，套装明确展示套装配色配码。 / Format order specifications with explicit single-style color-size or set color-size labels. */
function orderLineSpecification(line:any) {
  if (line.setSpecId) {
    const setName=[line.setSpecColorName,line.setSpecSizeName].filter(Boolean).join(' / ')
    return setName ? `套装配色/配码：${setName}` : '套装规格名称待补充'
  }
  const colors=options.value.specs?.colors
  const sizes=options.value.specs?.sizes
  const color=line.colorName || referenceName(colors,line.colorId,'无颜色','颜色资料已失效')
  const size=line.sizeName || referenceName(sizes,line.sizeId,'无尺码','尺码资料已失效')
  return `颜色：${color}　尺码：${size}`
}
/** 历史快照以「款号 · 款名」保存；没有分隔符时保留原文。 */
function associatedStyleParts(label:string) {
  const text=label || '未命名款式'
  const separator=text.indexOf(' · ')
  return separator < 0 ? {code:'',name:text} : {code:text.slice(0,separator),name:text.slice(separator+3)}
}
// 订单列表兼容没有款式主键的历史显示快照；同款在不同生产方式下仍计作一款。
function listedStyleIdentity(line:any) {
  return String(line.styleId || line.styleCode || line.styleName || 'unknown')
}

/** 按款式及 PO 分组订单行，款式卡片内不再逐行重复 PO 标识。 / Group order lines by style and PO so the style popover does not repeat PO labels on every row. */
function orderStyleDetails(pos:any[]) {
  type PoLines = { number:string; lines:any[] }
  const groups = new Map<string, {key:string;name:string;productionMode:string;poGroups:PoLines[];poMap:Map<string,PoLines>}>()
  for (const po of pos) for (const line of po.lines || []) {
    const key=orderStyleModeKey(listedStyleIdentity(line),line.productionMode)
    let group=groups.get(key)
    if (!group) {
      group={key,name:line.styleName || line.styleCode || '未命名款式',productionMode:line.productionMode,poGroups:[],poMap:new Map()}
      groups.set(key,group)
    }
    const poKey=String(po.number || '未命名 PO')
    let poGroup=group.poMap.get(poKey)
    if (!poGroup) {
      poGroup={number:po.number,lines:[]}
      group.poMap.set(poKey,poGroup)
      group.poGroups.push(poGroup)
    }
    poGroup.lines.push({...line,specification:orderLineSpecification(line)})
  }
  return [...groups.values()].map(({poMap,...group})=>({...group,...associatedStyleParts(group.name),poGroups:group.poGroups.map(po=>({...po,
    quantity:po.lines.reduce((sum:number,line:any)=>sum+Number(line.quantity||0),0),
    unit:po.lines[0]?.productionMode==='single'?'件':'套',
    amount:orderLinesAmount(po.lines),
  }))}))
}
/** 将 PO 明细压缩为款式级汇总，PO 卡片只展示 PO 视角的总量，不重复展开颜色尺码。 / Summarize PO lines by style so the PO popover shows totals without duplicating color-size details. */
function orderPoStyleSummaries(po:any) {
  const styles=new Map<string,any>()
  for (const line of po.lines || []) {
    const key=orderStyleModeKey(listedStyleIdentity(line),line.productionMode)
    let group=styles.get(key)
    if (!group) {
      group={key,name:line.styleName || line.styleCode || '未命名款式',productionMode:line.productionMode,lines:[]}
      styles.set(key,group)
    }
    group.lines.push(line)
  }
  return [...styles.values()].map(group=>({
    key:group.key,
    name:group.name,
    productionMode:group.productionMode,
    specCount:group.lines.length,
    quantity:group.lines.reduce((sum:number,line:any)=>sum+Number(line.quantity||0),0),
    unit:group.productionMode==='single'?'件':'套',
    amount:orderLinesAmount(group.lines),
  }))
}
/** 计算一组订单规格的加工金额；存在未填写单价时不显示不完整的合计。 / Sum processing amounts only when every line has a valid unit price. */
function orderLinesAmount(lines:any[]) {
  const values=lines.map(amountCents)
  return values.length && values.every((value:bigint|null)=>value!==null)
    ? formatCents(values.reduce((sum:bigint,value:bigint|null)=>sum+(value ?? 0n),0n)) : undefined
}
/** 为 PO 悬浮卡片标明供料来源，区分 PO 单独设置与继承订单默认。 / Label whether a PO sourcing mode is overridden or inherited. */
function poSupplySource(po:any) { return po.supply ? 'PO 单独设置' : '继承订单默认' }
function orderUnit(line:any) { return line.productionMode==='single'?'件':'套' }
function orderLinePriceSummary(line:any) {
  const amount=amountCents(line)
  return line.unitPrice == null ? '' : `单价 ${line.unitPrice}/${orderUnit(line)}${amount===null?'':` · 金额 ${formatCents(amount)}`}`
}
/** 更新指定 PO 交期，并按参数重算默认下线日期。 / Update one PO due date and recalculate its suggested offline date. */
function changeDue(p:any, value:string) {
  if (!p.offlineDate || p.offlineDate === p._autoOfflineDate) { p.offlineDate=defaultOfflineDate(value); p._autoOfflineDate=p.offlineDate }
  touch()
}
const styleId = ref<string>()
const config = ref<any>()
const pickedSpecs=ref<string[]>([])
const pickerLoading=ref(false)
let pickerPo:any
let pickerRequest=0
const stylePicker = ref(false)
const orderSection = ref('basic')
const orderSections = [
  { key:'basic', title:'订单信息', hint:'客户、人员与供料' },
  { key:'po', title:'客户 PO', hint:'PO 信息与默认交期' },
  { key:'styles', title:'款式与规格', hint:'选规格后在明细填数量' },
  { key:'delivery', title:'交付批次', hint:'交期与分批数量' },
  { key:'plan', title:'用料试算', hint:'按 BOM 计算订单物料需求' },
]
// 在订单编辑区内定位分组，保留同一 PO 的输入和滚动状态。
function goToOrderSection(key: string) {
  orderSection.value = key
  document.getElementById(`order-section-${key}`)?.scrollIntoView({ behavior:'smooth', block:'start' })
}
const readonly = computed(() => form.value?.status !== 'draft' || !permissions(form.value?.id ? 'edit' : 'add'))
const po = computed(() => form.value?.pos[Number(active.value)])
// 普通款按本款色码筛选；套装按其子款配套中包含的颜色和尺码筛选。
function lineDimensionValues(line:any, dimension:'colorId'|'sizeId'): string[] {
  const values=line.setSpecId ? (line.configuration || []).map((child:any)=>child[dimension]) : [line[dimension]]
  return [...new Set<string>(values.map((value:any)=>value == null ? '__none__' : String(value)))]
}
function dimensionOptions(dimension:'colorId'|'sizeId') {
  const ids=new Set<string>((po.value?.lines || []).flatMap((line:any)=>lineDimensionValues(line,dimension)))
  const source=dimension==='colorId' ? options.value.specs?.colors : options.value.specs?.sizes
  return [...ids].map(id=>({value:id,label:id==='__none__' ? (dimension==='colorId'?'无颜色':'无尺码') : source?.find((item:any)=>String(item.value)===id)?.label || '已失效资料'}))
}
const filteredLines = computed(() => (po.value?.lines || []).filter((line:any)=> {
  if (!lineColorFilter.value && !lineSizeFilter.value) return true
  return matchesDimensions(line.setSpecId ? line.configuration || [] : [line],lineColorFilter.value,lineSizeFilter.value)
}))
const allDisplayedLines = computed(() => {
  const styleCodes = new Map<string, string>((options.value.styles || []).map((style:any) => [String(style.id), style.styleCode]))
  return (po.value?.lines || []).map((line:any) => {
    const label = line.styleName || ''
    const code = line.styleCode || styleCodes.get(String(line.styleId)) || ''
    // 历史订单的显示快照使用「款号 · 款名」。有已知款号时优先匹配完整前缀，避免切开款号或款名里的中点。
    const prefix = code + ' · '
    if (code && label.startsWith(prefix)) return { line, styleCode:code, styleName:label.slice(prefix.length) }
    const separator = label.indexOf(' · ')
    if (!line.styleCode && separator >= 0) {
      return { line, styleCode:label.slice(0, separator), styleName:label.slice(separator + 3) }
    }
    return { line, styleCode:code, styleName:label }
  })
})
// 按当前 PO 的原始明细汇总，筛选只改变可见行，不能改变汇总口径或订单数据。
const poQuantitySummary=computed(()=>quantitySummary(po.value?.lines || []))
const poStyleCount=computed(()=>new Set((po.value?.lines || []).map((line:any)=>line.styleId == null || line.styleId === '' ? `line:${line.key}` : `style:${String(line.styleId)}`)).size)
const collapsedStyleGroups=ref<string[]>([])
const styleTabs=ref<Record<string,string>>({})
const displayedGroups=computed(()=>{
  const visibleKeys=new Set(filteredLines.value.map((line:any)=>line.key))
  const groups=new Map<string,any>()
  for (const item of allDisplayedLines.value) {
    const line=item.line
    // 缺失款式 ID 的历史脏数据逐行展示，避免把不同款式误合并。
    const styleKey=line.styleId == null || line.styleId === '' ? `line:${line.key}` : `style:${String(line.styleId)}`
    const key=orderStyleModeKey(styleKey,line.productionMode)
    let group=groups.get(key)
    if (!group) { group={key,styleCode:item.styleCode,styleName:item.styleName,productionMode:line.productionMode,lines:[],visible:[],brands:new Set<string>()}; groups.set(key,group) }
    group.lines.push(line)
    const brand=line.brandName || legacyStyleBrand(line) || '未指定'
    group.brands.add(legacyStyleBrand(line) ? `${brand}（款式当前品牌）` : brand)
    if (visibleKeys.has(line.key)) group.visible.push(item)
  }
  return [...groups.values()].filter(group=>group.visible.length).map(group=>({
    ...group,brands:[...group.brands],summary:quantitySummary(group.lines),
  }))
})
const selectedLines = computed(() => (po.value?.lines || []).filter((line:any)=>batchSelection.value.includes(line.key)))
const processLines=computed(()=>(form.value?.pos || []).flatMap((po:any)=>po.lines || []))
/** 切换单条颜色尺码的批量操作选择状态。 / Toggle one color-size line in the batch-operation selection. */
function selectLine(key:string, checked:boolean) {
  const keys=new Set(batchSelection.value); checked ? keys.add(key) : keys.delete(key); batchSelection.value=[...keys]
}
watch(active,()=>{ batchSelection.value=[]; lineColorFilter.value=undefined; lineSizeFilter.value=undefined; collapsedStyleGroups.value=[]; inlineCommitBlocked=false })
type ChildSpec = { childId: string; colorId: string | null; sizeId: string | null; quantity: number; childLabel?: string; colorName?: string; sizeName?: string }
type OrderSpecOption = { value: string; label: string; row:string; column:string; rowLabel:string; columnLabel:string; setSpecId?: string; configuration?: ChildSpec[]; colorId?: string | null; sizeId?: string | null }

function buildSpecPairs(style:any,configuration:any):OrderSpecOption[] {
  if (!style || !configuration) return []
  if (style.productionMode !== 'single') return (configuration.specs || []).map((s:any)=>({
    value:s.id,label:[s.colorName,s.sizeName].filter(Boolean).join(' / '),setSpecId:s.id,
    row:String(s.colorName),column:String(s.sizeName),rowLabel:s.colorName,columnLabel:s.sizeName,
    // 配套来自套装规格，每套件数来自套装组成。 / Use saved set selections and component quantities.
    configuration: (s.items || []).map((child: ChildSpec) => ({
      ...child,
      quantity: child.quantity ?? configuration.parts.find((part:any) => String(part.id) === String(child.childId))?.quantity,
    })),
  }))
  const part = configuration.parts[0]
  if (!part) return []
  const colors = part.colors.length ? part.colors : [{value:null,label:'无颜色'}]
  const sizes = part.sizes.length ? part.sizes : [{value:null,label:'无尺码'}]
  return colors.flatMap((c:any)=>sizes.filter((z:any)=>!part.excluded.some((e:any)=>e.colorId===c.value && e.sizeId===z.value))
    .map((z:any)=>({ value:c.value+'/'+z.value,label:c.label+' / '+z.label,colorId:c.value,sizeId:z.value,
      row:String(c.value),column:String(z.value),rowLabel:c.label,columnLabel:z.label })))
}
const pairs = computed<OrderSpecOption[]>(() => buildSpecPairs(pickedStyle.value,config.value))
const pickedStyle=computed(()=>options.value.styles?.find((style:any)=>String(style.id)===String(styleId.value)))
function pairKey(line:any) { return String(line.setSpecId || ((line.colorId ?? null)+'/'+(line.sizeId ?? null))) }
const addedPickerSpecs=computed(()=>new Set(
  (po.value?.lines || []).filter((line:any)=>String(line.styleId)===String(styleId.value)).map(pairKey)
))
const pickerRows=computed(()=>pairs.value.map(pair=>({
  key:String(pair.value),colorName:pair.rowLabel,sizeName:pair.columnLabel,
  disabledReason:addedPickerSpecs.value.has(String(pair.value)) ? '已加入当前 PO' : undefined,
})))
const canAddPickedSpecs=computed(()=>!pickerLoading.value && pickerRows.value.some(row=>!row.disabledReason && pickedSpecs.value.includes(row.key)))

// 套装配色和尺码标题来自当前档案；配套不同时订单仍按原快照展示。
function pairingChanged(old:any[],current:any[]) {
  const signature=(items:any[])=>JSON.stringify(items.map(item=>[String(item.childId ?? ''),String(item.colorId ?? ''),String(item.sizeId ?? ''),String(item.quantity ?? '')]).sort((a,b)=>a[0]!.localeCompare(b[0]!)))
  return signature(old)!==signature(current)
}
// 每个 PO 的款式矩阵只读取当前有权访问的档案，异步结果不得覆盖切换后的 PO。
const inlineConfigs=ref<Record<string,any>>({})
const inlineErrors=ref<Record<string,string>>({})
const inlineFocus=ref<Record<string,string>>({})
const inlineRevision=ref(0)
let inlinePo:any
let inlineRequest=0
let inlineCommitBlocked=false
function flushInlineMatrix() {
  if (inlineCommitBlocked) { inlineCommitBlocked=false; return false }
  inlineCommitBlocked=false
  const activeElement=document.activeElement
  if (activeElement instanceof HTMLElement && activeElement.closest('.order-inline-matrix')) activeElement.blur()
  return !inlineCommitBlocked
}
watch([po,()=>allDisplayedLines.value.map((item:any)=>String(item.line.styleId || '')).join('|')],([current])=>{
  if (current!==inlinePo) { inlinePo=current; inlineRequest++; inlineConfigs.value={}; inlineErrors.value={}; inlineFocus.value={} }
  const ticket=inlineRequest
  const ids=[...new Set<string>((current?.lines || []).map((line:any)=>String(line.styleId || '')).filter(Boolean))]
  for (const id of ids) {
    if (Object.hasOwn(inlineConfigs.value,id) || Object.hasOwn(inlineErrors.value,id)) continue
    inlineErrors.value={...inlineErrors.value,[id]:'加载中'}
    void call('get','/styles/'+id).then(result=>{
      if (ticket!==inlineRequest || po.value!==current) return
      inlineConfigs.value={...inlineConfigs.value,[id]:result}
      const next={...inlineErrors.value}; delete next[id]; inlineErrors.value=next
    }).catch(()=>{
      if (ticket===inlineRequest && po.value===current) inlineErrors.value={...inlineErrors.value,[id]:'款式规格暂不可用，请使用规格明细查看历史数据'}
    })
  }
},{immediate:true})
function inlinePairs(group:any) {
  const id=String(group.lines[0]?.styleId || '')
  const style=(options.value.styles || []).find((item:any)=>String(item.id)===id)
  if (style && group.lines.some((line:any)=>line.productionMode && line.productionMode!==style.productionMode)) return []
  return buildSpecPairs(style,inlineConfigs.value[id])
}
function inlineVisiblePairs(group:any) {
  return inlinePairs(group).filter(pair=>{
    const old=group.lines.find((line:any)=>pairKey(line)===String(pair.value))
    // 明细矩阵只编辑已加入当前 PO 的规格。
    if (!old) return false
    if (!lineColorFilter.value && !lineSizeFilter.value) return true
    return matchesDimensions(pair.setSpecId ? old.configuration || [] : [pair],lineColorFilter.value,lineSizeFilter.value)
  })
}
function inlineAxis(group:any,axis:'row'|'column') {
  return matrixAxis(inlineVisiblePairs(group),axis)
}
function inlineValues(group:any) { return Object.fromEntries(group.lines.map((line:any)=>[pairKey(line),line.quantity])) }
function inlineHasDuplicates(group:any) { return new Set(group.lines.map(pairKey)).size!==group.lines.length }
function inlineUnmatched(group:any) { const valid=new Set(inlinePairs(group).map(pair=>String(pair.value))); return group.lines.filter((line:any)=>!valid.has(pairKey(line))).length }
function inlineSetDetail(group:any) {
  const visible=inlineVisiblePairs(group)
  const focused=inlineFocus.value[group.key]
  const key=visible.some(item=>String(item.value)===focused) ? focused! : String(visible[0]?.value || '')
  const pair=visible.find(item=>String(item.value)===key)
  const line=group.lines.find((item:any)=>pairKey(item)===key)
  return {key,pair,configuration:line ? (line.configuration || []) : (pair?.configuration || []),quantity:line?.quantity || 0,
    missingSnapshot:!!line && !line.configuration?.length,changed:!!line?.configuration?.length && !!pair && pairingChanged(line.configuration,pair.configuration || [])}
}
function setLineQuantity(line:any,value:number|null) {
  if (readonly.value) return false
  if (value!=null && (!Number.isInteger(value) || value<1 || value>10000000)) {
    message.warning('数量须为 1 至 10000000 的整数')
    return false
  }
  const allocated=deliveryAllocated(line)
  if ((value ?? 0)<allocated) {
    message.warning(`该规格已分配 ${allocated} ${orderUnit(line)}，请先调整交付批次`)
    return false
  }
  if (line.quantity!==value) {
    line.quantity=value
    touch()
  }
  return true
}
function changeInlineQuantity(group:any,key:string,value:number|null) {
  const line=group.lines.find((item:any)=>pairKey(item)===key)
  if (!line || inlineHasDuplicates(group)) return
  inlineCommitBlocked=!setLineQuantity(line,value)
  if (inlineCommitBlocked) inlineRevision.value++
}

// 统一处理业务响应，失败时保留录入内容。
async function call(method: 'get'|'post', path: string, payload?: any) {
  const response: any = await (method==='get' ? api.get(base+path,{params:payload}) : api.post(base+path,payload))
  if (response.code!==200) throw new Error(response.msg || '操作失败')
  return response.data
}
/** 统一处理单据异步操作期间的重复提交和错误提示。 / Guard asynchronous document actions against duplicate submissions and surface errors consistently. */
async function run(action: () => Promise<void>) {
  busy.value=true
  try { await action() } catch (error:any) { message.error(error.message || '操作失败') }
  finally { busy.value=false }
}
/** 修改筛选后从第一页查询。 / Restart paging when applying filters. */
function queryList() { listPage.value = 1; void run(load) }
/** 读取当前页并准备 PO 和款式悬浮信息。 / Load the current page and prepare PO and style popovers. */
async function load() {
  const data = await call('get','/list',{keyword:keyword.value,status:status.value,brandId:brandFilter.value,pageNum:listPage.value,pageSize:listPageSize.value})
  listTotal.value = data.total
  rows.value = data.rows.map((row:any)=>{
    const doc=row.document
    const pos=doc.pos || []
    const lines=pos.flatMap((p:any)=>p.lines)
    // 列表展示订单设置的默认值，PO 的独立设置通过提示完整说明；不依赖是否已经算料。
    const labels:Record<string,string>={customer:'客供',purchase:'自采',mixed:'客供＋自采'}
    const supplySummary=labels[doc.supply] || '未设置'
    const supplyDetail=['订单默认：'+supplySummary,...pos.map((p:any)=>`PO ${p.number || '未命名'}：${labels[p.supply || doc.supply] || '未设置'}${p.supply ? '（单独设置）' : '（跟随订单）'}`)].join('\n')
    const styleDetails=orderStyleDetails(pos)
    const styleCount=new Set(lines.map(listedStyleIdentity)).size
    const poDetails=pos.map((item:any)=>({...item,styleSummaries:orderPoStyleSummaries(item)}))
    return {...row,...doc,supplySummary,supplyDetail,poDetails,poNames:pos.map((p:any)=>p.number).join('、'),poSummary:pos.length ? `${pos.length} 个 PO` : '暂无 PO',
      brandNames:[...new Set(lines.map((line:any)=>line.brandName).filter(Boolean))].join('、'),
      styles:[...new Set(lines.map((l:any)=>l.styleName))].join('、'),styleDetails,styleSummary:styleCount ? `${styleCount} 款式 · ${lines.length} 个规格` : '暂无款式',
      quantity:formatQuantitySummary(quantitySummary(lines)),
      due:pos.flatMap((p:any)=>p.deliveries?.length?p.deliveries.map((d:any)=>d.date):[p.due]).filter(Boolean).sort()[0],
      processingAmount:lines.length && lines.every((line:any)=>amountCents(line)!==null) ? formatCents(lines.reduce((sum:bigint,line:any)=>sum+amountCents(line)!,0n)) : '待完善'}
  })
}
let orderListLoaded = false
onMounted(async () => {
  void loadBrandOptions()
  await run(load)
  orderListLoaded = true
  void consumeBrandLink()
  await openLinkedOrder(linkedOrderId.value)
})
// 品牌跳转只改变订单列表筛选，已修改的单据继续保留在编辑区。
watch(linkedBrandId, id => {
  if (!id) return
  brandFilter.value = id
  listPage.value = 1
  if (form.value && !busy.value && !dirty.value) void close()
  else if (!form.value) queryList()
  else message.info('已设置品牌筛选，返回列表后查看结果')
  void consumeBrandLink()
})
function consumeBrandLink() {
  if (!linkedBrandId.value) return
  const query = { ...route.query }
  delete query.brandId
  return router.replace({ name:'CustomerOrderManage', query })
}
watch(linkedOrderId, id => {
  if (orderListLoaded) void openLinkedOrder(id)
}, {flush:'post'})
let orderActivated = false
/** 返回订单标签时刷新显示名称；只替换名称，不覆盖正在编辑的订单内容。 */
onActivated(() => {
  if (!orderActivated) { orderActivated = true; return }
  void loadBrandOptions()
  void (async () => {
    try {
      await load()
      if (!form.value) return
      const currentForm = form.value
      const [latestOptions, latestOrder] = await Promise.all([
        call('get', '/options'),
        currentForm.id ? call('get', '/' + currentForm.id) : Promise.resolve(null),
      ])
      if (form.value !== currentForm) return
      options.value = latestOptions
      const names = new Map<string, string>((latestOptions.styles || []).map((style:any) => [String(style.id), `${style.styleCode} · ${style.name}`]))
      // 已保存明细包括选项中不再列出的款式，以详情返回的最新名称补充。
      for (const po of latestOrder?.document?.pos || []) for (const line of po.lines || []) {
        if (line.styleId && line.styleName) names.set(String(line.styleId), line.styleName)
        for (const child of line.configuration || []) if (child.childId && child.childLabel) names.set(String(child.childId), child.childLabel)
      }
      for (const po of currentForm.pos || []) for (const line of po.lines || []) {
        const name = names.get(String(line.styleId))
        if (name) line.styleName = name
        for (const child of line.configuration || []) {
          const childName = names.get(String(child.childId))
          if (childName) child.childLabel = childName
        }
      }
    } catch (error:any) { message.error(error.message || '刷新订单名称失败') }
  })()
})

// 从服务端回填版本，保存后仍留在录单页。
function hydrate(row:any) {
  form.value={...row.document,id:row.id,status:row.status,revision:row.revision,orderNo:row.orderNo,workflowManaged:row.workflowManaged,
    reverseApprovalPending:row.reverseApprovalPending,reverseApprovalInstanceId:row.reverseApprovalInstanceId,approvedScheduleLocked:row.approvedScheduleLocked === true,
    customerId:row.customerId,companyId:row.companyId,salesId:row.salesId,followerId:row.followerId}
  // 空目的地代表跟随订单；明确填写的 PO 目的地作为独立值保留。
  for (const item of form.value.pos || []) if (!item.destination) item.destination=undefined
  plans.value=row.demand || []
  demandSaved.value=plans.value.length>0
  dirty.value=false
}
function clearOrderLink() {
  // 返回列表或拒绝切单时清掉这次穿透参数，便于从来源页面再次打开同一张单。
  if (route.name!=='CustomerOrderManage' || !('orderId' in route.query)) return
  const query={...route.query}
  delete query.orderId
  return router.replace({name:'CustomerOrderManage',query})
}

async function openLinkedOrder(id?:string) {
  if (!id || String(form.value?.id || '')===id) return
  await open({id},id)
}

let openRequest = 0
/** 初始化新增或编辑订单，穿透时校验异步回包仍对应当前请求。 */
function open(row?:any,linkId?:string) {
  const ticket=++openRequest
  return run(async()=>{
    const [nextOptions,countries,detail]=await Promise.all([
      call('get','/options'),api.get('/system/country-region/options') as Promise<any>,
      call('get',row?'/'+row.id:'/next-code'),
    ])
    // 切换标签或连续点击不同来源订单后，过期响应不应替换当前表单。
    if (ticket!==openRequest || linkId && linkedOrderId.value!==linkId) return
    if(countries.code!==200) throw new Error(countries.msg || '国家地区加载失败')
    // 切单前就地检查草稿，包含新订单加载期间刚录入的修改。
    if (linkId && dirty.value && !window.confirm('当前订单有未保存的修改。确定切换到来源订单？')) {
      await clearOrderLink()
      return
    }
    options.value=nextOptions
    destinationCountries.value=countries.data || []
    batchSelection.value=[]; lineColorFilter.value=undefined; lineSizeFilter.value=undefined; collapsedStyleGroups.value=[]; styleTabs.value={}; inlineCommitBlocked=false
    demandPoFilter.value=undefined
    active.value='0'
    reason.value=''
    createEntrySession.value=!row
    if (row) hydrate(detail)
    else {
      const defaultSales = options.value.salesPeople?.some((p:any)=>p.value===options.value.currentUser) ? options.value.currentUser : undefined
      form.value={status:'draft',orderNo:detail,suggestedCode:detail,salesId:defaultSales,
        companyId:options.value.companies[0]?.value,date:new Date().toLocaleDateString('sv-SE',{timeZone:'Asia/Shanghai'}),pos:[],sources:{},supply:'customer'}
      plans.value=[]
      demandSaved.value=false
      addPo()
      dirty.value=false
    }
  })
}
/** 新增 PO 分组并继承订单级交期、目的地和供料默认值。 / Add a PO and inherit order-level due date, destination and sourcing defaults. */
function addPo() {
  form.value.pos.push({number:'',date:form.value.date,lines:[],deliveries:[]})
  active.value=String(form.value.pos.length-1)
  touch()
}
/** 交付批次复制当前目的地区域，避免共享可变对象。 */
function copyDestinationRegion(value:any) { return value ? {...value} : null }
/** 标记可编辑订单已修改，供离开页面时提醒未保存内容。 / Mark an editable order dirty so unsaved changes can be guarded. */
function touch() { if (!readonly.value) dirty.value=true }
/** 删除指定 PO 及其下属规格、交付安排。 / Remove a PO together with its specification lines and delivery allocations. */
function removePo() {
  if (!window.confirm('移除当前 PO 及其全部明细？')) return
  form.value.pos.splice(Number(active.value),1)
  batchSelection.value=[]; lineColorFilter.value=undefined; lineSizeFilter.value=undefined
  active.value='0'
  touch()
}
/** 弹窗只勾选规格；确认时只追加到打开弹窗时的 PO。 */
function pick() {
  if (readonly.value || !po.value || !flushInlineMatrix()) return
  pickerRequest++
  styleId.value=undefined
  config.value=undefined
  pickedSpecs.value=[]
  pickerPo=po.value
  pickerLoading.value=false
  stylePicker.value=true
}
function selectStyle(id:string) {
  if (styleId.value===id) return
  if (pickedSpecs.value.length) {
    Modal.confirm({title:'切换款式？',content:'当前勾选的规格尚未加入 PO。',okText:'切换款式',cancelText:'继续选择',onOk:()=>loadPickerStyle(id)})
    return
  }
  return loadPickerStyle(id)
}
async function loadPickerStyle(id:string) {
  const request=++pickerRequest
  styleId.value=id
  config.value=undefined
  pickedSpecs.value=[]
  pickerLoading.value=true
  try {
    const result=await call('get','/styles/'+id)
    if (request===pickerRequest && stylePicker.value && po.value===pickerPo) config.value=result
  } catch (error:any) {
    if (request===pickerRequest) message.error(error.message || '款式规格读取失败')
  } finally {
    if (request===pickerRequest) pickerLoading.value=false
  }
}
function closePicker() {
  pickerRequest++
  stylePicker.value=false
  pickerLoading.value=false
  pickedSpecs.value=[]
}

// 内网 HTTP 下也能为规格生成稳定的交付分配键。
function newLineKey() {
  const bytes=crypto.getRandomValues(new Uint8Array(16))
  bytes[6]=(bytes[6]! & 15) | 64
  bytes[8]=(bytes[8]! & 63) | 128
  const hex=Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('')
  return [hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-')
}
/** 追加的新规格留空数量，已存在行及其交付引用只读去重。 */
function addLines() {
  const style=pickedStyle.value
  if (!style || !config.value || po.value!==pickerPo || readonly.value || !canAddPickedSpecs.value) return
  // 选款接口返回款式当前关联品牌，旧接口没有这个字段时使用本页品牌候选。
  const brand=config.value.defaultBrand===undefined
    ? brandOptions.value.find(option=>option.value===style.brandId)
    : config.value.defaultBrand
  const selected=new Set(pickedSpecs.value)
  for (const pair of pairs.value) {
    const id=String(pair.value)
    if (!selected.has(id) || addedPickerSpecs.value.has(id)) continue
    pickerPo.lines.push({...pair,key:newLineKey(),styleId:style.id,styleName:style.styleCode+' · '+style.name,
      brandId:brand?.value ?? (config.value.defaultBrand===null ? '' : undefined),brandName:brand?.label,
      productionMode:style.productionMode,quantity:null})
  }
  lineColorFilter.value=undefined
  lineSizeFilter.value=undefined
  const groupKey=orderStyleModeKey('style:'+String(style.id),style.productionMode)
  collapsedStyleGroups.value=collapsedStyleGroups.value.filter(key=>key!==groupKey)
  styleTabs.value[groupKey]='detail'
  touch()
  closePicker()
}
/** 只有品牌字段接入前的明细展示资料参考，录单时明确清空的行继续显示未指定。 */
function legacyStyleBrand(line:any) {
  return Object.hasOwn(line,'brandId') ? undefined : line.currentStyleBrandName
}
// 优先显示订单快照中的配套，款号名称和色码从当前可用档案解析。
function childSpecLabel(child: ChildSpec) {
  const part = config.value?.parts.find((item:any) => String(item.id) === String(child.childId))
  const style = options.value.styles?.find((item:any) => String(item.id) === String(child.childId))
  const name = child.childLabel || (style ? [style.styleCode,style.name].filter(Boolean).join(' · ') : part?.label || '子款')
  const color = child.colorName || part?.colors?.find((item:any) => String(item.value) === String(child.colorId))?.label
    || options.value.specs?.colors?.find((item:any) => String(item.value) === String(child.colorId))?.label
  const size = child.sizeName || part?.sizes?.find((item:any) => String(item.value) === String(child.sizeId))?.label
    || options.value.specs?.sizes?.find((item:any) => String(item.value) === String(child.sizeId))?.label
  return [name,color || '—',size || '—',child.quantity == null ? '—' : child.quantity+' 件/套'].join(' / ')
}
/** 生成订单明细展示用的款式规格名称。 / Build the style-specification label shown in an order line. */
function spec(line:any) {
  const t=options.value.specs || {}
  if (line.setSpecId) return line.configuration?.map(childSpecLabel).join('；') || line.label || '套装规格'
  // 选项不含停用或历史资料时使用订单详情返回的名称，确认移除时也能准确识别规格。
  return [t.colors?.find((s:any)=>s.value===String(line.colorId))?.label || line.colorName,
    t.sizes?.find((s:any)=>s.value===String(line.sizeId))?.label || line.sizeName].filter(Boolean).join(' / ') || line.label || '无色码'
}
/** 交付统计始终按当前 PO 各批次对同一明细键的分配计算，不改变订单数据。 */
function deliveryAllocated(line:any) {
  return (po.value?.deliveries || []).reduce((sum:number,batch:any)=>sum+Number(batch.allocations?.[line.key] || 0),0)
}
function deliveryRemaining(line:any) { return Number(line.quantity || 0)-deliveryAllocated(line) }
function deliveryStyle(line:any) {
  const displayed=allDisplayedLines.value.find((item:any)=>item.line===line)
  return {code:displayed?.styleCode || '—',name:displayed?.styleName || line.styleName || '未命名款式'}
}
/** 从订单规格行中定位算料结果对应的来源明细。 / Find the order specification line referenced by a demand result. */
function planLine(plan:any) { return form.value?.pos?.flatMap((p:any)=>p.lines || []).find((line:any)=>String(line.key)===String(plan.lineKey)) }
/** 组合款式、颜色和尺码形成用料计划明细标签。 / Build a demand-line label from its style, color and size. */
function planLabel(plan:any) {
  const line=planLine(plan)
  return line ? `${line.styleName} · ${spec(line)}` : '订单规格已不可用'
}
/** 移除 PO 内指定款式规格并同步清理交付分配。 / Remove one PO specification and its related delivery allocations. */
function removeLine(key:string) {
  const targetPo=po.value
  const line=targetPo?.lines.find((item:any)=>item.key===key)
  if (!line || readonly.value) return
  const allocations=()=> (targetPo.deliveries || []).flatMap((batch:any,index:number)=>
    Object.hasOwn(batch.allocations || {},key) ? [`批次 ${index+1}${batch.date ? `（${batch.date}）` : ''}：${batch.allocations[key]} ${orderUnit(line)}`] : [])
  const affected=allocations()
  Modal.confirm({title:'移除款式规格？',okText:'确认移除',cancelText:'保留',okButtonProps:{danger:true},
    content:`${line.styleName || '款式'} · ${spec(line)}，订购 ${line.quantity ?? '待填写'} ${orderUnit(line)}。${affected.length ? `将同时移除交付分配：${affected.join('；')}。` : '该规格没有交付分配。'}保存草稿后生效。`,
    onOk:()=>{
      // 确认期间若切换 PO 或分配发生变化，不按照过期提示删除。
      if (po.value!==targetPo || readonly.value || !targetPo.lines.includes(line)) { message.warning('当前 PO 或规格已变化，请重新操作'); return }
      if (JSON.stringify(allocations())!==JSON.stringify(affected)) { message.warning('交付分配已变化，请重新确认'); return }
      targetPo.lines.splice(targetPo.lines.indexOf(line),1)
      batchSelection.value=batchSelection.value.filter(item=>item!==key)
      for (const batch of targetPo.deliveries || []) if (batch.allocations) delete batch.allocations[key]
      touch()
    },
  })
}
/** 保存订单草稿及 PO 明细，并保留服务端返回的修订号。 / Save the order draft and PO lines while retaining the returned server revision. */
async function save() {
  if ((form.value?.pos || []).some((item:any)=>item.lines.some((line:any)=>
    !Number.isInteger(line.quantity) || line.quantity<1 || line.quantity>10000000))) {
    throw new Error('请在规格明细中填写订购数量后再保存')
  }
  const current=active.value
  hydrate(await call('post','',form.value))
  savedDraftId=form.value.id
  active.value=current
  message.success('草稿已保存')
}
/** 草稿按钮和键盘入口共用防重复检查；其他查询保留原来的并发与过期请求处理。 */
function saveDraft() {
  if (busy.value || readonly.value) return
  if (!flushInlineMatrix()) return
  return run(save)
}
/** 当前 PO 录完后进入下一个 PO；最后一个 PO 才执行草稿保存。 */
async function nextOrderEntryGroup() {
  if (!flushInlineMatrix()) return
  const next = Number(active.value) + 1
  if (next < (form.value?.pos?.length || 0)) {
    active.value = String(next)
    await nextTick()
    await focusFirstFormEntry(orderEntryForm.value?.$el?.querySelector('.order-po-fields'))
  } else await saveDraft()
}
/** 试算订单物料需求并区分按物料汇总和款式色码明细。 / Preview material demand in material-summary and style-specification detail views. */
function preview() {
  if (!flushInlineMatrix()) return
  return run(async()=>{
    if (!readonly.value && (dirty.value || !form.value.id)) await save()
    plans.value=await call('get','/'+form.value.id+'/demand')
  })
}
/** 在订单审核后、BOM 就绪时重新计算需求快照。 / Recalculate the demand snapshot after approval once the BOM is available. */
function calculateApprovedDemand(recalculate=false) {
  return run(async()=>{
    const wasSaved=demandSaved.value
    const result=await call('post','/'+form.value.id+'/demand/calculate',{revision:form.value.revision,recalculate})
    if (result.saved) {
      const current=active.value
      hydrate(result.order)
      active.value=current
      message.success(recalculate ? '重新算料完成，原快照已保留' : '用料计算完成并保存快照')
    } else {
      if (!wasSaved) { plans.value=result.plans || []; demandSaved.value=false }
      const issues=(result.plans || []).filter((item:any)=>item.issue || item.gaps?.length).map((item:any)=>`PO ${item.po}：${item.issue || item.gaps.join('；')}`)
      Modal.warning({title:'用料尚不完整',content:(issues.slice(0,5).join('；') || '请先完善 BOM') + (wasSaved ? '。原用料快照未改变。' : '')})
    }
  })
}
/** 向服务端请求试算或正式重算，并展示版本差异。 / Request a preview or persisted recalculation and display version changes. */
function requestDemandCalculation(recalculate:boolean) {
  if (!recalculate) return calculateApprovedDemand(false)
  Modal.confirm({title:'确认重新算料？',content:'将使用当前已审核 BOM 重新计算；完整后保存新快照并保留原快照。有关联需求计划时需先处理计划。',okText:'重新算料',cancelText:'取消',onOk:()=>calculateApprovedDemand(true)})
}
/** 从订单列表发起算料并回到当前订单上下文。 / Start demand calculation from the order list and retain the order context. */
async function calculateFromList(row:any) {
  await open(row)
  if (!form.value || String(form.value.id)!==String(row.id)) return
  await nextTick()
  goToOrderSection('plan')
  requestDemandCalculation(demandSaved.value)
}
// 草稿显示最新继承值，已提交订单按物料计划快照展示。
function materialSupply(plan:any, detail:any) {
  if (readonly.value) return detail.supply
  const owner = form.value.pos.find((p:any)=>p.lines.some((line:any)=>line.key===plan.lineKey))
  const mode = owner?.supply || form.value.supply
  return mode==='mixed' ? 'mixed' : form.value.sources?.[detail.sourceKey] || mode || detail.supply
}
/** 识别订单是否同时采用客供与自采供料安排。 / Detect whether the order combines customer-supplied and self-purchased materials. */
function mixedSupply(plan:any) {
  const owner = form.value.pos.find((p:any)=>p.lines.some((line:any)=>line.key===plan.lineKey))
  return (owner?.supply || form.value.supply)==='mixed'
}
/** 覆盖单项物料的供料方式并标记需求计划需重新计算。 / Override sourcing for one material and mark demand for recalculation. */
function changeMaterialSupply(key:string, value:string) {
  const sources = (form.value.sources ||= {})
  if (value) sources[key]=value
  else delete sources[key]
  touch()
}
/** 执行订单提交、审核或取消等状态流转并同步审批结果。 / Perform order submit, review or cancellation transitions and synchronize approval state. */
function transition(action:string) {
  if (!flushInlineMatrix()) return
  return run(async()=>{
    if (action==='submit' && (dirty.value || !form.value.id)) await save()
    hydrate(await call('post','/'+form.value.id+'/transition',{revision:form.value.revision,action,reason:reason.value}))
    reason.value=''
    message.success('订单状态已更新')
  })
}
/** 按状态执行反审核或反提交，并保护已派生的后续单据。 / Reverse approval or submission only when downstream documents permit it. */
function reverseOrder() {
  Modal.confirm({
    title: '确认反提交？',
    content: '订单将返回草稿，提交时生成的物料计划快照将清除，再次提交时重新计算。',
    okText: '确认反提交', cancelText:'取消',
    onOk: () => transition('unsubmit'),
  })
}
/** 提交客户订单反审核申请；审批通过前订单仍保持已审核。 / Submit an order-reversal request and keep the order approved until approval completes. */
async function requestReverseApproval() {
  if(!form.value?.id || busy.value)return
  const reason=reverseApprovalReason.value.trim()
  if(!reason){message.warning('请填写反审核原因');return}
  busy.value=true
  try {
    const result:any=await api.post(`${base}/${form.value.id}/reverse-approval`,{revision:form.value.revision,reason})
    if(result.code!==200)throw new Error(result.msg||'发起反审核审批失败')
    hydrate(result.data)
    reverseApprovalOpen.value=false
    reverseApprovalReason.value=''
    message.success('反审核申请已提交；审批通过前订单仍保持已审核')
  } catch(error:any) { message.error(error?.response?.data?.msg||error.message||'发起反审核审批失败') }
  finally { busy.value=false }
}
/** 关闭订单编辑器前确认是否丢弃未保存变更。 / Confirm before discarding unsaved changes when closing the order editor. */
function close() {
  if (!flushInlineMatrix()) return
  if (dirty.value && !window.confirm('离开后，本次未保存的修改将丢失。确定返回？')) return
  const savedId= savedDraftId===form.value?.id ? savedDraftId : undefined
  savedDraftId=undefined
  ++openRequest
  createEntrySession.value=false
  form.value=undefined
  void clearOrderLink()
  return run(async()=>{
    await load()
    void listTable.value?.highlightSavedRow?.(savedId)
  })
}
</script>

<template>
  <StandardListLayout v-if="!form">
    <template #filters>
      <label class="zy-filter-field"><span>关键词</span><a-input v-model:value="keyword" allow-clear placeholder="订单号、客户、PO 或款号" @press-enter="queryList()" /></label>
      <label class="zy-filter-field"><span>订单状态</span><a-select v-model:value="status" allow-clear style="width:130px" :options="Object.entries(statuses).map(([value,label])=>({value,label}))" /></label>
      <label class="zy-filter-field"><span>品牌</span><a-select v-model:value="brandFilter" allow-clear show-search option-filter-prop="label"
        :options="brandOptions.map(item => ({ value: item.value, label: item.label + (item.status === '1' ? '（已停用）' : '') }))"
        placeholder="全部品牌" style="width:160px" @change="queryList" /></label>
    </template>
    <FoundationTable ref="listTable" page-toolbar storage-key="customer_order_list" :server-total="listTotal" :server-page="listPage" :server-page-size="listPageSize" @page-change="changeListPage" :columns="columns" :rows="rows" :loading="busy" :action-width="230">
      <template #actions>
        <a-button v-if="permissions('add')" type="primary" @click="open()">新增订单</a-button>
        <a-button type="primary" @click="queryList()">查询</a-button>
        <a-button @click="keyword=''; status=undefined; brandFilter=undefined; queryList()">重置</a-button>
      </template>
      <template #cell="{column,row}">
        <a-tag v-if="column.key==='status'" :color="row.status==='approved'?'green':row.status==='submitted'?'gold':'default'">{{ statuses[row.status] }}</a-tag>
        <a-tag v-else-if="column.key==='demandState'" :color="row.demandState==='ready'?'green':row.demandState==='outdated'?'orange':row.demandState==='unavailable'?'red':'default'">{{ ({unplanned:'未算料',ready:'已算料',outdated:'BOM 已更新',unavailable:'BOM 不可用',unknown:'待核对'} as Record<string,string>)[row.demandState] || '待核对' }}</a-tag>
        <a-popover v-else-if="column.key==='poNames'" title="客户 PO 明细" :trigger="['hover', 'focus', 'click']">
          <template #content>
            <div class="order-associated-detail order-po-detail">
              <section v-for="(po,index) in row.poDetails || []" :key="po.number || index" class="order-po-card">
                <div class="order-associated-section-title"><strong>PO {{ po.number || Number(index)+1 }}</strong><span>{{ po.lines?.length || 0 }} 个下单规格</span></div>
                <div class="order-associated-po-facts">
                  <div><span>PO 日期</span><strong>{{ po.date || '未填写' }}</strong></div>
                  <div><span>默认交期</span><strong>{{ po.due || '未填写' }}</strong></div>
                  <div><span>计划下线</span><strong>{{ po.offlineDate || '未填写' }}</strong></div>
                  <div><span>供料安排</span><strong>{{ ({customer:'客供',purchase:'自采',mixed:'客供＋自采'} as Record<string,string>)[po.supply || row.supply] || '未设置' }}<small>{{ poSupplySource(po) }}</small></strong></div>
                  <div v-if="po.destination"><span>交货地点</span><strong>{{ po.destination }}</strong></div>
                </div>
                <div v-if="po.styleSummaries?.length" class="order-associated-po-summary">
                  <div class="order-associated-po-summary-heading">本 PO 款式汇总</div>
                  <div v-for="style in po.styleSummaries" :key="style.key" class="order-associated-po-summary-row">
                    <div><span v-if="associatedStyleParts(style.name).code" class="order-associated-code">{{ associatedStyleParts(style.name).code }}</span><strong>{{ associatedStyleParts(style.name).name }}</strong><small>{{ productionModeLabel(style.productionMode) }} · {{ style.specCount }} 个规格</small></div>
                    <div><strong>{{ style.quantity }} {{ style.unit }}</strong><small v-if="canViewPrice && style.amount != null">加工金额 {{ style.amount }}</small></div>
                  </div>
                </div>
                <span v-else class="order-associated-meta">尚未添加款式规格</span>
                <div v-if="po.remark" class="order-associated-meta">PO 备注：{{ po.remark }}</div>
              </section>
              <a-empty v-if="!row.poDetails?.length" description="暂无客户 PO" />
            </div>
          </template>
          <button type="button" class="order-associated-trigger">{{ row.poSummary }}</button>
        </a-popover>
        <OrderStyleDetailsPopover v-else-if="column.key==='styles'" :summary="row.styleSummary" :styles="row.styleDetails as ReturnType<typeof orderStyleDetails>">
          <template #default="{style}">
            <div v-for="(po,index) in style.poGroups" :key="po.number || index" class="order-associated-style-po">
              <div class="order-associated-style-po-title"><strong>PO {{ po.number || Number(index)+1 }}</strong><span class="order-associated-po-total"><b>本款合计 {{ po.quantity }} {{ po.unit }}</b><small>{{ po.lines.length }} 个规格<template v-if="canViewPrice && po.amount != null"> · 加工金额 {{ po.amount }}</template></small></span></div>
              <div v-for="(line,lineIndex) in po.lines" :key="line.key || lineIndex" class="order-associated-lines order-style-lines">
                <div class="order-associated-line-main">
                  <div class="order-associated-line-title"><strong>{{ line.specification }}</strong><small v-if="line.setSpecId">套装规格</small></div>
                  <div class="order-associated-line-quantity"><strong>{{ line.quantity }} {{ orderUnit(line) }}</strong><small v-if="canViewPrice && line.unitPrice != null">{{ orderLinePriceSummary(line) }}</small></div>
                </div>
                <div v-if="line.setSpecId && line.configuration?.length" class="order-associated-children">
                  <span v-for="(child,childIndex) in line.configuration" :key="child.childId || childIndex">{{ childSpecLabel(child) }}</span>
                </div>
              </div>
            </div>
          </template>
        </OrderStyleDetailsPopover>
        <a-popover v-else-if="column.key==='supplySummary'" title="供料安排" :trigger="['hover', 'focus', 'click']"><template #content><div class="order-associated-detail order-supply-detail"><div class="order-associated-supply order-associated-supply-default"><strong>订单默认</strong><span>{{ row.supplySummary }}</span></div><div v-for="(po,index) in row.pos || []" :key="po.number || index" class="order-associated-supply"><strong>PO {{ po.number || Number(index)+1 }}</strong><span>{{ ({customer:'客供',purchase:'自采',mixed:'客供＋自采'} as Record<string,string>)[po.supply || row.supply] || '未设置' }}<small>{{ po.supply ? '单独设置' : '跟随订单默认' }}</small></span></div></div></template><button type="button" class="order-associated-trigger">{{ row.supplySummary }}</button></a-popover>
        <span v-else :title="String(row[column.key] ?? '')">{{ row[column.key] ?? '—' }}</span>
      </template>
      <template #action="{row}"><a-space :size="4"><a-button v-if="row.status==='approved' && can('order:order-adjustment:list') && can('order:order-adjustment:add')" type="link" size="small" @click="router.push({name:'OrderAdjustmentManage',query:{sourceType:'CUSTOMER_ORDER',sourceId:String(row.id)}})">调整</a-button><a-button type="link" size="small" @click="open(row)">{{ row.status==='draft' && permissions('edit') ? '编辑' : '查看' }}</a-button><a-button v-if="row.status==='approved' && permissions('edit')" type="link" size="small" @click="calculateFromList(row)">{{ row.demandState==='unplanned' ? '算料' : '重新算料' }}</a-button></a-space></template>
    </FoundationTable>
  </StandardListLayout>
  <section v-else class="order-editor" :class="{ 'is-readonly': readonly }">
    <header class="order-bar">
      <a-space wrap><span class="order-bar-label">客户订单</span><strong class="order-number">{{ form.id ? form.orderNo : '新增客户订单' }}</strong><a-tag :color="form.status==='approved' ? 'success' : form.status==='draft' ? 'orange' : 'processing'">{{ statuses[form.status] }}</a-tag><a-tag v-if="form.reverseApprovalPending" color="processing">反审核审批中</a-tag><router-link v-if="form.reverseApprovalPending && form.reverseApprovalInstanceId" :to="{name:'ApprovalInitiated',query:{instanceId:form.reverseApprovalInstanceId}}">查看反审核进度</router-link></a-space>
    </header>
    <div class="order-editor-layout">
    <EditorSectionNav eyebrow="客户订单" :title="form.id ? '维护订单' : '创建客户订单'" description="按订单、PO 和款式规格依次完善资料。" :sections="orderSections" :active="orderSection" @select="goToOrderSection" />
    <main class="order-body" @input="touch">
      <a-form ref="orderEntryForm" layout="vertical" :disabled="readonly" v-business-form-keyboard="{ enabled: createEntrySession && !readonly && !busy, submit: saveDraft, onEnd: nextOrderEntryGroup }">
        <StandardFormKeyboardHint v-if="createEntrySession && !readonly && !busy" action="保存草稿" />
        <section class="order-card order-basic-card">
        <div id="order-section-basic" class="order-section order-section-title"><strong>订单信息</strong><span>填写客户、责任人员及订单默认安排</span></div>
        <div class="order-fields order-header-fields">
          <a-form-item label="订单号"><a-input v-model:value="form.orderNo" /></a-form-item>
          <a-form-item label="客户" required><a-select v-model:value="form.customerId" :options="options.customers" show-search option-filter-prop="label" @change="touch" /></a-form-item>
          <a-form-item label="归属公司" required><a-select v-model:value="form.companyId" :options="options.companies" :disabled="readonly || !!form.id" @change="touch" /></a-form-item>
          <a-form-item label="客户订单日期" required><DatePicker v-model:value="form.date" value-format="YYYY-MM-DD" @change="touch" /></a-form-item>
          <a-form-item label="业务员" required><a-select v-model:value="form.salesId" :options="options.salesPeople" show-search option-filter-prop="label" placeholder="选择已设置业务员职责的人员" @change="touch" /></a-form-item>
          <a-form-item label="跟单员"><a-select v-model:value="form.followerId" :options="options.followers" show-search option-filter-prop="label" allow-clear placeholder="选择已设置跟单员职责的人员" @change="touch" /></a-form-item>
          <a-form-item label="合同号 / 客户参考号"><a-input v-model:value="form.reference" /></a-form-item>
          <div class="order-address-row"><a-form-item label="默认目的地地区" class="order-address-region"><OrderDestinationRegion v-model="form.destinationRegion" :countries="destinationCountries" :disabled="readonly" horizontal @update:model-value="touch" /></a-form-item><a-form-item label="默认详细地址"><a-input v-model:value="form.destination" @change="touch" /></a-form-item></div>
          <a-form-item label="订单默认供料"><a-select v-model:value="form.supply" :options="orderSupplyOptions" placeholder="沿用原规格设置" @change="touch" /></a-form-item>
          <a-form-item label="订单备注" class="order-remark"><a-input v-model:value="form.remark" placeholder="填写订单备注" /></a-form-item>
        </div>
        <!-- 审核、退回等操作的最近意见随订单信息显示，供经办人核对单据状态。 -->
        <a-alert v-if="form.reviewNote" type="info" message="最近处理意见" :description="form.reviewNote" />
        </section>
        <section class="order-card order-po-card">
        <a-alert v-if="form.approvedScheduleLocked" type="info" show-icon message="已审核交期及 PO、交付批次范围受保护；改期请使用订单调整单，数量仍可修改。" />
        <div id="order-section-po" class="order-section">
          <div class="order-section-heading"><strong>客户 PO</strong><span>{{ form.pos.length }} 个 PO</span></div>
          <a-space v-if="!readonly && !form.approvedScheduleLocked">
            <a-button v-if="po" @click="removePo">移除当前 PO</a-button>
            <a-button @click="addPo">新增 PO</a-button>
          </a-space>
        </div>
        <a-tabs v-model:active-key="active" type="card" class="order-po-tabs">
          <a-tab-pane v-for="(p,i) in form.pos" :key="String(i)">
            <template #tab><span class="order-po-tab" :title="p.number || '未填写 PO 号'"><span class="order-po-tab-prefix">PO</span><span class="order-po-tab-number">{{ p.number || '未填写 ' + (Number(i)+1) }}</span></span></template>
          </a-tab-pane>
        </a-tabs>
        <template v-if="po">
          <div class="order-fields order-po-fields">
            <a-form-item label="客户 PO 号" required><a-input v-model:value="po.number" :disabled="readonly || form.approvedScheduleLocked" /></a-form-item>
            <a-form-item label="PO 日期"><DatePicker v-model:value="po.date" value-format="YYYY-MM-DD" @change="touch" /></a-form-item>
            <!-- 有分批的 PO 仍用默认交期算料，反审核后须通过调整单改期。 -->
            <a-form-item label="默认交期"><DatePicker v-model:value="po.due" value-format="YYYY-MM-DD" :disabled="readonly || form.approvedScheduleLocked" @change="()=>changeDue(po,po.due)" /></a-form-item>
            <div class="order-address-row">
            <a-form-item label="PO 目的地地区" class="order-address-region"><OrderDestinationRegion :model-value="po.destinationRegion?.countryCode ? po.destinationRegion : form.destinationRegion" :countries="destinationCountries" :disabled="readonly" horizontal @update:model-value="(value:any)=>{ po.destinationRegion=value; touch() }" /></a-form-item>
            <a-form-item label="详细地址"><a-input :value="po.destination ?? form.destination ?? ''" allow-clear placeholder="填写详细地址" @update:value="(value:string)=>{ po.destination=value; touch() }" /></a-form-item>
            </div>
            <a-form-item label="默认下线日期"><DatePicker v-model:value="po.offlineDate" value-format="YYYY-MM-DD" @change="()=>{ po._autoOfflineDate=undefined; touch() }" /><small class="order-field-hint">按交期提前 {{ options.offlineLeadDays ?? 0 }} 天建议，可修改</small></a-form-item>
            <a-form-item label="PO 供料安排"><a-select :value="po.supply || form.supply || undefined" allow-clear :options="orderSupplyOptions" placeholder="请选择供料安排" @change="(value:any)=>{ po.supply=typeof value === 'string' ? value : undefined; touch() }" /><small v-if="!po.supply && form.supply" class="order-field-hint">跟随订单默认供料</small><a v-else-if="po.supply && !readonly" class="order-field-hint" @click="po.supply=undefined; touch()">恢复跟随订单</a></a-form-item>
            <a-form-item label="PO 备注"><a-input v-model:value="po.remark" /></a-form-item>
          </div>
        </template>
        <template v-if="po">
          <section class="order-po-subsection order-style-card">
          <div id="order-section-styles" class="order-section"><div class="order-section-heading"><strong>款式与规格</strong><span>PO {{ po.number || '未填写' }} · {{ po.lines.length }} 个规格</span></div><a-button v-if="!readonly" type="primary" data-form-entry @click="pick">选择款式与规格</a-button></div>
          <OrderSpecificationToolbar :key="active" scope="当前 PO " quantity-label="订购数量" :summary="poQuantitySummary"
            :style-count="poStyleCount" :line-count="po.lines.length" :colors="dimensionOptions('colorId')" :sizes="dimensionOptions('sizeId')"
            :visible-keys="filteredLines.map((line:any)=>line.key)" :readonly="readonly" v-model:selection="batchSelection"
            v-model:color="lineColorFilter" v-model:size="lineSizeFilter" @apply="applyBatchQuantity">
            <a-input-number v-if="canEditPrice" v-model:value="batchUnitPrice" string-mode :min="0" :max="99999999.99" :precision="2" placeholder="加工单价" />
            <a-button v-if="canEditPrice" :disabled="!selectedLines.length" @click="applyBatchPrice">设置单价</a-button>
          </OrderSpecificationToolbar>
          <OrderStyleGroups v-if="displayedGroups.length" :groups="displayedGroups" v-model:collapsed="collapsedStyleGroups" v-model:tabs="styleTabs">
            <template #matrix="{ group }">
                  <div class="order-inline-matrix">
                    <a-alert v-if="inlineHasDuplicates(group)" type="warning" show-icon message="此款存在重复规格，请在规格明细中核对；矩阵已锁定。" />
                    <a-alert v-if="inlineUnmatched(group) && inlinePairs(group).length" type="warning" show-icon :message="`${inlineUnmatched(group)} 个历史规格不在当前档案中，请在规格明细中查看。`" />
                    <template v-if="inlineVisiblePairs(group).length">
                      <p v-if="lineColorFilter || lineSizeFilter" class="matrix-filter-hint">矩阵及其小计只包含当前筛选范围；款式和 PO 汇总仍统计全部规格。</p>
                      <SpecificationQuantityMatrix :key="group.key+'-'+inlineRevision" :rows="inlineAxis(group,'row')" :columns="inlineAxis(group,'column')" :cells="inlineVisiblePairs(group).map(pair=>({key:String(pair.value),row:pair.row,column:pair.column}))" :values="inlineValues(group)" :disabled="readonly || inlineHasDuplicates(group)" commit-on-blur :unit="orderUnit(group.lines[0])" :row-title="group.lines[0].productionMode==='single' ? '颜色' : '套装配色'" :column-title="group.lines[0].productionMode==='single' ? '尺码' : '套装尺码'" @change="(key,value)=>changeInlineQuantity(group,key,value)" @focus="key=>inlineFocus[group.key]=key" />
                      <div v-if="group.lines[0].productionMode!=='single' && inlineSetDetail(group).pair" class="matrix-set-detail">
                        <strong>{{ inlineSetDetail(group).pair?.label }} · {{ inlineSetDetail(group).quantity }} 套</strong>
                        <span v-if="inlineSetDetail(group).missingSnapshot">此历史规格缺少订单配套快照，请先核对订单。</span>
                        <span v-else-if="inlineSetDetail(group).changed">档案配套已变化；标题来自当前档案，订单仍按下方原配套记录。</span>
                        <div v-for="child in inlineSetDetail(group).configuration" :key="child.childId">{{ childSpecLabel(child) }}<template v-if="child.quantity"> · 共 {{ Number(inlineSetDetail(group).quantity) * Number(child.quantity) }} 件</template></div>
                        <small>已保存规格显示本订单配套；新规格按当前套装档案带入。</small>
                      </div>
                    </template>
                    <a-alert v-else type="info" show-icon :message="inlineErrors[String(group.lines[0].styleId)] || (inlinePairs(group).length ? '当前筛选下没有可用的矩阵规格，请在规格明细中查看。' : '当前款式规格不可用，请在规格明细中查看。')" />
                  </div>
            </template>
            <template #detail="{ group }">
              <div class="order-table"><table><thead><tr><th v-if="!readonly" class="line-check">选择</th><th v-if="group.brands.length>1">品牌</th><th>颜色尺码 / 套装配套</th><th>订购数量</th><th v-if="canViewPrice">加工单价</th><th v-if="canViewPrice">加工金额</th><th v-if="!readonly">操作</th></tr></thead>
              <tbody><tr v-for="{ line } in group.visible" :key="line.key">
                <td v-if="!readonly" class="line-check"><a-checkbox :checked="batchSelection.includes(line.key)" :aria-label="'选择' + line.styleName + ' ' + spec(line)" @change="(e:any)=>selectLine(line.key,e.target.checked)" /></td>
                <td v-if="group.brands.length>1" class="order-brand-cell">
                  <span>{{ line.brandName || legacyStyleBrand(line) || '未指定' }}</span>
                  <small v-if="legacyStyleBrand(line)" class="order-brand-source">
                    款式当前品牌
                  </small>
                </td>
                <td>
                  <ul v-if="line.setSpecId && line.configuration?.length" class="set-child-list">
                    <li v-for="child in line.configuration" :key="child.childId">{{ childSpecLabel(child) }}</li>
                  </ul>
                  <template v-else>{{ spec(line) }}</template>
                </td>
                <td><a-input-number :value="line.quantity" :min="1" :max="10000000" :precision="0" placeholder="待填写" :aria-label="spec(line)+' 订购数量'" @change="value=>setLineQuantity(line,value as number|null)" /> {{ line.productionMode==='single'?'件':'套' }}</td>
                <td v-if="canViewPrice"><a-input-number v-model:value="line.unitPrice" :disabled="!canEditPrice" string-mode :min="0" :max="99999999.99" :precision="2" placeholder="待填写" @change="touch" /> / {{ line.productionMode==='single'?'件':'套' }}</td>
                <td v-if="canViewPrice">{{ amountCents(line) === null ? '待填写单价' : formatCents(amountCents(line)!) }}</td>
                <td v-if="!readonly"><a-button type="link" danger @click="removeLine(line.key)">移除</a-button></td>
              </tr></tbody></table></div>
            </template>
          </OrderStyleGroups>
          <a-empty v-else :description="po.lines.length ? '当前筛选条件下没有规格' : '请选择款式与规格，再填写订购数量'" />
          </section>
          <section class="order-po-subsection order-delivery-card">
          <div id="order-section-delivery" class="order-section"><div class="order-section-heading"><strong>交付批次</strong><span>PO {{ po.number || '未填写' }}</span></div><a-button v-if="!readonly && !form.approvedScheduleLocked" @click="po.deliveries.push({date:po.due,destination:po.destination || form.destination,destinationRegion:copyDestinationRegion(po.destinationRegion?.countryCode ? po.destinationRegion : form.destinationRegion),allocations:{}});touch()">新增交付批次</a-button></div>
          <p v-if="!po.deliveries.length">当前 PO 按默认交期一次交付。需要分批时，添加批次并分别分配各规格数量。</p>
          <div v-for="(batch,i) in po.deliveries" :key="i" class="order-batch">
            <a-space wrap><strong>批次 {{ Number(i)+1 }}</strong><DatePicker v-model:value="batch.date" placeholder="交付日期" value-format="YYYY-MM-DD" :disabled="readonly || form.approvedScheduleLocked" @change="touch" />
              <a-button v-if="!readonly && !form.approvedScheduleLocked" type="link" danger @click="po.deliveries.splice(i,1);touch()">移除批次</a-button></a-space>
            <div class="order-address-row order-batch-address">
              <a-form-item label="批次目的地地区" class="order-address-region"><OrderDestinationRegion v-model="batch.destinationRegion" :countries="destinationCountries" :disabled="readonly" horizontal @update:model-value="touch" /></a-form-item>
              <a-form-item label="批次详细地址"><a-input v-model:value="batch.destination" placeholder="填写详细地址" @change="touch" /></a-form-item>
            </div>
            <div class="order-table delivery-table"><table>
              <thead><tr><th>款号 / 款名</th><th>颜色尺码 / 套装配码</th><th>订购数量</th><th>本批交付</th><th>累计已分配</th><th>未分配</th></tr></thead>
              <tbody><tr v-for="line in po.lines" :key="line.key">
                <td><div class="delivery-style"><strong>{{ deliveryStyle(line).code }}</strong><span>{{ deliveryStyle(line).name }}</span></div></td>
                <td><div class="delivery-spec"><span>{{ orderLineSpecification(line) }}</span>
                  <a-popover v-if="line.setSpecId && line.configuration?.length" title="套装子款配套" :trigger="['hover','focus','click']"><template #content><ul class="set-child-list"><li v-for="child in line.configuration" :key="child.childId">{{ childSpecLabel(child) }}</li></ul></template><a-button type="link" size="small">查看配套</a-button></a-popover>
                </div></td>
                <td>{{ line.quantity }} {{ orderUnit(line) }}</td>
                <td><a-input-number v-model:value="batch.allocations[line.key]" :disabled="readonly || !line.quantity" :min="0" :max="line.quantity ?? undefined" :precision="0" :aria-label="`批次 ${Number(i)+1} ${deliveryStyle(line).code} ${orderLineSpecification(line)}交付数量`" placeholder="填写数量" @change="touch" /> {{ orderUnit(line) }}</td>
                <td>{{ deliveryAllocated(line) }} {{ orderUnit(line) }}</td>
                <td :class="{ 'delivery-overallocated': deliveryRemaining(line)<0 }">{{ deliveryRemaining(line)<0 ? '超分配 ' + Math.abs(deliveryRemaining(line)) : deliveryRemaining(line) }} {{ orderUnit(line) }}</td>
              </tr></tbody>
            </table></div>
          </div>
          </section>
        </template>
        </section>
      </a-form>
      <div v-if="canViewPrice" class="order-amount">整单加工金额：<strong>{{ orderAmount.count ? orderAmount.value : '—' }}</strong><span v-if="orderAmount.missing">（{{ orderAmount.missing }} 项未填写单价，金额暂不完整）</span></div>
      <section class="order-card order-plan-card">
      <div id="order-section-plan" class="order-section"><strong>订单用料试算</strong><a-space wrap><label v-if="plans.length" class="demand-po-filter"><span>客户 PO</span><a-select v-model:value="demandPoFilter" allow-clear show-search option-filter-prop="label" placeholder="全部 PO" :options="demandPoOptions" /></label><a-radio-group v-if="plans.length" v-model:value="demandView" button-style="solid" size="small"><a-radio-button value="summary">按物料汇总</a-radio-button><a-radio-button value="detail">按款式规格明细</a-radio-button></a-radio-group><a-button v-if="!readonly" :loading="busy" @click="preview">保存并试算用料</a-button><a-button v-if="form.status==='approved' && permissions('edit')" type="primary" :loading="busy" @click="requestDemandCalculation(demandSaved)">{{ demandSaved ? '重新算料' : '算料并保存快照' }}</a-button></a-space></div>
      <a-alert type="info" show-icon message="本区用于按 BOM 试算订单用料，不在这里提交物料需求计划。订单审核后系统会生成需求计划草稿；计划数量调整和提交流程请到“物料需求计划”中办理。" />
      <a-alert v-if="['submitted','approved'].includes(form.status) && !demandSaved" type="info" show-icon message="订单可以先审核；BOM 完成后，在已审核订单中进行算料。用料完整后才会保存快照。" />
      <a-alert v-if="dirty && plans.length && !readonly" type="warning" show-icon message="订单有未保存的修改，当前用料结果可能不是最新数据，请重新保存并试算。" />
      <a-alert v-if="!readonly && form.pos.some((p:any)=>(p.supply || form.supply)==='mixed')"
        type="info" show-icon message="客供＋自采：物料允许按客供或自采入库，实际来源在收货时选择。" />
      <OrderMaterialResults v-if="plans.length" :plans="filteredPlans" :view="demandView"
        :scope-label="`当前范围：${demandPoFilter ? 'PO '+demandPoFilter : '全部 PO'}`"
        :label="planLabel" :supply-for="materialSupply">
        <template #supply="{plan,detail}">
          <a-select :value="materialSupply(plan,detail)" allow-clear :disabled="readonly || mixedSupply(plan)" :options="supplyOptions"
            style="width:140px" @change="(value:any)=>changeMaterialSupply(detail.sourceKey,value)" />
        </template>
      </OrderMaterialResults>
      </section>
      <a-space v-if="(!form.workflowManaged && form.status==='submitted' && permissions('review')) || (!form.workflowManaged && form.id && ['draft','submitted'].includes(form.status) && permissions('cancel'))">
        <a-input v-model:value="reason" placeholder="退回或取消原因" />
        <a-button v-if="!form.workflowManaged && form.status==='submitted' && permissions('review')" :disabled="!reason.trim() || busy" @click="transition('return')">退回修改</a-button>
        <a-button v-if="!form.workflowManaged && form.id && ['draft','submitted'].includes(form.status) && permissions('cancel')" danger :disabled="!reason.trim() || busy" @click="transition('cancel')">取消订单</a-button>
      </a-space>
    </main>
    </div>
    <!-- 操作栏独立于单据正文滚动；保留不同状态及权限下的原有动作。 -->
    <footer class="order-footer" aria-label="客户订单操作">
      <a-space wrap>
        <a-button :disabled="busy" @click="close">返回列表</a-button>
        <OrderProcessAction :lines="processLines" :busy="busy" />
        <a-button v-if="form.id && readonly && can('system:print-template:list')" :disabled="busy"
          @click="router.push({name:'PrintPdfmeComparison',query:{orderId:String(form.id)}})">打印</a-button>
        <a-button v-if="!readonly" :loading="busy" @click="saveDraft">保存草稿</a-button>
        <router-link v-if="form.workflowManaged && form.status==='submitted'" :to="{name:'ApprovalWaiting'}">查看审批待办</router-link>
        <a-button v-if="options.approvalConfigured && form.status==='draft' && permissions('submit') && (form.id || permissions('add')) && (!dirty || !form.id || permissions('edit'))" type="primary" :loading="busy" @click="transition('submit')">提交审核</a-button>
        <a-button v-if="form.id && !form.workflowManaged && (form.status==='submitted' || (form.status==='draft' && !options.approvalConfigured && !dirty)) && permissions('review')" type="primary" :loading="busy" @click="transition('approve')">审核通过</a-button>
        <a-button v-if="!form.workflowManaged && form.status==='submitted' && permissions('submit')" :loading="busy" @click="reverseOrder()">反提交</a-button>
        <a-button v-if="form.status==='approved' && permissions('unapprove') && !form.reverseApprovalPending" :loading="busy" @click="reverseApprovalReason='';reverseApprovalOpen=true">反审核</a-button>
      </a-space>
    </footer>
    <OrderStyleSpecificationPicker :open="stylePicker" :styles="options.styles || []" :categories="options.categories"
      :style-id="styleId" :rows="pickerRows" v-model:selected="pickedSpecs" :loading="pickerLoading"
      :context-label="`当前 PO：${po?.number || '未填写'}`" ok-text="加入当前 PO"
      @select-style="selectStyle" @confirm="addLines" @cancel="closePicker" />
    <OrderReverseApprovalDialog v-model:open="reverseApprovalOpen" v-model:reason="reverseApprovalReason" :busy="busy"
      title="申请客户订单反审核" message="反审核需经过独立审批流程"
      description="提交后订单保持已审核，审批通过后退回草稿，重新提交时会重新走客户订单审批。请先处理所有关联的物料需求计划。"
      @submit="requestReverseApproval" />
  </section>
</template>

<style scoped>
.order-brand-cell { min-width:130px }
.order-brand-source { display:block; margin-top:2px; color:#62728a; font-size:12px }
.order-associated-trigger { max-width:100%; padding:0; border:0; background:transparent; color:#1e5eff; cursor:pointer; font:inherit; text-align:left; white-space:nowrap; }
.order-associated-trigger:hover,.order-associated-trigger:focus-visible { color:#1648c5; text-decoration:underline; outline:none; }
:global(.ant-popover .order-associated-detail) { max-width:440px; max-height:360px; overflow:auto; }
:global(.ant-popover .order-associated-detail.order-po-detail) { width:min(560px, calc(100vw - 48px)); max-width:560px; max-height:440px; padding-right:4px; }
:global(.ant-popover .order-associated-detail section) { min-width:320px; padding:8px 0; border-bottom:1px solid #eef1f5; }
:global(.ant-popover .order-associated-detail section:first-child) { padding-top:0; }
:global(.ant-popover .order-associated-detail section:last-child) { border-bottom:0; padding-bottom:0; }
:global(.ant-popover .order-associated-meta) { margin-top:4px; color:#738198; font-size:12px; }
:global(.ant-popover .order-associated-section-title),:global(.ant-popover .order-associated-style-po-title) { display:flex; align-items:center; justify-content:space-between; gap:12px; }
:global(.ant-popover .order-associated-section-title > span),:global(.ant-popover .order-associated-style-po-title > span) { color:#738198; font-size:12px; }
:global(.ant-popover .order-associated-po-facts) { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:7px 16px; margin-top:8px; padding:9px 10px; background:#f7f9fc; border-radius:6px; }
:global(.ant-popover .order-associated-po-facts > div) { display:flex; justify-content:space-between; align-items:flex-start; gap:10px; min-width:0; font-size:12px; }
:global(.ant-popover .order-associated-po-facts > div > span) { color:#738198; white-space:nowrap; }
:global(.ant-popover .order-associated-po-facts > div > strong) { text-align:right; overflow-wrap:anywhere; }
:global(.ant-popover .order-associated-po-facts small) { display:block; color:#8290a5; font-weight:400; }
:global(.ant-popover .order-associated-po-summary) { margin-top:10px; }
:global(.ant-popover .order-associated-po-summary-heading) { margin-bottom:4px; color:#738198; font-size:12px; }
:global(.ant-popover .order-associated-po-summary-row) { display:flex; justify-content:space-between; gap:16px; padding:6px 2px; border-bottom:1px dashed #e9edf3; }
:global(.ant-popover .order-associated-po-summary-row:last-child) { border-bottom:0; }
:global(.ant-popover .order-associated-po-summary-row > div) { display:flex; flex-direction:column; gap:2px; min-width:0; }
:global(.ant-popover .order-associated-po-summary-row > div:last-child) { align-items:flex-end; text-align:right; flex:none; }
:global(.ant-popover .order-associated-po-summary-row small) { color:#8290a5; font-size:12px; }
:global(.ant-popover .order-associated-lines) { margin-top:8px; padding-left:10px; border-left:2px solid #dbe7ff; }
:global(.ant-popover .order-associated-line) { padding:6px 0; border-bottom:1px dashed #e9edf3; }
:global(.ant-popover .order-associated-line:last-child) { border-bottom:0; }
:global(.ant-popover .order-associated-line-main) { display:flex; justify-content:space-between; align-items:flex-start; gap:18px; }
:global(.ant-popover .order-associated-line-title) { display:flex; flex-direction:column; gap:2px; min-width:0; }
:global(.ant-popover .order-associated-line-title > span) { color:#596579; }
:global(.ant-popover .order-associated-line-title small),:global(.ant-popover .order-associated-line-quantity small),:global(.ant-popover .order-associated-children) { color:#8290a5; font-size:12px; }
:global(.ant-popover .order-associated-line-quantity) { display:flex; flex-direction:column; align-items:flex-end; flex:none; text-align:right; }
:global(.ant-popover .order-associated-children) { display:grid; gap:2px; margin:5px 0 0 8px; padding-left:8px; border-left:1px solid #e6eaf0; }
:global(.ant-popover .order-associated-style-po) { margin-top:8px; }
:global(.ant-popover .order-associated-style-po-title) { padding:5px 8px; background:#f7f9fc; border-radius:4px; }
:global(.ant-popover .order-associated-style-lines) { margin-top:0; }
/* 列表关联明细共用紧凑卡片层级；长款号、PO 和配套名称可换行，窄屏保留滚动空间。 */
:global(.ant-popover .order-associated-detail.order-po-detail) { width:min(520px, calc(100vw - 56px)); max-width:520px; max-height:min(440px, 65vh); padding:2px 4px 2px 0; }
:global(.ant-popover .order-associated-detail section) { min-width:0; padding:14px 0; }
:global(.ant-popover .order-associated-section-title) { align-items:flex-start; }
:global(.ant-popover .order-associated-section-title strong),:global(.ant-popover .order-associated-style-po-title strong) { min-width:0; overflow-wrap:anywhere; }
:global(.ant-popover .order-associated-section-title > span) { flex:none; padding:2px 8px; border-radius:10px; background:#edf3ff; color:#486da8; white-space:nowrap; }
:global(.ant-popover .order-associated-po-facts) { gap:10px 20px; margin-top:12px; padding:12px; background:#f5f8fc; border:1px solid #edf2f9; border-radius:6px; }
:global(.ant-popover .order-associated-po-facts > div) { font-size:13px; }
:global(.ant-popover .order-associated-po-summary) { margin-top:14px; }
:global(.ant-popover .order-associated-po-summary-heading) { margin-bottom:6px; color:#667892; font-weight:500; }
:global(.ant-popover .order-associated-po-summary-row) { padding:9px 10px; background:#fafbfd; border:1px solid #edf1f6; border-radius:6px; }
:global(.ant-popover .order-associated-po-summary-row + .order-associated-po-summary-row) { margin-top:6px; }
:global(.ant-popover .order-associated-po-summary-row:last-child) { border-bottom:1px solid #edf1f6; }
:global(.ant-popover .order-associated-po-summary-row > div:first-child) { gap:3px; overflow-wrap:anywhere; }
:global(.ant-popover .order-associated-code) { color:#456796; font-size:12px; font-weight:500; line-height:1.4; }
:global(.ant-popover .order-associated-style-po) { margin-top:12px; border:1px solid #edf1f6; border-radius:6px; overflow:hidden; }
:global(.ant-popover .order-associated-style-po-title) { align-items:flex-start; padding:8px 10px; border-radius:0; }
:global(.ant-popover .order-associated-style-po-title > span) { flex:none; text-align:right; }
:global(.ant-popover .order-associated-style-lines) { margin:0 10px; padding:9px 0; border-left:0; border-bottom:1px solid #f0f2f6; }
:global(.ant-popover .order-associated-style-lines:last-child) { border-bottom:0; }
:global(.ant-popover .order-associated-line-title),:global(.ant-popover .order-associated-children) { overflow-wrap:anywhere; }
:global(.ant-popover .order-associated-children) { margin-top:8px; padding:7px 9px; background:#f8faff; border-left:2px solid #dbe7ff; }
:global(.ant-popover .order-supply-detail) { width:min(340px, calc(100vw - 56px)); }
:global(.ant-popover .order-associated-supply) { display:flex; justify-content:space-between; align-items:flex-start; gap:16px; padding:9px 10px; border-bottom:1px solid #eef1f5; }
:global(.ant-popover .order-associated-supply:last-child) { border-bottom:0; }
:global(.ant-popover .order-associated-supply > strong) { min-width:0; overflow-wrap:anywhere; }
:global(.ant-popover .order-associated-supply > span) { flex:none; text-align:right; }
:global(.ant-popover .order-associated-supply small) { display:block; color:#8290a5; font-size:12px; }
:global(.ant-popover .order-associated-supply-default) { margin-bottom:4px; background:#f5f8fc; border:0; border-radius:6px; }
/* 每张卡片完整包住一个 PO 的资料和款式，滚动查看时不会与相邻 PO 混淆。 */
:global(.ant-popover .order-po-detail section.order-po-card),:global(.ant-popover .order-po-detail section.order-po-card:first-child),:global(.ant-popover .order-po-detail section.order-po-card:last-child) { padding:12px; border:1px solid #dce6f5; border-radius:8px; background:#f7faff; }
:global(.ant-popover .order-po-detail section.order-po-card + section.order-po-card) { margin-top:10px; }
:global(.ant-popover .order-po-card .order-associated-section-title strong) { color:#234b80; }
:global(.ant-popover .order-po-card .order-associated-po-facts) { margin-top:10px; background:#fff; border-color:#e6edf7; }
:global(.ant-popover .order-po-card .order-associated-po-summary) { margin-top:10px; }
:global(.ant-popover .order-po-card .order-associated-po-summary-heading) { color:#526c8e; }
:global(.ant-popover .order-po-card .order-associated-po-summary-row) { background:#fff; border-color:#e6edf7; }
/* 款式下的每个 PO 连同全部规格形成独立分组；长列表滚动时保留当前 PO 标题。 */
:global(.ant-popover .order-associated-style-po) { overflow:visible; border-color:#dce6f5; border-radius:8px; background:#fff; }
:global(.ant-popover .order-associated-style-po-title) { position:sticky; top:0; z-index:1; gap:10px; padding:9px 10px; background:#f0f5fc; border-bottom:1px solid #dce6f5; border-radius:7px 7px 0 0; }
:global(.ant-popover .order-associated-style-po-title > strong) { color:#234b80; }
:global(.ant-popover .order-associated-style-po-title > .order-associated-po-total) { flex:0 1 auto; min-width:0; color:#294c7c; }
:global(.ant-popover .order-associated-po-total b),:global(.ant-popover .order-associated-po-total small) { display:block; }
:global(.ant-popover .order-associated-po-total small) { color:#738198; font-size:12px; font-weight:400; }
:global(.ant-popover .order-associated-style-lines) { padding:10px 2px; }
:global(.ant-popover .order-associated-line-quantity > strong) { color:#234b80; }
</style>

<style scoped>
.order-editor { display:flex; flex-direction:column; height:100%; min-height:0; gap:0; background:#f3f6fb; }
.order-editor-layout { display:grid; grid-template-columns:190px minmax(0,1fr); flex:1; min-height:0; }
.order-bar,.order-section { display:flex; align-items:center; justify-content:space-between; gap:12px; flex-wrap:wrap; }
.order-bar { flex:none; padding:13px 20px; background:#fff; border-bottom:1px solid #e3eaf4; }
.order-bar-label { color:#6e7f98; font-size:13px; }
.order-number { color:#1d3559; font-size:16px; }
.order-footer { flex:none; display:flex; justify-content:flex-end; padding:10px 16px; background:#fff; border-top:1px solid #e5e7eb; }
.order-body { flex:1; min-width:0; min-height:0; overflow:auto; padding:18px 20px 28px; scroll-padding-top:18px; }
.order-card { min-width:0; margin-bottom:14px; padding:18px 20px 8px; background:#fff; border:1px solid #e1e9f3; border-radius:8px; }
.order-card > .order-section { margin:0 0 16px; padding:0 0 12px; border-top:0; border-bottom:1px solid #edf1f6; }
.order-card > .order-section strong { position:relative; padding-left:11px; font-size:15px; }
.order-card > .order-section strong::before { content:''; position:absolute; left:0; top:2px; bottom:2px; width:3px; border-radius:3px; background:#2864ed; }
.order-card > p { color:#62738c; line-height:1.6; }
.order-plan-card { padding-bottom:18px; }
.order-plan-card > :deep(.ant-alert) { margin-bottom:10px; }
.order-basic-card > :deep(.ant-alert) { margin-bottom:12px; }
.is-readonly .order-body :deep(.ant-input[disabled]),
.is-readonly .order-body :deep(.ant-input-number-disabled),
.is-readonly .order-body :deep(.ant-picker-disabled),
.is-readonly .order-body :deep(.ant-select-disabled .ant-select-selector) { color:#344660; background:#f7f9fc; border-color:#e4eaf2; cursor:default; }
.is-readonly .order-body :deep(.ant-select-disabled .ant-select-selection-item),
.is-readonly .order-body :deep(.ant-picker-input > input[disabled]),
.is-readonly .order-body :deep(.ant-input-number-disabled input) { color:#344660; -webkit-text-fill-color:#344660; }
.order-fields { display:grid; grid-template-columns:repeat(auto-fit,minmax(190px,1fr)); gap:0 16px; }
.order-header-fields { grid-template-columns:repeat(auto-fit,minmax(210px,1fr)); }
.order-po-fields { grid-template-columns:repeat(auto-fit,minmax(210px,1fr)); }
.order-po-fields :deep(.ant-form-item) { margin-bottom:10px; }
.order-po-subsection { margin-top:8px; padding-top:15px; border-top:1px solid #e4ebf5; }
.order-po-subsection > .order-section { margin:0 0 12px; padding:0; border:0; }
.order-fields :deep(.ant-form-item) { min-width:0; margin-bottom:16px; }
.order-fields :deep(.ant-picker),.order-fields :deep(.ant-select),.order-fields :deep(.ant-input-number) { width:100%; }
.order-address-row { display:contents; }
.order-address-region { grid-column:span 2; min-width:0; }
.order-batch-address { display:grid; grid-template-columns:minmax(0,2fr) minmax(0,1fr); gap:16px; }
.order-batch-address .order-address-region { grid-column:auto; }
.order-batch-address { margin-top:12px; }
.order-section { margin:20px 0 12px; padding-top:16px; border-top:1px solid #edf0f5; }
.order-section strong { font-size:15px; color:#1d2939; }
.order-section-heading { display:flex; align-items:center; gap:10px; }
.order-section-heading span { color:#7587a0; font-size:12px; }
.order-section-title { justify-content:flex-start; gap:12px; margin-top:0; padding-top:0; border:0; }
.order-section-title span { font-size:12px; color:#86909c; }
.order-field-hint { color:#86909c; font-size:12px; }
.order-amount { display:flex; align-items:baseline; gap:8px; margin:0 0 14px; padding:14px 20px; border:1px solid #dce8ff; background:#eef4ff; color:#344660; border-radius:8px; }
.order-amount strong { color:#1e5eff; font-size:16px; }
.order-amount span { color:#a66a19; font-size:12px; }
.demand-po-filter { display:inline-flex; align-items:center; gap:8px; color:#53657d; font-size:13px; }
.demand-po-filter :deep(.ant-select) { width:170px; }
.order-body :deep(.ant-tabs-nav) { margin-bottom:16px; }
.order-po-tabs :deep(.ant-tabs-nav) { margin-bottom:18px; }
.order-po-tabs :deep(.ant-tabs-nav::before) { border-bottom-color:#e2eaf5; }
.order-po-tabs :deep(.ant-tabs-tab) { min-height:36px; margin-right:6px; padding:6px 12px; border:1px solid #dfe7f2; border-radius:6px 6px 0 0; background:#f6f8fc; }
.order-po-tabs :deep(.ant-tabs-tab-active) { background:#edf3ff; border-color:#aac5ff; }
.order-po-tabs :deep(.ant-tabs-tab-btn) { max-width:230px; }
.order-po-tab { display:flex; align-items:center; gap:7px; min-width:56px; }
.order-po-tab-prefix { color:#7386a3; font-size:12px; font-weight:600; }
.order-po-tab-number { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; color:#344660; font-weight:500; }
.order-po-tabs :deep(.ant-tabs-tab-active) .order-po-tab-prefix,
.order-po-tabs :deep(.ant-tabs-tab-active) .order-po-tab-number { color:#245fe7; }
.order-table :deep(.ant-empty) { padding:14px 0; margin:0; border:1px solid #e5e7eb; border-top:0; }
@media (max-width:760px) { .order-editor-layout { grid-template-columns:1fr; grid-template-rows:auto minmax(0,1fr); } .order-address-region { grid-column:auto; } .order-batch-address { grid-template-columns:1fr; gap:0; } .order-body { padding:14px; } }
.order-table { overflow:auto; margin-bottom:12px; border-radius:6px; }
.order-style-groups .order-table { margin:0; border-radius:0; }
.order-inline-matrix { padding:12px; }
.order-inline-matrix :deep(.ant-alert) { margin-bottom:10px; }
.matrix-filter-hint { margin:0 0 8px; color:#70839b; font-size:12px; }
.order-table th.line-check,.order-table td.line-check { width:44px; min-width:44px; text-align:center; }
.order-style-code { white-space:nowrap; }
.order-table table { width:100%; border-collapse:collapse; }
.order-table th,.order-table td { padding:7px 10px; border:1px solid #e5e7eb; text-align:left; }
.order-table th { background:#f2f5fa; color:#425572; font-weight:600; white-space:nowrap; }
.order-table tr:nth-child(even) { background:#f7f9fc; }
.order-batch { padding:12px; border:1px solid #e5e7eb; margin-bottom:10px; border-radius:6px; }
.delivery-table { margin:10px 0 0; }
.delivery-table table { min-width:800px; }
.delivery-table th:nth-child(n+3),.delivery-table td:nth-child(n+3) { white-space:nowrap; }
.delivery-table :deep(.ant-input-number) { width:110px; }
.delivery-style { display:flex; flex-wrap:wrap; align-items:baseline; gap:4px 8px; min-width:150px; }
.delivery-style strong { color:#245fe7; }
.delivery-spec { display:flex; flex-wrap:wrap; align-items:center; gap:2px 8px; min-width:180px; }
.delivery-spec :deep(.ant-btn) { padding-inline:0; }
.delivery-overallocated { color:#cf1322; }
.style-choice { display:block; width:100%; margin:12px 0; }
.spec-actions { display:flex; align-items:center; flex-wrap:wrap; gap:4px; padding:4px 0; border-bottom:1px solid #edf0f5; }
.spec-actions :deep(.ant-btn) { padding-inline:5px; }
.spec-actions span,.already-added { color:#98a5b5; font-size:12px; }
.already-added { margin-left:8px; }
.style-spec-options,.set-spec-options { display:grid; gap:12px; width:100%; }
.spec-color-group { padding:12px; border:1px solid #e5eaf2; border-radius:8px; }
.spec-color-title { margin-bottom:10px; color:#344660; font-weight:600; }
.spec-color-title span { margin-left:6px; color:#98a5b5; font-size:12px; font-weight:400; }
.spec-size-grid { display:grid; grid-template-columns:repeat(auto-fill,minmax(110px,1fr)); gap:8px; }
.spec-size { display:flex; justify-content:space-between; align-items:center; gap:4px; min-width:0; padding:8px; border:1px solid #e5eaf2; border-radius:6px; cursor:pointer; }
.spec-size small { color:#98a5b5; white-space:nowrap; }
.set-spec-option { border:1px solid #e5eaf2; border-radius:8px; padding:12px; }
.spec-size.chosen,.set-spec-option.chosen { border-color:#8db2f2; background:#f3f7ff; }
.spec-size.unavailable,.set-spec-option.unavailable { background:#f6f7f9; color:#a9b2bf; cursor:not-allowed; }
.set-child-list { margin:4px 0 0; padding-left:20px; line-height:1.7; }
</style>
