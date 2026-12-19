<!--
文件版本：3.3.2
文件用途：织云打印模板的 pdfme 设计画布与 PDF 输出。
功能目的：编辑打印版式并使用业务记录预览和打印。
设计思路：画布用少量明细辅助排版，生成文件时把全部明细交给 pdfme 分页。
实现方法：分别填充画布和输出模板，保存时从绑定元件清除业务实值。
关键约束：业务内容只用于试排与输出；保存模板清除绑定的真实单据数据
依赖与引用：frontend/src/utils/printComparison.ts；@pdfme/ui；@pdfme/schemas；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md。
初始开发人员：待追溯
初始开发时间：2026-12-16
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，固定 PDF 底稿拒绝输出表格、列表和扩展文字，以免动态内容被裁切。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：画布取样、完整明细输出及模板保存；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed, nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, watch } from 'vue'
import { getDefaultFont, isBlankPdf, type ColorType, type Font, type Schema, type Template } from '@pdfme/common'
import { Designer, Form, Viewer } from '@pdfme/ui'
import { barcodes, image, table, text } from '@pdfme/schemas'
import { isDynamicLayoutSchema } from '@pdfme/schemas/dynamicLayout'
import { printDefinition, type Layout, type PrintKind, type PrintSource } from '../utils/printComparison'
import { createPdfPrinter } from '../utils/printFrame'
import { applyPdfmeBusinessColumns, checkPdfmeDesign, checkPdfmeFrame, pdfBackgroundPages, pdfLanguages, pdfMetadataDateFields,
  pdfMetadataFields, pdfMetadataOptions, pdfmeBindingTypes, pdfmePlugins, readPdfmeFile, readPdfTrialInputs, type PdfmeDesign, type PdfMetadata } from '../utils/pdfmeTemplate'
import { message, Modal } from 'ant-design-vue'
import { createSignatureResizeHover } from '../utils/pdfmeSignatureResize'

type BoundSchema = Schema & { zyField?: string; zyColumns?: string[]; head?: string[]; headWidthPercentages?:number[] }
const props = withDefaults(defineProps<{ kind:PrintKind; source:PrintSource; frame:Layout['frame']; initial?:unknown; recordSelected?:boolean }>(),{recordSelected:true})
const emit = defineEmits<{ ready:[boolean]; error:[string]; select:[string|null]; change:[]; save:[]; paper:[Layout['frame'],boolean] }>()
const root = ref<HTMLElement>()
const printer = createPdfPrinter()
const fontName = '思源黑体'
const fontUrl = new URL('../../node_modules/@embedpdf/fonts-sc/fonts/NotoSansHans-Regular.otf', import.meta.url)
let fontPromise: Promise<Font> | undefined
let stockFonts: Font
const customFonts=ref<Record<string,string>>({})
const fallbackFont=ref(fontName)
const fullFonts=ref<string[]>([])
const availableFonts=computed<Font>(()=>Object.fromEntries(Object.entries({
  ...stockFonts,...Object.fromEntries(Object.entries(customFonts.value).map(([name,data])=>[name,{data}])),
}).map(([name,font])=>[name,{...font,fallback:name===fallbackFont.value,subset:!fullFonts.value.includes(name)}])))
const colorType=ref<ColorType>('rgb')
const metadata=ref<PdfMetadata>({})
const outputDraft=ref({colorType:'rgb' as ColorType,metadata:{} as PdfMetadata,fallbackFont:fontName,
  fullFonts:[] as string[],fonts:{} as Record<string,string>})
const fontOptions=computed(()=>[...Object.keys(stockFonts ?? {}),...Object.keys(outputDraft.value.fonts)].map((name)=>({label:name,value:name})))
let designer: Designer | undefined
let alive = true
let active=true
let updatingValues = false
let nativeEditStarted = false
function markNativeEdit(){ nativeEditStarted=true }
let selectedName: string | undefined
let selectionTimer: number | undefined
const plugins = pdfmePlugins
type NativeMode='viewer'|'form'|'repeat'|'fonts'|'expression'|'help'
const nativeMode=ref<NativeMode>()
const nativeRoot=ref<HTMLElement>()
const nativeBusy=ref(false)
const trialFile=ref<HTMLInputElement>()
const fontFile=ref<HTMLInputElement>()
const trialPdf=ref('')
const expressionDraft=ref({content:'',name:'',page:0,index:0})
const expressionFields=ref<Array<{label:string;value:string}>>([])
let native:Designer|Form|Viewer|undefined
const canvasSignatureHover=createSignatureResizeHover(()=>designer,()=>root.value)
const repeatSignatureHover=createSignatureResizeHover(()=>native instanceof Designer ? native : undefined,()=>nativeRoot.value)
let nativeInitialInputs:Record<string,string>
let nativeTemplate:Template
let nativeRequest=0
const nativeTitles={viewer:'原生预览',form:'表单试填',repeat:'固定页眉页脚',fonts:'模板字体和色彩',expression:'计算文字',help:'设计操作说明'}
const nativeOptions=()=>({font:availableFonts.value,lang:'zh' as const,leftSidebarWidth:62,rightSidebarWidth:300,sidebarOpen:true,theme:{token:{colorPrimary:'#2458e6'}}})
const deep = <T,>(value:T):T => JSON.parse(JSON.stringify(value)) as T
const type = (code?:string) => code === 'barcode' ? barcodes.code128 : code === 'qrcode' ? barcodes.qrcode : code === 'image' ? image : text

