/*
 * 修改标记：ZY-ERP-20261221-生产工作台穿透、多张到料与 PO 范围回归
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.0.0
 * 文件用途：验证业务选择器接入公共交互后的选择、取消与回填。
 * 功能目的：保护业务数据范围、历史停用值、服务端分页和原有草稿规则。
 * 设计思路：挂载实际页面及公共组件，使用带明显标识的独立测试资料。
 * 实现方法：模拟接口并覆盖人员、颜色、尺码、款式、物料、裁剪及订单选择。
 * 关键约束：不连接或写入真实业务库，不替代员工权限验收。
 * 依赖与引用：frontend/src/components/StandardPicker.vue；frontend/src/components/ProductionOrderPicker.vue；Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-09
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 修改标记：ZY-ERP-20261217-自主订单，客户订单与自主订单共用数量矩阵。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：验证业务选择器接入公共交互后的选择、取消与回填。
 * 文件版本：1.0.0
 * 功能目的：保护业务数据范围、历史停用值、服务端分页和原有草稿规则。
 * 设计思路：挂载实际页面及公共组件，使用带明显标识的独立测试资料。
 * 实现方法：模拟接口并覆盖人员、颜色、尺码、款式、物料、裁剪及订单选择。
 * 关键约束：不连接或写入真实业务库，不替代员工权限验收。
 * 依赖与引用：frontend/src/components/StandardPicker.vue；frontend/src/components/ProductionOrderPicker.vue；Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-业务选择器统一
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：见任务记录
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { Modal as ProductionModal } from 'ant-design-vue'
import Modal from 'ant-design-vue/es/modal'

const mock = vi.hoisted(() => ({ calls: [], sales: [], orderSource:null, productionResponses:{} }))
vi.mock('../src/api/index.ts', () => ({ default: {
  get: vi.fn(async (url, config) => {
    mock.calls.push(['get', url, config])
    if (mock.productionResponses[url]) return {code:200,data:structuredClone(mock.productionResponses[url])}
    if (url === '/system/customer/sales-options') return { code: 200, data: mock.sales }
    if (url === '/system/customer/category-options') return { code: 200, data: { rows: [], configured: true } }
    if (url.includes('/rd/style-bom/context/')) return { code: 200, data: { parts: [], specs: [], nextVersion: 1 } }
    if (url === '/order/customer-orders/styles/st1') return { code:200, data:{ parts:[{ colors:[{value:'red',label:'红色'}], sizes:[{value:'s',label:'小码'},{value:'m',label:'中码'}], excluded:[] }], specs:[] } }
    if (url === '/order/self-orders/options') return { code:200, data: {
      companies:[{value:'co1',label:'测试公司'}],
      categories:{rows:[{id:'cat',schemeId:'sc',schemeName:'分类',name:'测试分类',selectable:true}]},
      styles:[{id:'st1',categoryId:'cat',styleCode:'TEST-001',name:'测试款',productionMode:'single'},
        {id:'st2',categoryId:'other',styleCode:'TEST-002',name:'另一款',productionMode:'single'}],
    } }
    if (url === '/order/self-orders/styles/st1/specifications') return { code:200, data:[
      {specKey:'single:red:s',colorName:'红色',sizeName:'小码',skuId:'sku1',skuCode:'000101'},
      {specKey:'single:red:m',colorName:'红色',sizeName:'中码',skuId:null,skuCode:null},
      {specKey:'single:red:l',colorName:'红色',sizeName:'大码',skuId:null,skuCode:null},
    ] }
    if (url === '/order/self-orders/qa-supplement') return { code:200, data:{
      id:'qa-supplement',revision:1,orderNo:'QA-SUPPLEMENT',companyId:'co1',targetDate:'2026-12-20',
      document:{ date:'2026-12-17',batch:'',remark:'',companyName:'测试公司',lines:[
        {styleId:'st1',styleCode:'TEST-001',productionMode:'single',specKey:'single:red:s',sizeName:'小码',
          skuId:'sku1',skuCode:'QA-OLD',quantity:1},
        {styleId:'st1',styleCode:'TEST-001',productionMode:'single',specKey:'single:red:m',sizeName:'中码',
          skuId:null,skuCode:null,supplementedSku:{id:'sku2',code:'QA-LATER'},quantity:2},
        {styleId:'st1',styleCode:'TEST-001',productionMode:'single',specKey:'single:red:l',sizeName:'大码',
          skuId:null,skuCode:null,quantity:3},
      ] },
    } }
    if (url === '/production/plans/order-options') return { code:200, data:{ rows:config?.params?.sourceType==='SELF_ORDER' ? [{sourceOrderId:'order-1',orderNo:'SELF-ORD',companyName:'测试公司'}] : [{orderId:'order-1',orderNo:'TEST-ORD',customerName:'测试客户',poCount:1}], total:1 } }
    if (url === '/order/material-demand-plans/output-options') return { code:200, data:{ rows:[{id:'order-1',planNo:'TEST-MRP',sourceOrderNo:'TEST-ORD',customerName:'测试客户'}],total:1 } }
    if (url === '/production/plans/order-options/order-1') return { code:200, data:mock.orderSource || {orderId:'order-1',orderNo:'TEST-ORD',customerName:'测试客户',supply:'customer',groups:[{poNumber:'TEST-PO',lines:[]}],stages:[]} }
    if (url === '/workflow/task/currentTaskAllUser/task-1') return { code:200, data:[{userId:'node-user',nickName:'当前节点办理人'}] }
    if (url.includes('/cut-composition/st1')) return { code:200, data:{revision:'1',parts:[]} }
    if (url.includes('/rd/style/spec-options')) return { code: 200, data: { colors: [], sizes: [], sizeGroups: [] } }
    if (url.includes('/default-category')) return { code: 200, data: { options: [], schemes: [], configured: true } }
    if (url.includes('/person/list') || url.includes('/customer/list')) return { code: 200, data: { rows: [], total: 0 } }
    const rows = []; rows.rows = []; rows.total = 0
    return { code: 200, data: rows }
  }),
  post: vi.fn(async (url, body) => { mock.calls.push(['post', url, body]); if(mock.productionResponses[url]) return {code:200,data:structuredClone(mock.productionResponses[url])}; if(url==='/production/plans/from-self-order/order-1/output') return {code:200,data:{id:'plan-1',revision:1,sourceType:'SELF_ORDER',sourceOrderId:'order-1',orderId:null,orderNo:'SELF-ORD',companyName:'测试公司',status:'draft',document:{groups:mock.orderSource.groups.map(g=>({...g,lines:g.lines.filter(l=>body.groups[0].lines.some(x=>x.lineKey===l.lineKey)).map(l=>({...l,committed:5,extra:0}))})),stages:[],arrivals:[],remark:''},sourceGroups:mock.orderSource.groups}}; return { code: 200, data: 'test-id' } }),
  put: vi.fn(async (url, body) => { mock.calls.push(['put', url, body]); return { code: 200, data: mock.productionResponses[url] ? structuredClone(mock.productionResponses[url]) : 'test-id' } }),
  request: vi.fn(async ({ method, url, data }) => {
    mock.calls.push([method, url, data])
    if (url === '/order/self-orders/demand/preview') return {code:200,data:[
      {lineKey:'st1/single:red:s',label:'测试款 · 小码',quantity:4,unit:'件',bomCode:'QA-BOM',bomVersion:1,
        details:[{materialId:'mat1',material:'测试物料',unitId:'u1',unit:'件',quantity:'20',
          purchaseUnits:[{unitId:'u2',unitName:'盒',mode:'FIXED',inventoryFactor:'10',quantity:'2'}]}]},
      {lineKey:'st1/single:red:m',label:'测试款 · 中码',quantity:2,unit:'件',issue:'缺少已审核 BOM'},
    ]}
    return { code: 200, data: 'test-id' }
  }),
  delete: vi.fn(async () => ({ code: 200 })),
} }))

import { perms } from '../src/utils/perms.ts'
import { businessFormKeyboard } from '../src/utils/businessFormKeyboard.ts'
import StandardPicker from '../src/components/StandardPicker.vue'
import ProductionOrderPicker from '../src/components/ProductionOrderPicker.vue'
import Customer from '../src/views/CustomerManage.vue'
import Material from '../src/views/MaterialManage.vue'
import Style from '../src/views/StyleManage.vue'
import Size from '../src/views/SizeDataManage.vue'
import Bom from '../src/views/StyleBomManage.vue'
import Cut from '../src/views/StyleCutStructureManage.vue'
import Order from '../src/views/CustomerOrderManage.vue'
import SelfOrder from '../src/views/SelfOrderManage.vue'
import OrderStyleSpecificationPicker from '../src/components/OrderStyleSpecificationPicker.vue'
import OrderSpecificationPickerTable from '../src/components/OrderSpecificationPickerTable.vue'
import Plan from '../src/views/ProductionPlanManage.vue'
import ProductionPlanMaterialArrival from '../src/components/ProductionPlanMaterialArrival.vue'
import ProductionPlanArrivalBatchEditor from '../src/components/ProductionPlanArrivalBatchEditor.vue'
import StandardTreePanel from '../src/components/StandardTreePanel.vue'
import ApprovalWorkbench from '../src/views/ApprovalWorkbench.vue'
import ApprovalTaskMonitor from '../src/views/ApprovalTaskMonitor.vue'
import SystemTemplate from '../src/views/SystemTemplate.vue'

let wrapper
// 客户订单的款式明细渲染真实 RouterLink，模拟路由须注册其命名目标。
const router = createRouter({ history: createMemoryHistory(), routes: [
  { path:'/order', name:'CustomerOrderManage', component:{ template:'<div />' } },
  { path:'/rd/style-process-plans', name:'StyleProcessPlanManage', component:{ template:'<div />' } },
  { path:'/:pathMatch(.*)*', name:'test', component:{ template:'<div />' } },
] })
async function settle() { await nextTick(); await flushPromises(); await nextTick() }
async function start(component, props = {}, activeRouter = router) {
  wrapper = mount(component, { props, attachTo:document.body, global:{ plugins:[activeRouter], directives:{ 'business-form-keyboard':businessFormKeyboard } } })
  await settle(); return wrapper.vm.$.setupState
}
function picker(title) {
  const result = wrapper.findAllComponents(StandardPicker).find(component => component.props('title') === title)
  expect(result, `未找到选择器：${title}`).toBeTruthy()
  return result
}
async function toggle(component, id) {
  const item = component.props('items').find(option => option.id === id)
  expect(item, `未找到候选项：${id}`).toBeTruthy()
  component.vm.$.setupState.toggleRow(item); await settle()
}
async function confirm(component) { component.vm.$.setupState.confirm(); await settle() }
beforeEach(() => {
  mock.productionResponses={}
  mock.calls=[]; mock.orderSource=null;mock.sales=[{value:'p1',label:'测试人员一',org_id:'o1',org_name:'测试车间',group_id:'g1',group_name:'测试小组',posts:'跟单员'},{value:'p2',label:'测试人员二',org_id:'o1',org_name:'测试车间'}]
  perms.set=new Set(['*']); perms.loaded=true; localStorage.clear(); sessionStorage.clear(); HTMLElement.prototype.scrollIntoView=vi.fn()
})
afterEach(() => { wrapper?.unmount(); wrapper=undefined; vi.restoreAllMocks(); document.body.innerHTML='' })

test('服务端分页保留已选记录，不把当前页当作全部结果，确认返回原记录', async () => {
  const row1={id:'9223372036854775001',name:'测试订单一',orgId:'',orderNo:'TEST-1',customerName:'测试客户'}
  const row2={id:'2',name:'测试订单二',orgId:'',orderNo:'TEST-2'}
  const state=await start(StandardPicker,{open:true,title:'远程选择',tree:[],items:[row1],modelValue:[],remote:true,remoteKeyword:'',remotePage:1,remoteTotal:31,pageSize:1,rowSelect:true,showSelectedFilter:true,keepOpenOnConfirm:true})
  await toggle(wrapper,row1.id); expect(state.selected).toEqual([row1.id])
  await wrapper.setProps({items:[row2],remotePage:2}); await settle()
  expect(state.selectedItems[0].name).toBe('测试订单一')
  state.selectedOnly=true; await settle(); expect(state.filtered.map(item=>item.id)).toEqual([row1.id])
  await confirm(wrapper)
  expect(wrapper.emitted('confirm')[0][0]).toEqual([row1.id]); expect(wrapper.emitted('confirm')[0][1][0]).toMatchObject(row1)
  expect(wrapper.emitted('update:open')).toBeUndefined()
  await wrapper.setProps({confirmDisabled:true,remoteError:'测试错误'}); await settle(); state.confirm()
  expect(wrapper.emitted('confirm')).toHaveLength(1); expect(document.body.textContent).toContain('测试错误')
  state.searchRemote(new KeyboardEvent('keydown',{key:'Enter',isComposing:true})); expect(wrapper.emitted('search')).toBeUndefined()
  state.searchRemote(new KeyboardEvent('keydown',{key:'Enter'})); expect(wrapper.emitted('search')).toHaveLength(1)
  await wrapper.setProps({open:false,confirmDisabled:false,remoteError:'',modelValue:['unknown']}); await settle()
  await wrapper.setProps({open:true}); await settle(); state.confirm()
  expect(wrapper.emitted('confirm')).toHaveLength(1)
})

test('订单选择器保持服务端分页、重试和确认后的订单对象', async () => {
  await start(ProductionOrderPicker,{open:true,keyword:'',rows:[{orderId:'order-1',orderNo:'TEST-ORD-1',customerName:'测试客户',poCount:2}],page:1,total:30,loading:false,busy:false,error:''})
  const p=picker('选择已审核客户订单'); await toggle(p,'order-1')
  await wrapper.setProps({rows:[{orderId:'order-2',orderNo:'TEST-ORD-2',customerName:'另一客户',poCount:1}],page:2}); await settle()
  await confirm(p); expect(wrapper.emitted('select')[0][0]).toMatchObject({orderId:'order-1',orderNo:'TEST-ORD-1',poCount:2})
  expect(wrapper.emitted('update:open')).toBeUndefined()
  await wrapper.setProps({error:'测试失败'}); await settle(); p.vm.$.setupState.emit('retry'); await settle()
  expect(wrapper.emitted('changePage')[0]).toEqual([2])
})

test('客户业务员仅在确认后按人员 ID 回填，岗位和组织信息可搜索', async () => {
  const s=await start(Customer); s.showDlg=true; s.form.sales_representative_id='p1'; s.openSalesPicker(); await settle()
  const p=picker('选择业务员'); expect(p.props('rowSelect')).toBe(true)
  expect(p.props('items')[0].searchText).toContain('测试车间'); expect(p.props('items')[0].searchText).toContain('跟单员')
  await toggle(p,'p2'); expect(s.form.sales_representative_id).toBe('p1')
  p.vm.$.setupState.emit('update:open',false); await settle(); expect(s.form.sales_representative_id).toBe('p1')
  s.openSalesPicker(); await settle(); await toggle(p,'p2'); await confirm(p); expect(s.form.sales_representative_id).toBe('p2')
  s.form.customer_name='测试客户'; await s.save(); await settle()
  expect(mock.calls.find(call=>call[0]==='post' && call[1]==='/system/customer')[2]).toMatchObject({customer_name:'测试客户',sales_representative_id:'p2'})
})

test('客户同名业务员使用接口已有信息区分且保留长整型人员 ID', async () => {
  mock.sales=[{value:'9223372036854775001',label:'同名人员',org_id:'o1',org_name:'测试组织',posts:'业务员'},{value:'9223372036854775002',label:'同名人员',org_id:'o1',org_name:'测试组织',posts:'业务员'}]
  const s=await start(Customer); s.showDlg=true; s.openSalesPicker(); await settle(); const p=picker('选择业务员')
  expect(p.props('items')[0].selectedLabel).not.toBe(p.props('items')[1].selectedLabel)
  await toggle(p,'9223372036854775002'); await confirm(p)
  expect(s.form.sales_representative_id).toBe('9223372036854775002'); expect(s.selectedSalesName).toContain('9223372036854775002')
})

test('物料颜色可追加和移除已停用历史值，不能新选停用值', async () => {
  const s=await start(Material); s.dialog=true
  s.colors=[{id:'c1',code:'C01',name:'测试黑',value:'#000000',selectable:true},{id:'old',code:'OLD',name:'历史色',value:'#ffffff',selectable:false},{id:'blocked',code:'OFF',name:'不可选色',value:'#ffffff',selectable:false}]
  s.form.colorIds=['old']; s.colorPickerOpen=true; await settle()
  const p=picker('选择可用颜色'); expect(p.props('items').map(item=>item.id)).not.toContain('blocked')
  await toggle(p,'c1'); expect(s.form.colorIds).toEqual(['old']); await confirm(p)
  expect(s.form.colorIds).toEqual(['old','c1'])
  s.colorPickerOpen=true; await settle(); p.vm.$.setupState.selected=p.vm.$.setupState.selected.filter(id=>id!=='old'); await confirm(p)
  expect(s.form.colorIds).toEqual(['c1'])
})

test('款式颜色与尺码确认后回填，尺码组追加忽略停用项', async () => {
  const s=await start(Style); s.show=true
  s.specOptions={colors:[{value:'c1',label:'测试颜色'},{value:'off',label:'停用颜色',disabled:true}],sizes:[{value:'s1',label:'测试尺码'},{value:'s2',label:'停用尺码',disabled:true}],sizeGroups:[{value:'g1',label:'测试尺码组',sizeIds:['s1','s2']}]}
  s.colorPickerOpen=true; await settle(); let p=picker('选择可用颜色'); await toggle(p,'off'); expect(p.vm.$.setupState.selected).toEqual([])
  await toggle(p,'c1'); expect(s.form.colorIds).toEqual([]); await confirm(p); expect(s.form.colorIds).toEqual(['c1'])
  s.sizePickerOpen=true; await settle(); p=picker('选择可用尺码'); p.vm.$.setupState.addSelected(['s1','s2']); await settle(); await confirm(p)
  expect(s.form.sizeIds).toEqual(['s1'])
})

test('尺码组保留原顺序、已有停用尺码和取消保护，新尺码按目录顺序追加', async () => {
  const s=await start(Size,{kind:'size-group'}); s.showDlg=true
  s.sizeOptions=[{id:1,code:'S',name:'小码',status:'0'},{id:2,code:'OLD',name:'旧码',status:'1'},{id:3,code:'L',name:'大码',status:'0'},{id:4,code:'OFF',name:'不可选旧码',status:'1'}]
  s.form.sizeIds=['2','1']; s.openSizePicker(); await settle(); let p=picker('选择组内尺码')
  expect(p.props('items').map(item=>item.id)).not.toContain('4'); await toggle(p,'3'); await toggle(p,'1')
  expect(s.form.sizeIds).toEqual(['2','1']); p.vm.$.setupState.emit('update:open',false); await settle(); expect(s.form.sizeIds).toEqual(['2','1'])
  s.openSizePicker(); await settle(); p=picker('选择组内尺码'); await toggle(p,'3'); await toggle(p,'1'); await confirm(p)
  expect(s.form.sizeIds).toEqual(['2','3'])
  s.form.name='测试尺码组'; s.form.id=9; s.isEdit=true; await s.save(); await settle()
  expect(mock.calls.find(call=>call[0]==='put' && call[1]==='/system/size-data/size-group/9')[2].sizeIds).toEqual(['2','3'])
})

test('BOM 制单人与款式选择回填对应 ID，工号和组织正确显示', async () => {
  const s=await start(Bom); s.open=true; s.people=[{id:'p1',name:'测试制单人',jobNo:'D001',org:'测试组织'}]
  s.personPickerOpen=true; await settle(); let p=picker('选择制单人')
  expect(p.props('items')[0]).toMatchObject({jobNo:'D001',org:'测试组织'}); await toggle(p,'p1'); await confirm(p); expect(s.preparerId).toBe('p1')
  s.styleScopeLoaded=true; s.styleScopeUnavailable=false; s.styleCategories=[{id:'cat',schemeId:'sc',schemeName:'分类',name:'测试分类'}]
  s.styles=[{id:'st1',categoryId:'cat',styleCode:'TEST-001',name:'测试款',productionMode:'single',status:'0'}]; s.openStylePicker(); await settle()
  p=picker('选择款式'); await toggle(p,'st1'); await confirm(p); expect(s.styleId).toBe('st1')
})

test('穿透其他 BOM 时取消放弃修改，保留当前未保存草稿', async () => {
  if (!router.hasRoute('StyleBomManage')) router.addRoute({path:'/bom',name:'StyleBomManage',component:{template:'<div />'}})
  await router.push('/bom');await router.isReady()
  const s=await start(Bom)
  s.current={id:'100',status:'draft',bomCode:'TEST-BOM',version:1};s.open=true;s.bomCode='尚未保存';s.originalDocument='旧内容'
  const confirmLeave=vi.spyOn(Modal,'confirm').mockImplementation(options=>{options.onCancel?.();return {destroy(){},update(){}}})
  await router.push({name:'StyleBomManage',query:{bomId:'987'}});await settle()
  expect(confirmLeave).toHaveBeenCalled()
  expect(s.current.id).toBe('100');expect(s.bomCode).toBe('尚未保存')
  expect(mock.calls.some(call=>call[1]==='/rd/style-bom/987')).toBe(false)
  s.open=false;await router.push('/order')
})

test('BOM 物料选择仍按当前规格添加，已添加物料不能重复选择', async () => {
  const s=await start(Bom); s.open=true; s.styleId='st1'; s.context={parts:[{id:'',label:'单款',quantity:1,colors:[],sizes:[],excluded:[]}],specs:[]}
  s.materialCategories=[{id:'cat',schemeId:'sc',schemeName:'分类',name:'测试分类'}]; s.materialCategoryScopeLoaded=true
  s.materials=[{id:'m1',code:'M01',name:'测试面料',categoryId:'cat',categoryLabel:'面料',inventoryUnitName:'米',inventoryUnitId:'u1',materialUnits:[],variants:[],multiSpec:false}]
  s.pickerPartId=''; s.pickerSpecKeys=['[null,null]']; s.materialPickerOpen=true; await settle()
  const p=picker('选择物料'); await toggle(p,'m1'); await confirm(p); expect(s.rules.map(row=>row.materialId)).toEqual(['m1'])
  s.materialPickerOpen=true; s.materialPickerSelected=[]; await settle(); expect(p.props('items')[0].disabled).toBe(true)
})

test('裁剪类型、部件与裁片按原草稿层级回填', async () => {
  const s=await start(Cut); s.structure={parts:[]}; s.batchOpen=true
  s.catalogs={cutType:[{id:'t1',code:'T01',mnemonicCode:'T',name:'裁剪类型',status:'0'}],part:[{id:'p1',code:'P01',mnemonicCode:'P',name:'测试部件',status:'0'}],piece:[{id:'x1',code:'X01',mnemonicCode:'X',name:'测试裁片',status:'0'}]}
  s.openTypePicker(); await settle(); let p=picker('选择裁剪类型'); await toggle(p,'t1'); await confirm(p); expect(s.batchTypes).toEqual(['t1'])
  s.openPartPicker(); await settle(); p=picker('选择部件'); await toggle(p,'p1'); await confirm(p); expect(s.batchParts).toEqual(['p1'])
  s.openPiecePicker('p1'); await settle(); p=picker('选择裁片'); await toggle(p,'x1'); await confirm(p); expect(s.batchPieces.p1).toEqual(['x1'])
})

test('裁剪构成选择款式并向当前部件追加裁片', async () => {
  const s=await start(Cut); s.styleCategories=[{id:'cat',schemeId:'sc',schemeName:'分类',name:'测试分类'}]
  s.styles=[{id:'st1',categoryId:'cat',styleCode:'TEST-001',styleName:'测试款',configured:false}]; s.pickerOpen=true; await settle()
  let p=picker('选择款式或子款'); await toggle(p,'st1'); await confirm(p); expect(s.styleId).toBe('st1')
  const type={cutTypeId:'t1',bundles:[]}, part={componentId:'p1',cutTypes:[type]}; s.structure={parts:[part]}
  s.directPiecePart=part; s.directPieceType=type; s.catalogs={cutType:[],part:[],piece:[{id:'x1',code:'X01',mnemonicCode:'X',name:'测试裁片',status:'0'}]}
  s.directPieceSelection=[]; s.directPieceOpen=true; await settle(); p=picker('添加裁片'); await toggle(p,'x1'); await confirm(p)
  expect(s.structure.parts[0].cutTypes[0].bundles[0].pieces[0].pieceId).toBe('x1')
})

test('客户订单分类树保留权限节点，款式规格只添加尚未加入的组合', async () => {
  const s=await start(Order); s.form={status:'draft',pos:[{lines:[{styleId:'st1',colorId:'red',sizeId:'s'}],deliveries:[]}]}; s.active='0'
  s.options={styles:[{id:'st1',categoryId:'cat',styleCode:'TEST-001',name:'测试款',productionMode:'single'}],categories:{rows:[{id:'cat',schemeId:'sc',schemeName:'分类',name:'测试分类',selectable:true}]},specs:{colors:[],sizes:[]}}
  s.pick(); await settle(); const tree=wrapper.findComponent(StandardTreePanel); expect(tree.exists()).toBe(true)
  tree.vm.$emit('select','cat'); await settle()
  expect(wrapper.getComponent(OrderStyleSpecificationPicker).vm.$.setupState.visibleStyles).toHaveLength(1)
  await s.selectStyle('st1'); await settle()
  expect(s.pickerRows.find(row=>row.key==='red/s').disabledReason).toBe('已加入当前 PO')
  s.pickedSpecs=['red/s','red/m']
  s.addLines(); expect(s.form.pos[0].lines).toHaveLength(2); expect(s.form.pos[0].lines[1]).toMatchObject({styleId:'st1',colorId:'red',sizeId:'m',quantity:null})
})

test('自主订单共用三栏款式选择器，已编码和未编码规格均可加入，再在明细填写数量', async () => {
  const s=await start(SelfOrder); s.create(); await settle(); s.openPicker(); await settle()
  const dialog=wrapper.getComponent(OrderStyleSpecificationPicker)
  dialog.getComponent(StandardTreePanel).vm.$emit('select','cat'); await settle()
  const cards=document.querySelectorAll('button.style-result')
  expect(cards).toHaveLength(1)
  expect(cards[0].textContent).toContain('TEST-001')
  cards[0].click(); await settle()
  const table=dialog.getComponent(OrderSpecificationPickerTable)
  expect(table.props('showSku')).toBe(true)
  expect(table.props('rows')[1].disabledReason).toBeUndefined()
  table.vm.$emit('update:selected',['single:red:s','single:red:m','single:red:l']); await settle()
  dialog.vm.$emit('confirm'); await settle()
  expect(s.form.lines).toMatchObject([
    {styleId:'st1',specKey:'single:red:s',skuCode:'000101',quantity:null},
    {styleId:'st1',specKey:'single:red:m',skuCode:null,quantity:null},
    {styleId:'st1',specKey:'single:red:l',skuCode:null,quantity:null},
  ])
  const removal=vi.spyOn(Modal,'confirm').mockImplementation(()=>({destroy(){},update(){}}))
  s.removeLine(s.form.lines[1])
  expect(s.form.lines).toHaveLength(3)
  expect(removal.mock.calls[0][0].content).toContain('中码')
  removal.mock.calls[0][0].onOk()
  removal.mockRestore()
  expect(s.form.lines.map(line=>line.specKey)).toEqual(['single:red:s','single:red:l'])
  s.openPicker(); await settle()
  document.querySelector('button.style-result').click(); await settle()
  const reopened=dialog.getComponent(OrderSpecificationPickerTable)
  expect(reopened.props('rows').map(row=>row.disabledReason)).toEqual(['已加入订单',undefined,'已加入订单'])
})

test('自主订单只为档案补码标注后补，保留原编码及未编码规格的显示', async () => {
  const s=await start(SelfOrder); s.open('qa-supplement'); await settle()
  expect(wrapper.get('.self-order-supplemented-sku').text()).toMatch(/QA-LATER\s*后补/)
  expect(wrapper.findAll('.self-order-supplemented-sku')).toHaveLength(1)
  expect(wrapper.text()).toContain('QA-OLD')
  expect(wrapper.text()).toContain('未编码')
  expect(s.form.lines[1].skuCode).toBeNull()
})

test('自主订单按当前规格数量只读试算，共用物料汇总并显示缺项和审核版本', async () => {
  const s=await start(SelfOrder); s.open('qa-supplement'); await settle()
  s.form.lines[0].quantity=4
  await wrapper.get('button.self-order-material-preview').trigger('click'); await settle()
  const trial=mock.calls.find(call=>call[1]==='/order/self-orders/demand/preview')
  expect(trial[2]).toMatchObject({id:'qa-supplement',revision:1,lines:[
    {styleId:'st1',specKey:'single:red:s',quantity:4},
    {styleId:'st1',specKey:'single:red:m',quantity:2},
    {styleId:'st1',specKey:'single:red:l',quantity:3},
  ]})
  expect(trial[2].lines[0]).not.toHaveProperty('skuId')
  expect(mock.calls.some(call=>call[0]==='post' && call[1]==='/order/self-orders')).toBe(false)
  const dialog=document.querySelector('.ant-modal')
  expect(dialog.textContent).toMatch(/测试物料.*20 件.*2 盒/)
  expect(dialog.textContent).toContain('测试款 · 中码')
  expect(dialog.textContent).toContain('缺少已审核 BOM')
  s.demandView='detail'; await settle()
  expect(dialog.textContent).toContain('QA-BOM · 版本 1')
})

test('投产来源共用一个弹窗，切换时清空临时选择，确认后读取所选订单的 PO', async () => {
  const s=await start(Plan,{outputOnly:true}); s.newPlan(); await settle()
  expect(wrapper.findAll('.output-source .reference-field')).toHaveLength(1)
  await wrapper.find('.output-source button[aria-label="选择来源单据"]').trigger('click'); await settle()
  const p=picker('选择引用单据')
  expect(p.props('remote')).toBe(true)
  await toggle(p,'order-1')
  const switchTab=async label=>{
    const tab=[...document.querySelectorAll('.ant-modal [role="tab"]')].find(node=>node.textContent.trim()===label)
    expect(tab).toBeTruthy()
    tab.click(); await settle()
  }
  await switchTab('物料需求计划')
  expect(p.props('items')[0]).toMatchObject({id:'order-1',planNo:'TEST-MRP'})
  // 两张单据的 ID 相同也不能跨类型保留勾选，切页签不修改投产草稿。
  expect(p.vm.$.setupState.selected).toEqual([])
  expect(picker('选择引用单据').vm.$.uid).toBe(p.vm.$.uid)
  expect(s.form.orderId).toBe('')
  await toggle(p,'order-1'); await switchTab('客户订单')
  expect(p.vm.$.setupState.selected).toEqual([])
  await toggle(p,'order-1'); await confirm(p)
  expect(s.sourcePoOpen).toBe(true);expect(s.sourcePoSelection).toEqual(['TEST-PO']);s.confirmOrderPos();await settle()
  expect(s.form.orderId).toBe('order-1'); expect(s.form.document.groups[0].poNumber).toBe('TEST-PO'); expect(s.outputSourceOpen).toBe(false)
  expect(mock.calls.filter(call=>call[1]==='/production/plans/order-options/order-1')).toHaveLength(1)
})

function productionRouter() {
  const names=['ProductionPlanManage','LegacyProductionPlanManage','OutputPlanManage','ProductionArrivalPlans',
    'ProductionSchedules','ProductionOutsourcing','CustomerOrderManage','MaterialDemandPlanManage']
  return createRouter({history:createMemoryHistory(),routes:names.map(name=>({path:`/${name}`,name,component:{template:'<div />'}}))})
}

test('工作台直达投产按来源类型带出选款，缺少新增权限时不查询来源',async()=>{
  const route=productionRouter()
  const url='/production/plans/order-options/100'
  mock.productionResponses[url]={sourceType:'SELF_ORDER',sourceOrderId:'100',orderNo:'TEST-SELF',companyName:'测试公司',
    stages:[],groups:[{scopeKey:'self',poNumber:null,lines:[{styleId:'3',lineKey:'style',available:5}]}]}
  await route.push({name:'ProductionPlanManage'})
  const state=await start(Plan,{outputOnly:true},route)
  const entry={name:'OutputPlanManage',query:{create:'1',orderId:'100',sourceType:'SELF_ORDER'}}
  perms.set=new Set(['production:plan:list'])
  await route.push(entry);await settle()
  expect(state.form).toBeUndefined()
  expect(mock.calls.some(call=>call[1]===url)).toBe(false)
  perms.set=new Set(['*'])
  await route.push({name:'ProductionPlanManage'})
  await route.push(entry);await settle()
  expect(mock.calls.find(call=>call[1]===url)[2].params).toEqual({sourceType:'SELF_ORDER'})
  expect(state.selfStyleOpen).toBe(true)
  expect(state.form.orderId).toBe('')
  expect(route.currentRoute.value.query).toEqual({})
})

test('工作台按 PO 新建投产默认只勾选该 PO，确认后带入它的全部可承接批次',async()=>{
  const route=productionRouter()
  const batches=[{poNumber:'OTHER-PO',deliveryIndex:0},{poNumber:'TEST-PO',deliveryIndex:0},{poNumber:'TEST-PO',deliveryIndex:1}]
  mock.productionResponses['/production/plans/order-options/100']={orderId:'100',orderNo:'TEST-ORDER',stages:[],
    groups:batches.map(batch=>({...batch,lines:[{lineKey:'line',styleId:'1',available:5}]}))}
  await route.push({name:'OutputPlanManage',query:{create:'1',orderId:'100',sourceType:'CUSTOMER_ORDER',poNumber:'TEST-PO'}})
  const state=await start(Plan,{outputOnly:true},route)
  expect(state.sourcePoSelection).toEqual(['TEST-PO'])
  state.confirmOrderPos();await settle()
  expect(state.form.document.groups.map(row=>[row.poNumber,row.deliveryIndex])).toEqual([['TEST-PO',0],['TEST-PO',1]])
})

test.each([['schedule','ProductionSchedules'],['outsourcing','ProductionOutsourcing']])('工作台传入 PO 时在 %s 定位对应投产范围',async(work,name)=>{
  const route=productionRouter()
  const batches=[{poNumber:'OTHER-PO',deliveryIndex:0},{poNumber:'TEST-PO',deliveryIndex:0},{poNumber:'TEST-PO',deliveryIndex:1}]
  const plan={id:'200',orderId:'100',orderNo:'TEST-ORDER',status:'draft',revision:1,
    document:{groups:batches.map(batch=>({...batch,stageOverrides:[],outsourcing:[],lines:[{lineKey:'line',committed:5}]})),stages:[],arrivals:[]},
    workDocumentsByKind:{schedule:[{id:'500',workNo:'TEST-PQ-1',targets:[batches[1]]}]}}
  mock.productionResponses[`/production/plans/work/${work}/from-output/200`]=plan
  await route.push({name,query:{create:'1',planId:'200',poNumber:'TEST-PO'}})
  const state=await start(Plan,{work},route)
  if(work==='schedule') expect(state.savePayload(state.form).groups.map(row=>[row.poNumber,row.deliveryIndex])).toEqual([['TEST-PO',1]])
  else {
    expect(state.activeGroup.poNumber).toBe('TEST-PO')
    expect(state.activeGroup.deliveryIndex).toBe(0)
    expect(state.form.document.groups).toHaveLength(3)
  }
})

test('工作台打开原到料单核对本单工段，同源新增保留本单草稿确认并从空批次开始',async()=>{
  const route=productionRouter()
  const base='/production/plans'
  const batches=[{key:'fabric',batches:[{date:'2026-12-25',allocations:[]}]}]
  const document={stages:[],groups:[{poNumber:'TEST-PO',stageOverrides:[],outsourcing:[],lines:[{lineKey:'l',committed:5}]}],
    arrivals:[],materialArrivals:batches,materialBasis:'old-basis'}
  const order={orderId:'100',orderNo:'TEST-ORD',orderBased:true,status:'draft',revision:5}
  const old={...order,document,workRecord:{id:'400',workNo:'TEST-DL-1',revision:3}}
  const preview={basis:'new-basis',rows:[],units:[],issues:[]}
  mock.productionResponses={
    [`${base}/work/arrival/400`]:old,
    [`${base}/work/arrival/400/order-arrival`]:{...old,document:{...document,materialPlan:preview}},
    [`${base}/work/arrival/for-order/100/preview`]:preview,
    [`${base}/work/arrival/for-order/100`]:{...order,document:{...document,materialArrivals:[],materialBasis:undefined}},
    [`${base}/work/arrival/from-output/200`]:{...order,id:'200',orderBased:false,document},
    [`${base}/work/arrival/from-output/200/preview`]:preview,
  }
  await route.push({name:'ProductionArrivalPlans',query:{workId:'400'}})
  const state=await start(Plan,{work:'arrival'},route)
  expect(state.currentWork.id).toBe('400')
  expect(mock.calls.find(call=>call[1].endsWith('/100/preview'))[2].workId).toBe('400')
  await state.save();await settle()
  expect(mock.calls.find(call=>call[0]==='put')[2]).toMatchObject({workId:'400',workRevision:3})

  // 切到同来源的新单前先确认；取消后仍保留上一张单的输入。
  state.form.document.materialArrivals[0].batches[0].date='2026-12-26'
  expect(state.dirty).toBe(true)
  const confirm=vi.spyOn(ProductionModal,'confirm').mockImplementation(()=>({destroy:()=>{}}))
  const create={name:'ProductionArrivalPlans',query:{create:'1',orderId:'100',poNumber:'TEST-PO'}}
  await route.push(create);await settle()
  expect(confirm).toHaveBeenCalledOnce()
  await confirm.mock.calls[0][0].onCancel();await settle()
  expect(state.form.document.materialArrivals[0].batches[0].date).toBe('2026-12-26')
  expect(state.currentWork.id).toBe('400')
  await route.push(create);await settle()
  await confirm.mock.calls[1][0].onOk();await settle()
  expect(state.currentWork).toBeUndefined()
  expect(state.form.document.materialArrivals).toEqual([])
  expect(state.arrivalFocusPo).toBe('TEST-PO')
  const orderPreviews=mock.calls.filter(call=>call[1].endsWith('/100/preview'))
  expect(orderPreviews.at(-1)[2]).toMatchObject({revision:5,materialArrivals:[],workId:undefined})

  await route.push({name:'ProductionArrivalPlans',query:{create:'1',planId:'200'}});await settle()
  expect(state.form.id).toBe('200')
  expect(state.form.document.materialArrivals).toEqual([])
  expect(state.form.document.materialBasis).toBe('new-basis')
  expect(mock.calls.find(call=>call[1].endsWith('/arrival/from-output/200/preview'))[2].materialArrivals).toEqual([])
})

test('工作台到料 PO 筛选涵盖该 PO 各批次，批量填日和手工新增不自动分配到其他 PO',async()=>{
  const targets=[{poNumber:'TEST-PO',deliveryIndex:0},{poNumber:'TEST-PO',deliveryIndex:1},{poNumber:'OTHER-PO',deliveryIndex:0}]
  const key='mat:spec:color:unit'
  const existing={key,batches:[{date:'2026-12-24',supply:'customer',quantity:'2',allocations:[{target:targets[2],quantity:'2'}]}]}
  const preview={basis:'basis',issues:[],schedules:[],rows:[{key,material:'测试面布',spec:'规格',color:'颜色',unit:'米',
    required:'6',needs:targets.map(target=>({target,supply:'customer',quantity:'2'}))}]}
  const state=await start(ProductionPlanMaterialArrival,{initialPo:'TEST-PO',modelValue:[existing],preview,stages:[],editable:true,loading:false,stale:false,reviewed:false})
  state.bulkDate='2026-12-27';state.overwrite=true;state.applyBulk();await settle()
  const batches=wrapper.emitted('update:modelValue').at(-1)[0][0].batches
  expect(batches.find(batch=>batch.date==='2026-12-24').allocations).toEqual(existing.batches[0].allocations)
  expect(batches.find(batch=>batch.date==='2026-12-27').allocations.map(row=>row.target)).toEqual(targets.slice(0,2))

  state.editorKey='mat';await settle()
  const editor=wrapper.findComponent(ProductionPlanArrivalBatchEditor).vm.$.setupState
  editor.newBatch()
  const draft=editor.drafts.at(-1)
  editor.addLine(draft,key)
  expect(draft.lines[0].allocations.map(row=>row.target)).toEqual(targets.slice(0,2))
})

test('自主投产按来源和生产款选择，提交自主范围且不混入同号客户订单', async () => {
  mock.orderSource={sourceType:'SELF_ORDER',sourceOrderId:'order-1',orderNo:'SELF-ORD',companyName:'测试公司',batch:'B1',supply:'purchase',stages:[],groups:[{scopeKey:'self',poNumber:null,deliveryIndex:null,dueDate:'2026-12-30',lines:[
    {lineKey:'a',styleId:'a',productionGroupKey:'a',styleName:'款 A',styleCode:'A',skuCode:'SKU-A',ordered:5,available:5,batchQuantity:5},
    {lineKey:'b',styleId:'b',productionGroupKey:'b',styleName:'款 B',styleCode:'B',ordered:3,available:3,batchQuantity:3},
  ]}]}
  const s=await start(Plan,{outputOnly:true}); s.newPlan(); await settle()
  s.chooseOutputSource(); await settle(); s.changeOutputSource('self'); await settle()
  const p=picker('选择引用单据'); await toggle(p,'order-1'); await confirm(p)
  expect(s.selfStyleOpen).toBe(true); expect(s.selfStyleOptions).toHaveLength(2)
  s.selfStyle='a'; s.confirmSelfStyle(); await settle()
  expect(s.form.sourceType).toBe('SELF_ORDER'); expect(s.form.document.groups[0].lines.map(x=>x.lineKey)).toEqual(['a'])
  expect(wrapper.text()).toContain('SKU-A'); expect(wrapper.text()).not.toContain('试算本次用料')
  const payload=s.savePayload(s.form)
  expect(payload.groups[0]).toMatchObject({scopeKey:'self',poNumber:null,deliveryIndex:null,lines:[{lineKey:'a',committed:5,extra:0}]})
  expect(mock.calls.find(x=>x[1]==='/production/plans/order-options/order-1')[2].params.sourceType).toBe('SELF_ORDER')
  await s.save(); await settle()
  expect(mock.calls.find(x=>x[1]==='/production/plans/from-self-order/order-1/output')[2].groups[0]).toMatchObject({scopeKey:'self',poNumber:null})
  expect(s.form.sourceType).toBe('SELF_ORDER'); expect(s.form.orderId).toBe('order-1')
  expect(s.form.document.groups[0].lines.map(x=>x.lineKey)).toEqual(['a'])
})

test('客户投产只承接所选款及其多个 PO，来源改期后草稿必须复核保存', async () => {
  const lines=['a','b'].map(styleId=>({styleId,styleName:styleId,lineKey:styleId,available:5,ordered:5,batchQuantity:5}))
  mock.orderSource={orderId:'order-1',orderNo:'TEST-ORD',customerName:'测试客户',supply:'customer',groups:['PO-1','PO-2'].map(poNumber=>({poNumber,dueDate:'2026-12-25',lines})),stages:[]}
  const s=await start(Plan,{outputOnly:true});s.newPlan();await s.selectOrder({orderId:'order-1'});s.confirmOrderPos()
  expect(s.selfStyleOptions).toHaveLength(2)
  s.selfStyle='a';s.confirmSelfStyle()
  expect(s.form.document.groups.map(g=>g.lines.map(l=>l.styleId))).toEqual([['a'],['a']])
  const plan=JSON.parse(JSON.stringify(s.form))
  plan.id='123';plan.sourceGroups=mock.orderSource.groups.map(g=>({...g,dueDate:'2026-12-26'}))
  s.applyPlan(plan)
  expect(s.savePayload(s.form).groups[0].dueDate).toBe('2026-12-26')
  expect(s.dirty).toBe(true)
})

test('同一客户款的不同生产方式分别选用', async () => {
  const groups=['combined','separate'].map(productionMode=>({poNumber:productionMode,lines:[{styleId:'9',lineKey:'1',productionMode,available:5}]}))
  mock.orderSource={orderId:'order-1',groups,stages:[]}
  const s=await start(Plan,{outputOnly:true});s.newPlan();await s.selectOrder({orderId:'order-1'});s.confirmOrderPos()
  expect(s.selfStyleOptions.map(item=>item.value)).toEqual(['9:combined','9:separate'])
  s.selfStyle='9:combined';s.confirmSelfStyle()
  expect(s.form.document.groups.map(g=>g.poNumber)).toEqual(['combined'])
})

test('选择订单默认选中全部 PO，可仅带入所选 PO 的所有批次', async () => {
  mock.orderSource={orderId:'order-1',orderNo:'TEST-ORD',customerName:'测试客户',supply:'customer',groups:[{poNumber:'PO-1',deliveryIndex:0,lines:[]},{poNumber:'PO-1',deliveryIndex:1,lines:[]},{poNumber:'PO-2',lines:[]}],stages:[]}
  const s=await start(Plan,{outputOnly:true});s.newPlan();await s.selectOrder({orderId:'order-1'});await settle()
  expect(s.sourcePoSelection).toEqual(['PO-1','PO-2']);expect(s.form.orderId).toBe('')
  s.sourcePoSelection=[];s.confirmOrderPos();expect(s.form.orderId).toBe('');expect(s.sourcePoOpen).toBe(true)
  s.sourcePoSelection=['PO-1'];s.confirmOrderPos();await settle()
  expect(s.form.document.groups.map(g=>g.poNumber)).toEqual(['PO-1','PO-1']);expect(s.addOptions.map(o=>o.label)).toContain('PO-2')
  s.form.document.groups[0].lines.push({lineKey:'changed',available:3,committed:3,extra:1});await s.selectOrder({orderId:'order-1'});await settle()
  expect(s.sourcePoOpen).toBe(true);expect(s.form.document.groups[0].lines[0].extra).toBe(1)
  s.sourcePoOpen=false;s.pendingOrderSource=undefined;await settle();expect(s.form.document.groups[0].lines[0].extra).toBe(1)
})

test('投产分项来源按所选计划跳转，不改变原业务入口', async () => {
  const s=await start(Plan,{work:'schedule'}); const navigate=vi.spyOn(router,'replace').mockResolvedValue()
  s.workSourceRows=[{id:'plan-1',outputNo:'TEST-PLAN',orderNo:'TEST-ORD',customerName:'测试客户',productionTotal:10}]
  s.workSourceTotal=1; s.workSourceOpen=true; await settle()
  const p=picker('选择关联投产计划'); await toggle(p,'plan-1'); await confirm(p)
  expect(navigate).toHaveBeenCalledWith(expect.objectContaining({query:{planId:'plan-1'}})); expect(s.workSourceOpen).toBe(false); navigate.mockRestore()
})

test('审批委派选人只回填草稿，外层确认后才调用原办理接口', async () => {
  const s=await start(ApprovalWorkbench,{kind:'waiting'}); s.current={id:'task-1'}; s.runtimeAction='delegateTask'; s.runtimePeople=[{value:'user-1',label:'测试人员 · D001'}]
  s.openRuntimePicker(); await settle(); const p=picker('选择审批人员'); await toggle(p,'user-1')
  expect(s.runtimeUsers).toEqual([]); await confirm(p); expect(s.runtimeUsers).toEqual(['user-1'])
  expect(mock.calls.filter(call=>call[0]==='post')).toHaveLength(0)
  await s.submitRuntimeAction(); await settle()
  expect(mock.calls.find(call=>call[1]==='/workflow/task/taskOperation/delegateTask')[2]).toMatchObject({taskId:'task-1',userId:'user-1',userIds:['user-1']})
})

test('审批抄送选择允许清空，确认只更新抄送草稿', async () => {
  const s=await start(ApprovalWorkbench,{kind:'waiting'}); s.current={id:'task-1'}; s.runtimeAction='copy'; s.runtimePeople=[{value:'user-1',label:'测试人员 · D001'}]; s.runtimeUsers=['user-1']
  s.openRuntimePicker(); await settle(); const p=picker('选择审批人员'); await toggle(p,'user-1'); await confirm(p); await s.submitRuntimeAction(); await settle()
  expect(s.manualCopies).toEqual([]); expect(s.editCopies).toBe(true); expect(mock.calls.filter(call=>call[0]==='post')).toHaveLength(0)
})

test('审批候选人缺少姓名时按 ID 回显，抄送确认不报错', async () => {
  const s=await start(ApprovalWorkbench,{kind:'waiting'}); s.current={id:'task-1'}; s.runtimeAction='copy'; s.runtimePeople=[{value:'user-1',label:null}]
  s.openRuntimePicker(); await settle(); const p=picker('选择审批人员'); expect(p.props('items')[0].name).toBe('user-1')
  await toggle(p,'user-1'); await confirm(p); await s.submitRuntimeAction(); await settle()
  expect(s.manualCopies).toEqual([{userId:'user-1',nickName:'user-1'}]); expect(mock.calls.filter(call=>call[0]==='post')).toHaveLength(0)
})

test('审批减签候选仍由当前节点办理人接口限定', async () => {
  const s=await start(ApprovalWorkbench,{kind:'waiting'}); s.current={id:'task-1'}
  await s.chooseRuntimeAction('reductionSignature'); await settle(); expect(s.runtimePeople.map(person=>person.value)).toEqual(['node-user'])
  s.openRuntimePicker(); await settle(); const p=picker('选择审批人员'); await toggle(p,'node-user'); await confirm(p)
  expect(mock.calls.filter(call=>call[0]==='post')).toHaveLength(0); await s.submitRuntimeAction(); await settle()
  expect(mock.calls.find(call=>call[1]==='/workflow/task/taskOperation/reductionSignature')[2]).toMatchObject({taskId:'task-1',userIds:['node-user']})
})

test('审批监控改派选择与最终确认分开，保留原任务和人员 ID', async () => {
  const s=await start(ApprovalTaskMonitor); s.selected={id:'task-1'}; s.reassignOpen=true; s.users=[{value:'user-1',label:'测试人员（D001）'}]
  s.openAssigneePicker(); await settle(); const p=picker('选择新办理人'); await toggle(p,'user-1'); await confirm(p)
  expect(s.assigneeId).toBe('user-1'); expect(mock.calls.filter(call=>call[0]==='put')).toHaveLength(0)
  await s.reassign(); await settle(); expect(mock.calls.find(call=>call[1]==='/workflow/task/updateAssignee/user-1')[2]).toEqual(['task-1'])
})

test('功能模板审核和金额筛选与树、合计联动，重置清除新增条件', async () => {
  const s=await start(SystemTemplate); s.demoRows[0].reviewStatus='approved'; s.fReview='approved'; await settle()
  expect(s.summary.count).toBe(1); s.fAmountMin=s.demoRows[0].amount+1; await settle(); expect(s.summary.count).toBe(0)
  s.fAmountMin=100; s.fAmountMax=10; s.advancedFiltersOpen=true; await settle(); expect(document.body.textContent).toContain('金额下限不能大于上限')
  s.resetFilters(); await settle(); expect(s.fReview).toBeUndefined(); expect(s.fAmountMin).toBeUndefined(); expect(s.summary.count).toBe(23)
})

test('自主订单按款共用数量矩阵与规格明细，切换时保留数量、后补码与套装配套', async () => {
  const s=await start(SelfOrder); s.open('qa-supplement'); await settle()
  s.form.lines.push(...['1','2'].map(id=>({styleId:'kit',styleCode:'KIT',styleName:'套装',productionMode:'separate',
    specKey:'set:'+id,colorName:'黑白',sizeName:'M',quantity:3,configuration:[
      {childId:'top',childCode:'TOP',childName:'上衣',colorName:'黑',sizeName:'M',quantity:2},
    ]})))
  await settle()
  const groups=wrapper.findAll('.order-style-groups .ant-collapse-item')
  expect(groups).toHaveLength(2)
  await groups[0].findAll('[role=tab]')[0].trigger('click'); await settle()
  const cell=groups[0].get('.quantity-matrix input')
  await cell.setValue('12'); await settle()
  expect(s.form.lines[0].quantity).toBe(12)
  expect(groups[0].get('tfoot').text()).toContain('17')
  await groups[0].findAll('[role=tab]')[1].trigger('click'); await settle()
  expect(groups[0].get('input[aria-label="计划数量"]').element.value).toBe('12')
  expect(groups[0].text()).toContain('后补')
  await groups[0].get('input[aria-label="计划数量"]').setValue('9'); await settle()
  expect(cell.element.value).toBe('9')
  await groups[1].findAll('[role=tab]')[0].trigger('click'); await settle()
  const kits=groups[1].findAll('.quantity-matrix input')
  expect(kits).toHaveLength(2)
  await kits[1].setValue('5'); await settle()
  expect(s.form.lines.slice(-2).map(line=>line.quantity)).toEqual([3,5])
  expect(groups[1].get('.order-style-group-summary').text()).toContain('8 套')
  expect(groups[1].get('.matrix-set-detail').text()).toContain('共 10 件')
})

test('自主订单按同一子款筛选、跨筛选勾选和批量确认，整单工艺方案按子款去重',async()=>{
  const s=await start(SelfOrder); s.open('qa-supplement'); await settle()
  s.form.lines.push({styleId:'kit',styleCode:'SET',styleName:'套装',productionMode:'separate',
    specKey:'set:1',colorName:'黑白配',sizeName:'配码',quantity:5,configuration:[
      {childId:'top',childCode:'TOP',childName:'上衣',colorId:'black',sizeId:'m',colorName:'黑色',sizeName:'M',quantity:1},
      {childId:'st1',childCode:'TEST-001',childName:'下装',colorId:'white',sizeId:'l',colorName:'白色',sizeName:'L',quantity:1},
    ]})
  s.lineColorFilter='black';s.lineSizeFilter='l';await settle()
  expect(wrapper.text()).toContain('当前筛选条件下没有规格')
  s.lineSizeFilter='m';await settle()
  expect(wrapper.findAll('.order-style-group-heading')).toHaveLength(1)
  const toolbar=wrapper.get('.line-batch-toolbar')
  await toolbar.get('input[type=checkbox]').setValue(true);await settle()
  s.lineColorFilter='red';await settle()
  expect(toolbar.text()).toContain('含筛选外 1 项')
  await toolbar.get('input[type=checkbox]').setValue(true);await settle()
  expect(s.batchSelection).toHaveLength(2)
  const confirm=vi.spyOn(Modal,'confirm').mockImplementation(()=>({destroy(){},update(){}}))
  await toolbar.get('input[placeholder=计划数量]').setValue('18');await settle()
  await toolbar.findAll('button').find(b=>b.text()==='设置数量').trigger('click')
  expect(confirm.mock.calls[0][0].content).toContain('含筛选外 1 项')
  expect(s.form.lines.map(row=>row.quantity)).toEqual([1,2,3,5])
  confirm.mock.calls[0][0].onOk();confirm.mockRestore();await settle()
  expect(s.form.lines.map(row=>row.quantity)).toEqual([1,18,3,18])
  expect(wrapper.get('.order-spec-summary').text()).toContain('22 件')
  await wrapper.findAll('footer button').find(b=>b.text()==='工艺方案').trigger('click');await settle()
  expect(document.querySelectorAll('.order-process-styles button')).toHaveLength(2)
  expect(document.querySelector('.order-process-styles').textContent).toContain('上衣')
})
