/*
 * 文件版本：1.1.0
 * 文件用途：验证 pdfme 签名历史在渲染器更新前后的行为。
 * 功能目的：覆盖签名撤销，以及悬停预选和原有选择的切换。
 * 设计思路：用替身触发原生签名提交，并模拟 pdfme 每次变更后重建字段内容。
 * 实现方法：挂载签名 DOM 替身，按实际重绘顺序断言每次内容与原来的选择
 * 关键约束：不依赖真实签字、系统剪贴板或外部服务
 * 依赖与引用：frontend/src/utils/pdfmeSignature.ts；frontend/vitest.config.ts。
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
 * 测试范围与记录位置：签名撤销、清空与悬停缩放；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import { expect, test, vi } from 'vitest'
import { pdfmeSignature } from '../src/utils/pdfmeSignature.ts'
import { createSignatureResizeHover } from '../src/utils/pdfmeSignatureResize.ts'

vi.mock('@pdfme/schemas', () => ({
  signature: {
    ui({ rootElement, mode, onChange }) {
      if (mode === 'viewer') return
      const clear = document.createElement('button')
      clear.addEventListener('click', () => onChange({ key: 'content', value: '' }))
      rootElement.append(clear)
      rootElement.addEventListener('test-stroke', (event) => onChange({ key: 'content', value: event.detail }))
    },
  },
}))

test('签名重建画布后仍可逐笔撤销和恢复清空，外部换值后重新记录', async () => {
  const rootElement = document.createElement('div')
  let content = '已有签名'
  const onChange = vi.fn((change) => { content = change.value })
  const render = async () => {
    rootElement.dispatchEvent(new Event('beforeRemove'))
    rootElement.replaceChildren()
    await pdfmeSignature.ui({ rootElement, value: content, mode: 'form', schema: {}, onChange })
  }
  const undo = () => rootElement.querySelector('.pdfme-signature-actions button:first-child')
  const clear = () => rootElement.querySelector('.pdfme-signature-actions button:last-child')

  await render()
  expect(undo().disabled).toBe(true)
  for (const value of ['增加第一笔', '增加第二笔']) {
    rootElement.firstElementChild.dispatchEvent(new CustomEvent('test-stroke', { detail: value }))
    await render()
  }
  undo().click()
  expect(content).toBe('增加第一笔')
  await render()
  clear().click()
  expect(content).toBe('')
  await render()
  undo().click()
  expect(content).toBe('增加第一笔')
  await render()
  undo().click()
  expect(content).toBe('已有签名')

  content = '外部载入签名'
  await render()
  expect(undo().disabled).toBe(true)
  expect(clear().disabled).toBe(false)
})

test('悬停签名时临时选中，离开恢复原选择，开始操作后保留签名选择', () => {
  vi.useFakeTimers()
  const root = document.createElement('div')
  root.innerHTML = '<div class="pdfme-designer-canvas"><div id="signature" class="selectable"><span data-zy-pdfme-signature="viewer"></span></div></div>'
  let schemas = [{schemaId:'text',type:'text'}]
  const designer = {
    getPageCursor: () => 0,
    getSelectedSchemas: () => schemas,
    selectSchemas: vi.fn((targets) => {
      schemas = [targets].flat().map(({schemaId})=>({schemaId,type:schemaId==='signature'?'signature':'text'}))
      hover.selectionChanged({schemas})
    }),
  }
  const hover = createSignatureResizeHover(()=>designer,()=>root)
  const signature = root.querySelector('[data-zy-pdfme-signature]')
  const event = {pointerType:'mouse',buttons:0,target:signature}
  try {
    hover.over(event)
    expect(root.classList.contains('zy-signature-selected')).toBe(true)
    hover.leave()
    vi.runAllTimers()
    expect(schemas[0].schemaId).toBe('text')

    hover.over(event)
    hover.pin()
    hover.leave()
    vi.runAllTimers()
    expect(schemas[0].schemaId).toBe('signature')
  }finally{
    hover.pin()
    vi.useRealTimers()
  }
})
