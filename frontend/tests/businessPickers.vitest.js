/*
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
import Modal from 'ant-design-vue/es/modal'

const mock = vi.hoisted(() => ({ calls: [], sales: [], orderSource:null }))
vi.mock('../src/api/index.ts', () => ({ default: {
  get: vi.fn(async (url, config) => {
    mock.calls.push(['get', url, config])
    if (url === '/system/customer/sales-options') return { code: 200, data: mock.sales }
    if (url === '/system/customer/category-options') return { code: 200, data: { rows: [], configured: true } }
    if (url.includes('/rd/style-bom/context/')) return { code: 200, data: { parts: [], specs: [], nextVersion: 1 } }
    if (url === '/order/customer-orders/styles/st1') return { code:200, data:{ parts:[{ colors:[{value:'red',label:'红色'}], sizes:[{value:'s',label:'小码'},{value:'m',label:'中码'}], excluded:[] }], specs:[] } }
    if (url === '/production/plans/order-options') return { code:200, data:{ rows:[{orderId:'order-1',orderNo:'TEST-ORD',customerName:'测试客户',poCount:1}], total:1 } }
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
  post: vi.fn(async (url, body) => { mock.calls.push(['post', url, body]); return { code: 200, data: 'test-id' } }),
  put: vi.fn(async (url, body) => { mock.calls.push(['put', url, body]); return { code: 200, data: 'test-id' } }),
  request: vi.fn(async ({ method, url, data }) => { mock.calls.push([method, url, data]); return { code: 200, data: 'test-id' } }),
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
import Plan from '../src/views/ProductionPlanManage.vue'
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
async function start(component, props = {}) {
  wrapper = mount(component, { props, attachTo:document.body, global:{ plugins:[router], directives:{ 'business-form-keyboard':businessFormKeyboard } } })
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
  tree.vm.$emit('select','cat'); await settle(); expect(s.category).toBe('cat'); expect(s.styleOptions).toHaveLength(1)
  await s.selectStyle('st1'); await settle(); expect(s.selected).toEqual(['red/m'])
  s.addLines(); expect(s.form.pos[0].lines).toHaveLength(2); expect(s.form.pos[0].lines[1]).toMatchObject({styleId:'st1',colorId:'red',sizeId:'m'})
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
