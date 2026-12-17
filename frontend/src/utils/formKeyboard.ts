/*
 * 文件版本：1.1.0
 * 文件用途：为新增表单提供按回车连续录入的可复用处理。
 * 功能目的：在单行字段间按回车前进，并提供键盘保存或进入下一步。
 * 设计思路：只处理调用方主动接入的表单；输入法、下拉和多行输入保留各自的按键语义。
 * 实现方法：按当前表单内的可用字段顺序移动焦点；末项或 Ctrl/⌘+Enter 调用业务提供的动作。
 * 关键约束：保存动作仍须执行原有校验和防重复提交；不能跨弹窗寻找字段或处理隐藏、禁用字段。
 * 依赖与引用：frontend/src/utils/keyboard.ts；frontend/src/views/SystemTemplate.vue；frontend/src/views/SystemTemplateShowcase.vue
 * 初始开发人员：JY
 * 初始开发时间：2026-12-09
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：为新增表单提供按回车连续录入的可复用处理。
 * 文件版本：1.1.0
 * 功能目的：在单行字段间按回车前进，并提供键盘保存或进入下一步。
 * 设计思路：只处理调用方主动接入的表单；输入法、下拉和多行输入保留各自的按键语义。
 * 实现方法：按当前表单内的可用字段顺序移动焦点；末项或 Ctrl/⌘+Enter 调用业务提供的动作。
 * 关键约束：保存动作仍须执行原有校验和防重复提交；不能跨弹窗寻找字段或处理隐藏、禁用字段。
 * 依赖与引用：frontend/src/utils/keyboard.ts；frontend/src/views/SystemTemplate.vue；frontend/src/views/SystemTemplateShowcase.vue
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-新增表单键盘录入；业务新增表单、分页与筛选排除
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建及键盘事件检查通过；浏览器实测待完成
 */
import { nextTick } from 'vue'
import { isComposingKey } from './keyboard.ts'

const entrySelector = 'input:not([type="hidden"]):not([type="checkbox"]):not([type="radio"]):not([type="button"]):not([type="submit"]):not([type="reset"]):not([type="image"]),textarea,select,[data-form-entry],button[role="switch"]'
const nativeInputActions = new Set(['file','color','date','datetime-local','month','time','week','range'])

/** 排除禁用、只读和隐藏的字段；Ant 选择框的只读输入仍可用来打开下拉。 */
function available(element:HTMLElement, root:HTMLElement):boolean {
  // 查询、筛选和批量应用控件不是单据字段，保留它们自己的回车行为。
  if(element.closest('[data-form-keyboard-ignore]'))return false
  if(element.matches(':disabled') || element.getAttribute('aria-disabled')==='true')return false
  if(element instanceof HTMLInputElement && element.readOnly && element.getAttribute('role')!=='combobox')return false
  if(!root.contains(element))return false
  for(let current:HTMLElement | null=element;current;current=current.parentElement) {
    if(current.hidden || current.hasAttribute('inert') || current.getAttribute('aria-hidden')==='true')return false
    const style=getComputedStyle(current)
    if(style.display==='none' || style.visibility==='hidden')return false
  }
  return true
}

/** 光标只在当前表单内前进；末项通过调用方动作进行原有校验。 */
function advance(root:HTMLElement, current:HTMLElement, onEnd:()=>void) {
  const fields=[...root.querySelectorAll<HTMLElement>(entrySelector)].filter(element=>available(element,root))
  const index=fields.indexOf(current)
  if(index<0)return
  const next=fields[index+1]
  if(next){next.focus();if(next instanceof HTMLInputElement && next.hasAttribute('data-form-entry-select-all'))next.select()}
  else onEnd()
}

/** 分页切换完成后定位新页的第一个可录入字段；隐藏和只读字段不参与。 */
export async function focusFirstFormEntry(root:HTMLElement | null | undefined):Promise<void> {
  await nextTick()
  if(!root || !root.isConnected)return
  const field=[...root.querySelectorAll<HTMLElement>(entrySelector)].find(element=>available(element,root))
  field?.focus()
}

/** 校验失败时把焦点交给第一个可操作的错误字段，便于继续键盘录入。 */
export async function focusFirstFormError(root:HTMLElement | null | undefined):Promise<void> {
  await nextTick()
  if(!root || !root.isConnected)return
  for(const item of root.querySelectorAll<HTMLElement>('.ant-form-item-has-error')) {
    const field=[...item.querySelectorAll<HTMLElement>(entrySelector)].find(element=>available(element,root))
    if(field){field.focus();return}
  }
}

/** 由表单的 keydown.capture 调用；不阻止下拉选择和多行文本换行。 */
export function handleFormEntryKey(event:KeyboardEvent, submit:()=>void, enabled=true, onEnd:()=>void=submit):void {
  if(!enabled || (event.key!=='Enter' && event.keyCode!==13) || isComposingKey(event))return
  const root=event.currentTarget
  const target=event.target
  if(!(root instanceof HTMLElement) || !(target instanceof HTMLElement) || !root.contains(target))return
  const field=target.closest<HTMLElement>(entrySelector)
  if(!field || !root.contains(field) || !available(field,root))return
  if(event.repeat){
    // 普通多行输入仍允许浏览器处理重复回车；重复的跳转或快捷提交不再触发动作。
    if(event.ctrlKey || event.metaKey || (field instanceof HTMLInputElement && field.getAttribute('role')!=='combobox' && !nativeInputActions.has(field.type)))event.preventDefault()
    return
  }
  // 下拉或日期面板打开时，回车属于选项确认；不触发提交或跳转。
  const popupOpen=Boolean(root.querySelector('.ant-select-open, .ant-picker-open, [role="combobox"][aria-expanded="true"]'))
  if(event.ctrlKey || event.metaKey) {
    if(popupOpen || event.altKey)return
    event.preventDefault();queueMicrotask(()=>{void nextTick(()=>{if(root.isConnected && document.activeElement===field && available(field,root))submit()})});return
  }
  // 特定业务表格自行处理普通回车（含校验与行内跳转）；快捷保存仍由公共表单处理。
  if(field.hasAttribute('data-form-entry-managed'))return
  if(event.altKey || event.shiftKey)return
  if(field instanceof HTMLInputElement && field.getAttribute('role')==='combobox') {
    // 已打开的单选下拉由组件先确认选项；确认后若下拉确实关闭且焦点未被移走，再前进。
    const activeId=field.getAttribute('aria-activedescendant')
    const activeOption=activeId ? document.getElementById(activeId) : null
    if(popupOpen && activeOption?.getAttribute('role')==='option' && activeOption.getAttribute('aria-disabled')!=='true') {
      queueMicrotask(()=>{void nextTick(()=>{
        if(root.isConnected && root.contains(field) && document.activeElement===field && field.getAttribute('aria-expanded')==='false' && available(field,root))advance(root,field,onEnd)
      })})
    }
    return
  }
  if(popupOpen)return
  // 多行备注保留回车换行；原生选择框、开关和引用按钮继续使用各自的键盘操作。
  if(!(field instanceof HTMLInputElement) || nativeInputActions.has(field.type))return
  event.preventDefault()
  // 等待当前输入事件和 Vue 更新完成，再移动焦点或提交。
  queueMicrotask(()=>{void nextTick(()=>{if(root.isConnected && document.activeElement===field && available(field,root))advance(root,field,onEnd)})})
}