function field(key:string, x:number, y:number, width:number, code?:string, title?:boolean) {
  const base = deep(type(code).propPanel.defaultSchema)
  return { ...base, name: printDefinition(props.kind).fields.find((field)=>field.key===key)?.label || key,
    zyField:key, width,height:code === 'image' ? 32 : code ? 12 : 9,position:{x,y},fontName,fontSize:title ? 20 : props.kind==='label' ? 8 : 10,
    fontColor:title ? '#2458e6' : '#162749' }
}

function detail(keys:string[], x:number, y:number, width:number) {
  const columns = printDefinition(props.kind).columns
  const base = deep(table.propPanel.defaultSchema)
  return { ...base, name:'明细表',zyColumns:[...keys], position:{x,y},width,height:40,repeatHead:true,
    head:keys.map((key)=>columns.find((column)=>column.key===key)?.label || key),
    headWidthPercentages:keys.map(()=>100/keys.length),
    headStyles:{ ...base.headStyles,fontName,fontSize:10,backgroundColor:'#2458e6',padding:{top:2,bottom:2,left:2,right:2} },
    bodyStyles:{ ...base.bodyStyles,fontName,fontSize:9,padding:{top:2,bottom:2,left:2,right:2} } }
}

function defaults() {
  const {width,height,margins} = props.frame
  const [top,right,,left] = margins
  const pageWidth = width-left-right
  const half = pageWidth/2
  const columns = printDefinition(props.kind).defaultColumns
  let schemas: BoundSchema[]
  if (props.kind==='label') {
    schemas = [field('title',left,top,51),field('name',left,top+9,49),field('spec',left,top+16,49),
      field('unit',left,top+22,30),field('code',Math.max(left,width-right-19),top+8,18,'qrcode'),
      field('code',left,top+29,pageWidth-3,'barcode')]
    schemas[4].name = '二维码'
    schemas[4].height = 18
    schemas[5].name = '条码'
  } else if (props.kind==='order') {
    schemas = [field('title',left,top,pageWidth,undefined,true),field('company',left,top+15,pageWidth),
      field('orderNo',left,top+31,half),field('customer',left+half,top+31,half),
      field('date',left,top+43,half),field('due',left+half,top+43,half),
      field('remark',left,top+55,pageWidth),detail(columns,left,top+70,pageWidth)]
  } else {
    const archive = printDefinition(props.kind).fields.filter((item)=>item.key!=='title'&&!item.image)
    schemas = [field('title',left,top,pageWidth,undefined,true),...archive.map((item,index)=>
      field(item.key,left+(index%2)*half,top+20+Math.floor(index/2)*11,half-2))]
    const picture = printDefinition(props.kind).fields.find((item)=>item.image)
    const bottomFields = top+24+Math.ceil(archive.length/2)*11
    if(picture) schemas.push(field(picture.key,left,bottomFields,60,'image'))
    if(columns.length) schemas.push(detail(columns,left,bottomFields,pageWidth))
  }
  return { basePdf:{width,height,padding:[...margins] as Layout['frame']['margins']},schemas:[schemas] } as Template
}

function loadValues(template:Template, rows:PrintSource['rows'], values=props.source.values) {
  const repeated=isBlankPdf(template.basePdf) ? template.basePdf.staticSchema ?? [] : []
  for (const item of [...template.schemas.flat(),...repeated] as BoundSchema[]) {
    const columns = item.zyColumns
    if (columns) item.content = JSON.stringify(rows.map((row) => columns.map((key) => row[key] || '')))
    else if (item.zyField) item.content = values[item.zyField] || ''
  }
  return template
}

function canvasTemplate(template:Template) {
  // 原生 Designer 在纸张上直接绘制表格实值。编排时只展示前三行，防止长单据铺出画布。
  return loadValues(template,props.source.rows.slice(0,3))
}

function refresh(template:Template, name?:string) {
  if (!designer) return
  const page = designer.getPageCursor()
  clearTimeout(selectionTimer)
  designer.updateTemplate(canvasTemplate(template), { page })
  if (name) {
    let attempt = 0
    const restore = () => {
      designer?.selectSchemas({ name,pageIndex:page }, { pageIndex:page,scroll:true })
      if (selectedName !== name && attempt++ < 9) selectionTimer = window.setTimeout(restore,45)
    }
    selectionTimer = window.setTimeout(restore,150)
  }
}

function snapshot() {
  if (!designer) return
  const template:PdfmeDesign = deep(designer.getTemplate())
  const fixed=isBlankPdf(template.basePdf) ? template.basePdf.staticSchema ?? [] : []
  for (const item of [...template.schemas.flat(),...fixed] as BoundSchema[]) {
    if (item.zyField || item.zyColumns) delete item.content
  }
  template.zyFonts={...customFonts.value}
  template.zyColorType=colorType.value
  template.zyMetadata={...metadata.value}
  template.zyFallbackFont=fallbackFont.value
  template.zyFullFonts=[...fullFonts.value]
  return template
}

