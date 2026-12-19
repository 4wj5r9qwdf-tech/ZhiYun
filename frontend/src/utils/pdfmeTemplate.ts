/*
 * 文件版本：1.2.0
 * 文件用途：统一登记 pdfme 原生元件和织云 PDF 模板的文件交互。
 * 功能目的：使设计、表单试填、预览和 PDF 生成使用同一套官方元件。
 * 设计思路：所有渲染入口共享同一套官方元件与模板结构
 * 实现方法：校验本地模板和底稿，按原生模板结构保存扩展设置。
 * 关键约束：导入前校验模板、字体和底稿结构；不随模板保存试填业务信息
 * 依赖与引用：@pdfme/common、@pdfme/schemas、@pdfme/pdf-lib；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md。
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-16
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审补齐文件头。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
 * 测试范围与记录位置：模板校验、元件注册与实际 PDF 生成；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import { checkTemplate, isBlankPdf, pt2mm, type ColorType, type GeneratorOptions, type Template } from '@pdfme/common'
import { barcodes, checkbox, circleMark, date, dateTime, ellipse, image, line, list,
  multiVariableText, radioGroup, rectangle, select, svg, table, text, time } from '@pdfme/schemas'
import type { Layout } from './printComparison'
import { pdfmeSignature } from './pdfmeSignature.ts'

// 原生组件使用相同的注册表。模板以元件类型标识保存，中文名称只用于工具栏。
export const pdfmePlugins = {
  文字: text, 多变量文字: multiVariableText, 列表: list, 表格: table, 图片: image, 签名: pdfmeSignature, SVG图片: svg,
  直线: line, 矩形: rectangle, 椭圆: ellipse, 日期: date, 时间: time, 日期时间: dateTime,
  下拉选择: select, 单选: radioGroup, 复选框: checkbox, 圈选标记: circleMark,
  二维码: barcodes.qrcode, Code128: barcodes.code128, Code39: barcodes.code39, EAN13: barcodes.ean13,
  EAN8: barcodes.ean8, ITF14: barcodes.itf14, UPCA: barcodes.upca, UPCE: barcodes.upce,
  GS1DataMatrix: barcodes.gs1datamatrix, PDF417: barcodes.pdf417, NW7: barcodes.nw7, 日本邮政码: barcodes.japanpost,
}
export const pdfmeBindingTypes = new Set(['text','image','date','dateTime','time',...Object.keys(barcodes)])
const schemaTypes = new Set(Object.values(pdfmePlugins).map((plugin)=>plugin.propPanel.defaultSchema.type))
const maxTemplateBytes = 12_000_000
const pdfPrefix = 'data:application/pdf;base64,'
const fontMime = /^data:font\/(?:ttf|otf|woff|woff2);base64,/
export const pdfMetadataFields = [
  { key:'title', label:'文档标题' }, { key:'author', label:'作者' }, { key:'subject', label:'主题' },
  { key:'creator', label:'创作工具' }, { key:'producer', label:'生成工具' }, { key:'keywords', label:'关键词' },
] as const
export const pdfLanguages = [
  { value:'zh', label:'简体中文' }, { value:'zh-TW', label:'繁体中文' }, { value:'en', label:'英语' },
  { value:'ja', label:'日语' }, { value:'ko', label:'韩语' }, { value:'de', label:'德语' },
  { value:'fr', label:'法语' }, { value:'es', label:'西班牙语' }, { value:'it', label:'意大利语' },
  { value:'pl', label:'波兰语' }, { value:'th', label:'泰语' }, { value:'tr', label:'土耳其语' },
  { value:'ar', label:'阿拉伯语' },
] satisfies Array<{value:NonNullable<GeneratorOptions['lang']>;label:string}>
type MetadataField = typeof pdfMetadataFields[number]['key']
export const pdfMetadataDateFields = [
  {key:'creationDate',label:'文档创建日期'}, {key:'modificationDate',label:'文档修改日期'},
] as const
type MetadataDateField = typeof pdfMetadataDateFields[number]['key']
export type PdfMetadata = Partial<Record<MetadataField|MetadataDateField,string>> & { lang?:GeneratorOptions['lang'] }
export type PdfmeDesign = Template & {
  zyFonts?:Record<string,string>; zyColorType?:ColorType; zyMetadata?:PdfMetadata;
  zyFallbackFont?:string; zyFullFonts?:string[];
}
type BoundTable = typeof table.propPanel.defaultSchema & { zyColumns?: string[] }

export function pdfMetadataOptions(metadata:PdfMetadata):GeneratorOptions {
  // 界面用一行录入关键词，原生生成器接收去空白后的数组。
  const {keywords,creationDate,modificationDate,...fields}=metadata
  return {...fields,
    keywords:keywords?.split(/[,，;；]/).map((word)=>word.trim()).filter(Boolean),
    creationDate:creationDate ? new Date(creationDate+'T00:00:00') : undefined,
    modificationDate:modificationDate ? new Date(modificationDate+'T00:00:00') : undefined,
  }
}

export function readPdfTrialInputs(value:unknown, template:Template):Record<string,string> {
  if (!value || typeof value!=='object' || Array.isArray(value)) throw Error('请选择本功能导出的试填数据 JSON')
  const editable=new Set(template.schemas.flat().filter((item)=>!item.readOnly).map((item)=>item.name))
  const entries=Object.entries(value)
  // 导入仅接收当前模板的可编辑字段，固定文字和业务表达式的值由当前模板继续提供。
  if (!entries.length || entries.some(([name,content])=>!editable.has(name) || typeof content!=='string'))
    throw Error('试填数据与当前模板的可编辑字段不一致')
  return Object.fromEntries(entries)
}

export function applyPdfmeBusinessColumns(schema:BoundTable,keys:string[],labels:Record<string,string>) {
  // 已绑定的列按业务字段找原位置。首次绑定原生表格时按原列位置复用样式。
  const previous=schema.zyColumns
  const indexes=keys.map((key,index)=>previous ? previous.indexOf(key) : index)
  const defaultWidth=100/Math.max(schema.headWidthPercentages.length,keys.length)
  const widths=indexes.map((index)=>schema.headWidthPercentages[index] || defaultWidth)
  const total=widths.reduce((sum,width)=>sum+width,0)
  schema.head=keys.map((key,index)=>(previous && schema.head[indexes[index]]) ?? labels[key] ?? key)
  schema.headWidthPercentages=widths.map(width=>width*100/total)
  schema.zyColumns=[...keys]
  // pdfme 把列对齐、图片和单元格类型以列索引存储，重排时随字段迁移。
  schema.columnStyles=Object.fromEntries(Object.entries(schema.columnStyles ?? {}).map(([style,values])=>[
    style,Object.fromEntries(indexes.flatMap((index,next)=>values[index]===undefined ? [] : [[next,values[index]]])),
  ]))
}

export function checkPdfmeDesign(design:unknown):PdfmeDesign {
  // 模板可携带嵌入资源，采用与服务端相同的总容量上限。
  if(new Blob([JSON.stringify(design)]).size>maxTemplateBytes) throw Error('PDF 模板超过 12 MB，请压缩底稿、图片或字体')
  checkTemplate(design as Template)
  const value=design as PdfmeDesign
  if(value.schemas.length===0 || value.schemas.length>100) throw Error('PDF 模板须包含 1 至 100 页')
  if(!isBlankPdf(value.basePdf) && (typeof value.basePdf!=='string' || !value.basePdf.startsWith(pdfPrefix)))
    throw Error('请上传本地 PDF 底稿，模板内的底稿须为嵌入的 PDF 数据')
  const elements=[...value.schemas.flat(),...(isBlankPdf(value.basePdf) ? value.basePdf.staticSchema ?? [] : [])]
  const unsupported=elements.find((schema)=>!schemaTypes.has(schema.type))
  if(unsupported) throw Error('当前版本无法识别模板元件：'+unsupported.type)
  if(value.zyColorType!==undefined && !['rgb','cmyk'].includes(value.zyColorType)) throw Error('PDF 色彩模式无效')
  if(value.zyFonts!==undefined && (!value.zyFonts || typeof value.zyFonts!=='object' || Array.isArray(value.zyFonts)
    || Object.keys(value.zyFonts).length>10 || Object.entries(value.zyFonts).some(([name,data])=>
      !name.trim() || ['__proto__','constructor','prototype','思源黑体','Roboto'].includes(name) || typeof data!=='string' || !fontMime.test(data))))
    throw Error('PDF 模板的自定义字体配置无效')
  const fontNames=new Set(['思源黑体','Roboto',...Object.keys(value.zyFonts ?? {})])
  if((value.zyFallbackFont!==undefined && !fontNames.has(value.zyFallbackFont)) ||
    (value.zyFullFonts!==undefined && (!Array.isArray(value.zyFullFonts) || value.zyFullFonts.some((name)=>!fontNames.has(name)))))
    throw Error('PDF 模板的备用字体或完整嵌入字体无效')
  if(value.zyMetadata!==undefined) {
    const allowed=new Set<string>(['lang',...pdfMetadataFields.map(({key})=>key),...pdfMetadataDateFields.map(({key})=>key)])
    if(!value.zyMetadata || typeof value.zyMetadata!=='object' || Array.isArray(value.zyMetadata) ||
      Object.entries(value.zyMetadata).some(([key,field])=>!allowed.has(key) || typeof field!=='string' || field.length>500) ||
      (value.zyMetadata.lang!==undefined && !pdfLanguages.some(({value:lang})=>lang===value.zyMetadata?.lang)) ||
      pdfMetadataDateFields.some(({key})=>{
        const date=value.zyMetadata?.[key]
        return date && (!/^\d{4}-\d{2}-\d{2}$/.test(date) || !Number.isFinite(Date.parse(date)) ||
          new Date(date).toISOString().slice(0,10)!==date)
      }))
      throw Error('PDF 文档属性无效')
  }
  return value
}

export async function pdfBackgroundPages(basePdf:string) {
  const { PDFDocument } = await import('@pdfme/pdf-lib')
  const pdf = await PDFDocument.load(basePdf)
  const pages=pdf.getPages()
  if(pages.length===0 || pages.length>100) throw Error('PDF 底稿须包含 1 至 100 页')
  // 底稿可混合纸型，页尺寸由原生引擎保留。头部纸张信息显示第一页的裁切尺寸。
  const page=pages[0]
  const {width,height}=page.getCropBox()
  const turned=page.getRotation().angle%180!==0
  const frame:Layout['frame']={width:pt2mm(turned?height:width),height:pt2mm(turned?width:height),margins:[0,0,0,0]}
  checkPdfmeFrame(frame)
  // 有些空白 PDF 页省略了内容流。补透明内容后，原生生成器可以正常嵌入这些页。
  const blankPages=pages.filter((item)=>!item.node.Contents())
  for(const item of blankPages) item.drawText(' ',{x:0,y:0,opacity:0})
  return {length:pages.length,frame,basePdf:blankPages.length ? await pdf.saveAsBase64({dataUri:true}) : basePdf}
}

export function checkPdfmeFrame(frame:Layout['frame']) {
  const {width,height,margins:[top,right,bottom,left]}=frame
  if(![width,height,top,right,bottom,left].every(Number.isFinite) || width<20 || height<20 || width>1000 || height>1000
    || Math.min(top,right,bottom,left)<0 || top+bottom+8>=height || left+right+8>=width) throw Error('纸张尺寸或页边距超出打印模板支持的范围')
}

export async function readPdfmeFile(file:File, type:string) {
  // Base64 膨胀约三分之一。先检查文件大小，避免把超限资源读进设计器。
  if(file.size>Math.floor(maxTemplateBytes*0.75)) throw Error('文件过大，请将资源压缩至 9 MB 以内')
  return await new Promise<string>((resolve,reject)=>{
    const reader=new FileReader()
    reader.onload=()=>resolve(String(reader.result))
    reader.onerror=()=>reject(Error('无法读取所选文件'))
    reader.readAsDataURL(new Blob([file],{type}))
  })
}
