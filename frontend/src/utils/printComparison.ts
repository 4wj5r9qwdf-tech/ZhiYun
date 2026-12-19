// 文件版本：2.0.1
// 文件用途：为两种打印设计器提供模板接口、统一业务字段目录与打印数据。
// 功能目的：用同一份权限内业务记录验证两个打印设计器的版式和输出。
// 设计思路：织云统一定义字段和来源；引擎仅保存版式和绑定键。订单读取沿用订单接口的范围及价格权限。
// 实现方法：通过模板接口保存版式，各业务接口返回的数据按字段目录映射。
// 关键约束：沿用来源接口的权限；设计器间临时传递数据只保留在页面内存
// 依赖与引用：frontend/src/views/PrintTemplateComparison.vue；Docs/API/API文档.md
// 初始开发人员：待追溯
// 初始开发时间：2026-12-16
// 当前责任人：待确认
// 最近修改人员：待确认
// AI辅助工具：Codex
// 最近修改时间：2026-12-19
// 修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审修复客户订单打印的不完整加工金额。
// 最近测试时间：2026-12-19
// 测试人员：待确认
// 测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
// 测试范围与记录位置：打印来源和模板契约构建；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
import api from '../api'

export type Engine = 'hiprint' | 'pdfme'
export type PrintKind = 'order' | 'label' | 'customer' | 'brand' | 'style' | 'material'
export type PrintValues = Record<string, string>
export type PrintSource = { values: PrintValues; rows: PrintValues[] }
type Field = { key: string; label: string; image?: boolean }
const fieldList = (entries: readonly [string, string, boolean?][]): Field[] => entries.map(([key,label,image]) => ({ key,label,image }))

export const registeredKinds = [
  { value: 'order' as const, label: '客户订单', size: [210,297], fields: fieldList([
    ['title','单据名称'], ['company','归属公司'], ['orderNo','订单编号'], ['customer','客户名称'],
    ['date','订单日期'], ['due','客户交期'], ['reference','合同号 / 客户参考号'],
    ['supply','供料方式'], ['sales','业务员'], ['follower','跟单员'], ['destination','详细目的地'],
    ['remark','订单备注'], ['total','订单数量'], ['totalAmount','加工金额'],
  ]), columns: fieldList([['po','客户 PO'], ['style','款式'], ['brand','订单明细品牌'],
    ['spec','颜色 / 尺码'], ['qty','数量'], ['due','PO 交期'], ['price','加工单价'], ['amount','加工金额']]),
    defaultColumns: ['po','style','spec','qty','due'] },
  { value: 'label' as const, label: '物料标签', size: [80,50], fields: fieldList([
    ['title','标签标题'], ['code','物料编码 / 条码'], ['name','物料名称'], ['spec','规格'],
    ['model','型号'], ['unit','计量单位'], ['brand','品牌'],
  ]), columns: [], defaultColumns: [] },
  { value: 'customer' as const, label: '客户档案', size:[210,297], fields:fieldList([
    ['title','档案标题'],['code','客户编码'],['name','客户名称'],['shortName','客户简称'],['country','国家 / 地区'],
    ['sales','业务员'],['brand','经营品牌'],['remark','备注'],
  ]), columns:fieldList([['contact','联系人'],['job','职务'],['phone','联系电话'],['email','邮箱']]),
    defaultColumns:['contact','job','phone','email'] },
  { value: 'brand' as const, label: '品牌档案', size:[210,297], fields:fieldList([
    ['title','档案标题'],['code','品牌编码'],['name','品牌名称'],['englishName','英文名称'],['mnemonic','助记码'],
    ['customers','关联客户'],['status','状态'],['logo','品牌标志',true],['remark','备注'],
  ]), columns:[],defaultColumns:[] },
  { value: 'style' as const, label: '款式档案', size:[210,297], fields:fieldList([
    ['title','档案标题'],['code','款号'],['name','款式名称'],['brand','品牌'],['customer','客户名称'],['category','款式分类'],
    ['season','季节'],['description','款式说明'],['cover','款式主图',true],['remark','备注'],
  ]), columns:[],defaultColumns:[] },
  { value: 'material' as const, label: '物料档案', size:[210,297], fields:fieldList([
    ['title','档案标题'],['code','物料编码'],['name','物料名称'],['category','物料分类'],['brand','品牌'],
    ['spec','规格'],['model','型号'],['unit','计量单位'],['composition','成分'],['description','物料描述'],['remark','备注'],
  ]), columns:[],defaultColumns:[] },
]
export const printDefinition = (kind: PrintKind) => registeredKinds.find((item) => item.value === kind)!

type OrderLine = { styleName?: string; brandName?: string; colorName?: string; sizeName?: string; setSpecColorName?: string;
  setSpecSizeName?: string; setSpecId?: string; quantity?: number; unitPrice?: string | number; productionMode?: string }
type OrderPo = { number?: string; due?: string; lines?: OrderLine[] }
type OrderDocument = { companyName?: string; customerName?: string; salesName?: string; followerName?: string;
  date?: string; reference?: string; supply?: string; destination?: string; remark?: string; pos?: OrderPo[] }