function add(key:string, code?:string) {
  if (!designer) return
  const template = deep(designer.getTemplate())
  const pageIndex = designer.getPageCursor()
  const page = template.schemas[pageIndex] as BoundSchema[]
  const [top,right,bottom,left] = props.frame.margins
  const origin = Math.min(top + 14 + page.length * 3,props.frame.height-bottom-13)
  const item = field(key,left+2,Math.max(top,origin),Math.min(code ? 44 : 76,props.frame.width-left-right-4),code)
  const names = new Set(template.schemas.flat().map((schema)=>schema.name))
  const base = item.name
  for (let index=2;names.has(item.name);index++) item.name = base + ' ' + index
  page.push(item)
  refresh(template,item.name)
  emit('change')
}

function bind(key:string | null) {
  if (!designer) return
  const selected = designer.getSelectedSchemas()[0]
  if (!selected || !pdfmeBindingTypes.has(selected.type)) throw Error('请选中支持业务绑定的文字、图片、日期时间或码类元件')
  const template = deep(designer.getTemplate())
  const schema = template.schemas[selected.pageIndex]?.[selected.schemaIndex] as BoundSchema | undefined
  if (!schema) return
  if (key) schema.zyField = key
  else { if (schema.zyField) schema.content = ''; delete schema.zyField }
  refresh(template,selected.name)
  emit('change')
}

function tableColumns(keys:string[]) {
  if (!designer || !keys.length) return
  const selected = designer.getSelectedSchemas()[0]
  const template = deep(designer.getTemplate())
  const page = template.schemas[designer.getPageCursor()] as BoundSchema[]
  const existing = selected?.type==='table' ? template.schemas[selected.pageIndex]?.[selected.schemaIndex] as BoundSchema : undefined
  if (existing) {
    const labels=Object.fromEntries(printDefinition(props.kind).columns.map(({key,label})=>[key,label]))
    applyPdfmeBusinessColumns(existing as typeof table.propPanel.defaultSchema & BoundSchema,keys,labels)
  } else {
    const [top,right,,left]=props.frame.margins
    const item=detail(keys,left,top+70,props.frame.width-left-right)
    item.name = '明细表 ' + (page.filter((item)=>item.type==='table').length + 1)
    page.push(item)
    refresh(template,item.name)
  }
  if (existing) refresh(template,existing.name)
  emit('change')
}

function selectedTableColumns() {
  const selected=designer?.getSelectedSchemas()[0]
  return selected?.type==='table' ? (selected.schema as BoundSchema).zyColumns : undefined
}

function resize() {
  if (!designer) return
  const template = deep(designer.getTemplate())
  if (!isBlankPdf(template.basePdf)) return
  template.basePdf = {...template.basePdf,width:props.frame.width,height:props.frame.height,padding:deep(props.frame.margins)}
  refresh(template)
  emit('change')
}
function prepareOutput() {
  const design=snapshot()
  if (!design) throw Error('设计器尚未就绪')
  // 输出和原生预览都从业务记录重新填充全量数据。未选择业务记录时，保留模板的固定内容，业务字段留空。
  const template=props.recordSelected===false ? loadValues(design,[],{}) : loadValues(design,props.source.rows)
  if(isBlankPdf(template.basePdf)) {
    // 静态元件本身不参与试填。绑定后的实值直接渲染，避免将业务文本里的花括号当成表达式。
    for(const item of (template.basePdf.staticSchema ?? []) as BoundSchema[]) {
      if(item.zyField || item.zyColumns) item.readOnly=false
    }
  }
  const inputs={...(props.recordSelected===false ? {} : props.source.values),
    ...Object.fromEntries(template.schemas.flat().filter((item)=>!item.readOnly).map((item)=>[item.name,item.content ?? '']))}
  return {template,inputs}
}
function checkOutputPaper(template:Template) {
  // 与 pdfme 生成器使用相同的动态元件判定。固定底稿不会启动动态排版，页面外内容可能被静默裁切。
  if(!isBlankPdf(template.basePdf) && template.schemas.some(page=>page.some(isDynamicLayoutSchema)))
    throw Error('固定 PDF 底稿不能输出表格、列表或设为「扩展」的文字。请在“更多 PDF 功能”选择“改为可分页纸张”，或调整这些元件后再输出。')
}

async function generatePdf(fillable=false, draft=prepareOutput()) {
  checkOutputPaper(draft.template)
  const { generate, generateForm } = await import('@pdfme/generator')
  const bytes = await (fillable ? generateForm : generate)({template:draft.template,inputs:[draft.inputs],
    options:{...pdfMetadataOptions(metadata.value),font:availableFonts.value,colorType:colorType.value},plugins})
  return new Blob([new Uint8Array(bytes)],{type:'application/pdf'})
}
async function print() { await printer.print(await generatePdf()) }
async function preview() { return { blob:await generatePdf() } }

function download(blob:Blob,name:string) {
  const url=URL.createObjectURL(blob)
  const link=document.createElement('a')
  link.href=url
  link.download=name
  link.click()
  window.setTimeout(()=>URL.revokeObjectURL(url),1000)
}

