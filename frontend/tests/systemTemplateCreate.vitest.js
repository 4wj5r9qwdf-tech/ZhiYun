/*
 * 文件版本：1.0.0
 * 文件用途：验证功能模板普通新增、引用选择和补充明细。
 * 功能目的：确保示例操作、草稿保护、回读与公共选择器行为一致。
 * 设计思路：挂载实际 Vue 页面及选择器，使用独立演示数据验证用户可见交互。
 * 实现方法：覆盖单多选、跨页、搜索、取消、键盘、校验、保存与编辑回显。
 * 关键约束：组件测试使用模拟接口，不连接真实业务数据。
 * 依赖与引用：frontend/src/views/SystemTemplate.vue；frontend/src/components/StandardPicker.vue；frontend/vitest.config.ts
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
 * 文件用途：验证功能模板普通新增、引用选择和补充明细。
 * 文件版本：1.0.0
 * 功能目的：确保示例操作、草稿保护、回读与公共选择器行为一致。
 * 设计思路：挂载实际 Vue 页面及选择器，使用独立演示数据验证用户可见交互。
 * 实现方法：覆盖单多选、跨页、搜索、取消、键盘、校验、保存与编辑回显。
 * 关键约束：组件测试使用模拟接口，不连接真实业务数据。
 * 依赖与引用：frontend/src/views/SystemTemplate.vue；frontend/src/components/StandardPicker.vue；frontend/vitest.config.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板新增与选择示例完善
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：见任务记录
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import Modal from 'ant-design-vue/es/modal'

vi.mock('../src/api/index.ts', () => ({ default: { get: vi.fn(async () => ({ code: 200, data: [] })), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
import { perms } from '../src/utils/perms.ts'
import SystemTemplate from '../src/views/SystemTemplate.vue'
import StandardPicker from '../src/components/StandardPicker.vue'

let wrapper
const router = createRouter({ history:createMemoryHistory(), routes:[{path:'/:pathMatch(.*)*',name:'test',component:{template:'<div />'}}] })
async function settle() { await nextTick(); await flushPromises(); await nextTick() }
async function start(component = SystemTemplate, props = {}, stubs) { wrapper = mount(component,{props,attachTo:document.body,global:{plugins:[router],stubs}}); await settle(); return wrapper.vm.$.setupState }
function buttons(label) { return [...document.querySelectorAll('button')].filter(button => button.textContent.replace(/\s/g,'').includes(label)) }

beforeEach(() => { perms.set = new Set(['*']); perms.loaded = true; localStorage.clear(); sessionStorage.clear(); HTMLElement.prototype.scrollIntoView = vi.fn() })
afterEach(() => { vi.restoreAllMocks(); wrapper?.unmount(); wrapper = undefined; document.body.innerHTML = '' })

test('外层移除重复的模式二入口，更多样式中仍可体验分区新增', async () => {
  const state = await start()
  expect(wrapper.text()).not.toContain('新增页面模式二')
  state.showcaseOpen = true; await settle()
  const button = buttons('体验分区新增')[0]; expect(button).toBeTruthy(); button.click(); await settle()
  expect(state.modeTwoOpen).toBe(true); expect(state.showcaseOpen).toBe(false)
})

test('普通新增按稳定人员 ID 回填，保存明细后编辑可回读且不直接修改原记录', async () => {
  // 使用真实 Vue 过渡，让 Ant Modal 的关闭回调在退场后触发。
  const state = await start(SystemTemplate, {}, { transition:false }); state.openAdd(false); await settle()
  state.form.code = 'DEMO-NEW'; state.form.name = '示例资料'; state.openPicker('org'); state.confirmPicker(['d111'])
  state.openPicker('person', true); state.confirmPicker(['p1','p9'])
  state.addBasicDetail(); state.form.details[0].name = '包装要求'; state.form.details[0].quantity = 12
  await state.saveRow(); await settle()
  const row = state.demoRows.find(item=>item.code === 'DEMO-NEW')
  await vi.waitFor(() => {
    expect(document.querySelector('.ant-modal-wrap .basic-form-intro')?.closest('.ant-modal-wrap')?.style.display).toBe('none')
    expect(wrapper.findAll('tbody tr.zy-saved-row').map(item=>item.attributes('data-row-key'))).toEqual([String(row.id)])
  })
  expect(row.ownerIds).toEqual(['p1','p9']); expect(row.owner).toBe('张三、张三')
  expect(row.sampleDetails[0]).toMatchObject({ name:'包装要求', quantity:12 })
  expect(row.detailGroups).toEqual([{title:'补充明细',items:['包装要求 · 12 件']}])
  state.openEdit(row); await settle(); expect(state.form.ownerIds).toEqual(['p1','p9'])
  state.form.details[0].name = '未保存的修改'; expect(row.sampleDetails[0].name).toBe('包装要求')
  await state.saveRow(); await settle()
  expect(state.demoRows.find(item=>item.code === 'DEMO-NEW').sampleDetails[0].name).toBe('未保存的修改')
})

test('选择组织后清除旧的必填错误；空白编码和未完成明细不能保存', async () => {
  const state = await start(); state.openAdd(false); await settle()
  state.form.code = '   '; state.form.name = '名称'; await state.saveRow(); await settle()
  expect(state.demoRows).toHaveLength(23)
  state.form.code = 'DEMO-VALID'; await state.saveRow(); await settle()
  expect(document.querySelector('.ant-form-item-has-error')).toBeTruthy()
  state.openPicker('org'); state.confirmPicker(['d111']); await settle()
  expect([...document.querySelectorAll('.ant-form-item-has-error')].some(node=>node.textContent.includes('所属组织'))).toBe(false)
  state.form.amount = -1; await state.saveRow(); await settle()
  expect(state.demoRows).toHaveLength(23); expect(document.body.textContent).toContain('金额不能小于零')
  // 输入框清空可能回传 null；可选金额清空后不应阻止保存。
  state.form.amount = null
  state.addBasicDetail(); state.form.details[0].name = '明细'; await state.saveRow(); await settle()
  expect(state.demoRows).toHaveLength(23); expect(state.showDlg).toBe(true)
  expect(document.body.textContent).not.toContain('金额不能小于零')
  expect(document.activeElement?.getAttribute('aria-label')).toBe('第1项明细数量')
})

test('连续新增保存后保留可改内容，清空草稿需要确认', async () => {
  const state = await start(); state.openAdd(false); await settle()
  state.form.code = 'CONT-1'; state.form.name = '连续示例'; state.form.orgId = 'd111'; state.addBasicDetail()
  state.form.details[0].name = '第一项'; state.form.details[0].quantity = 2
  await state.saveRow(true); await settle()
  expect(state.showDlg).toBe(true); expect(state.form.details[0].name).toBe('第一项'); expect(state.form.id).toBeNull()
  expect(wrapper.find('tbody tr.zy-saved-row').exists()).toBe(false)
  state.form.name = '仍未保存的输入'
  const confirm = vi.spyOn(Modal, 'confirm').mockReturnValue({ destroy:vi.fn(), update:vi.fn() })
  state.clearBasicForm(); expect(state.form.name).toBe('仍未保存的输入'); expect(confirm).toHaveBeenCalledOnce()
  confirm.mock.calls[0][0].onOk(); await settle(); expect(state.form.name).toBe(''); expect(state.form.details).toHaveLength(0)
})

test('新增表单保留回车前进和快捷键提示', async () => {
  const state = await start(); state.openAdd(false); await settle()
  const code = document.querySelector('input[placeholder="请输入唯一编码"]'), form = code.closest('form')
  const name = form.querySelector('input[placeholder="请输入记录名称"]')
  expect(form.textContent).toContain('基础信息'); expect(document.body.textContent).toContain('Ctrl + Enter')
  code.focus(); code.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',keyCode:13,bubbles:true,cancelable:true})); await settle()
  expect(document.activeElement).toBe(name)
})

const tree = [{ orgId:'org', orgName:'测试组织' }]
const items = Array.from({length:9},(_,i)=>({id:`p${i+1}`,name:`示例人员${i+1}`,orgId:'org',selectedLabel:`示例人员${i+1} · D${i+1}`,searchText:`示例人员${i+1} D${i+1}`,disabled:i===8}))

test('选择器跨页保留多选，只看已选不改变筛选或外部值', async () => {
  const state = await start(StandardPicker,{open:true,title:'选择人员',tree,items,modelValue:['p1'],multiple:true,rowSelect:true,showSelectedFilter:true,pageSize:4,pageSizeOptions:['4','8']})
  expect(state.selected).toEqual(['p1']); expect(document.body.textContent).toContain('示例人员1 · D1')
  const firstRow = document.querySelector('tr[data-row-key="p2"] td:not(.ant-table-selection-column)'); firstRow.click(); await settle()
  expect(state.selected).toEqual(['p1','p2']); expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  const pageTwo = document.querySelector('.ant-pagination-item-2'); expect(pageTwo).toBeTruthy(); pageTwo.click(); await settle()
  document.querySelector('tr[data-row-key="p5"] td:not(.ant-table-selection-column)').click(); await settle()
  expect(state.selected).toEqual(['p1','p2','p5'])
  buttons('只看已选')[0].click(); await settle(); expect(state.filtered.map(row=>row.id)).toEqual(['p1','p2','p5'])
  state.keyword = 'D5'; await settle(); expect(state.filtered.map(row=>row.id)).toEqual(['p5']); expect(state.selected).toHaveLength(3)
  state.confirm(); await settle(); expect(wrapper.emitted('update:modelValue')[0][0]).toEqual(['p1','p2','p5'])
})

test('整行键盘选择、禁用项及原生单选框不会产生重复切换', async () => {
  const state = await start(StandardPicker,{open:true,title:'选择人员',tree,items,modelValue:[],multiple:true,rowSelect:true,showSelectedFilter:true,pageSize:20})
  const row = document.querySelector('tr[data-row-key="p2"]'); row.focus()
  row.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',isComposing:true,bubbles:true,cancelable:true})); await settle(); expect(state.selected).toEqual([])
  row.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',bubbles:true,cancelable:true})); await settle(); expect(state.selected).toEqual(['p2'])
  row.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',repeat:true,bubbles:true,cancelable:true})); await settle(); expect(state.selected).toEqual(['p2'])
  row.querySelector('.ant-checkbox-inner').click(); await settle(); expect(state.selected).toEqual([])
  const disabled = document.querySelector('tr[data-row-key="p9"] td:not(.ant-table-selection-column)'); disabled.click(); await settle(); expect(state.selected).toEqual([])
})

test('取消选择器只丢弃临时修改，单选点击整行替换原选择', async () => {
  const state = await start(StandardPicker,{open:true,title:'选择组织',tree,items,modelValue:['p1'],rowSelect:true,pageSize:20})
  document.querySelector('tr[data-row-key="p2"] td:not(.ant-table-selection-column)').click(); await settle()
  expect(state.selected).toEqual(['p2']); expect(wrapper.emitted('update:modelValue')).toBeUndefined()
  const cancel = buttons('取消').find(button=>button.closest('.ant-modal')); cancel.click(); await settle()
  expect(wrapper.emitted('update:open')[0]).toEqual([false]); expect(wrapper.emitted('update:modelValue')).toBeUndefined()
})

test('名称列在拥挤视口中手动拖宽后，松手、重排和重新打开都保留宽度', async () => {
  const state = await start()
  const viewport = wrapper.get('.tpl-viewport').element
  Object.defineProperty(viewport, 'clientWidth', { configurable: true, value: 1440 })
  state.autoColumns()
  await settle()
  const nameWidth = () => state.columns.find(column => column.key === 'name').width
  const startWidth = nameWidth()
  const targetWidth = 300
  expect(startWidth).toBeLessThan(targetWidth)
  const nameHeader = wrapper.findAll('th').find(cell => cell.text().trim() === '名称')
  expect(nameHeader).toBeTruthy()
  vi.spyOn(nameHeader.element, 'getBoundingClientRect').mockReturnValue(
    new DOMRect(400 - startWidth, 0, startWidth, 40),
  )
  await nameHeader.trigger('mousedown', { clientX: 399, button: 0 })
  document.dispatchEvent(new MouseEvent('mousemove', { clientX: 399 + targetWidth - startWidth }))
  expect(nameWidth()).toBe(targetWidth)
  // 视口重新布局也不能在拖动中途把预览宽度拉回去。
  state.treeCollapsed = !state.treeCollapsed
  await settle()
  expect(nameWidth()).toBe(targetWidth)
  document.dispatchEvent(new MouseEvent('mouseup'))
  await settle()

  expect(nameWidth()).toBe(targetWidth)
  expect(state.scrollWidth).toBeGreaterThan(viewport.clientWidth)
  state.treeCollapsed = !state.treeCollapsed
  await settle()
  expect(nameWidth()).toBe(targetWidth)

  wrapper.unmount()
  const reopened = await start()
  Object.defineProperty(wrapper.get('.tpl-viewport').element, 'clientWidth', { configurable: true, value: 1440 })
  reopened.treeCollapsed = !reopened.treeCollapsed
  await settle()
  expect(reopened.columns.find(column => column.key === 'name').width).toBe(targetWidth)
  reopened.autoColumns()
  await settle()
  expect(reopened.columns.find(column => column.key === 'name').width).toBeLessThan(targetWidth)
})
