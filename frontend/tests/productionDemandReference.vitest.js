/*
 * 修改标记：ZY-ERP-20261221-自主投产物料需求，覆盖自主投产深链、试算、保存和未审核拦截。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 最近测试时间：2026-12-21
 * 测试状态：productionDemandReference.vitest.js 定向回归通过。
 * 文件版本：1.0.0
 * 文件用途：验证投产调度中的物料需求引用接口处理。
 * 功能目的：检查读取、选用、解除关联及失败时保留原状态。
 * 设计思路：挂载实际组件，以模拟接口返回值覆盖成功和业务错误。
 * 实现方法：核对引用修订号，并覆盖首次保存前的明细改量与失败后重试。
 * 关键约束：仅使用虚构数据，不访问真实接口或改写业务记录。
 * 依赖与引用：frontend/src/components/ProductionDemandReference.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：JY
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
 * 文件用途：验证投产调度中的物料需求引用接口处理。
 * 功能目的：检查读取、选用、解除关联及失败时保留原状态。
 * 设计思路：挂载实际组件，以模拟接口返回值覆盖成功和业务错误。
 * 实现方法：核对引用修订号，并覆盖首次保存前的明细改量与失败后重试。
 * 关键约束：仅使用虚构数据，不访问真实接口或改写业务记录。
 * 依赖与引用：frontend/src/components/ProductionDemandReference.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：JY；AI辅助工具：Codex；开发时间：2026-12-09；测试状态：见本次交付记录。
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'

const mock = vi.hoisted(() => ({ get:vi.fn(), put:vi.fn(), post:vi.fn() }))
vi.mock('../src/api/index.ts', () => ({ default: { get:mock.get, put:mock.put, post:mock.post } }))
import { perms } from '../src/utils/perms.ts'
import ProductionDemandReference from '../src/components/ProductionDemandReference.vue'
import MaterialDemandPlanManage from '../src/views/MaterialDemandPlanManage.vue'
import MaterialDemandWorkspace from '../src/components/MaterialDemandWorkspace.vue'

const demand = {id:'d1',planNo:'TEST-DEMAND-1',status:'draft',calculationStatus:'ready'}
const initial = {revision:7,selected:null,choices:[demand]}
let wrapper
async function settle(){await flushPromises();await nextTick()}
async function start(props={}) {
  wrapper=mount(ProductionDemandReference,{props:{planId:'p1',orderId:'o1',cancelled:false,...props},global:{stubs:{RouterLink:true}}})
  await settle()
  return wrapper.vm.$.setupState
}
beforeEach(()=>{mock.get.mockReset();mock.put.mockReset();mock.post.mockReset();mock.get.mockResolvedValue({code:200,data:structuredClone(initial)});perms.loaded=true;perms.set=new Set(['*'])})
afterEach(()=>{wrapper?.unmount();wrapper=undefined;vi.restoreAllMocks()})

test('读取需求候选，选用与解除关联均传入最新投产修订号',async()=>{
  const state=await start()
  expect(mock.get).toHaveBeenCalledWith('/order/material-demand-plans/for-production/p1')
  await state.choose();await settle()
  expect(state.data.choices[0].id).toBe('d1')
  mock.put.mockResolvedValueOnce({code:200,data:{revision:8,selected:demand,choices:[demand]}})
  await state.save('d1');await settle()
  expect(mock.put).toHaveBeenLastCalledWith('/order/material-demand-plans/for-production/p1/selection',{productionRevision:7,demandId:'d1'})
  expect(state.data.selected.id).toBe('d1');expect(wrapper.emitted('revision-change')[0]).toEqual([8])
  mock.put.mockResolvedValueOnce({code:200,data:{revision:9,selected:null,choices:[demand]}})
  await state.save(null);await settle()
  expect(mock.put).toHaveBeenLastCalledWith('/order/material-demand-plans/for-production/p1/selection',{productionRevision:8,demandId:null})
  expect(state.data.selected).toBeNull();expect(wrapper.emitted('revision-change')[1]).toEqual([9])
})

test('保存业务错误不改变已读取的引用、修订和弹窗状态',async()=>{
  const state=await start();await state.choose();await settle()
  mock.put.mockResolvedValueOnce({code:409,msg:'修订已变化',data:null})
  await state.save('d1');await settle()
  expect(state.data.revision).toBe(7);expect(state.data.selected).toBeNull();expect(state.opened).toBe(true)
  expect(wrapper.emitted('revision-change')).toBeUndefined()
})

test('读取业务错误提供重试状态；无编辑权限或已取消时不显示选择入口',async()=>{
  mock.get.mockResolvedValueOnce({code:500,msg:'读取失败',data:null})
  const state=await start();expect(state.loadError).toBe(true)
  await state.load();await settle();expect(state.loadError).toBe(false);expect(state.data.revision).toBe(7)
  perms.set=new Set();await nextTick();expect(state.editable).toBe(false);expect(wrapper.find('.work-link-heading button').exists()).toBe(false)
  perms.set=new Set(['*']);await wrapper.setProps({cancelled:true});expect(state.editable).toBe(false)
})

async function mountDemandEditor(query) {
  const router=createRouter({history:createMemoryHistory(),routes:[{path:'/',name:'test',component:{template:'<div />'}},
    {path:'/demand',name:'MaterialDemandPlanManage',component:{template:'<div />'}},
    {path:'/orders',name:'CustomerOrderManage',component:{template:'<div />'}},
    {path:'/self-orders',name:'SelfOrderManage',component:{template:'<div />'}},
    {path:'/output-plans',name:'OutputPlanManage',component:{template:'<div />'}},
    {path:'/style-boms',name:'StyleBomManage',component:{template:'<div />'}}]})
  await router.push(query ? {name:'MaterialDemandPlanManage',query} : '/');await router.isReady()
  wrapper=mount(MaterialDemandPlanManage,{global:{plugins:[router],directives:{'business-form-keyboard':{}}}})
  await settle()
  return wrapper.vm.$.setupState
}

test('工作台按订单新增走精确候选和算料预览，打开页面时不自动生成单据',async()=>{
  const orderId='9223372036854775001'
  const items=['TEST-PO','OTHER-PO'].map((poNumber,index)=>({itemId:String(index+1),poNumber,originalRaw:'10',plannedRaw:'10'}))
  mock.get.mockImplementation(async url=>{
    if(url.endsWith('/eligible-orders')) return {code:200,data:[{orderId,orderNo:'TEST-ORDER'}]}
    if(url.includes('/source-preview/')) return {code:200,data:{calculated:true,items,
      summary:items.map(item=>({key:item.itemId,materialCode:`TEST-${item.itemId}`,sources:[item]}))}}
    return {code:200,data:{rows:[],total:0}}
  })
  const state=await mountDemandEditor({create:'1',orderId,poNumber:'TEST-PO'})
  expect(mock.get).toHaveBeenCalledWith('/order/material-demand-plans/eligible-orders',expect.objectContaining({params:{includeExisting:true,orderId}}))
  expect(mock.get).toHaveBeenCalledWith(`/order/material-demand-plans/source-preview/${orderId}`,expect.anything())
  expect(state.creating).toBe(true)
  expect(state.reference.id).toBe(orderId)
  expect(state.detailDocument.items).toHaveLength(2)
  const demand=wrapper.findComponent(MaterialDemandWorkspace).vm.$.setupState
  expect(demand.po).toBe('TEST-PO')
  expect(demand.groups.map(group=>group.materialCode)).toEqual(['TEST-1'])
  expect(mock.post).not.toHaveBeenCalled()
})

test('工作台自主投产通过统一投产详情预览和保存，返回同一需求单',async()=>{
  const outputId='9223372036854775011', sourceOrderId='9223372036854775003'
  const item={itemId:'preview-1',lineNo:1,poNumber:'',originalRaw:'24',plannedRaw:'24',inventoryUnitName:'米'}
  const preview={calculated:true,calculationBasis:'self-basis',items:[item],summary:[{key:'g',materialCode:'QA',sources:[item]}]}
  const output={id:outputId,sourceType:'SELF_ORDER',sourceOrderId,orderNo:'QA-SELF',companyName:'测试公司',
    status:'draft',outputConfirmedAt:'2026-12-21T10:00:00Z',outputNo:'TP-1',productionTotal:12,targetDate:'2026-12-22'}
  const saved={id:'901',sourceType:'SELF_ORDER',sourceOrderId,selfOrderId:sourceOrderId,sourceOrderNo:'QA-SELF',
    outputPlanId:outputId,status:'draft',calculationStatus:'ready',document:{companyName:'测试公司',targetDate:'2026-12-22'},
    items:[item],summary:preview.summary}
  mock.get.mockImplementation(async url=>{
    if(url===`/production/plans/${outputId}/output`) return {code:200,data:output}
    if(url.endsWith(`/self-output/${outputId}/preview`)) return {code:200,data:preview}
    return {code:200,data:{rows:[],total:0}}
  })
  mock.post.mockResolvedValue({code:200,data:saved})

  const state=await mountDemandEditor({openOutput:outputId,sourceOrderId})
  expect(state.reference.sourceOrderId).toBe(sourceOrderId)
  expect(state.detailDocument.items).toHaveLength(1)
  expect(wrapper.findComponent(MaterialDemandWorkspace).props('selfDemand')).toBe(true)
  expect(mock.post).not.toHaveBeenCalled()
  await state.saveDraft();await settle()
  expect(mock.post).toHaveBeenCalledTimes(1)
  expect(mock.post).toHaveBeenCalledWith(`/order/material-demand-plans/self-output/${outputId}/prepared`,
    expect.objectContaining({calculationBasis:'self-basis'}),expect.anything())
  expect(state.form.id).toBe('901')
  expect(wrapper.find('a[href*="self-orders"]').attributes('href')).toContain(sourceOrderId)
})

test('未审核的自主投产提示先审核，禁用需求保存且不写客户需求',async()=>{
  mock.get.mockImplementation(async url=>url.endsWith('/preview')
    ?{code:200,data:{calculationMessage:'请先审核投产计划，再按该计划算料'}}
    :{code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  state.startCreate('outputPlan',{id:'11',sourceType:'SELF_ORDER',sourceOrderId:'100',orderNo:'QA-SELF'});await settle()
  expect(wrapper.text()).toContain('请先审核投产计划')
  expect(state.cannotSaveMissingBom).toBe(true)
  await state.saveDraft()
  expect(mock.post).not.toHaveBeenCalled()
})

test('只有需求查看权限时工作台新增不查询来源，也不写入单据',async()=>{
  mock.get.mockResolvedValue({code:200,data:{rows:[],total:0}})
  perms.set=new Set(['order:material-demand-plan:list'])
  const state=await mountDemandEditor({create:'1',orderId:'100'})
  expect(state.creating).toBe(false)
  expect(mock.get.mock.calls.some(([url])=>url.includes('/eligible-orders') || url.includes('/source-preview/'))).toBe(false)
  expect(mock.post).not.toHaveBeenCalled()
})

test('新增和编辑的引用单据位于明细滚动区之外',async()=>{
  const item={itemId:'1',lineNo:1,originalRaw:'10',plannedRaw:'10',inventoryUnitName:'个'}
  const preview={calculated:true,calculationBasis:'basis',items:[item],summary:[{key:'g',sources:[item]}]}
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')?{code:200,data:preview}:{code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'});await settle()
  expect(wrapper.find('.mrp-source-pin .mrp-source').exists()).toBe(true)
  expect(wrapper.find('.mrp-source-counts').text()).toContain('1 项物料需求')
  expect(wrapper.find('.mrp-source-counts').text()).toContain('1 条用料来源')
  expect(wrapper.find('.mrp-source-tools').text()).toContain('显示完整精度')
  expect(wrapper.find('.demand-intro').exists()).toBe(false)
  expect(wrapper.find('.mrp-content .mrp-source').exists()).toBe(false)
  expect(wrapper.find('.mrp-content .demand-table').exists()).toBe(true)
  await state.open({id:'1'},{id:'1',status:'draft',calculationStatus:'ready',document:{},items:[item],summary:preview.summary});await settle()
  expect(wrapper.find('.mrp-source-pin .mrp-source').exists()).toBe(true)
  expect(wrapper.find('.mrp-content .demand-table').exists()).toBe(true)
})

test('需求单内不显示投产计划快捷新建入口',async()=>{
  mock.get.mockResolvedValue({code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  const document={id:'1',orderId:'100',status:'draft',calculationStatus:'ready',document:{},items:[],summary:[]}
  await state.open({id:'1'},document);await settle()
  expect(wrapper.text()).not.toContain('引用本订单的投产计划')
  await state.open({id:'1'},{...document,status:'approved'});await settle()
  expect(wrapper.text()).not.toContain('引用本订单的投产计划')
  state.startCreate();await settle()
  expect(wrapper.text()).toContain('投产计划')
})

test('物料需求来源读取使用响应体，查询投产分页并显示接口错误',async()=>{
  mock.get.mockImplementation(async url=>url==='/production/plans'
    ? {code:200,data:{rows:[{id:'p2',outputNo:'TEST-OUTPUT-2'}],total:1}}
    : {code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  state.startCreate('outputPlan',{id:'p2',orderId:'o1',outputNo:'TEST-OUTPUT-2'},'o1')
  state.openSources();await settle()
  expect(mock.get).toHaveBeenCalledWith('/production/plans',{params:{sourceOrderId:'o1',keyword:'',page:1,size:10,activeOnly:true,outputView:true}})
  expect(state.sources[0].id).toBe('p2');expect(state.sourceTotal).toBe(1);expect(state.sourceSelected).toEqual(['p2'])
  mock.get.mockResolvedValueOnce({code:500,msg:'来源查询失败',data:null})
  await state.loadSources(2);await settle()
  expect(state.sourceError).toBe('来源查询失败');expect(state.sources).toEqual([]);expect(state.sourceTotal).toBe(0)
})

test('订单或投产来源缺 BOM 时提示补建并审核，禁止生成新的空草稿',async()=>{
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')
    ? {code:200,data:{calculationMessage:'PO PO1 · ST001 · 外套 缺少已审核 BOM，请先建立并审核对应款式 BOM'}}
    : {code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  for (const source of ['customerOrder','outputPlan']) {
    state.startCreate(source,{id:'p1',orderId:'100',orderNo:'TEST-ORDER'},'100');await settle()
    expect(state.missingBom).toBe(true)
    expect(wrapper.text()).toContain('ST001 · 外套')
    expect(wrapper.text()).toContain('前往款式 BOM')
    expect(wrapper.text()).toContain('重新读取')
    expect(state.cannotSaveMissingBom).toBe(true)
    await state.saveDraft()
    expect(mock.post).not.toHaveBeenCalled()
  }
})

test('首次保存前可调整数量，保存失败保留本次输入',async()=>{
  const item={itemId:'preview-1',lineNo:1,poNumber:'PO-1',originalRaw:'100',plannedRaw:'100',inventoryUnitName:'个'}
  const preview={calculated:true,calculationBasis:'test-basis',items:[item],
    summary:[{key:'test-group',sources:[item]}]}
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')
    ? {code:200,data:preview}
    : {code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'})
  await settle()
  expect(state.canEditQuantities).toBe(true)
  state.changeQuantity('preview-1','117')
  expect(state.detailRows[0].plannedQuantity).toBe('117')
  state.remarkValue='测试单据备注'
  mock.post.mockResolvedValueOnce({code:500,msg:'计划版本已变化'})
  await state.saveDraft()
  expect(mock.post).toHaveBeenCalledWith('/order/material-demand-plans/generate/100/prepared',
    {calculationBasis:'test-basis',items:[{lineNo:1,plannedQuantity:'117'}],backups:[],reason:'',remark:'测试单据备注',manualTotalUnits:{}},
    {params:{outputPlanId:undefined,existingPlanId:undefined,existingRevision:undefined},timeout:60000})
  expect(state.creating).toBe(true)
  expect(state.detailRows[0].plannedQuantity).toBe('117')
  expect(state.remarkValue).toBe('测试单据备注')
})

test('已保存草稿修改数量要求人工原因，备注单独修改可保存',async()=>{
  mock.get.mockResolvedValue({code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  const item={itemId:'1',originalRaw:'100',plannedRaw:'100',inventoryUnitName:'个'}
  await state.open({id:'1'},{id:'1',planNo:'TEST',status:'draft',calculationStatus:'ready',revision:1,document:{demandRemark:'旧备注'},items:[item],summary:[]});await settle()
  state.changeQuantity('1','110');state.applyAllocationUpdates(new Map(), 'PO 分配操作');await state.saveQuantities()
  expect(mock.put).not.toHaveBeenCalled()
  state.changeQuantity('1','100');state.remarkValue='新备注'
  mock.put.mockResolvedValueOnce({code:500,msg:'测试拦截保存'})
  await state.saveQuantities()
  expect(mock.put).toHaveBeenCalledWith('/order/material-demand-plans/1/draft',{revision:1,reason:'',remark:'新备注',manualTotalUnits:{},items:[]},{params:undefined,timeout:undefined})
})

test('单据头保留多个 PO 交期、款式版本和供料方式，明细筛选不改变头部范围',async()=>{
  const items=[
    {itemId:'a',poNumber:'PO-1',poDueDate:'2026-12-20',sourceStyleCode:'A',bomId:'101',bomVersion:'V1',supplyMode:'customer',originalRaw:'1',plannedRaw:'1',purchaseUnits:[{unitName:'盒',mode:'FIXED',inventoryFactor:'20'}]},
    {itemId:'b',poNumber:'PO-2',poDueDate:'2026-12-22',sourceStyleCode:'B',bomId:'102',bomVersion:'V2',supplyMode:'purchase',originalRaw:'2',plannedRaw:'2',purchaseUnits:[]},
  ]
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')
    ? {code:200,data:{calculated:true,items,summary:[]}}
    : {code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'})
  await settle()
  expect(state.sourceFacts.pos).toEqual(['PO-1 · 2026-12-20','PO-2 · 2026-12-22'])
  expect(state.sourceFacts.boms).toEqual([{id:'101',label:'A · 版本 V1'},{id:'102',label:'B · 版本 V2'}])
  expect(state.sourceFacts.supplies).toEqual(['客供','自采'])
  expect(state.detailRows.map(row=>row.purchaseUnitLabel)).toEqual(['盒','未设置'])
  expect(state.sourceFacts.pos).toHaveLength(2)
})

test('已保存需求计划的引用信息使用纵向表单并保留来源链接',async()=>{
  mock.get.mockResolvedValue({code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  await state.open({id:'d1'},{id:'d1',planNo:'TEST-MRP',orderId:'100',sourceOrderNo:'TEST-ORDER',status:'draft',
    document:{customerName:'测试客户',pos:[{number:'PO-1',due:'2026-12-20',supply:'customer'}]},
    items:[{itemId:'a',poNumber:'PO-1',poDueDate:'2026-12-20',sourceStyleCode:'A',bomVersion:'V1',supplyMode:'customer',originalRaw:'1',plannedRaw:'1'}],summary:[]})
  await settle()
  expect(wrapper.find('.mrp-source-form').classes()).toContain('ant-form-vertical')
  expect(wrapper.find('.mrp-source').text()).toContain('来源订单')
  expect(wrapper.find('.mrp-source a').text()).toBe('TEST-ORDER')
  expect(wrapper.findAll('.mrp-source input').some(input=>input.element.value==='测试客户' && input.element.readOnly)).toBe(true)
  expect(state.sourceFacts.boms).toEqual([{id:'',label:'A · 版本 V1'}])
  // 老单缺少 BOM 主键时不猜测目标，保留文本展示。
  expect(wrapper.find('.mrp-source-form a[href*="bomId"]').exists()).toBe(false)
})

test('单个实际 BOM 版本可以通过主键穿透，套装子款重复明细合并',async()=>{
  const items=[{itemId:'a',sourceStyleCode:'A',childStyleCode:'A1',bomId:'101',bomVersion:'1'},
    {itemId:'b',sourceStyleCode:'A',childStyleCode:'A2',bomId:'101',bomVersion:'1'}]
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')?{code:200,data:{calculated:true,items,summary:[]}}:{code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor();state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'});await settle()
  expect(state.sourceFacts.boms).toEqual([{id:'101',label:'A · 版本 1'}])
  expect(wrapper.find('.mrp-source-form a[href*="bomId=101"]').exists()).toBe(true)
})

test('物料工作区的 PO 分配写回来源行并在首次保存时提交',async()=>{
  const items=[
    {itemId:'preview-1',lineNo:1,poNumber:'PO1',originalRaw:'100',plannedRaw:'100',inventoryUnitName:'个',unitPlaces:0},
    {itemId:'preview-2',lineNo:2,poNumber:'PO2',originalRaw:'50',plannedRaw:'50',inventoryUnitName:'个',unitPlaces:0},
  ]
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')?{code:200,data:{calculated:true,calculationBasis:'basis',items,summary:[{key:'g',materialCode:'TEST-M',sources:items}]}}:{code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'});await settle()
  const workspace=wrapper.findComponent(MaterialDemandWorkspace)
  expect(workspace.exists()).toBe(true)
  const work=workspace.vm.$.setupState
  work.openAllocation(work.allGroups[0]);work.target='165';work.distributeTarget();work.applyAllocation();await nextTick()
  expect(state.itemsById.get('preview-1').plannedQuantity).toBe('110')
  expect(state.itemsById.get('preview-2').plannedQuantity).toBe('55')
  mock.post.mockResolvedValueOnce({code:500,msg:'测试拦截保存'})
  await state.saveDraft()
  expect(mock.post.mock.calls.at(-1)[1].items).toEqual([{lineNo:1,plannedQuantity:'110'},{lineNo:2,plannedQuantity:'55'}])
})

test('物料工作区设置加备时展示比例、固定数量和采购单位取整选项',async()=>{
  const item={itemId:'preview-1',lineNo:1,poNumber:'PO1',originalRaw:'10',plannedRaw:'10',inventoryUnitName:'个'}
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')?{code:200,data:{calculated:true,items:[item],summary:[{key:'g',sources:[item],roundingUnits:[{unitId:'u',unitName:'盒',inventoryFactor:'20'}]}]}}:{code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor()
  state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'});await settle()
  state.openBackupDialog(['g']);await settle()
  expect(document.body.textContent).toContain('按比例')
  expect(document.body.textContent).toContain('库存单位固定数量')
  expect(document.body.textContent).toContain('按采购单位向上取整')
})

test('首次预览加备可以不填原因，已保存草稿加备仍必须填写原因',async()=>{
  const item={itemId:'preview-1',lineNo:1,poNumber:'PO1',originalRaw:'10',plannedRaw:'10',inventoryUnitName:'个'}
  const preview={calculated:true,calculationBasis:'basis',items:[item],summary:[{key:'g',sources:[item],roundingUnits:[]}]}
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')?{code:200,data:preview}:{code:200,data:{rows:[],total:0}})
  mock.post.mockResolvedValue({code:200,data:preview})
  const state=await mountDemandEditor()
  state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'});await settle()
  state.openBackupDialog(['g']);state.backupValue='3';await state.saveBackup()
  expect(mock.post.mock.calls[0][1].backups[0].reason).toBe('')
  await state.open({id:'1'},{id:'1',status:'draft',calculationStatus:'ready',document:{},items:[item],summary:preview.summary});await settle()
  state.openBackupDialog(['g']);state.backupValue='3';await state.saveBackup()
  expect(mock.put).not.toHaveBeenCalled()
})

test('主表直接输入采购单位计划总量，折回库存并随草稿保存',async()=>{
  const item={itemId:'preview-1',lineNo:1,poNumber:'PO1',originalRaw:'10',plannedRaw:'10',inventoryUnitName:'米'}
  const preview={calculated:true,calculationBasis:'basis',items:[item],summary:[{key:'g',sources:[item],roundingUnits:[{unitId:'12',unitName:'卷',inventoryFactor:'100'}]}]}
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')?{code:200,data:preview}:{code:200,data:{rows:[],total:0}})
  mock.post.mockResolvedValue({code:200,data:preview})
  const state=await mountDemandEditor();state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'});await settle()
  state.manualTotalPending=true
  await state.saveDraft();expect(mock.post).not.toHaveBeenCalled()
  state.manualTotalPending=false
  let input=wrapper.findComponent(MaterialDemandWorkspace).find('input[aria-label=" 采购单位计划总量"]')
  await input.trigger('focus');await input.setValue('2');await input.trigger('blur');await settle()
  expect(state.itemsById.get('preview-1').plannedQuantity).toBe('200')
  mock.post.mockResolvedValueOnce({code:500,msg:'测试拦截保存'})
  await state.saveDraft()
  expect(mock.post.mock.calls[0][1].items).toEqual([{lineNo:1,plannedQuantity:'200'}])
  expect(mock.post.mock.calls[0][1].manualTotalUnits).toEqual({g:'12'})
  expect(mock.post.mock.calls[0][1].reason).toContain('计划准备 2 卷')
})

test('快捷保存会先完成当前数量输入，非法值仍阻止保存',async()=>{
  const item={itemId:'preview-1',lineNo:1,poNumber:'PO1',originalRaw:'10',plannedRaw:'10',inventoryUnitName:'米'}
  const preview={calculated:true,calculationBasis:'basis',items:[item],summary:[{key:'g',sources:[item],roundingUnits:[{unitId:'12',unitName:'卷',inventoryFactor:'100'}]}]}
  mock.get.mockImplementation(async url=>url.includes('/source-preview/')?{code:200,data:preview}:{code:200,data:{rows:[],total:0}})
  const state=await mountDemandEditor();document.body.appendChild(wrapper.element)
  state.startCreate('customerOrder',{orderId:'100',orderNo:'TEST-ORDER'});await settle()
  let input=wrapper.findComponent(MaterialDemandWorkspace).find('input[aria-label=" 采购单位计划总量"]')
  input.element.focus();await input.setValue('abc');await state.saveDraft()
  expect(mock.post).not.toHaveBeenCalled();expect(state.manualTotalPending).toBe(true)
  input=wrapper.findComponent(MaterialDemandWorkspace).find('input[aria-label=" 采购单位计划总量"]')
  input.element.focus();await input.setValue('2')
  mock.post.mockResolvedValueOnce({code:500,msg:'测试拦截保存'})
  await state.saveDraft()
  expect(state.manualTotalPending).toBe(false)
  expect(mock.post.mock.calls[0][1].items).toEqual([{lineNo:1,plannedQuantity:'200'}])
})
