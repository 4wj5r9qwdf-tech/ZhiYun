/*
 * 文件版本：1.1.0
 * 文件用途：验证 pdfme 官方元件注册和原生模板输出。
 * 功能目的：校验官方元件全量接入，实际生成整页 PDF 和可填写表单。
 * 设计思路：使用本地依赖的官方模板默认值与实况示例，无需登录或调用业务数据。
 * 实现方法：校验模板注册和输入，再运行 PDF 底层并读取文件结果
 * 关键约束：仅使用本地构造的表单及数据，避免调用业务接口
 * 依赖与引用：frontend/src/utils/pdfmeTemplate.ts；@pdfme/generator；@pdfme/pdf-lib。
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
 * 测试范围与记录位置：官方元件注册和实际 PDF 输出；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import * as native from '@pdfme/schemas'
import { generate, generateForm } from '@pdfme/generator'
import { PDFDocument, PDFName } from '@pdfme/pdf-lib'
import { getInputFromTemplate } from '@pdfme/common'
import { applyPdfmeBusinessColumns, checkPdfmeDesign, pdfBackgroundPages, pdfmePlugins, pdfMetadataOptions, readPdfTrialInputs } from '../src/utils/pdfmeTemplate.ts'

const registered = Object.values(pdfmePlugins)
const blank = { width:210,height:297,padding:[12,12,12,12] }

test('设计器注册全部官方元件并可以生成每个元件的 PDF 页', async () => {
  const builtins = [...Object.values(native).filter(plugin=>plugin?.propPanel),...Object.values(native.barcodes)]
  const types = plugins=>plugins.map(plugin=>plugin.propPanel.defaultSchema.type).sort()
  assert.deepEqual(types(registered),types(builtins))
  const template = { basePdf:blank,schemas:registered.map(plugin=>[
    {...structuredClone(plugin.propPanel.defaultSchema),name:plugin.propPanel.defaultSchema.type,position:{x:15,y:25}},
  ]) }
  assert.doesNotThrow(()=>checkPdfmeDesign(structuredClone(template)))
  const data = await generate({template,inputs:getInputFromTemplate(template),plugins:pdfmePlugins})
  const pdf = await PDFDocument.load(data)
  assert.equal(pdf.getPageCount(),registered.length)
})

test('导入底稿保留 PDF 原始纸张，固定页眉页脚和交互表单使用原生渲染', async () => {
  const base=await PDFDocument.create()
  base.addPage([300,400])
  const basePdf=await base.saveAsBase64({dataUri:true})
  const background=await pdfBackgroundPages(basePdf)
  assert.equal(background.length,1)
  assert.throws(()=>checkPdfmeDesign({basePdf:'https://example.com/template.pdf',schemas:[[]]}),/本地 PDF/)
  const item={...native.text.propPanel.defaultSchema,name:'OrderNo',position:{x:15,y:35}}
  const footer={...item,name:'Footer',readOnly:true,content:'ERP {currentPage}/{totalPages}',position:{x:15,y:272}}
  const sample={schemas:[[item]],basePdf:{...blank,staticSchema:[footer]}}
  const form=await generateForm({template:sample,inputs:[{OrderNo:'QA-01'}],plugins:pdfmePlugins})
  const pdf=await PDFDocument.load(form)
  assert.equal(pdf.getForm().getTextField('OrderNo').getText(),'QA-01')
  const description=await generate({template:{basePdf:background.basePdf,schemas:[[item]]},inputs:[{OrderNo:'QA-02'}],plugins:pdfmePlugins})
  assert.deepEqual((await PDFDocument.load(description)).getPage(0).getSize(),{width:300,height:400})
})

test('重排业务明细列时保留自定义表头、列宽和各列原生样式', () => {
  const schema = {...structuredClone(native.table.propPanel.defaultSchema),zyColumns:['po','style','qty'],
    head:['客户 PO','商品款式','数量'],headWidthPercentages:[25,40,35],
    columnStyles:{alignment:{0:'left',2:'right'},verticalAlignment:{1:'top'},cellType:{1:'image'},imageHeight:{1:22}}}
  applyPdfmeBusinessColumns(schema,['qty','style','po'],{po:'PO',style:'款式',qty:'数量'})
  assert.deepEqual(schema.head,['数量','商品款式','客户 PO'])
  assert.deepEqual(schema.headWidthPercentages,[35,40,25])
  assert.deepEqual(schema.columnStyles,{alignment:{0:'right',2:'left'},verticalAlignment:{1:'top'},cellType:{1:'image'},imageHeight:{1:22}})
  applyPdfmeBusinessColumns(schema,['style','remark'],{style:'款式',remark:'订单备注'})
  assert.deepEqual(schema.head,['商品款式','订单备注'])
  assert.deepEqual(schema.columnStyles,{alignment:{},verticalAlignment:{0:'top'},cellType:{0:'image'},imageHeight:{0:22}})
  assert.ok(Math.abs(schema.headWidthPercentages.reduce((a,b)=>a+b,0)-100)<1e-9)
})

test('试填 JSON 只允许当前可编辑字段，PDF 文档属性随普通输出和可填写输出生效', async () => {
  const field={...native.text.propPanel.defaultSchema,name:'Quantity',position:{x:15,y:20}}
  const total={...field,name:'Total',readOnly:true,content:'{Number(Quantity)*2}',position:{x:15,y:34}}
  const template={basePdf:blank,schemas:[[field,total]],zyMetadata:{title:'QA PDF',author:'QA',keywords:'sample，order',lang:'zh',
    creationDate:'2026-01-15'}}
  const inputs=readPdfTrialInputs({Quantity:'21'},template)
  assert.deepEqual(inputs,{Quantity:'21'})
  assert.throws(()=>readPdfTrialInputs({Total:'100'},template),/可编辑字段/)
  assert.throws(()=>readPdfTrialInputs({Quantity:21},template),/可编辑字段/)
  assert.throws(()=>checkPdfmeDesign({...template,zyMetadata:{lang:'unknown'}}),/文档属性/)
  assert.throws(()=>checkPdfmeDesign({...template,zyMetadata:{creationDate:'2026-02-31'}}),/文档属性/)
  assert.throws(()=>checkPdfmeDesign({...template,zyFallbackFont:'Missing'}),/备用字体/)
  const options=pdfMetadataOptions(checkPdfmeDesign(template).zyMetadata)
  assert.deepEqual(options.keywords,['sample','order'])
  for(const output of [generate,generateForm]) {
    const pdf=await PDFDocument.load(await output({template,inputs:[inputs],options,plugins:pdfmePlugins}))
    assert.equal(pdf.getTitle(),'QA PDF')
    assert.equal(pdf.getAuthor(),'QA')
    assert.equal(pdf.catalog.get(PDFName.of('Lang'))?.decodeText(),'zh')
    assert.equal(pdf.getCreationDate()?.getTime(),new Date('2026-01-15T00:00:00').getTime())
  }
})
