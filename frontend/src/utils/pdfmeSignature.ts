/*
 * 文件版本：1.1.0
 * 文件用途：为 pdfme 原生签名元件提供撤销和清空按钮。
 * 功能目的：设计模板和试填时可以逐笔撤销，也可以恢复刚清空的签名。
 * 设计思路：继续使用原生签名画布和 PNG，按字段的渲染容器保留近期签名历史。
 * 实现方法：拦截原生内容变更记录前一个值，再通过同一接口写回撤销结果。
 * 关键约束：历史仅随当前渲染容器和字段保留，撤销沿用原生内容提交接口
 * 依赖与引用：@pdfme/common、@pdfme/schemas；frontend/src/components/PrintPdfmeEditor.vue；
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
 * 测试范围与记录位置：签名撤销、清空和内容重绘；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import type { Plugin, Schema } from '@pdfme/common'
import { signature } from '@pdfme/schemas'

type SignatureHistory = { value: string; previous: string[] }
const historyByField = new WeakMap<HTMLElement, SignatureHistory>()
const historyLimit = 20

export const pdfmeSignature: Plugin<Schema> = {
  ...signature,
  async ui(args) {
    const { rootElement, value, mode, schema, onChange, tabIndex, stopEditing } = args
    rootElement.dataset.zyPdfmeSignature=mode
    rootElement.addEventListener('beforeRemove',()=>{ delete rootElement.dataset.zyPdfmeSignature },{once:true})
    if (!onChange || mode === 'viewer' || (mode === 'form' && schema.readOnly)) {
      await signature.ui(args)
      return
    }

    // pdfme 会在每次内容变化后重建画布。按字段容器保留历史，遇到外部换值时重新开始。
    const existing = historyByField.get(rootElement)
    const history = existing?.value === value ? existing : { value, previous: [] }
    historyByField.set(rootElement, history)

    const surface = document.createElement('div')
    surface.style.cssText = 'position:relative;width:100%;height:100%'
    rootElement.append(surface)
    let disposed = false
    const cleanup = () => {
      disposed = true
      surface.dispatchEvent(new Event('beforeRemove'))
    }
    rootElement.addEventListener('beforeRemove', cleanup, { once: true })

    await signature.ui({
      ...args,
      rootElement: surface,
      onChange(change) {
        // 原生签名在抬笔和清空时都会提交 content。只为值发生变化的操作保留快照。
        if (disposed) return
        if (!Array.isArray(change) && change.key === 'content' && typeof change.value === 'string') {
          if (change.value === history.value) return
          history.previous.push(history.value)
          if (history.previous.length > historyLimit) history.previous.shift()
          history.value = change.value
        }
        onChange(change)
      },
    })
    // 原生签名异步加载画笔，字段可能在此之前失焦或卸载。
    if (disposed) {
      cleanup()
      return
    }

    const clear = surface.querySelector('button')
    if (!clear) return
    const undo = document.createElement('button')
    undo.type = 'button'
    undo.textContent = '撤销'
    undo.title = '撤销上一次签名操作'
    undo.disabled = history.previous.length === 0
    undo.addEventListener('click', () => {
      const previous = history.previous.pop()
      if (previous === undefined) return
      history.value = previous
      onChange({ key: 'content', value: previous })
    })

    clear.removeAttribute('style')
    clear.textContent = '清空'
    clear.title = '清空签名，可撤销'
    clear.disabled = !history.value
    if (tabIndex !== undefined) undo.tabIndex = clear.tabIndex = tabIndex

    const actions = document.createElement('div')
    actions.className = 'pdfme-signature-actions'
    // 纸张缩放时按钮保持屏幕上的操作尺寸。空间很小时将按钮放到签名框上方。
    const bounds = surface.getBoundingClientRect()
    const shownScale = bounds.width / surface.offsetWidth
    if (Number.isFinite(shownScale) && shownScale > 0) {
      actions.style.setProperty('--signature-control-scale', String(1 / shownScale))
    }
    if (bounds.height < 64) actions.classList.add('pdfme-signature-actions-outside')
    // 按下按钮时保留正在编辑的签名，避免被画布当作拖拽或重新选中字段。
    for (const event of ['pointerdown', 'mousedown', 'touchstart', 'click']) {
      actions.addEventListener(event, (input) => input.stopPropagation())
    }
    actions.append(undo, clear)
    if(mode==='designer' && stopEditing) {
      const resize=document.createElement('button')
      resize.type='button'
      resize.textContent='调整大小'
      resize.title='结束书写并显示签名框的缩放点'
      resize.addEventListener('click',stopEditing)
      actions.append(resize)
    }
    surface.append(actions)
  },
}
