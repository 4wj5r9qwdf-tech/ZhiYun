/*
 * 修改标记：ZY-ERP-20261221-生产工作台回归
 * 实现方法：挂载组件，验证展示与接口参数。
 * 关键约束：隔离合成数据。
 * 最近修改时间：2026-12-21
 * 测试状态：定向验证，结果以任务记录为准。
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.0.0；文件用途：物料需求分区定向验证。
 * 功能目的：核对分 PO 汇总、分单据取数及权限。
 * 设计思路：以合成响应隔离权限与接口；不连接真实生产数据。
 * 依赖与引用：frontend/src/components/WorkbenchDemand.vue。
 * 初始开发人员：JY；初始开发时间：2026-12-21；当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）；最近测试时间：2026-12-21；测试人员：待确认（Codex 自动化验证）。
 */
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
const {get,post,permission} = vi.hoisted(()=>({get:vi.fn(),post:vi.fn(),permission:vi.fn(()=>true)}))
vi.mock('../src/api',()=>({default:{get,post}}))
vi.mock('../src/utils/perms',()=>({can:permission}))
import Demand from '../src/components/WorkbenchDemand.vue'
const detail={order:{orderId:'1',sourceType:'CUSTOMER_ORDER'},plans:[],demands:[{id:'1'},{id:'2',planId:'p'},{id:'3',planId:'q'}]}
function show(){
  return mount(Demand,{props:{detail,planId:'p',poNumber:'A',canCreate:false},global:{stubs:{
    'a-spin':{template:'<div><slot/></div>'},'a-alert':true,'a-radio-group':true,'a-input':true,'a-empty':true
  }}})
}
beforeEach(()=>{
  vi.clearAllMocks();permission.mockReturnValue(true)
  get.mockImplementation(async url=>{
    const budget=url.endsWith('/1')
    const item={materialId:1,materialName:'扣子',inventoryUnitName:'个',originalRaw:'1.2',plannedRaw:budget?'1.5':'2'}
    return {code:200,data:{sourceOrderId:'1',sourceType:'CUSTOMER_ORDER',status:'approved',calculationStatus:'ready',
      outputPlanId:budget?null:'p',items:[{...item,poNumber:'A'},{...item,poNumber:'B',plannedRaw:'99'}]}}
  })
})
describe('工作台物料',()=>{
  it('按范围限制读取，分开预算和正式量',async()=>{
    const w=show();await flushPromises()
    expect(get).toHaveBeenCalledTimes(2)
    expect(w.findAll('tbody tr')[0].findAll('td').slice(-5).map(c=>c.text())).toEqual(['1.2','0.3','1.5','1.2','2'])
  })
  it('无权限不读取',async()=>{
    permission.mockReturnValue(false);show();await flushPromises();expect(get).not.toHaveBeenCalled()
  })
  it('读取失败不展示残缺的合计',async()=>{
    get.mockRejectedValueOnce(new Error('失败'));const w=show();await flushPromises()
    expect(w.find('table').exists()).toBe(false);expect(w.vm.error).toBe('失败')
  })
})
