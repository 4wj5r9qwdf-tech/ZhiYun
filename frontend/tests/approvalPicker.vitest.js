/*
 * 文件用途：验证审批人员选择、自主订单审批入口和审批穿透。
 * 文件版本：1.1.0
 * 功能目的：保护原接口参数，验证不同审核权限对应的办理和查看入口。
 * 设计思路：挂载真实页面，用模拟业务和流程数据覆盖状态组合。
 * 实现方法：通过人员选择、表格和路由动作校对 DOM 与请求。
 * 关键约束：接口与测试单据均驻留在测试进程内。
 * 依赖与引用：../src/views/ApprovalWorkbench.vue、../src/views/ApprovalTaskMonitor.vue、../src/components/StandardPicker.vue
 * 初始开发人员：JY；初始开发时间：2026-12-11；当前责任人：待确认
 * 最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-18
 * 修改标记：ZY-ERP-20261217-自主订单，验证正审反审权限和进度穿透。
 * 最近测试时间：2026-12-18；测试人员：待确认；测试状态：定向 DOM 回归通过；测试范围与记录位置：自主订单任务记录。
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
import api from '../src/api/index.ts'
import StandardPicker from '../src/components/StandardPicker.vue'
import ApprovalWorkbench from '../src/views/ApprovalWorkbench.vue'
import ApprovalTaskMonitor from '../src/views/ApprovalTaskMonitor.vue'
import ApprovalBindingManage from '../src/views/ApprovalBindingManage.vue'
import ApprovalInitiated from '../src/views/ApprovalInitiated.vue'

let wrapper
const placeholder = {template:'<div />'}
const router=createRouter({history:createMemoryHistory(),routes:[
  {path:'/order/self-orders',name:'SelfOrderManage',component:placeholder},
  {path:'/approve/initiated',name:'ApprovalInitiated',component:placeholder},
  {path:'/:pathMatch(.*)*',name:'test',component:placeholder},
]})
async function settle(){await nextTick();await flushPromises();await nextTick()}
async function start(component,props={}){wrapper=mount(component,{props,attachTo:document.body,global:{plugins:[router]}});await settle();return wrapper.vm.$.setupState}
async function choose(title,id){
  const picker=wrapper.findAllComponents(StandardPicker).find(component=>component.props('title')===title)
  expect(picker).toBeTruthy()
  picker.vm.$.setupState.toggleRow(picker.props('items').find(item=>item.id===id));await settle()
  picker.vm.$.setupState.confirm();await settle()
}
beforeEach(async()=>{
  mock.calls=[];perms.set=new Set(['*']);perms.loaded=true;localStorage.clear();sessionStorage.clear();HTMLElement.prototype.scrollIntoView=vi.fn()
  api.get.mockReset().mockResolvedValue({code:200,data:{rows:[],total:0}})
  await router.push('/test')
})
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

const orderId = '1765905000000010010'
const selfOrder = {
  businessId:orderId, orderNo:'QA-SELF-ORDER', status:'submitted', targetDate:'2026-12-30', nodeCode:'review',
  document:{companyName:'测试公司',date:'2026-12-18',batch:'QA-BATCH',lines:[{
    styleId:'31',specKey:'single:blue:m',styleCode:'QA-STYLE',styleName:'测试款式',productionMode:'single',
    colorName:'蓝色',sizeName:'M',quantity:7,
  }]},
}

test.each([
  ['self_order', '自主订单', 'order:self-order:review', '办理', true],
  ['self_order_unapprove', '自主订单反审核', 'order:self-order:review', '查看', false],
  ['self_order_unapprove', '自主订单反审核', 'order:self-order:unapprove', '办理', true],
])('自主订单待办 %s 使用对应业务权限，并保留审批详情与原单穿透', async (type, name, permission, action, handled)=>{
  perms.set=new Set(['order:self-order:list',permission])
  api.get.mockImplementation(async url => {
    if (url === '/workflow/task/pageByTaskWait') return {code:200,data:{rows:[{id:'71',businessTitle:`${name} QA-SELF-ORDER`,nodeCode:'review'}],total:1}}
    if (url === '/approval/customer-orders/tasks/71') return {code:200,data:{...selfOrder,businessType:type}}
    if (url === '/workflow/task/getBackTaskNode/71/review') return {code:200,data:[]}
    if (url === '/workflow/task/getTask/71') return {code:200,data:{buttonList:[]}}
    if (url === '/order/self-orders/' + orderId) return {code:200,data:selfOrder}
    throw new Error(`意外读取：${url}`)
  })
  await start(ApprovalWorkbench,{kind:'waiting'})
  const row = wrapper.get('tr[data-row-key="71"]')
  expect(row.text()).toContain(name)
  expect(row.get('button').text()).toBe(action)
  await row.get('button').trigger('click')
  await settle()
  const detail = document.querySelector('.approval-document')
  expect(detail.textContent).toContain('测试款式')
  expect(detail.textContent).toContain('7 件')
  expect(document.querySelector('.approval-history').textContent.includes('审批意见')).toBe(handled)

  await row.get('a').trigger('click')
  await settle()
  expect(api.get).toHaveBeenCalledWith('/order/self-orders/' + orderId)
  expect(router.currentRoute.value).toMatchObject({name:'SelfOrderManage',query:{orderId}})
})

test('审批流程绑定允许分别配置自主订单审核与反审核', async ()=>{
  api.get.mockResolvedValue({code:200,data:{types:{self_order:'自主订单',self_order_unapprove:'自主订单反审核'}}})
  await start(ApprovalBindingManage)
  const rows = wrapper.findAll('.ant-table-tbody tr[data-row-key]')
  expect(rows).toHaveLength(2)
  expect(rows.map(row=>row.get('button').text())).toEqual(['设置流程','设置流程'])
  expect(rows.every(row=>!row.get('button').element.disabled)).toBe(true)
})

test('已打开的我发起的页面可加载自主订单反审核的进度链接并穿透原单', async ()=>{
  const instanceId='1765905000000010020'
  api.get.mockImplementation(async url=>{
    if (url === '/approval/customer-orders/initiated') return {code:200,data:[{
      instanceId,businessId:orderId,businessNo:selfOrder.orderNo,businessType:'self_order_unapprove',state:'pending',currentNode:'反审核人',
    }]}
    if (url === '/approval/customer-orders/initiated/' + instanceId) return {code:200,data:{business:{reversal:{reason:'QA 修改数量'}}}}
    throw new Error(`意外读取：${url}`)
  })
  await router.push({name:'ApprovalInitiated'})
  await start(ApprovalInitiated)
  expect(wrapper.get('tr[data-row-key="'+instanceId+'"]').text()).toContain('自主订单反审核')
  await router.push({name:'ApprovalInitiated',query:{instanceId}})
  await settle()
  expect(document.querySelector('.ant-modal').textContent).toContain('QA 修改数量')
  await wrapper.get('tr[data-row-key="'+instanceId+'"] a').trigger('click')
  await settle()
  expect(router.currentRoute.value).toMatchObject({name:'SelfOrderManage',query:{orderId}})
})
