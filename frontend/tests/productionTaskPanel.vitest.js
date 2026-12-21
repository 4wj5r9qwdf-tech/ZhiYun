/*
 * 修改标记：ZY-ERP-20261221-生产工作台回归
 * 实现方法：挂载组件，验证展示与接口参数。
 * 关键约束：隔离合成数据。
 * 最近修改时间：2026-12-21
 * 测试状态：定向验证，结果以任务记录为准。
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.0.0；文件用途：生产任务面板定向验证。
 * 功能目的：核对服务端数据、工段统计及受限下达。
 * 设计思路：以合成响应隔离权限与接口；不连接真实生产数据。
 * 依赖与引用：frontend/src/components/ProductionTaskPanel.vue。
 * 初始开发人员：JY；初始开发时间：2026-12-21；当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）；最近测试时间：2026-12-21；测试人员：待确认（Codex 自动化验证）。
 */
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
const {get,post,permission} = vi.hoisted(()=>({get:vi.fn(),post:vi.fn(),permission:vi.fn(()=>true)}))
vi.mock('../src/api',()=>({default:{get,post}}))
vi.mock('../src/utils/perms',()=>({can:permission}))
vi.mock('ant-design-vue',async (original)=>({...await original(),message:{warning:vi.fn(),success:vi.fn(),error:vi.fn()}}))
import Panel from '../src/components/ProductionTaskPanel.vue'
const scope={scheduleId:'s',scheduleNo:'PQ1',poNumber:'P1',deliveryIndex:1,stageKey:'cut',stageName:'裁剪',lines:[{lineKey:'L',colorName:'蓝',sizeName:'M',plannedQuantity:10,issuedQuantity:2,materialQuantity:3,predecessorQuantity:null,availableQuantity:3}]}
const base={orderId:'o',sourceType:'CUSTOMER_ORDER',planId:'p',schedules:[{id:'s'}],plans:[]}
function mountPanel(props=base) {return mount(Panel,{props,global:{stubs:{'a-modal':true,'a-drawer':true,'a-select':true,'a-select-option':true,'a-switch':true,'a-button':true,'a-alert':true,'a-empty':true}}})}
beforeEach(()=>{vi.clearAllMocks();permission.mockReturnValue(true);get.mockImplementation(url=>Promise.resolve({code:200,data:url.endsWith('/groups')?[]:url.includes('/options/')?{scopes:[scope],groups:[]}:{rows:[]}}))})
describe('生产任务面板',()=>{
  it('显示服务端可派限制，选择工段才统计，不把首道前序空值当异常',async()=>{
    const w=mountPanel();await flushPromises()
    expect(w.text()).toContain('选择工段后查看数量')
    expect(w.text()).toContain('物料可用 3')
    expect(w.text()).not.toContain('前序可用量待核实')
    w.vm.stage='cut'; await w.vm.$nextTick()
    expect(w.text()).toContain('计划 10');expect(w.text()).toContain('可派 3')
  })
  it('禁止超出可派数量的提交',async()=>{
    const w=mountPanel();await flushPromises()
    w.vm.openIssue(scope,scope.lines[0]);w.vm.groupId='g';w.vm.quantity=4
    await w.vm.submit();expect(post).not.toHaveBeenCalled()
  })
  it('下达携带选定工艺和班组，接收携带后端指定接收班组',async()=>{
    const w=mountPanel();await flushPromises(); post.mockResolvedValue({code:200,data:{}})
    w.vm.groups=[{groupId:'g',workshopId:'w',groupName:'一组',workshopName:'一车间'}]
    const line={...scope.lines[0],processVersions:[{id:'v1',label:'一版'},{id:'v2',label:'二版'}]}
    w.vm.openIssue(scope,line);w.vm.groupId='g';w.vm.quantity=2;w.vm.processVersionId='v2';await w.vm.submit()
    expect(post).toHaveBeenCalledWith('/production/tasks',expect.objectContaining({groupId:'g',workshopId:'w',quantity:2,processVersionId:'v2'}))
    w.vm.openAction({id:'t',revision:4,receiveGroupId:'g2'},'receive');w.vm.quantity=1;await w.vm.submit()
    expect(post).toHaveBeenCalledWith('/production/tasks/t/receive',{revision:4,quantity:1,groupId:'g2'})
  })
  it('报满后允许零合格完工，退料必须填写原因',async()=>{
    const w=mountPanel();await flushPromises();post.mockResolvedValue({code:200,data:{}})
    w.vm.openAction({id:'t',revision:4,quantity:2,reportedQuantity:2},'complete');w.vm.quantity=0;await w.vm.submit()
    expect(post).toHaveBeenCalledWith('/production/tasks/t/complete',{revision:4,qualifiedQuantity:0})
    post.mockClear();w.vm.openAction({id:'t',revision:5},'return-material');await w.vm.submit();expect(post).not.toHaveBeenCalled()
    w.vm.reason='实物退库';await w.vm.submit();expect(post).toHaveBeenCalledWith('/production/tasks/t/return-material',{revision:5,reason:'实物退库'})
  })
  it('未选计划时展示单号及状态，点击通知父页面选择',async()=>{
    const w=mountPanel({...base,planId:undefined,plans:[{id:'2',outputNo:'TC-2',status:'draft'}]});await flushPromises()
    expect(w.text()).toContain('TC-2');expect(w.text()).toContain('草稿')
    await w.find('.plan-choices a').trigger('click');expect(w.emitted('select-plan')).toEqual([['2']])
    expect(get).not.toHaveBeenCalled()
  })
  it('独立模式只查我的任务和班组，跨计划显示且不请求选项',async()=>{
    get.mockImplementation(url=>Promise.resolve({code:200,data:url.endsWith('/groups')?[]:{rows:[{id:'1',taskNo:'RW1',planId:'p1',stageKey:'cut',stageName:'裁剪',status:'started',canExecute:true,quantity:2,reportedQuantity:1}]}}))
    const w=mountPanel({standalone:true});await flushPromises()
    expect(get).toHaveBeenCalledWith('/production/tasks/mine',{})
    expect(get.mock.calls.every(([url])=>['/production/tasks/mine','/production/tasks/groups'].includes(url))).toBe(true)
    expect(w.text()).toContain('RW1');expect(w.text()).toContain('报满后可完工');expect(w.text()).not.toContain('请选择投产计划')
  })
  it('实收的批号和验收说明不可省略',async()=>{
    const w=mountPanel();await flushPromises();w.vm.materialForm={warehouseId:'w',receiptNo:'r',materialKey:'m',supply:'purchase',receivedQuantity:5,qualifiedQuantity:5}
    await w.vm.saveMaterial('receipts');expect(post).not.toHaveBeenCalled()
    post.mockResolvedValue({code:200,data:{}});w.vm.materialForm.batchNo='b';w.vm.materialForm.remark='验收合格'
    await w.vm.saveMaterial('receipts');expect(post).toHaveBeenCalledWith('/production/tasks/materials/receipts',expect.objectContaining({batchNo:'b',remark:'验收合格'}))
  })
  it('无排期指向上游并展示请求错误',async()=>{
    get.mockRejectedValue(new Error('读取失败'))
    const w=mountPanel({...base,schedules:[]});await flushPromises()
    expect(w.text()).toContain('当前没有排期')
    expect(w.vm.error).toBe('读取失败')
  })
})
