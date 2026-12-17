/*
 * 文件版本：1.0.0
 * 文件用途：验证审批人员选择不会提前执行办理或改派。
 * 功能目的：保护人员回填、外层确认及原接口参数。
 * 设计思路：挂载真实工作台和监控页面，模拟人员和业务接口。
 * 实现方法：挂载真实工作台和监控页面，模拟人员和业务接口。
 * 关键约束：不连接真实工作流或修改业务数据。
 * 依赖与引用：frontend/src/views/ApprovalWorkbench.vue；frontend/src/views/ApprovalTaskMonitor.vue；frontend/src/components/StandardPicker.vue
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：待确认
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
 * 文件用途：验证审批人员选择不会提前执行办理或改派。
 * 功能目的：保护人员回填、外层确认及原接口参数。
 * 实现方法：挂载真实工作台和监控页面，模拟人员和业务接口。
 * 关键约束：不连接真实工作流或修改业务数据。
 * 依赖与引用：frontend/src/views/ApprovalWorkbench.vue；frontend/src/views/ApprovalTaskMonitor.vue；frontend/src/components/StandardPicker.vue
 * 编制人员：JY；AI辅助工具：Codex；编制及测试时间：2026-12-11。
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'

const mock=vi.hoisted(()=>({calls:[]}))
vi.mock('../src/api/index.ts',()=>({default:{
  get:vi.fn(async()=>({code:200,data:{rows:[],total:0}})),
  post:vi.fn(async(url,body)=>{mock.calls.push(['post',url,body]);return {code:200,data:true}}),
  put:vi.fn(async(url,body)=>{mock.calls.push(['put',url,body]);return {code:200,data:true}}),
}}))
import { perms } from '../src/utils/perms.ts'
import StandardPicker from '../src/components/StandardPicker.vue'
import ApprovalWorkbench from '../src/views/ApprovalWorkbench.vue'
import ApprovalTaskMonitor from '../src/views/ApprovalTaskMonitor.vue'

let wrapper
const router=createRouter({history:createMemoryHistory(),routes:[{path:'/:pathMatch(.*)*',name:'test',component:{template:'<div />'}}]})
async function settle(){await nextTick();await flushPromises();await nextTick()}
async function start(component,props={}){wrapper=mount(component,{props,attachTo:document.body,global:{plugins:[router]}});await settle();return wrapper.vm.$.setupState}
async function choose(title,id){
  const picker=wrapper.findAllComponents(StandardPicker).find(component=>component.props('title')===title)
  expect(picker).toBeTruthy()
  picker.vm.$.setupState.toggleRow(picker.props('items').find(item=>item.id===id));await settle()
  picker.vm.$.setupState.confirm();await settle()
}
beforeEach(()=>{mock.calls=[];perms.set=new Set(['*']);perms.loaded=true;localStorage.clear();sessionStorage.clear();HTMLElement.prototype.scrollIntoView=vi.fn()})
afterEach(()=>{wrapper?.unmount();wrapper=undefined;vi.restoreAllMocks();document.body.innerHTML=''})

test('审批委派先回填人员，外层确认后才调用办理接口',async()=>{
  const state=await start(ApprovalWorkbench,{kind:'waiting'})
  state.current={id:'task-1'};state.runtimeAction='delegateTask';state.runtimePeople=[{value:'user-1',label:'测试人员 · D001'}]
  state.openRuntimePicker();await settle();await choose('选择审批人员','user-1')
  expect(state.runtimeUsers).toEqual(['user-1']);expect(mock.calls).toEqual([])
  await state.submitRuntimeAction();await settle()
  expect(mock.calls.find(call=>call[1]==='/workflow/task/taskOperation/delegateTask')[2]).toMatchObject({taskId:'task-1',userId:'user-1',userIds:['user-1']})
})

test('审批监控改派先回填人员，确认后保留任务和人员标识',async()=>{
  const state=await start(ApprovalTaskMonitor)
  state.selected={id:'task-1'};state.reassignOpen=true;state.users=[{value:'user-1',label:'测试人员（D001）'}]
  state.openAssigneePicker();await settle();await choose('选择新办理人','user-1')
  expect(state.assigneeId).toBe('user-1');expect(mock.calls).toEqual([])
  await state.reassign();await settle()
  expect(mock.calls.find(call=>call[1]==='/workflow/task/updateAssignee/user-1')[2]).toEqual(['task-1'])
})
