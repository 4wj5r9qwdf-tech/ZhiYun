/*
 * 文件版本：1.0.0
 * 文件用途：验证客户订单打印单据来源、加工金额和 PDF 浏览器打印时序。
 * 功能目的：避免把已报价部分当成整单金额，避免重试后额外打开打印对话框。
 * 设计思路：模拟订单详情与浏览器 PDF 框架，保留真实数据映射和打印时序逻辑。
 * 实现方法：分别断言完整、部分和完全无价格的输出，并用时钟验证 PDF 加载成功、超时和取消。
 * 关键约束：使用内存中的示例订单和浏览器替身，不连接业务服务或真实打印设备。
 * 依赖与引用：frontend/src/utils/printComparison.ts；frontend/src/utils/printFrame.ts
 * 初始开发人员：待确认；初始开发时间：2026-12-19；当前责任人：待确认
 * 最近修改人员：待确认；最近修改时间：2026-12-19；AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，覆盖打印金额和超时清理。
 * 最近测试时间：2026-12-19；测试人员：待确认；测试状态：定向 DOM 回归见审查记录
 * 测试范围与记录位置：客户订单跨订单切换、加工金额和超时重试；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import { afterEach, expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import api from '../src/api'
import PrintTemplateComparison from '../src/views/PrintTemplateComparison.vue'
import { loadPrintOrder, passComparisonSource } from '../src/utils/printComparison'
import { createPdfPrinter } from '../src/utils/printFrame'

vi.mock('../src/api', () => ({ default: { get: vi.fn() } }))
vi.mock('../src/utils/perms', () => ({ can: () => true }))
vi.mock('../src/components/PrintPdfmeEditor.vue', () => ({__esModule: true, default: {render: () => null}}))

afterEach(() => {
  document.body.replaceChildren()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

test('客户订单打印仅在每条明细有加工单价时合计，对无价格的明细保持空白', async () => {
  const details = [
    { productionMode: 'single', quantity: 3, unitPrice: '0.10' },
    { productionMode: 'combined', quantity: 2, setSpecId: '11', unitPrice: '1.25' },
  ]
  const load = async lines => {
    api.get.mockResolvedValueOnce({ code: 200, data: { document: { pos: [{ number: 'QA', lines }] } } })
    return await loadPrintOrder('123')
  }

  const complete = await load(details)
  expect(complete.values.total).toBe('3 件 / 2 套')
  expect(complete.values.totalAmount).toBe('¥2.80')
  expect(complete.rows.map(row => row.amount)).toEqual(['¥0.30', '¥2.50'])

  const partial = await load([details[0], { ...details[1], unitPrice: undefined }])
  expect(partial.rows.map(row => row.amount)).toEqual(['¥0.30', ''])
  expect(partial.values.totalAmount).toBe('')

  const hidden = await load(details.map(line => ({ ...line, unitPrice: undefined })))
  expect(hidden.rows.map(row => row.price)).toEqual(['', ''])
  expect(hidden.values.totalAmount).toBe('')
})

test('对照 PDF 订单甲后从订单乙进入同一页面，打开模板读取乙', async () => {
  const router=createRouter({history:createMemoryHistory(),routes:[
    {path:'/pdf',name:'PrintPdfmeComparison',component:PrintTemplateComparison},
  ]})
  api.get.mockReset().mockImplementation(async url=>{
    if (url==='/system/print-templates') return {code:200,data:{rows:[],total:0}}
    const id=url.split('/').at(-1)
    return {code:200,data:{orderNo:id==='11'?'订单甲':'订单乙',document:{}}}
  })
  passComparisonSource({owner:sessionStorage.getItem('userId') || '',engine:'pdfme',kind:'order',record:{id:'11',label:'订单甲',data:{}}})
  await router.push({name:'PrintPdfmeComparison',query:{orderId:'11',compare:'1'}})
  const page=mount(PrintTemplateComparison,{props:{engine:'pdfme'},global:{plugins:[router],stubs:{FoundationTable:true}}})
  try {
    const state=page.vm.$.setupState
    state.setupDesign('order','客户订单样张')
    await flushPromises()
    expect(state.source.values.orderNo).toBe('订单甲')

    api.get.mockClear()
    await router.push({name:'PrintPdfmeComparison',query:{orderId:'22'}})
    await flushPromises()
    expect(state.stage).toBe('list')
    state.setupDesign('order','客户订单样张')
    await flushPromises()
    expect(api.get).toHaveBeenCalledWith('/order/customer-orders/22')
    expect(api.get).not.toHaveBeenCalledWith('/order/customer-orders/11')
    expect(state.source.values.orderNo).toBe('订单乙')
  } finally {
    page.unmount()
  }
})

test('PDF 框架超时后的迟到加载不会触发打印，重试只弹出一次并释放资源', async () => {
  vi.useFakeTimers()
  // Happy DOM 禁止真实 iframe 加载，复用 DOM 事件和节点管理，手动投递 load。
  const createElement = document.createElement.bind(document)
  vi.spyOn(document, 'createElement').mockImplementation((name, options) =>
    createElement(name === 'iframe' ? 'pdf-test-frame' : name, options))
  const activeFrame = () => document.querySelector('pdf-test-frame')
  const printer = createPdfPrinter()
  const blob = new Blob(['PDF'], { type: 'application/pdf' })
  const timedOut = expect(printer.print(blob)).rejects.toThrow('打印稿加载超时')
  const lateFrame = activeFrame()
  const latePrint = vi.fn()
  Object.defineProperty(lateFrame, 'contentWindow', {value: { focus: vi.fn(), print: latePrint }})
  await vi.advanceTimersByTimeAsync(8_000)
  await timedOut
  lateFrame.dispatchEvent(new Event('load'))
  await vi.advanceTimersByTimeAsync(400)
  expect(latePrint).not.toHaveBeenCalled()
  expect(activeFrame()).toBeNull()

  const retried = printer.print(blob)
  const currentFrame = activeFrame()
  const currentPrint = vi.fn()
  Object.defineProperty(currentFrame, 'contentWindow', {value: { focus: vi.fn(), print: currentPrint }})
  currentFrame.dispatchEvent(new Event('load'))
  await vi.advanceTimersByTimeAsync(400)
  await retried
  expect(currentPrint).toHaveBeenCalledOnce()
  printer.dispose()
  expect(activeFrame()).toBeNull()
})
