/*
 * 文件版本：1.0.0
 * 文件用途：让 pdfme 设计器悬停签名框时显示原生缩放点。
 * 功能目的：鼠标移入可以直接拖动签名框，书写时保留原有画笔操作。
 * 设计思路：临时选中鼠标下的签名框，尺寸修改沿用原生 Moveable。
 * 实现方法：离开时恢复原先选择，按下或拖动则确认当前选择。
 * 关键约束：仅在设计器模式切换临时选择；书写时继续由原生画布处理
 * 依赖与引用：@pdfme/ui 6.2.8 的 selectSchemas；frontend/src/utils/pdfmeSignature.ts。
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
 * 测试范围与记录位置：悬停预选、离开恢复与点击书写；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import type { Designer, DesignerSelection } from '@pdfme/ui'

const canvasSelector='.pdfme-designer-canvas'
const editingSelector='[data-zy-pdfme-signature="designer"],[contenteditable="true"],input,textarea'

export function createSignatureResizeHover(getDesigner:()=>Designer|undefined, getRoot:()=>HTMLElement|undefined) {
  let temporary:{id:string;page:number;previous:string[]}|undefined
  let exitTimer:number|undefined

  function cancelExit() {
    window.clearTimeout(exitTimer)
    exitTimer=undefined
  }

  function pin() {
    cancelExit()
    temporary=undefined
  }

  function leave() {
    if(!temporary || exitTimer!==undefined) return
    // 指针从签名边缘移向外侧的控制点时，给它留出一小段跨越间隙的时间。
    exitTimer=window.setTimeout(()=>{
      const hover=temporary
      const designer=getDesigner()
      pin()
      if(!hover || !designer || designer.getPageCursor()!==hover.page) return
      const active=designer.getSelectedSchemas()
      if(active.length===1 && active[0].schemaId===hover.id) {
        designer.selectSchemas(hover.previous.map((schemaId)=>({schemaId})),{scroll:false})
      }
    },90)
  }

  function over(event:PointerEvent) {
    if(event.pointerType!=='mouse' || event.buttons || !(event.target instanceof Element)) return
    const root=getRoot()
    const designer=getDesigner()
    if(!root || !designer) return
    const target=event.target
    if(temporary && target.closest('.moveable-control-box,.pdfme-designer-delete-button')) {
      cancelExit()
      return
    }
    const signature=target.closest<HTMLElement>('.selectable')
    if(!target.closest(canvasSelector) || !signature?.querySelector('[data-zy-pdfme-signature="viewer"]')) {
      leave()
      return
    }
    cancelExit()
    if(temporary?.id===signature.id) return
    const selection=designer.getSelectedSchemas()
    // 框选多个元件或正在编辑文字、签名时，保留正在进行的操作。
    if(selection.length>1 || root.querySelector(`${canvasSelector} [data-zy-pdfme-signature="designer"]`) ||
      (document.activeElement instanceof Element && root.contains(document.activeElement) && document.activeElement.matches(editingSelector))) return
    if(selection[0]?.schemaId===signature.id) return
    const page=designer.getPageCursor()
    const previous=temporary?.page===page ? temporary.previous : selection.map(({schemaId})=>schemaId)
    temporary={id:signature.id,page,previous}
    designer.selectSchemas({schemaId:signature.id},{scroll:false})
  }

  function selectionChanged({schemas}:DesignerSelection) {
    getRoot()?.classList.toggle('zy-signature-selected',schemas.length===1 && schemas[0].type==='signature')
    if(temporary && !schemas.some((item)=>item.schemaId===temporary?.id)) pin()
  }

  return {over,leave,pin,selectionChanged}
}