type OrderSummary = { id: string; orderNo: string; document: OrderDocument }
type Result<T> = { code: number; msg?: string; data: T }

export async function loadPrintOrders(keyword: string, pageNum: number) {
  const result = await api.get('/order/customer-orders/list', { params: { keyword, pageNum, pageSize: 20 } }) as unknown as Result<{rows: OrderSummary[]; total:number}>
  if (result.code !== 200) throw Error(result.msg || '无法查询可打印订单')
  return result.data
}

export async function loadPrintOrder(id: string) {
  // 必须重新读取服务端详情。列表显示或浏览器内存中的单据都不能替代服务端的本次授权。
  const result = await api.get('/order/customer-orders/' + encodeURIComponent(id)) as unknown as Result<OrderSummary>
  if (result.code !== 200) throw Error(result.msg || '无法读取订单')
  return orderPrintSource(result.data)
}

function priceCents(line: OrderLine) {
  const match = /^([0-9]+)(?:\.([0-9]{1,2}))?$/.exec(String(line.unitPrice ?? ''))
  return match ? BigInt(match[1]) * 100n + BigInt((match[2] ?? '').padEnd(2,'0')) : undefined
}
function formatCents(cents: bigint) {
  return `¥${cents / 100n}.${String(cents % 100n).padStart(2,'0')}`
}

function orderPrintSource(order: OrderSummary): PrintSource {
  const doc = order.document ?? {}
  const pos = doc.pos ?? []
  const dueDates = [...new Set(pos.map((po) => po.due || '').filter(Boolean))]
  let totalAmount = 0n
  const quantity = { 件: 0, 套: 0 }
  const rows = pos.flatMap((po) => (po.lines ?? []).map((line) => {
    const count = Number(line.quantity) || 0
    const unit = line.productionMode === 'set' || line.setSpecId ? '套' : '件'
    quantity[unit] += count
    // 只有详情接口实际返回单价才允许生成对应的金额，缺失价格保持为空。
    const price = priceCents(line)
    const amount = price === undefined ? undefined : price * BigInt(Math.trunc(count))
    if (amount !== undefined) totalAmount += amount
    return { po: po.number || '', style: line.styleName || '', brand: line.brandName || '',
      spec: [line.colorName || line.setSpecColorName, line.sizeName || line.setSpecSizeName].filter(Boolean).join(' / '),
      qty: count + ' ' + unit, due: po.due || '', price: price === undefined ? '' : formatCents(price),
      amount: amount === undefined ? '' : formatCents(amount) }
  }))
  const supplyNames: Record<string,string> = { customer: '客供', purchase: '自采', mixed: '客供＋自采' }
  // 整单金额只在每行均有报价时显示，避免把已报价规格的小计误作应收总额。
  const allPriced = rows.length > 0 && rows.every(row => row.amount !== '')
  return { rows, values: { title: '客户订单', company: doc.companyName || '', orderNo: order.orderNo || '',
    customer: doc.customerName || '', date: doc.date || '', due: dueDates.join(' / '),
    reference: doc.reference || '', supply: supplyNames[doc.supply || ''] || '', sales: doc.salesName || '',
    follower: doc.followerName || '', destination: doc.destination || '', remark: doc.remark || '',
    total: Object.entries(quantity).filter(([, value]) => value).map(([unit, value]) => value + ' ' + unit).join(' / '),
    totalAmount: allPriced ? formatCents(totalAmount) : '' } }
}

export type Layout = { name: string; kind: PrintKind; frame: {width:number; height:number; margins:[number,number,number,number]}; document?: unknown }
export type SavedTemplate = { id:string; name:string; engine:Engine; businessType:PrintKind; revision:number;
  createdAt:string; updatedAt:string; updatedBy:string; paper:Layout['frame']; design:unknown }
export type PrintRecord = { id:string; label:string; data: Record<string,unknown> }
type Rows = { rows:Record<string,unknown>[]; total:number }
export const businessPermissions: Record<PrintKind,string> = {
  order:'order:customer-order:list',customer:'system:customer:list',brand:'system:brand:list',
  style:'rd:style:list',material:'inventory:material:list',label:'inventory:material:list',
}

async function result<T>(promise: Promise<unknown>):Promise<T> {
  const response = await promise as Result<T>
  if (response.code!==200) throw Error(response.msg || '打印业务操作失败')
  return response.data
}
export const readTemplates = (engine:Engine,businessType:PrintKind|'',keyword:string,pageNum:number,pageSize:number) =>
  result<{rows:SavedTemplate[];total:number}>(api.get('/system/print-templates',{params:{engine,businessType,keyword,pageNum,pageSize}}))