async function describePaper(template:Template) {
  if(isBlankPdf(template.basePdf)) {
    const frame={width:template.basePdf.width,height:template.basePdf.height,margins:template.basePdf.padding}
    checkPdfmeFrame(frame)
    return {frame,fixed:false}
  }
  const pages=await pdfBackgroundPages(template.basePdf as string)
  if(pages.length!==template.schemas.length) throw Error('底稿页数与模板设计页数不一致')
  template.basePdf=pages.basePdf
  return {frame:pages.frame,fixed:true}
}

async function importDesign(value:unknown) {
  const design=checkPdfmeDesign(value)
  const {frame,fixed}=await describePaper(design)
  if(!designer || !alive) return
  applySavedSettings(design)
  designer.updateOptions({font:availableFonts.value})
  designer.updateTemplate(canvasTemplate(design),{page:0})
  emit('paper',frame,fixed)
  emit('change')
}

async function replaceBackground(file:File) {
  const design=snapshot()
  if(!design) return
  const basePdf=await readPdfmeFile(file,'application/pdf')
  const {length}=await pdfBackgroundPages(basePdf)
  // 现有页面依序覆盖在底稿上。页数不足时提示，避免默默丢掉设计内容。
  if(length<design.schemas.length) throw Error('底稿页数少于当前模板页数，请先处理现有设计页')
  design.basePdf=basePdf
  while(design.schemas.length<length) design.schemas.push([])
  await importDesign(design)
}

async function clearBackground() {
  const design=snapshot()
  if(!design) return
  design.basePdf={width:props.frame.width,height:props.frame.height,padding:[12,12,12,12]}
  if(props.frame.width<=32 || props.frame.height<=32) design.basePdf.padding=[0,0,0,0]
  await importDesign(design)
}

function closeNative() {
  nativeRequest++
  repeatSignatureHover.pin()
  nativeRoot.value?.classList.remove('zy-signature-selected')
  native?.destroy()
  native=undefined
  nativeMode.value=undefined
  nativeBusy.value=false
  closeTrialPreview()
}

async function openNative(mode:NativeMode) {
  if(mode==='expression' && !prepareExpression()) return
  closeNative()
  nativeMode.value=mode
  const request=nativeRequest
  if(mode==='fonts') {
    outputDraft.value={colorType:colorType.value,metadata:{...metadata.value},fallbackFont:fallbackFont.value,
      fullFonts:[...fullFonts.value],fonts:{...customFonts.value}}
    return
  }
  if(mode==='help' || mode==='expression') return
  await nextTick()
  if(request!==nativeRequest) return
  try {
    const draft=prepareOutput()
    if(mode==='repeat') {
      const base=draft.template.basePdf
      if(!isBlankPdf(base)) throw Error('固定页眉页脚适用于可分页的空白纸张')
      // 在单页原生 Designer 上编辑重复区域，应用时写入 staticSchema。
      const savedBase=designer?.getTemplate().basePdf
      const fields=savedBase && isBlankPdf(savedBase) ? deep(savedBase.staticSchema ?? []) : []
      native=new Designer({domContainer:nativeRoot.value!,template:{basePdf:{width:base.width,height:base.height,padding:[0,0,0,0]},schemas:[fields]},options:nativeOptions(),plugins})
      native.onSaveTemplate(applyRepeat)
      native.onChangeSelection(repeatSignatureHover.selectionChanged)
    } else {
      checkOutputPaper(draft.template)
      nativeTemplate=draft.template
      nativeInitialInputs=draft.inputs
      const Component=mode==='form'?Form:Viewer
      native=new Component({domContainer:nativeRoot.value!,template:nativeTemplate,inputs:[nativeInitialInputs],options:nativeOptions(),plugins})
    }
  }catch(error){closeNative();message.error(error instanceof Error?error.message:'原生功能加载失败')}
}

function prepareExpression() {
  const template=designer?.getTemplate()
  const selections=designer?.getSelectedSchemas()
  const selected=selections?.[0]
  const item=selected && template?.schemas[selected.pageIndex]?.[selected.schemaIndex] as BoundSchema|undefined
  if(!template || !selected || selections?.length!==1 || item?.type!=='text' || item.zyField) {
    message.info('请先选中一个未绑定业务字段的文本元件')
    return false
  }
  expressionDraft.value={content:item.content ?? '',name:item.name,page:selected.pageIndex,index:selected.schemaIndex}
  // 选项使用原生元件名，输出时由 pdfme 按该模板的输入值解析。
  expressionFields.value=[...new Set(template.schemas.flat().filter((field)=>field.name!==item.name).map((field)=>field.name))]
    .map((name)=>({label:name,value:'{'+name+'}'}))
  return true
}

function applyExpression() {
  if(!designer) return
  const {content,name,page,index}=expressionDraft.value
  const template=deep(designer.getTemplate())
  const item=template.schemas[page]?.[index]
  if(!item || item.name!==name || item.type!=='text') return message.warning('原文本元件已变化，请重新选中')
  item.content=content
  item.readOnly=true
  item.required=false
  refresh(template,name)
  emit('change')
  closeNative()
}

