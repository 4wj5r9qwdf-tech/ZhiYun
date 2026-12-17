/*
 * 文件版本：1.1.0
 * 文件用途：验证新增表单的回车录入与键盘保存规则。
 * 功能目的：防止焦点跳转、输入法、选项确认和保存边界发生回归。
 * 设计思路：以 DOM 事件检查用户可观察的焦点和提交结果，不连接真实业务数据。
 * 实现方法：使用 Node 测试器和 Happy DOM 创建表单，派发键盘事件并等待响应式更新。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/formKeyboard.ts；frontend/package.json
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
 * 文件用途：验证新增表单的回车录入与键盘保存规则。
 * 文件版本：1.1.0
 * 功能目的：防止焦点跳转、输入法、选项确认和保存边界发生回归。
 * 设计思路：以 DOM 事件检查用户可观察的焦点和提交结果，不连接真实业务数据。
 * 实现方法：使用 Node 测试器和 Happy DOM 创建表单，派发键盘事件并等待响应式更新。
 * 依赖与引用：frontend/src/utils/formKeyboard.ts；frontend/package.json
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-新增表单键盘录入；业务权限、筛选和分页边界
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建及键盘事件检查通过；浏览器实测待完成
 */
import test, { afterEach } from 'node:test'
import assert from 'node:assert/strict'
import { Window } from 'happy-dom'
import { nextTick } from 'vue'
import { focusFirstFormEntry, focusFirstFormError, handleFormEntryKey } from '../src/utils/formKeyboard.ts'
import { businessFormKeyboard } from '../src/utils/businessFormKeyboard.ts'

const browser=new Window({url:'http://localhost/'})
globalThis.document=browser.document
globalThis.HTMLElement=browser.HTMLElement
globalThis.HTMLInputElement=browser.HTMLInputElement
globalThis.getComputedStyle=browser.getComputedStyle.bind(browser)

function form(markup,onSubmit,enabled=true) {
  const element=browser.document.createElement('form')
  element.innerHTML=markup;browser.document.body.append(element)
  element.addEventListener('keydown',event=>handleFormEntryKey(event,onSubmit,enabled),true)
  return element
}
function key(element,options={}) {
  const event=new browser.KeyboardEvent('keydown',{key:'Enter',keyCode:13,bubbles:true,cancelable:true,...options})
  element.dispatchEvent(event);return event
}
async function settle(){await Promise.resolve();await nextTick();await new Promise(resolve=>setImmediate(resolve))}
afterEach(()=>{browser.document.body.innerHTML=''})

test('回车按顺序跳过禁用、只读和隐藏字段，最后一项触发提交',async()=>{
  let submitted=0
  const root=form('<input id="first"><input disabled><input readonly><div hidden><input></div><input id="last">',()=>submitted++)
  const first=root.querySelector('#first'),last=root.querySelector('#last')
  first.focus();assert.equal(key(first).defaultPrevented,true);await settle()
  assert.equal(browser.document.activeElement,last);assert.equal(submitted,0)
  key(last);await settle();assert.equal(submitted,1)
})

test('多行回车保留换行，快捷保存不受输入法组字或重复按键干扰',async()=>{
  let submitted=0;const root=form('<textarea></textarea>',()=>submitted++);const memo=root.querySelector('textarea');memo.focus()
  assert.equal(key(memo).defaultPrevented,false)
  assert.equal(key(memo,{repeat:true}).defaultPrevented,false)
  key(memo,{ctrlKey:true,isComposing:true});key(memo,{ctrlKey:true,repeat:true});await settle();assert.equal(submitted,0)
  key(memo,{ctrlKey:true});await settle();assert.equal(submitted,1)
  key(memo,{metaKey:true});await settle();assert.equal(submitted,2)
})

test('下拉选项确认关闭后才前进，未确认和已移除表单不会提交',async()=>{
  let submitted=0
  const root=form('<div class="ant-select ant-select-open"><input id="choice" role="combobox" readonly aria-expanded="true" aria-activedescendant="opt"></div><input id="next">',()=>submitted++)
  const option=browser.document.createElement('div');option.id='opt';option.setAttribute('role','option');browser.document.body.append(option)
  const choice=root.querySelector('#choice'),next=root.querySelector('#next');choice.focus()
  choice.addEventListener('keydown',()=>{choice.setAttribute('aria-expanded','false');choice.parentElement.classList.remove('ant-select-open')},{once:true})
  key(choice);await settle();assert.equal(browser.document.activeElement,next);assert.equal(submitted,0)
  key(next);root.remove();await settle();assert.equal(submitted,0)
})

