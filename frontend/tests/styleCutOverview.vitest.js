/*
 * 文件版本：1.0.0
 * 文件用途：验证工艺方案裁剪类型提示与构成总览。
 * 功能目的：防止混用整款与部件规则、越权查阅或在预览中出现审核操作。
 * 设计思路：以模拟的工艺方案和构成单隔离权限及数据变化，核对两个入口。
 * 实现方法：挂载页面、模拟查询接口，检查选项、提示、响应归属和总览操作。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/views/StyleProcessPlanManage.vue、frontend/src/views/StyleCutStructureManage.vue、frontend/src/components/StyleCutOverview.vue。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY，Codex 辅助，2026-12-15。验证记录见款式工艺方案功能任务。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/**
 * 文件用途：验证工艺方案裁剪类型提示与构成总览。
 * 功能目的：防止混用整款与部件规则、越权查阅或在预览中出现审核操作。
 * 设计思路：以模拟的工艺方案和构成单隔离权限及数据变化，核对两个入口。
 * 实现方法：挂载页面、模拟查询接口，检查选项、提示、响应归属和总览操作。
 * 依赖与引用：frontend/src/views/StyleProcessPlanManage.vue、frontend/src/views/StyleCutStructureManage.vue、frontend/src/components/StyleCutOverview.vue。
 * 维护责任：JY，Codex 辅助，2026-12-15。验证记录见款式工艺方案功能任务。
 */
import { afterEach, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import Plan from '../src/views/StyleProcessPlanManage.vue'
import Cut from '../src/views/StyleCutStructureManage.vue'

const mock = vi.hoisted(() => ({ request: vi.fn(), rights: new Set() }))
vi.mock('../src/utils/foundation', () => ({ foundationRequest: mock.request, foundationError: String }))
vi.mock('../src/utils/perms', () => ({ can: key => mock.rights.has(key) }))
vi.mock('vue-router', async importOriginal => ({
  ...await importOriginal(), useRoute: () => ({ query: {} }), onBeforeRouteLeave: vi.fn(),
}))

const style = { id:'39', styleCode:'TEST', styleName:'示例上衣' }
const snapshot = { style, documentCode:'CC-TEST', documentStatus:'draft', revision:'1', parts:[
  { componentId:'10',name:'大身',cutTypes:[{ cutTypeId:'11',name:'面布',bundles:[
    {pieces:[{name:'前片',quantity:1},{name:'后片',quantity:1}]},
  ] }] },
] }
let wrapper
afterEach(() => {
  wrapper?.unmount()
  mock.rights.clear()
  mock.request.mockReset()
  document.body.innerHTML = ''
})

async function start(canView) {
  mock.rights.add('rd:style-process:add')
  if (canView) mock.rights.add('rd:style-cut-composition:list')
  mock.request.mockResolvedValue([])
  wrapper = mount(Plan, {global:{stubs:{StandardListLayout:true, FoundationTable:true}}})
  await flushPromises()
  const state = wrapper.vm.$.setupState
  state.style = style
  state.options = { style, areas:[], operations:[], composition:{code:'CC-TEST',revision:'1'} }
  state.openNode()
  state.nodeForm.scope = 'cut'
  await flushPromises()
  return state
}

it('类型为空时说明补录入口，部件必选、裁剪可通用，无权限不能发起查阅', async () => {
  const state = await start(false)
  expect(state.cutTypeHint).toContain('留空表示整款通用')
  expect(state.cutTypeHint).toContain('款式部件裁剪构成')
  state.nodeForm.scope = 'component'
  await nextTick()
  expect(document.body.querySelector('.cut-type-hint').textContent).toContain('暂无可选部件')
  expect(document.body.textContent).not.toContain('查看裁剪构成')
  mock.request.mockClear()
  await state.previewComposition()
  expect(mock.request).not.toHaveBeenCalled()
})

it('工序中仅查看原构成，不带出审核操作，也不覆盖尚未应用的输入', async () => {
  const state = await start(true)
  state.nodeForm.instruction = '按色号松布'
  mock.request.mockResolvedValueOnce(snapshot)
  await state.previewComposition()
  await flushPromises()
  expect(mock.request).toHaveBeenLastCalledWith('get','/rd/style-cut/cut-composition/39')
  expect(document.body.querySelector('.snapshot-view').textContent).toContain('大身裁片包1')
  expect(document.body.querySelectorAll('.snapshot-footer button')).toHaveLength(1)
  document.body.querySelector('.snapshot-footer button').click()
  await nextTick()
  expect(state.previewOpen).toBe(false)
  expect(state.nodeForm.instruction).toBe('按色号松布')
})

it('构成单重建或打开了其他工序时不显示错误单据', async () => {
  const state = await start(true)
  mock.request.mockResolvedValueOnce({...snapshot,documentCode:'CC-OTHER'})
  await state.previewComposition()
  expect(state.previewOpen).toBe(false)
  mock.request.mockResolvedValueOnce(snapshot)
  const pending = state.previewComposition()
  state.openNode()
  await pending
  expect(state.previewOpen).toBe(false)
})

it('从原构成单查看时仍按权限和状态显示审核或反审核', async () => {
  mock.rights.add('rd:style-cut-composition:review')
  mock.rights.add('rd:style-cut-composition:reverse-review')
  mock.request.mockResolvedValue([])
  wrapper = mount(Cut,{global:{stubs:{StandardListLayout:true,FoundationTable:true}}})
  await flushPromises()
  const state = wrapper.vm.$.setupState
  state.savedOverview = snapshot
  state.overviewOpen = true
  await flushPromises()
  const actions = () => document.body.querySelector('.snapshot-footer').textContent.replace(/\s/g,'')
  expect(actions()).toBe('关闭审核')
  state.savedOverview = {...snapshot,documentStatus:'approved'}
  await nextTick()
  expect(actions()).toBe('关闭反审核')
})

it('通用裁剪工序只打开再应用时，空的裁剪类型名称不能产生修改记录和本机备份', async () => {
  mock.rights.add('rd:style-process:edit')
  const state = await start(true)
  const node = { key:'n1', operationId:'1', operationName:'松布', stageId:'cut', scope:'cut',
    cutTypeId:null, cutTypeName:null, relationId:null, standardMinutes:null,
    prices:[], predecessors:[], report:false, execution:'manual', accounting:'person' }
  state.options.operations = [{id:'1', name:'松布',stageId:'cut'}]
  state.loadDocument({ id:'1', versionId:'v1', revision:1, state:'draft',style,
    document:{name:'示例',remark:'',capability:'',nodes:[node],changes:[]} })
  state.editing = true
  state.openNode(state.draft.nodes[0])
  state.applyNode()
  expect(state.nodeOpen).toBe(false)
  expect(state.dirty).toBe(false)
  expect(state.draft.changes).toEqual([])
  state.openNode(state.draft.nodes[0])
  state.nodeForm.instruction = '确实做了修改'
  state.applyNode()
  expect(state.dirty).toBe(true)
  expect(state.draft.changes).toHaveLength(1)
})