function insertPageNumber() {
  if(!(native instanceof Designer)) return
  const template=deep(native.getTemplate())
  if(!isBlankPdf(template.basePdf)) return
  const page=template.schemas[0]
  // 由 PDF 引擎逐页计算，长表格自动续页时也使用最终总页数。
  const baseName='页码'
  let name=baseName
  for(let i=2;page.some((item)=>item.name===name);i++) name=baseName+' '+i
  const width=Math.min(template.basePdf.width,48)
  page.push({...deep(text.propPanel.defaultSchema),name,content:'第 {currentPage} 页 / 共 {totalPages} 页',
    readOnly:true,fontName,fontSize:9,alignment:'right',width,height:6,
    position:{x:Math.max(0,template.basePdf.width-width-props.frame.margins[1]),y:template.basePdf.height-8}})
  native.updateTemplate(template,{page:0})
}

function insertRepeatedField(key:string) {
  if(!(native instanceof Designer)) return
  const info=printDefinition(props.kind).fields.find((item)=>item.key===key)
  const template=deep(native.getTemplate())
  if(!info || !isBlankPdf(template.basePdf)) return
  const page=template.schemas[0]
  const right=props.frame.margins[1]
  const left=props.frame.margins[3]
  const width=Math.min(65,template.basePdf.width-left-right)
  const item=field(key,left,2,width,info.image?'image':undefined)
  // 固定区的公司名称、订单号和图片沿用当前业务来源，正式输出时重新取本张单据的值。
  const used=new Set(page.map((element)=>element.name))
  for(let i=2;used.has(item.name);i++) item.name=info.label+' '+i
  item.readOnly=true
  item.content=props.source.values[key] ?? ''
  page.push(item)
  native.updateTemplate(template,{page:0})
}

function applySavedSettings(design:PdfmeDesign) {
  customFonts.value=design.zyFonts ?? {}
  colorType.value=design.zyColorType ?? 'rgb'
  metadata.value=design.zyMetadata ?? {}
  fallbackFont.value=design.zyFallbackFont ?? fontName
  fullFonts.value=design.zyFullFonts ?? []
}

function applyOutputSettings() {
  const design=snapshot()
  if(!designer || !design) return
  const draft=outputDraft.value
  // 日期和语言清空可能返回 null，省略空值后由生成器继续使用默认值。
  const fields=Object.fromEntries(Object.entries(draft.metadata).filter(([,value])=>value?.trim()))
  try {
    checkPdfmeDesign({...design,zyColorType:draft.colorType,zyMetadata:fields,
      zyFallbackFont:draft.fallbackFont,zyFullFonts:draft.fullFonts,zyFonts:draft.fonts})
  }catch(error){
    return message.warning(error instanceof Error?error.message:'请核对 PDF 输出设置')
  }
  colorType.value=draft.colorType
  metadata.value=fields
  fallbackFont.value=draft.fallbackFont
  fullFonts.value=draft.fullFonts
  customFonts.value=draft.fonts
  designer.updateOptions({font:availableFonts.value})
  emit('change')
  closeNative()
}

function applyRepeat() {
  const template=snapshot()
  if(!(native instanceof Designer) || !template || !isBlankPdf(template.basePdf)) return
  const repeatPages=native.getTemplate().schemas
  if(repeatPages.length!==1) return message.warning('固定页眉页脚只需设计一页')
  template.basePdf.staticSchema=repeatPages[0]
  refresh(template)
  emit('change')
  closeNative()
}

async function addFont(event:Event) {
  const input=event.target as HTMLInputElement
  const file=input.files?.[0]
  input.value=''
  if(!file) return
  const extension=/\.(ttf|otf|woff2?)$/i.exec(file.name)
  if(!extension) return message.warning('请选择 TTF、OTF、WOFF 或 WOFF2 字体')
  const name=file.name.slice(0,-extension[0].length)
  const draft=outputDraft.value
  const recognized=new Set(fontOptions.value.map(({value})=>value))
  if(recognized.has(name)) return message.warning('这个字体名称已经存在')
  if(Object.keys(draft.fonts).length>=10) return message.warning('每个模板最多添加 10 个自定义字体')
  try {
    const data=await readPdfmeFile(file,'font/'+extension[1].toLowerCase())
    if(!alive || !designer || nativeMode.value!=='fonts' || outputDraft.value!==draft) return
    const design=snapshot()!
    checkPdfmeDesign({...design,zyFonts:{...draft.fonts,[name]:data},zyFallbackFont:draft.fallbackFont,zyFullFonts:draft.fullFonts})
    draft.fonts={...draft.fonts,[name]:data}
  }catch(error){message.error(error instanceof Error?error.message:'字体加载失败')}
}

function fontIsUsed(value:unknown,name:string):boolean {
  if(Array.isArray(value)) return value.some((item)=>fontIsUsed(item,name))
  if(!value || typeof value!=='object') return false
  return Object.entries(value).some(([key,item])=>key==='fontName' ? item===name : fontIsUsed(item,name))
}

function removeFont(name:string) {
  const template=designer?.getTemplate()
  if(!template) return
  if(fontIsUsed(template.schemas,name) || (isBlankPdf(template.basePdf) && fontIsUsed(template.basePdf.staticSchema,name))) {
    message.warning('模板中还有元件使用「'+name+'」，请先在元件属性中更换字体')
    return
  }
  // 移除前解除备用和完整嵌入设置，避免输出引用已经删除的字体。
  delete outputDraft.value.fonts[name]
  if(outputDraft.value.fallbackFont===name) outputDraft.value.fallbackFont=fontName
  outputDraft.value.fullFonts=outputDraft.value.fullFonts.filter((item)=>item!==name)
}