test('输入法、选择弹层及原生文件输入不被回车录入逻辑抢占',async()=>{
  let submitted=0
  const root=form('<input id="first"><input id="file" type="file"><div class="ant-select-open"><input id="choice" role="combobox" aria-expanded="true"></div>',()=>submitted++)
  const first=root.querySelector('#first'),file=root.querySelector('#file'),choice=root.querySelector('#choice')
  first.focus();key(first,{isComposing:true});await settle();assert.equal(browser.document.activeElement,first)
  // 选择弹层打开时，快捷保存保留给弹层，不向表单提交。
  choice.focus();key(choice,{ctrlKey:true});await settle();assert.equal(submitted,0)
  choice.setAttribute('aria-expanded','false');choice.parentElement.classList.remove('ant-select-open')
  file.focus();assert.equal(key(file).defaultPrevented,false);await settle();assert.equal(submitted,0)
})

test('校验错误焦点落在第一个可用字段，未启用时按键不触发动作',async()=>{
  let submitted=0
  const root=form('<div class="ant-form-item-has-error"><input id="bad" disabled><input id="target"></div><input id="last">',()=>submitted++,false)
  await focusFirstFormError(root);assert.equal(browser.document.activeElement,root.querySelector('#target'))
  assert.equal(key(root.querySelector('#target')).defaultPrevented,false);await settle();assert.equal(submitted,0)
})

test('排队期间焦点移走或父弹窗隐藏时不再执行保存',async()=>{
  let submitted=0
  const root=form('<input id="last">',()=>submitted++),last=root.querySelector('#last')
  const other=browser.document.createElement('button');browser.document.body.append(other)
  last.focus();key(last);other.focus();await settle();assert.equal(submitted,0)
  const host=browser.document.createElement('section');browser.document.body.append(host);host.append(root)
  last.focus();key(last);host.hidden=true;await settle();assert.equal(submitted,0)
})

test('筛选与批量应用字段保留自身回车，连续录入时跨过它们',async()=>{
  let submitted=0
  const root=form('<input id="first"><div data-form-keyboard-ignore><input id="filter"></div><input id="last">',()=>submitted++)
  const first=root.querySelector('#first'),filter=root.querySelector('#filter'),last=root.querySelector('#last')
  first.focus();key(first);await settle();assert.equal(browser.document.activeElement,last)
  filter.focus();assert.equal(key(filter).defaultPrevented,false);await settle();assert.equal(submitted,0)
})

test('表格数量字段接管普通回车，进入时全选且快捷保存仍有效',async()=>{
  let saved=0
  const root=form('<input id="first"><input id="quantity" value="123.5" data-form-entry-managed data-form-entry-select-all><input id="last">',()=>saved++)
  const first=root.querySelector('#first'),quantity=root.querySelector('#quantity')
  first.focus();key(first);await settle()
  assert.equal(browser.document.activeElement,quantity)
  assert.equal(quantity.selectionStart,0);assert.equal(quantity.selectionEnd,quantity.value.length)
  assert.equal(key(quantity).defaultPrevented,false);await settle();assert.equal(browser.document.activeElement,quantity)
  key(quantity,{ctrlKey:true});await settle();assert.equal(saved,1)
})

test('分页末项执行翻页，快捷键独立执行保存，并聚焦下一页可用字段',async()=>{
  let saved=0,advanced=0
  const root=browser.document.createElement('div')
  root.innerHTML='<div id="page-one"><input id="first"></div><div id="page-two" hidden><input disabled><input id="next"></div>'
  browser.document.body.append(root)
  root.addEventListener('keydown',event=>handleFormEntryKey(event,()=>saved++,true,()=>{
    advanced++;root.querySelector('#page-one').hidden=true;root.querySelector('#page-two').hidden=false
    void focusFirstFormEntry(root)
  }),true)
  root.querySelector('#first').focus();key(root.querySelector('#first'));await settle()
  assert.equal(advanced,1);assert.equal(saved,0);assert.equal(browser.document.activeElement.id,'next')
  key(root.querySelector('#next'),{ctrlKey:true});await settle();assert.equal(saved,1)
})

test('业务指令在权限变化、卸载及保存未完成时阻止排队或重复提交',async()=>{
  let calls=0,resolveSave
  const root=browser.document.createElement('form');root.innerHTML='<input>';browser.document.body.append(root)
  const input=root.querySelector('input')
  const submit=()=>{calls++;return new Promise(resolve=>{resolveSave=resolve})}
  const options={enabled:true,submit}
  businessFormKeyboard.mounted(root,{value:options})
  input.focus();key(input);await settle();assert.equal(calls,1)
  key(input);await settle();assert.equal(calls,1)
  resolveSave();await settle()
  input.focus();key(input);businessFormKeyboard.updated(root,{value:{enabled:false,submit}});await settle();assert.equal(calls,1)
  businessFormKeyboard.updated(root,{value:options});input.focus();key(input)
  businessFormKeyboard.beforeUnmount(root);await settle();assert.equal(calls,1)
})
