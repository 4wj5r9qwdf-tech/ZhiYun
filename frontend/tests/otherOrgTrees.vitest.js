/*
 * 文件版本：1.0.0
 * 文件用途：验证其他页面组织树的首次加载、错误恢复和权限边界。
 * 功能目的：防止组织树依赖其他操作、被无关请求阻塞或将错误视为空范围。
 * 设计思路：挂载实际页面与选择器，模拟各接口的成功、失败和异步请求。
 * 实现方法：检查树节点、筛选、重试、缓存激活、角色回显和保存保护。
 * 关键约束：模拟接口不连接真实业务数据，不替代真实浏览器和权限验收。
 * 依赖与引用：frontend/src/views/OrgManage.vue；frontend/src/views/CustomerManage.vue；frontend/src/views/RoleManage.vue；frontend/src/views/PostManage.vue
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
 * 文件用途：验证其他页面组织树的首次加载、错误恢复和权限边界。
 * 文件版本：1.0.0
 * 功能目的：防止组织树依赖其他操作、被无关请求阻塞或将错误视为空范围。
 * 设计思路：挂载实际页面与选择器，模拟各接口的成功、失败和异步请求。
 * 实现方法：检查树节点、筛选、重试、缓存激活、角色回显和保存保护。
 * 关键约束：模拟接口不连接真实业务数据，不替代真实浏览器和权限验收。
 * 依赖与引用：frontend/src/views/OrgManage.vue；frontend/src/views/CustomerManage.vue；frontend/src/views/RoleManage.vue；frontend/src/views/PostManage.vue
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-组织树加载排查
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：模拟接口组件测试；真实浏览器待验证
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { defineComponent, h, KeepAlive, nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'

const mock = vi.hoisted(() => ({ calls: [], modes: {}, pending: {}, orgs: [], people: [], checked: [] }))
vi.mock('../src/api/index.ts', () => ({ default: {
  get: vi.fn(async (url, config) => {
    mock.calls.push({ method: 'get', url, config })
    const mode = mock.modes[url]
    if (mode === 'error') throw new Error('测试请求失败')
    if (mode === 'businessError') return { code: 500, msg: '测试请求失败' }
    if (mode === 'pending') return await new Promise(resolve => { (mock.pending[url] ||= []).push(resolve) })
    if (url === '/system/org/list') return { code: 200, data: mock.orgs }
    if (url === '/system/customer/sales-options') return { code: 200, data: mock.people }
    if (url === '/system/customer/category-options') return { code: 200, data: { rows: [], configured: true } }
    if (['/system/customer/list', '/system/person/list', '/system/role/list', '/system/post/list'].includes(url)) return { code: 200, data: { rows: [], total: 0 } }
    if (url === '/system/post/orgTree') return { code: 200, data: [{ id: 1, name: '测试总部' }] }
    if (url === '/system/role/role-1/data-scope') return { code: 200, data: { dataScope: '2', orgIds: mock.checked } }
    if (url === '/system/role/role-1') return { code: 200, data: { roleId: 'role-1', roleName: '测试角色', roleKey: 'test_role', dataScope: '2', status: '0' } }
    return { code: 200, data: [] }
  }),
  post: vi.fn(async (url, body) => { mock.calls.push({ method: 'post', url, body }); return { code: 200 } }),
  put: vi.fn(async (url, body) => { mock.calls.push({ method: 'put', url, body }); return { code: 200 } }),
  delete: vi.fn(),
} }))

import { perms } from '../src/utils/perms.ts'
import { businessFormKeyboard } from '../src/utils/businessFormKeyboard.ts'
import Org from '../src/views/OrgManage.vue'
import Customer from '../src/views/CustomerManage.vue'
import Role from '../src/views/RoleManage.vue'
import Post from '../src/views/PostManage.vue'
import SystemTemplate from '../src/views/SystemTemplate.vue'

let wrapper
const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:pathMatch(.*)*', name: 'test', component: { template: '<div />' } }] })
const global = { plugins: [router], directives: { 'business-form-keyboard': businessFormKeyboard } }
async function settle() { await nextTick(); await flushPromises(); await nextTick() }
async function start(component) { wrapper = mount(component, { attachTo: document.body, global }); await settle(); return wrapper.vm.$.setupState }
function calls(url) { return mock.calls.filter(call => call.url === url) }
function pickPanel() { return [...document.querySelectorAll('.standard-tree-panel')].find(node => node.getAttribute('aria-label') === '组织架构') }
function retry() { const button = [...document.querySelectorAll('button')].find(node => node.textContent.replace(/\s/g, '') === '重试'); expect(button).toBeTruthy(); button.click() }

beforeEach(() => {
  mock.calls = []; mock.modes = {}; mock.pending = {}
  mock.orgs = [{ orgId: 1, parentId: 0, orgName: '测试总部', orgCategory: '部门', status: '0' }, { orgId: 2, parentId: 1, orgName: '测试车间', orgCategory: '科室', status: '0' }]
  mock.people = [{ value: 'person-1', label: '测试业务员', org_id: 2, org_name: '测试车间' }]
  mock.checked = [2]
  perms.set = new Set(['*']); perms.loaded = true
  localStorage.clear(); sessionStorage.clear(); HTMLElement.prototype.scrollIntoView = vi.fn()
})
afterEach(() => { wrapper?.unmount(); wrapper = undefined; document.body.innerHTML = '' })

test('组织管理首屏显示树，选中节点筛选后刷新失败可重试', async () => {
  const state = await start(Org)
  expect(calls('/system/org/list')).toHaveLength(1); expect(pickPanel().textContent).toContain('测试车间')
  const child = [...pickPanel().querySelectorAll('.ant-tree-title')].find(node => node.textContent.includes('测试车间'))
  child.click(); await settle()
  expect(state.selectedOrgId).toBe('2'); expect(state.orgRows.map(row => row.orgName)).toEqual(['测试车间'])
  mock.modes['/system/org/list'] = 'businessError'; await state.loadTree(); await settle()
  expect(pickPanel().textContent).toContain('加载失败'); expect(pickPanel().textContent).toContain('测试车间')
  delete mock.modes['/system/org/list']; retry(); await settle()
  expect(state.selectedOrgId).toBe('2'); expect(pickPanel().textContent).not.toContain('加载失败')
})

test('组织管理缓存标签返回后刷新且保留筛选和草稿', async () => {
  const host = defineComponent({ setup() { const show = ref(true); return { show } }, render() { return h(KeepAlive, null, () => this.show ? h(Org) : null) } })
  wrapper = mount(host, { attachTo: document.body, global }); await settle()
  const state = wrapper.findComponent(Org).vm.$.setupState
  state.onTreeSelect('2'); state.openAddTop(); state.form.orgName = '未保存草稿'; await settle()
  wrapper.vm.show = false; await settle()
  mock.orgs.push({ orgId: 3, parentId: 1, orgName: '测试新部门', status: '0' })
  wrapper.vm.show = true; await settle()
  expect(calls('/system/org/list')).toHaveLength(2); expect(pickPanel().textContent).toContain('测试新部门')
  expect(state.selectedOrgId).toBe('2'); expect(state.form.orgName).toBe('未保存草稿')
})

test('组织目录撤权时丢弃在途响应，重新授权后自动加载', async () => {
  mock.modes['/system/org/list'] = 'pending'; const state = await start(Org)
  expect(pickPanel().textContent).toContain('正在加载')
  perms.set = new Set(['system:org:add']); await settle()
  mock.pending['/system/org/list'][0]({ code: 200, data: mock.orgs }); await settle()
  expect(state.tree).toHaveLength(0); expect(pickPanel().textContent).toContain('没有组织查看权限')
  delete mock.modes['/system/org/list']; perms.set.add('system:org:list'); await settle()
  expect(pickPanel().textContent).toContain('测试车间')
})

test('保存后的新组织请求优先于旧首屏请求', async () => {
  mock.modes['/system/org/list'] = 'pending'; const state = await start(Org)
  const refresh = state.loadTree(true); await nextTick(); expect(mock.pending['/system/org/list']).toHaveLength(2)
  mock.pending['/system/org/list'][1]({ code: 200, data: [{ orgId: 3, parentId: 0, orgName: '刷新后的组织' }] }); await refresh; await settle()
  mock.pending['/system/org/list'][0]({ code: 200, data: mock.orgs }); await settle()
  expect(state.tree[0].orgName).toBe('刷新后的组织')
})

test('客户分类和标签未完成时，业务员及组织树仍首屏加载', async () => {
  mock.modes['/system/customer/category-options'] = 'pending'; mock.modes['/system/tag/options'] = 'pending'
  const state = await start(Customer)
  expect(calls('/system/org/list')).toHaveLength(1); expect(calls('/system/customer/sales-options')).toHaveLength(1)
  expect(state.salesTree[0].orgName).toBe('测试总部'); expect(state.salesPickerItems[0].name).toBe('测试业务员')
  state.openSalesPicker(); await settle(); expect(pickPanel().textContent).toContain('测试车间')
  mock.pending['/system/customer/category-options'][0]({ code: 200, data: { rows: [], configured: true } })
  mock.pending['/system/tag/options'][0]({ code: 200, data: [] }); await settle()
})

test('业务员请求未完成时打开选择器显示加载，不重复请求', async () => {
  mock.modes['/system/customer/sales-options'] = 'pending'; const state = await start(Customer)
  state.openSalesPicker(); await settle()
  expect(calls('/system/customer/sales-options')).toHaveLength(1); expect(state.salesLoading).toBe(true)
  expect(document.querySelector('.ant-spin-spinning')).toBeTruthy()
  mock.pending['/system/customer/sales-options'][0]({ code: 200, data: mock.people }); await settle()
  expect(pickPanel().textContent).toContain('测试车间'); expect(document.body.textContent).toContain('测试业务员')
})

test('客户组织加载失败提示并重试，归属组织及草稿保留', async () => {
  mock.modes['/system/org/list'] = 'businessError'; const state = await start(Customer)
  state.form.customer_name = '未保存的客户'; state.openSalesPicker(); await settle()
  expect(pickPanel().textContent).toContain('完整组织架构加载失败'); expect(pickPanel().textContent).toContain('测试车间')
  delete mock.modes['/system/org/list']; retry(); await settle()
  expect(pickPanel().textContent).toContain('测试总部'); expect(state.form.customer_name).toBe('未保存的客户')
})

test('业务员加载失败时禁止确认，重试成功后可选择', async () => {
  mock.modes['/system/customer/sales-options'] = 'error'; const state = await start(Customer)
  state.openSalesPicker(); await settle()
  expect(pickPanel().textContent).toContain('业务员加载失败')
  const picker = wrapper.findComponent({ name: 'StandardPicker' })
  expect(picker.props('confirmDisabled')).toBe(true)
  delete mock.modes['/system/customer/sales-options']; retry(); await settle()
  expect(state.salesPickerItems[0].name).toBe('测试业务员'); expect(picker.props('confirmDisabled')).toBe(false)
})

test('无组织查看权时客户只显示业务员归属，不请求完整组织', async () => {
  perms.set = new Set(['system:customer:list']); const state = await start(Customer)
  state.openSalesPicker(); await settle()
  expect(calls('/system/org/list')).toHaveLength(0); expect(pickPanel().textContent).toContain('测试车间')
  expect(pickPanel().textContent).not.toContain('测试总部')
})

test('客户组织撤权后忽略旧响应，保留业务员接口允许的数据', async () => {
  mock.modes['/system/org/list'] = 'pending'; const state = await start(Customer)
  state.openSalesPicker(); await settle(); perms.set = new Set(['system:customer:list']); await settle()
  mock.pending['/system/org/list'][0]({ code: 200, data: mock.orgs }); await settle()
  expect(state.orgNodes).toHaveLength(0); expect(pickPanel().textContent).not.toContain('测试总部')
  expect(pickPanel().textContent).toContain('测试车间')
})

test('角色新增第一次选择节点加载树，数字 ID 与勾选值一致', async () => {
  const state = await start(Role); state.openAdd(); state.form.dataScope = '2'; await state.openOrgPick(); await settle()
  expect(calls('/system/org/list')).toHaveLength(1); expect(document.body.textContent).toContain('测试车间')
  expect(state.orgTreeData[0].orgId).toBe('1'); expect(state.orgTreeData[0].children[0].orgId).toBe('2')
  state.onOrgCheck(['2']); state.confirmOrgPick(); expect(state.form.orgIds).toEqual(['2'])
})

test('角色组织加载失败不能确认，重试后可选择', async () => {
  mock.modes['/system/org/list'] = 'error'; const state = await start(Role)
  state.openAdd(); state.form.dataScope = '2'; await state.openOrgPick(); await settle()
  expect(document.body.textContent).toContain('组织架构加载失败'); state.confirmOrgPick(); expect(state.orgDlg.open).toBe(true)
  delete mock.modes['/system/org/list']; retry(); await settle()
  expect(document.body.textContent).toContain('测试车间'); state.onOrgCheck(['2']); state.confirmOrgPick()
  expect(state.form.orgIds).toEqual(['2'])
})

test('角色组织撤权时不能接受在途响应或确认', async () => {
  mock.modes['/system/org/list'] = 'pending'; const state = await start(Role)
  state.openAdd(); state.form.dataScope = '2'; const opening = state.openOrgPick(); await nextTick()
  perms.set = new Set(['system:role:list', 'system:role:add']); await settle()
  mock.pending['/system/org/list'][0]({ code: 200, data: mock.orgs }); await opening; await settle()
  expect(state.orgTreeData).toHaveLength(0); expect(state.orgTreeError).toContain('没有组织架构查看权限')
  state.confirmOrgPick(); expect(state.orgDlg.open).toBe(true)
})

test('角色编辑回显已有节点，读取失败时禁止保存并可重试', async () => {
  mock.modes['/system/role/role-1/data-scope'] = 'error'; const state = await start(Role)
  await state.openEdit({ roleId: 'role-1' }); await settle()
  expect(state.roleOrgError).toContain('加载失败'); await state.save(); expect(calls('/system/role').filter(call => call.method === 'put')).toHaveLength(0)
  delete mock.modes['/system/role/role-1/data-scope']; await state.openOrgPick(); await settle()
  expect(state.form.orgIds).toEqual(['2']); expect(state.orgChecked).toEqual(['2'])
  expect(document.querySelector('.ant-tree-checkbox-checked')).toBeTruthy()
  expect(document.querySelector('.ant-tree-checkbox-disabled')).toBeFalsy()
})

test('角色编辑提交范围及旧快照，基础编辑不提交范围', async () => {
  const state = await start(Role); await state.openEdit({ roleId: 'role-1' }); await settle()
  await state.openOrgPick(); state.onOrgCheck(['1']); state.confirmOrgPick(); await settle()
  await state.save(); await settle()
  let puts = calls('/system/role').filter(call => call.method === 'put')
  expect(puts).toHaveLength(1)
  expect(puts[0].body.scopeChange).toEqual({ dataScope: '2', orgIds: ['1'], expectedDataScope: '2', expectedOrgIds: ['2'] })
  expect(puts[0].body.dataScope).toBeUndefined(); expect(puts[0].body.orgIds).toBeUndefined()
  await state.openEdit({ roleId: 'role-1' }); await settle()
  state.form.roleName = '测试角色改名'; await state.save(); await settle()
  puts = calls('/system/role').filter(call => call.method === 'put')
  expect(puts).toHaveLength(2); expect(puts[1].body.scopeChange).toBeUndefined()
})

test('角色选择器保留不可见的已有组织节点', async () => {
  mock.checked = [2, 99]; const state = await start(Role)
  await state.openEdit({ roleId: 'role-1' }); await settle(); await state.openOrgPick()
  state.onOrgCheck(['1']); state.confirmOrgPick(); expect(state.form.orgIds).toEqual(['1', '99'])
})

test('切换为非自定义范围时不提交清空组织节点', async () => {
  const state = await start(Role); await state.openEdit({ roleId: 'role-1' }); await settle()
  state.form.dataScope = '5'; await state.save(); await settle()
  const body = calls('/system/role').find(call => call.method === 'put').body
  expect(body.scopeChange).toEqual({ dataScope: '5', orgIds: undefined, expectedDataScope: '2', expectedOrgIds: ['2'] })
})

test('岗位首屏读取组织接口；功能模板直接显示示例组织树', async () => {
  const post = await start(Post); expect(calls('/system/post/orgTree')).toHaveLength(1); expect(post.rootOrgId).toBe('1')
  wrapper.unmount(); wrapper = undefined; document.body.innerHTML = ''
  await start(SystemTemplate); expect(pickPanel().textContent).toContain('生产中心')
})