async function downloadPdf(name:string,fillable=false) {
  download(await generatePdf(fillable),name+'.pdf')
}

function closeTrialPreview() {
  if(trialPdf.value) URL.revokeObjectURL(trialPdf.value)
  trialPdf.value=''
}

function exportTrial() {
  if(!(native instanceof Form)) return
  const inputs=native.getInputs()[0]
  const entries=nativeTemplate.schemas.flat().filter((item)=>!item.readOnly && Object.hasOwn(inputs,item.name))
  if(!entries.length) return message.info('这个模板没有可导出的试填字段')
  const data=Object.fromEntries(entries.map((item)=>[item.name,inputs[item.name]]))
  download(new Blob([JSON.stringify(data,null,2)],{type:'application/json'}),'PDF 表单试填数据.json')
}

async function importTrial(event:Event) {
  const input=event.target as HTMLInputElement
  const file=input.files?.[0]
  input.value=''
  const form=native
  if(!file || !(form instanceof Form)) return
  try {
    if(file.size>12_000_000) throw Error('试填数据文件超过 12 MB')
    const values=readPdfTrialInputs(JSON.parse(await file.text()),nativeTemplate)
    if(form!==native) return
    form.setInputs([{...form.getInputs()[0],...values}])
    message.success('试填数据已导入')
  }catch(error){message.error(error instanceof Error?error.message:'试填数据导入失败')}
}

function resetTrial() {
  const form=native
  if(!(form instanceof Form)) return
  Modal.confirm({title:'恢复初始试填值',content:'当前试填的修改将被清除。',onOk:()=>{
    if(form===native) form.setInputs([nativeInitialInputs])
  }})
}

async function outputTrial(mode:'preview'|'download'|'fillable') {
  if(!(native instanceof Form) || nativeBusy.value) return
  const form=native
  const inputs=form.getInputs()[0]
  // 可填写 PDF 可以保留空的必填项供收件人录入，普通 PDF 需要先完成试填。
  if(mode!=='fillable') {
    const missing=nativeTemplate.schemas.flat().filter((item)=>item.required && !item.readOnly && !inputs[item.name]?.trim())
    if(missing.length) return message.warning('请先填写必填项：'+missing.map((item)=>item.name).join('、'))
  }
  nativeBusy.value=true
  try {
    const blob=await generatePdf(mode==='fillable',{template:nativeTemplate,inputs})
    if(form!==native) return
    if(mode==='preview') {
      closeTrialPreview()
      trialPdf.value=URL.createObjectURL(blob)
    } else download(blob,mode==='fillable'?'表单试填-可填写.pdf':'表单试填.pdf')
  }
  catch(error){message.error(error instanceof Error?error.message:'生成试填 PDF 失败')}
  finally {if(form===native) nativeBusy.value=false}
}

onMounted(async ()=>{
  try {
    fontPromise ??= fetch(fontUrl).then(async (response)=>{
      if (!response.ok) throw Error('打印字体加载失败')
      const defaults=Object.fromEntries(Object.entries(getDefaultFont()).map(([name,font])=>[name,{...font,fallback:false}]))
      return { ...defaults,[fontName]:{data:await response.arrayBuffer(),fallback:true,subset:true} }
    })
    stockFonts = await fontPromise
    if (!alive) return
    const design=props.initial ? checkPdfmeDesign(deep(props.initial)) : defaults()
    applySavedSettings(design as PdfmeDesign)
    await nextTick()
    designer = new Designer({domContainer:root.value!,template:canvasTemplate(design),plugins,options:nativeOptions()})
    // 原生 Ctrl/⌘+S 使用织云模板的正常保存流程与权限。
    designer.onSaveTemplate?.(()=>{if(active && !nativeMode.value) emit('save')})
    designer.onChangeSelection((selection)=>{
      canvasSignatureHover.selectionChanged(selection)
      const {schemas}=selection
      selectedName=schemas.length===1 ? schemas[0].name : undefined
      const item=schemas.length===1 ? schemas[0].schema as BoundSchema : undefined
      emit('select',item && pdfmeBindingTypes.has(item.type) ? item.zyField ?? '' : null)
    })
    designer.onChangeTemplate(()=>{if(nativeEditStarted && !updatingValues) emit('change')})
    emit('paper',props.frame,!isBlankPdf(design.basePdf))
    emit('ready',true)
  } catch(error) { emit('error',error instanceof Error ? error.message : 'PDF 设计器加载失败') }
})
watch(()=>props.source,()=>{
  if (!designer) return
  // 更换试打记录会异步重算表格高度。等下一次手动编辑再记录版式变更。
  nativeEditStarted=false
  updatingValues=true
  try { refresh(deep(designer.getTemplate()),selectedName) }
  finally { updatingValues=false }
},{deep:true})
onActivated(()=>{active=true})
onDeactivated(()=>{active=false;canvasSignatureHover.pin();closeNative()})
onBeforeUnmount(()=>{alive=false;canvasSignatureHover.pin();closeNative();clearTimeout(selectionTimer);printer.dispose();designer?.destroy()})
defineExpose({snapshot,add,bind,tableColumns,selectedTableColumns,resize,print,preview,importDesign,replaceBackground,clearBackground,openNative,downloadPdf})
</script>

