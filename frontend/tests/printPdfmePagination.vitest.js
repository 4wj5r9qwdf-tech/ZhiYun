/*
 * 文件版本：1.2.0
 * 文件用途：回归验证 pdfme 画布取样、模板保存与长表格输出。
 * 功能目的：画布限制明细行后，确保预览和打印仍收到完整数据。
 * 设计思路：隔离原生设计器与打印窗口，通过组件入口核对传入数据。
 * 实现方法：模拟选择长订单、预览、打印及保存，断言样例和输出明细。
 * 关键约束：以渲染参数断言业务明细数量；实际 PDF 生成另由 Node 用例覆盖
 * 依赖与引用：frontend/src/components/PrintPdfmeEditor.vue；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md。
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-16
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审验证固定 PDF 底稿禁止输出表格、列表和扩展文字。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
 * 测试范围与记录位置：画布取样、预览、打印及保存；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import { afterEach, expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { PDFDocument } from '@pdfme/pdf-lib'
import { list, multiVariableText, table, text } from '@pdfme/schemas'
import { message } from 'ant-design-vue'
import PrintPdfmeEditor from '../src/components/PrintPdfmeEditor.vue'

const output = vi.hoisted(() => ({ generate: vi.fn(async () => new Uint8Array([0])), generateForm: vi.fn(async () => new Uint8Array([0])), print: vi.fn(), native: vi.fn() }))
let canvas

vi.mock('@pdfme/ui', () => ({
  Form: class { constructor() { output.native() } destroy() {} },
  Viewer: class { constructor() { output.native() } destroy() {} },
  Designer: class {
    constructor({ template }) { canvas = template }
    onChangeSelection() {}
    onChangeTemplate() {}
    getTemplate() { return canvas }
    getPageCursor() { return 0 }
    updateTemplate(template) { canvas = template }
    updateOptions() {}
    destroy() {}
  },
}))
vi.mock('@pdfme/generator', () => ({ generate: output.generate, generateForm: output.generateForm }))
vi.mock('../src/utils/printFrame', () => ({
  createPdfPrinter: () => ({ print: output.print, dispose() {} }),
}))

let wrapper
afterEach(() => {
  wrapper?.unmount()
  vi.unstubAllGlobals()
  vi.clearAllMocks()
})

test('长订单只在画布显示前三行，预览与打印使用可自动分页的全量明细', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => ({ ok: true, arrayBuffer: async () => new ArrayBuffer(0) })))
  const source = { values: { title: '客户订单', orderNo: 'ORD-分页验收' }, rows: [] }
  wrapper = mount(PrintPdfmeEditor, {
    props: { kind: 'order', source, frame: { width: 210, height: 297, margins: [12, 12, 12, 12] } },
  })
  await flushPromises()
  expect(wrapper.emitted('ready')).toEqual([[true]])

  const rows = Array.from({ length: 84 }, (_, index) => ({ po: `PO-${index + 1}`, style: '款式甲', qty: '5 件' }))
  await wrapper.setProps({ source: { ...source, rows } })
  const canvasTable = () => canvas.schemas[0].find((item) => item.type === 'table')
  expect(JSON.parse(canvasTable().content).map(([po]) => po)).toEqual(['PO-1', 'PO-2', 'PO-3'])

  await wrapper.vm.preview()
  await wrapper.vm.print()
  expect(output.print).toHaveBeenCalledOnce()
  expect(output.generate).toHaveBeenCalledTimes(2)
  for (const [{ template, inputs }] of output.generate.mock.calls) {
    expect(template.basePdf).toEqual({ width: 210, height: 297, padding: [12, 12, 12, 12] })
    const table = template.schemas[0].find((item) => item.type === 'table')
    expect(table.repeatHead).toBe(true)
    expect(JSON.parse(inputs[0][table.name])).toEqual(rows.map(({ po, style, qty }) => [po, style, '', qty, '']))
    expect(inputs[0]['订单编号']).toBe('ORD-分页验收')
  }

  expect(JSON.parse(canvasTable().content)).toHaveLength(3)
  const savedTable = wrapper.vm.snapshot().schemas[0].find((item) => item.type === 'table')
  expect(savedTable.content).toBeUndefined()
  expect(savedTable.zyColumns).toContain('po')
})

async function mountFixedPaper(schemas, rows = []) {
  vi.stubGlobal('fetch',vi.fn(async()=>({ok:true,arrayBuffer:async()=>new ArrayBuffer(0)})))
  const pdf=await PDFDocument.create()
  pdf.addPage([595,842]).drawText('QA sheet')
  const basePdf=await pdf.saveAsBase64({dataUri:true})
  wrapper=mount(PrintPdfmeEditor,{props:{
    kind:'order',source:{values:{title:'客户订单'},rows},frame:{width:210,height:297,margins:[12,12,12,12]},
    initial:{basePdf,schemas:[schemas]},
  }})
  await flushPromises()
  expect(wrapper.emitted('ready')).toEqual([[true]])
  return basePdf
}

test('固定 PDF 底稿的动态表格统一拒绝预览、打印、下载和原生表单，再转可分页纸张输出完整数据', async()=>{
  const rows=Array.from({length:84},(_,index)=>({po:'PO-'+(index+1)}))
  const detail={...structuredClone(table.propPanel.defaultSchema),name:'订单明细',zyColumns:['po'],position:{x:12,y:80}}
  await mountFixedPaper([detail],rows)

  const prompt='改为可分页纸张'
  const error=vi.spyOn(message,'error').mockImplementation(()=>{})
  try {
    await expect(wrapper.vm.preview()).rejects.toThrow(prompt)
    await expect(wrapper.vm.print()).rejects.toThrow(prompt)
    await expect(wrapper.vm.downloadPdf('订单')).rejects.toThrow(prompt)
    await expect(wrapper.vm.downloadPdf('订单',true)).rejects.toThrow(prompt)
    await wrapper.vm.openNative('viewer')
    await wrapper.vm.openNative('form')
    expect(error.mock.calls.map(([content])=>content)).toEqual([expect.stringContaining(prompt),expect.stringContaining(prompt)])
    expect(output.generate).not.toHaveBeenCalled()
    expect(output.generateForm).not.toHaveBeenCalled()
    expect(output.print).not.toHaveBeenCalled()
    expect(output.native).not.toHaveBeenCalled()
  } finally { error.mockRestore() }

  await wrapper.vm.clearBackground()
  await wrapper.vm.preview()
  const [draft]=output.generate.mock.lastCall
  expect(typeof draft.template.basePdf).toBe('object')
  expect(JSON.parse(draft.inputs[0]['订单明细'])).toEqual(rows.map(row=>[row.po]))
})

test.each([
  ['列表',{...list.propPanel.defaultSchema,content:JSON.stringify(Array.from({length:84},(_,index)=>'第 '+(index+1)+' 项'))}],
  ['扩展文字',{...text.propPanel.defaultSchema,overflow:'expand'}],
  ['扩展多变量文字',{...multiVariableText.propPanel.defaultSchema,overflow:'expand'}],
])('固定 PDF 底稿阻止输出%s',async(_label,element)=>{
  const schema={...structuredClone(element),name:'动态元件',position:{x:12,y:80}}
  await mountFixedPaper([schema])
  await expect(wrapper.vm.preview()).rejects.toThrow('改为可分页纸张')
  await expect(wrapper.vm.downloadPdf('固定底稿',true)).rejects.toThrow('改为可分页纸张')
  expect(output.generate).not.toHaveBeenCalled()
  expect(output.generateForm).not.toHaveBeenCalled()
})

test('固定 PDF 底稿上的静态文字继续支持普通和可填写 PDF', async()=>{
  const title={...structuredClone(text.propPanel.defaultSchema),name:'标题',content:'固定底稿',position:{x:12,y:20},readOnly:true}
  const basePdf=await mountFixedPaper([title])
  await wrapper.vm.preview()
  await wrapper.vm.openNative('form')
  const click=vi.spyOn(HTMLAnchorElement.prototype,'click').mockImplementation(()=>{})
  try { await wrapper.vm.downloadPdf('静态底稿',true) }
  finally { click.mockRestore() }
  expect(output.generate.mock.lastCall[0].template.basePdf).toBe(basePdf)
  expect(output.generateForm.mock.lastCall[0].template.schemas[0][0].content).toBe('固定底稿')
  expect(output.native).toHaveBeenCalledOnce()
})
