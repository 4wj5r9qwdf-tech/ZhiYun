/*
 * 文件版本：1.0.0
 * 文件用途：验证人员页面的组织树首次加载、刷新和权限边界。
 * 功能目的：避免左侧树依赖新增弹窗才能出现，避免加载失败被误认为空数据。
 * 设计思路：挂载实际页面，模拟组织目录、人员列表及异步请求。
 * 实现方法：检查树节点、筛选参数、重试、缓存页激活和权限变化。
 * 关键约束：模拟接口不连接真实人员数据，也不替代浏览器验收。
 * 依赖与引用：frontend/src/views/Person.vue；frontend/vitest.config.ts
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
 * 文件用途：验证人员页面的组织树首次加载、刷新和权限边界。
 * 文件版本：1.0.0
 * 功能目的：避免左侧树依赖新增弹窗才能出现，避免加载失败被误认为空数据。
 * 设计思路：挂载实际页面，模拟组织目录、人员列表及异步请求。
 * 实现方法：检查树节点、筛选参数、重试、缓存页激活和权限变化。
 * 关键约束：模拟接口不连接真实人员数据，也不替代浏览器验收。
 * 依赖与引用：frontend/src/views/Person.vue；frontend/vitest.config.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-人员组织树初始化
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：模拟接口组件测试通过；真实浏览器待验证
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { defineComponent, h, KeepAlive, nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'

const mock = vi.hoisted(() => ({ calls: [], mode: 'ok', resolve: null, rows: [] }))
vi.mock('../src/api/index.ts', () => ({ default: {
  get: vi.fn(async (url, config) => {
    mock.calls.push({ url, config })
    if (url === '/system/org/list') {
      if (mock.mode === 'error') throw new Error('测试连接失败')
      if (mock.mode === 'businessError') return { code: 500, msg: '测试业务失败' }
      if (mock.mode === 'pending') return await new Promise(resolve => { mock.resolve = resolve })
      return { code: 200, data: mock.rows }
    }
    if (url === '/system/person/list') return { code: 200, data: { rows: [], total: 0 } }
    if (url === '/system/person/org-counts') return { code: 200, data: { '1': 2, '2': 1 } }
    if (url === '/system/post/list' || url === '/system/role/list') return { code: 200, data: { rows: [] } }
    return { code: 200, data: [] }
  }),
  post: vi.fn(), put: vi.fn(), delete: vi.fn(),
} }))

import Person from '../src/views/Person.vue'
import { perms } from '../src/utils/perms.ts'
import { businessFormKeyboard } from '../src/utils/businessFormKeyboard.ts'

let wrapper
const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:pathMatch(.*)*', name: 'test', component: { template: '<div />' } }] })
const config = { plugins: [router], directives: { 'business-form-keyboard': businessFormKeyboard } }
async function settle() { await nextTick(); await flushPromises(); await nextTick() }
function orgCalls() { return mock.calls.filter(call => call.url === '/system/org/list') }
function tree() { return document.querySelector('.org-tree-panel') }
async function start() { wrapper = mount(Person, { attachTo: document.body, global: config }); await settle(); return wrapper.vm.$.setupState }

beforeEach(() => {
  mock.calls = []; mock.mode = 'ok'; mock.resolve = null
  // 同时覆盖后端可能返回的数字和字符串 ID。
  mock.rows = [{ orgId: 1, parentId: 0, orgName: '测试总部', orgCategory: '部门' }, { orgId: 2, parentId: '1', orgName: '测试车间', orgCategory: '科室' }]
  perms.set = new Set(['system:person:list', 'system:person:add', 'system:org:list']); perms.loaded = true
  localStorage.clear(); sessionStorage.clear(); HTMLElement.prototype.scrollIntoView = vi.fn()
})
afterEach(() => { wrapper?.unmount(); wrapper = undefined; document.body.innerHTML = '' })

test('首次打开即展示组织树、人数及部门筛选，无需点新增', async () => {
  const state = await start()
  expect(orgCalls()).toHaveLength(1)
  expect(tree().textContent).toContain('测试总部'); expect(tree().textContent).toContain('测试车间')
  expect(tree().textContent).toContain('2'); expect(state.orgs).toHaveLength(2)
  expect(state.orgNodes[0].orgId).toBe('1'); expect(state.orgNodes[0].children[0].orgId).toBe('2')
  const child = [...tree().querySelectorAll('.ant-tree-title')].find(item => item.textContent.includes('测试车间'))
  child.click(); await settle()
  expect(state.selectedOrgId).toBe('2'); expect(state.orgId).toBe('2')
  expect(mock.calls.filter(call => call.url === '/system/person/list').at(-1).config.params).toMatchObject({ orgId: '2', subtree: '1' })
  expect(tree().querySelector('.ant-tree-node-selected')?.textContent).toContain('测试车间')
})

test.each(['error', 'businessError'])('组织接口失败时显示重试，恢复后显示真实树（%s）', async mode => {
  mock.mode = mode; await start()
  expect(tree().textContent).toContain('组织架构加载失败'); expect(tree().textContent).not.toContain('暂无组织数据')
  mock.mode = 'ok'; [...tree().querySelectorAll('button')].find(button => button.textContent.replace(/\s/g, '').includes('重试')).click(); await settle()
  expect(orgCalls()).toHaveLength(2); expect(tree().textContent).toContain('测试车间'); expect(tree().textContent).not.toContain('加载失败')
})

test('接口成功返回空列表才显示无数据', async () => {
  mock.rows = []; await start()
  expect(tree().textContent).toContain('暂无组织数据'); expect(tree().textContent).not.toContain('加载失败')
})

test('刷新失败时保留已加载的树，同时明确提示可重试', async () => {
  const state = await start(); mock.mode = 'error'; await state.loadOrgOptions(); await settle()
  expect(tree().textContent).toContain('测试车间'); expect(tree().textContent).toContain('组织架构加载失败')
})

test('没有组织查看权限时不发组织请求，明确显示权限提示', async () => {
  perms.set = new Set(['system:person:list']); await start()
  expect(orgCalls()).toHaveLength(0); expect(tree().textContent).toContain('没有组织架构查看权限')
  expect(tree().textContent).not.toContain('暂无组织数据')
})

test('仅有新增权限时，打开新增仍加载其有权查看的组织选项', async () => {
  perms.set = new Set(['system:person:add', 'system:org:list']); const state = await start()
  expect(orgCalls()).toHaveLength(0); await state.openAdd(); await settle()
  expect(orgCalls()).toHaveLength(1); expect(state.showDlg).toBe(true); expect(state.orgNodes[0].children[0].orgName).toBe('测试车间')
})

test('首屏请求未完成时打开新增，复用同一次组织请求', async () => {
  mock.mode = 'pending'; const state = await start()
  expect(tree().textContent).toContain('正在加载组织架构'); expect(orgCalls()).toHaveLength(1)
  const opening = state.openAdd(); await nextTick(); expect(orgCalls()).toHaveLength(1)
  mock.resolve({ code: 200, data: mock.rows }); await opening; await settle()
  expect(state.showDlg).toBe(true); expect(tree().textContent).toContain('测试车间')
})

test('组织权限撤销后忽略仍在途的旧响应', async () => {
  mock.mode = 'pending'; const state = await start(); perms.set.delete('system:org:list'); await nextTick()
  mock.resolve({ code: 200, data: mock.rows }); await settle()
  expect(state.orgNodes).toHaveLength(0); expect(tree().textContent).toContain('没有组织架构查看权限')
  expect(tree().textContent).not.toContain('测试总部')
})

test('权限恢复后的新响应不会被撤权前的旧响应覆盖', async () => {
  mock.mode = 'pending'; const state = await start(); const resolveOld = mock.resolve
  perms.set.delete('system:org:list'); await nextTick()
  mock.mode = 'ok'; mock.rows = [{ orgId: 7, parentId: 0, orgName: '重新授权的组织' }]
  perms.set.add('system:org:list'); await settle()
  resolveOld({ code: 200, data: [{ orgId: 1, parentId: 0, orgName: '旧请求的组织' }] }); await settle()
  expect(orgCalls()).toHaveLength(2); expect(state.orgNodes[0].orgName).toBe('重新授权的组织')
  expect(tree().textContent).not.toContain('旧请求的组织')
})

test('缓存页面重新激活时刷新组织，同时保留当前组织筛选', async () => {
  const host = defineComponent({ setup() { const show = ref(true); return { show } }, render() { return h(KeepAlive, null, () => this.show ? h(Person) : null) } })
  wrapper = mount(host, { attachTo: document.body, global: config }); await settle()
  const state = wrapper.findComponent(Person).vm.$.setupState
  state.onTreeSelect(['2']); await settle(); wrapper.vm.show = false; await settle()
  mock.rows = [...mock.rows, { orgId: 3, parentId: 1, orgName: '测试新部门', orgCategory: '部门' }]
  wrapper.vm.show = true; await settle()
  expect(orgCalls()).toHaveLength(2); expect(tree().textContent).toContain('测试新部门'); expect(state.selectedOrgId).toBe('2')
})