<template>
  <div ref="root" class="pdfme-print-designer" @pointerover="canvasSignatureHover.over" @pointerleave="canvasSignatureHover.leave"
    @pointerdown.capture="canvasSignatureHover.pin();markNativeEdit()" @keydown.capture="markNativeEdit" />
  <a-modal :open="!!nativeMode" :title="nativeMode ? nativeTitles[nativeMode] : ''"
    :width="nativeMode==='fonts' || nativeMode==='help' || nativeMode==='expression'?640:'min(1360px, 94vw)'"
    :mask-closable="false" force-render @cancel="closeNative">
    <div v-if="nativeMode==='form'" class="pdfme-native-toolbar">
      <a-space v-if="!trialPdf" wrap>
        <a-button size="small" :disabled="nativeBusy" @click="trialFile?.click()">导入试填数据</a-button>
        <a-button size="small" :disabled="nativeBusy" @click="exportTrial">导出试填数据</a-button>
        <a-button size="small" :disabled="nativeBusy" @click="resetTrial">恢复初始值</a-button>
        <input ref="trialFile" type="file" hidden accept=".json,application/json" @change="importTrial" />
      </a-space>
      <a-button v-if="trialPdf" size="small" @click="closeTrialPreview">返回试填</a-button>
    </div>
    <div v-if="nativeMode==='repeat'" class="pdfme-native-toolbar">
      <a-space wrap>
        <a-button size="small" @click="insertPageNumber">插入页码</a-button>
        <a-select size="small" :value="undefined" show-search option-filter-prop="label" placeholder="插入业务字段"
          :options="printDefinition(kind).fields.map(({key,label})=>({label,value:key}))" style="width:160px"
          @select="(key: unknown)=>insertRepeatedField(String(key))" />
      </a-space>
      <span>这一页上的元件会出现在每一张打印纸上。</span>
    </div>
    <div v-show="nativeMode==='form' || nativeMode==='viewer' || nativeMode==='repeat'" class="pdfme-native-body">
      <div ref="nativeRoot" class="pdfme-native-preview" :class="{ 'pdfme-native-inactive': trialPdf }" :inert="!!trialPdf"
        @pointerover="repeatSignatureHover.over" @pointerleave="repeatSignatureHover.leave" @pointerdown.capture="repeatSignatureHover.pin" />
      <iframe v-if="trialPdf" class="pdfme-native-preview" :src="trialPdf" title="试填 PDF 预览" />
    </div>
    <a-form v-if="nativeMode==='fonts'" layout="vertical">
      <a-tabs>
        <a-tab-pane key="output" tab="输出与文档属性">
          <div class="pdfme-output-grid">
            <a-form-item label="输出色彩"><a-radio-group v-model:value="outputDraft.colorType"><a-radio-button value="rgb">RGB</a-radio-button><a-radio-button value="cmyk">CMYK</a-radio-button></a-radio-group></a-form-item>
            <a-form-item label="文档语言"><a-select v-model:value="outputDraft.metadata.lang" :options="pdfLanguages" allow-clear placeholder="默认语言" /></a-form-item>
            <a-form-item v-for="{key,label} in pdfMetadataFields" :key="key" :label="label">
              <a-input v-model:value="outputDraft.metadata[key]" :aria-label="label" :maxlength="500" :placeholder="key==='keywords'?'多个关键词用逗号分隔':undefined" />
            </a-form-item>
            <a-form-item v-for="{key,label} in pdfMetadataDateFields" :key="key" :label="label">
              <a-date-picker v-model:value="outputDraft.metadata[key]" value-format="YYYY-MM-DD" placeholder="默认使用输出日期" style="width:100%" />
            </a-form-item>
          </div>
        </a-tab-pane>
        <a-tab-pane key="font" tab="字体">
          <a-form-item label="备用字体" extra="元件选用的字体缺少某个字时，使用备用字体。">
            <a-select v-model:value="outputDraft.fallbackFont" :options="fontOptions" />
          </a-form-item>
          <a-form-item label="完整嵌入字体" extra="默认只嵌入用到的字符。需要保留整个字库时，可选中对应字体。">
            <a-select v-model:value="outputDraft.fullFonts" mode="multiple" :options="fontOptions" allow-clear placeholder="选择需要完整嵌入的字体" />
          </a-form-item>
          <a-form-item label="自定义字体">
            <a-button @click="fontFile?.click()">添加字体</a-button>
            <input ref="fontFile" type="file" hidden accept=".ttf,.otf,.woff,.woff2" aria-label="添加自定义字体" @change="addFont" />
            <div v-for="(_,name) in outputDraft.fonts" :key="name" class="pdfme-font-row">
              <span>{{name}}</span><a-button size="small" danger @click="removeFont(String(name))">移除</a-button>
            </div>
          </a-form-item>
        </a-tab-pane>
      </a-tabs>
    </a-form>
    <a-form v-if="nativeMode==='expression'" layout="vertical">
      <a-form-item label="引用元件">
        <a-select :options="expressionFields" show-search option-filter-prop="label" placeholder="选择要引用的元件"
          @select="(value: unknown)=>{expressionDraft.content+=String(value)}" />
      </a-form-item>
      <a-form-item :label="expressionDraft.name+'的内容'" extra="应用后，内容会按原生表达式计算。也可以混排固定文字。">
        <a-textarea v-model:value="expressionDraft.content" :auto-size="{minRows:3,maxRows:8}" aria-label="计算文字内容" />
      </a-form-item>
    </a-form>
    <dl v-if="nativeMode==='help'" class="pdfme-design-help">
      <dt>放置和编辑元件</dt>
      <dd>从左侧工具栏拖到纸上。点选元件在右侧调样式，再点一次进入内容编辑。按住 Shift 缩放可保持比例。</dd>
      <dt>撤销、重做和复制</dt>
      <dd>在设计画布内使用 Ctrl/⌘+Z 撤销、Ctrl+Y 或 ⌘+Shift+Z 重做，Ctrl/⌘+C 和 Ctrl/⌘+V 复制粘贴。方向键可微调位置。</dd>
      <dt>固定内容与计算文字</dt>
      <dd>在文本元件属性里取消「可编辑」，可以用花括号引用同一模板的字段名或写计算式。固定页眉页脚提供「插入页码」。</dd>
      <dt>明细与分页</dt>
      <dd>表格、列表和设为「扩展」的文字需要可分页纸张。现成 PDF 底稿的页数和尺寸固定，仅可输出固定布局元件。要保留动态内容，请在「更多 PDF 功能」选择「改为可分页纸张」。</dd>
    </dl>
    <template #footer>
      <a-button @click="closeNative">{{nativeMode==='fonts' || nativeMode==='expression'?'取消':'关闭'}}</a-button>
      <a-button v-if="nativeMode==='fonts'" type="primary" @click="applyOutputSettings">应用设置</a-button>
      <a-button v-if="nativeMode==='expression'" type="primary" @click="applyExpression">应用计算文字</a-button>
      <a-button v-if="nativeMode==='repeat'" type="primary" @click="applyRepeat">应用页眉页脚</a-button>
      <template v-if="nativeMode==='form'">
        <a-button v-if="!trialPdf" :disabled="nativeBusy" @click="outputTrial('preview')">预览试填 PDF</a-button>
        <a-button :disabled="nativeBusy" @click="outputTrial('fillable')">下载试填可填写 PDF</a-button>
        <a-button type="primary" :loading="nativeBusy" @click="outputTrial('download')">下载试填 PDF</a-button>
      </template>
    </template>
  </a-modal>