export const readTemplate=(id:string)=>result<SavedTemplate>(api.get('/system/print-templates/'+encodeURIComponent(id)))
export function writeTemplate(engine:Engine,layout:Layout,prior?:SavedTemplate) {
  const data={name:layout.name,engine,businessType:layout.kind,paper:layout.frame,design:layout.document,revision:prior?.revision}
  return result<SavedTemplate>(prior ? api.put('/system/print-templates/'+encodeURIComponent(prior.id),data) : api.post('/system/print-templates',data))
}
export const removeTemplate=(item:SavedTemplate)=>result<void>(api.delete('/system/print-templates/'+encodeURIComponent(item.id),{params:{revision:item.revision}}))
export const valueText=(input:unknown):string => typeof input==='number'||typeof input==='string' ? String(input) : ''

function values(row:Record<string,unknown>, keys:Record<string,string>):PrintValues {
  return Object.fromEntries(Object.entries(keys).map(([id,source])=>[id,valueText(row[source])]))
}
function archiveLabel(row:Record<string,unknown>,kind:PrintKind) {
  const code=kind==='customer'?row.customer_code:kind==='style'?row.styleCode:row.code
  const name=kind==='customer'?row.customer_name:row.name
  return [valueText(code),valueText(name)].filter(Boolean).join(' · ')
}
export async function loadPrintRecords(kind:PrintKind,keyword:string,page:number):Promise<{rows:PrintRecord[];total:number}> {
  if (kind==='order') {
    const source = await loadPrintOrders(keyword,page)
    return {total:source.total,rows:source.rows.map((row)=>({id:String(row.id),label:[row.orderNo,row.document?.customerName].filter(Boolean).join(' · '),data:{}}))}
  }
  const path=kind==='customer'?'/system/customer/list':kind==='brand'?'/order/brands':kind==='style'?'/rd/style/list':'/inventory/material/list'
  const response=await result<Rows|Record<string,unknown>[]>(api.get(path,{params:{keyword,pageNum:page,pageSize:20}}))
  if (!Array.isArray(response)) return {...response,rows:response.rows.map((row)=>({id:String(row.id),label:archiveLabel(row,kind),data:row}))}
  const filtered=kind==='style'&&keyword ? response.filter((row)=>archiveLabel(row,kind).toLowerCase().includes(keyword.toLowerCase())) : response
  return {total:filtered.length,rows:filtered.slice((page-1)*20,page*20).map((row)=>({id:String(row.id),label:archiveLabel(row,kind),data:row}))}
}
async function archiveImage(url:string) {
  const image=await api.get(url,{responseType:'blob'}) as unknown as Blob
  if (!/^image\/(png|jpeg|jpg|webp)$/.test(image.type) || image.size>10_000_000) return ''
  return await new Promise<string>((resolve,reject)=>{
    const reader=new FileReader()
    reader.onload=()=>resolve(String(reader.result||''))
    reader.onerror=()=>reject(Error('档案图片无法读取'))
    reader.readAsDataURL(image)
  })
}
export async function loadBusinessPrintSource(kind:PrintKind,record:PrintRecord):Promise<PrintSource> {
  const id=encodeURIComponent(record.id)
  if(kind==='order') return loadPrintOrder(record.id)
  const title=printDefinition(kind).label
  const row=record.data
  if(kind==='customer'){
    const customer=await result<Record<string,unknown>>(api.get('/system/customer/'+id))
    const contacts=Array.isArray(customer.contacts)?customer.contacts as Record<string,unknown>[]:[]
    return {values:{title,...values(customer,{code:'customer_code',name:'customer_name',shortName:'customer_short_name',
      country:'country_display',sales:'sales_name',brand:'brand_names',remark:'remark'})},
      rows:contacts.map((contact)=>values(contact,{contact:'contact_name',job:'contact_title',phone:'phone_number',email:'email'}))}
  }
  if(kind==='brand'){
    const logo=row.logoId ? await archiveImage('/order/brands/'+id+'/logo') : ''
    return {values:{title,...values(row,{code:'code',name:'name',englishName:'englishName',mnemonic:'mnemonicCode',customers:'customerNames',remark:'remark'}),
      status:row.status==='0'?'启用':row.status==='1'?'停用':'',logo},rows:[]}
  }
  if(kind==='style'){
    const cover=row.coverOssId ? await archiveImage('/rd/style/'+id+'/cover') : ''
    return {values:{title,...values(row,{code:'styleCode',name:'name',customer:'customerName',brand:'brandName',category:'categoryName',season:'season',description:'description',remark:'remark'}),cover},rows:[]}
  }
  return {values:{title,...values(row,{code:'code',name:'name',category:'categoryName',model:'model',brand:'brand',spec:'specification',
    unit:'inventoryUnitName',composition:'composition',description:'materialDesc',remark:'remark'})},rows:[]}
}

type Transfer = { owner:string; engine:Engine; kind:PrintKind; record?:PrintRecord }
let transfer:Transfer | undefined

/** 仅在同一页面进程内交接对比样张，刷新或切换账号不读取这份标签内容。 */
export function passComparisonSource(value:Transfer) { transfer=value }
export function takeComparisonSource(owner:string, engine:Engine) {
  if(transfer?.owner !== owner || transfer.engine !== engine) return
  const current=transfer
  transfer=undefined
  return current
}