</template>
<style scoped>
.pdfme-print-designer { width:100%; height:100%; min-width:0; min-height:0; }
.pdfme-native-toolbar { display:flex;gap:12px;align-items:center;justify-content:space-between;margin-bottom:10px;color:#536a87; }
.pdfme-native-body { display:grid;grid-template:minmax(0,1fr) / minmax(0,1fr);height:min(67vh, 800px); }
.pdfme-native-preview { grid-area:1 / 1;width:100%;height:100%;min-width:0;min-height:0;border:0; }
.pdfme-native-inactive { visibility:hidden; }
.pdfme-output-grid { display:grid;grid-template-columns:repeat(2,minmax(0,1fr));column-gap:16px; }
.pdfme-font-row { display:flex;align-items:center;gap:10px;margin-top:8px; }
.pdfme-design-help dt { font-weight:600; }
.pdfme-design-help dd { margin:3px 0 14px;color:#536a87; }
/* Moveable 依现有比例控制手柄尺寸。只放大签名的命中范围，保留手柄的原位置。 */
.zy-signature-selected :deep(.moveable-control.moveable-direction::after) {
  content:'';
  position:absolute;
  inset:-5px;
}
.zy-signature-selected :deep(.moveable-control.moveable-direction:hover) {
  box-shadow:0 0 0 4px #2458e633;
}
/* 签名组件由 pdfme 直接插入 DOM。两个挂载点共用按钮样式与逆缩放后的尺寸。 */
:is(.pdfme-print-designer, .pdfme-native-preview) :deep(.pdfme-signature-actions) {
  --signature-control-scale: 1;
  position:absolute;
  z-index:2;
  top:4px;
  right:4px;
  display:flex;
  gap:6px;
  transform:scale(var(--signature-control-scale));
  transform-origin:top right;
}
:is(.pdfme-print-designer, .pdfme-native-preview) :deep(.pdfme-signature-actions-outside) {
  top:auto;
  bottom:100%;
  transform-origin:bottom right;
}
:is(.pdfme-print-designer, .pdfme-native-preview) :deep(.pdfme-signature-actions button) {
  min-width:48px;
  min-height:34px;
  padding:0 9px;
  border:1px solid #d6dfeb;
  border-radius:6px;
  background:#fff;
  color:#2458e6;
  font-family:inherit;
  font-weight:500;
  font-size:13px;
  white-space:nowrap;
  cursor:pointer;
}
:is(.pdfme-print-designer, .pdfme-native-preview) :deep(.pdfme-signature-actions button:hover:not(:disabled)) {
  background:#edf3ff;
  border-color:#2458e6;
}
:is(.pdfme-print-designer, .pdfme-native-preview) :deep(.pdfme-signature-actions button:disabled) {
  color:#8794a7;
  background:#f4f6fa;
  cursor:default;
}
</style>
