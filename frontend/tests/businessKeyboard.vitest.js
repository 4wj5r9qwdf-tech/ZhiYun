/*
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.3.0
 * 文件用途：逐页验证业务新增表单的键盘录入及保存入口。
 * 功能目的：防止字段跳转、权限、页签校验和重复提交回归。
 * 设计思路：挂载实际 Vue/Ant 页面，模拟接口并断言焦点、请求和草稿变化。
 * 实现方法：在 Happy DOM 中派发按键，接口使用明显测试数据，不连接业务库。
 * 关键约束：模拟组件测试不代表真实浏览器或后端端到端验收。
 * 依赖与引用：frontend/vitest.config.ts；frontend/src/utils/businessFormKeyboard.ts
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
 * 文件用途：逐页验证业务新增表单的键盘录入及保存入口。
 * 文件版本：1.3.0
 * 功能目的：防止字段跳转、权限、页签校验和重复提交回归。
 * 设计思路：挂载实际 Vue/Ant 页面，模拟接口并断言焦点、请求和草稿变化。
 * 实现方法：在 Happy DOM 中派发按键，接口使用明显测试数据，不连接业务库。
 * 关键约束：模拟组件测试不代表真实浏览器或后端端到端验收。
 * 依赖与引用：frontend/vitest.config.ts；frontend/src/utils/businessFormKeyboard.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-12
 * 修改标记：ZY-ERP-20261212-覆盖生产排期的日期提示和预计开工条件
 * 最近测试时间：2026-12-12；测试人员：待确认；AI辅助工具：Codex；测试状态：见生产计划任务文档。
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createRouter, createMemoryHistory } from 'vue-router'
import { Modal } from 'ant-design-vue'
const shared=vi.hoisted(()=>({calls:[], pending:false, release:null, duplicate:0, planReply:null, planGet:null}))
vi.mock('../src/api/index.ts',()=>({default:{
  get:vi.fn(async(url)=>{shared.calls.push(['get',url]);if(url==='/production/plans/plan-test/output' && shared.planGet)return {code:200,data:shared.planGet};if(url.includes('/order/customer-orders/next-code'))return {code:200,data:'ORD-TEST'};if(url.includes('next-code'))return {code:200,data:{code:'KB-001'}};if(url.includes('/rd/style/spec-options'))return {code:200,data:{colors:[],sizes:[],sizeGroups:[]}};if(url.includes('/catalog-options/piece'))return {code:200,data:[{id:'KB-NEW',name:'键盘裁片',status:'0'}]};if(url.includes('/order/customer-orders/options'))return {code:200,data:{companies:[],customers:[],salesPeople:[],followers:[]}};if(url.includes('/duplicates'))return {code:200,data:shared.duplicate};if(url.includes('/profile/info'))return {code:200,data:{user_id:'100',nick_name:'测试'}};if(url.includes('/default-category'))return {code:200,data:{options:[],schemes:[],configured:true}};if(url.includes('/person/list')||url.includes('/customer/list'))return {code:200,data:{rows:[],total:0}};const rows=[];rows.rows=[];rows.total=0;return {code:200,data:rows}}),
  post:vi.fn(async(url,payload)=>{shared.calls.push(['post',url,payload]);if(shared.pending)await new Promise(r=>shared.release=r);if(url==='/order/customer-orders')return {code:200,data:{id:'draft-order',status:'draft',revision:1,orderNo:payload.orderNo,customerId:payload.customerId,companyId:payload.companyId,salesId:payload.salesId,document:payload}};if(url.startsWith('/production/plans/from-order/')||url==='/production/plans/plan-test/output/confirm')return {code:200,data:shared.planReply};return {code:200,data:'KB-NEW'}}),
  request:vi.fn(async({method,url,data})=>{shared.calls.push([method,url,data]);if(shared.pending)await new Promise(r=>shared.release=r);return {code:200,data:'KB-NEW'}}),
  put:vi.fn(async(url,payload)=>{shared.calls.push(['put',url,payload]);return {code:200,data:'KB-NEW'}}),
  delete:vi.fn(async()=>({code:200,data:[]})),
}}))
import { perms } from '../src/utils/perms.ts'
import { businessFormKeyboard } from '../src/utils/businessFormKeyboard.ts'
import Color from '../src/views/ColorManage.vue'
import Person from '../src/views/Person.vue'
import Customer from '../src/views/CustomerManage.vue'
import Warehouse from '../src/views/WarehouseManage.vue'
import Unit from '../src/views/UnitManage.vue'
import Order from '../src/views/CustomerOrderManage.vue'
import Bom from '../src/views/StyleBomManage.vue'
import Plan from '../src/views/ProductionPlanManage.vue'
import CutStructure from '../src/views/StyleCutStructureManage.vue'
import AdministrativeRegion from '../src/components/AdministrativeRegionManager.vue'
let wrapper
// 挂载客户订单时，模拟路由同时提供明细里的工艺方案链接目标。
const router=createRouter({history:createMemoryHistory(),routes:[
  {path:'/order',name:'CustomerOrderManage',component:{template:'<div />'}},
  {path:'/bom',name:'StyleBomManage',component:{template:'<div />'}},
  {path:'/rd/style-process-plans',name:'StyleProcessPlanManage',component:{template:'<div />'}},
  {path:'/:pathMatch(.*)*',name:'all',component:{template:'<div />'}},
]})
async function settle(){await nextTick();await flushPromises();await nextTick()}
function key(el,opts={}){let event=new KeyboardEvent('keydown',{key:'Enter',keyCode:13,bubbles:true,cancelable:true,...opts});Object.defineProperty(event,'which',{value:13});el.dispatchEvent(event);return event}
async function start(component,props={}){wrapper=mount(component,{props,attachTo:document.body,global:{plugins:[router],directives:{'business-form-keyboard':businessFormKeyboard}}});await settle();return wrapper.vm.$.setupState}
function visibleHint(){return [...document.querySelectorAll('.form-keyboard-hint')].find(e=>{for(let x=e;x;x=x.parentElement){if(x.hidden||getComputedStyle(x).display==='none')return false}return true})}
beforeEach(()=>{shared.calls=[];shared.pending=false;shared.release=null;shared.duplicate=0;shared.planReply=null;shared.planGet=null;perms.set=new Set(['*']);perms.loaded=true;localStorage.clear();sessionStorage.clear();HTMLElement.prototype.scrollIntoView=vi.fn()})
afterEach(()=>{wrapper?.unmount();wrapper=undefined;document.body.innerHTML=''})

function scheduleDraft(workRecord) {
  const group=(poNumber,deliveryIndex)=>({poNumber,deliveryIndex,dueDate:'2026-12-27',stageOverrides:[],outsourcing:[],
    lines:[{lineKey:poNumber+String(deliveryIndex),committed:10,extra:0}]})
  return {
    id:'101',orderId:'100',orderNo:'ZY-TEST-ORDER',customerName:'测试客户',status:'draft',revision:5,workRecord,
    workDocumentsByKind:{schedule:[{id:'200',workNo:'PQ-TEST-OTHER',targets:[{poNumber:'C',deliveryIndex:0}]}]},
    document:{groups:[group('A',0),group('A',1),group('B'),group('C',0),group('C',1)],
      stages:[{key:'cut',name:'裁剪'}],arrivals:[],remark:''},
  }
}

test('新增生产排期默认纳入所有可排批次，移除当前 PO 后仅提交剩余范围',async()=>{
 const s=await start(Plan,{work:'schedule'})
 s.applyPlan(scheduleDraft())
 await settle()
 const scope=()=>s.savePayload(s.form).groups.map(({poNumber,deliveryIndex})=>[poNumber,deliveryIndex])
 const navigation=()=>wrapper.findAll('.schedule-navigation button')
 expect(scope()).toEqual([['A',0],['A',1],['B',undefined],['C',1]])
 expect(navigation()).toHaveLength(4)
 expect(s.scheduleOptions.find(option=>option.value==='["C",0]')).toMatchObject({disabled:true,label:expect.stringContaining('PQ-TEST-OTHER')})
 expect(s.dirty).toBe(false)
 await wrapper.find('.schedule-heading button[title^="移除"]').trigger('click')
 expect(scope()).toEqual([['B',undefined],['C',1]])
 expect(navigation()[0].attributes('aria-pressed')).toBe('true')
 expect(navigation()[0].text()).toContain('B')
 expect(s.dirty).toBe(true)
})

test.each([[[]],[[{poNumber:'A',deliveryIndex:1}]]])('已有生产排期只按保存的范围回读 %j',async(savedGroups)=>{
 const s=await start(Plan,{work:'schedule'})
 s.applyPlan(scheduleDraft({id:'201',workNo:'PQ-TEST-OWN',revision:2,payload:{groups:savedGroups}}))
 await settle()
 expect(s.scheduledKeys).toEqual(savedGroups.map(({poNumber,deliveryIndex})=>JSON.stringify([poNumber,deliveryIndex??null])))
 expect(wrapper.findAll('.schedule-navigation button')).toHaveLength(savedGroups.length)
 expect(s.dirty).toBe(false)
})

test('生产排期按工段展示预计物料和前道计划，日期冲突只提示对应行',async()=>{
 const s=await start(Plan,{work:'schedule'})
 const plan=scheduleDraft()
 const target={poNumber:'A',deliveryIndex:0}
 const material={key:'fabric',material:'测试面布',suggestedStage:'cut',needs:[{target,supply:'purchase',quantity:'20'}]}
 plan.document.stages.push({key:'sew',name:'缝制'})
 plan.document.materialBasis='fabric-basis'
 plan.document.materialPlan={rows:[material],issues:[],schedules:[],basis:'fabric-basis'}
 plan.document.materialArrivals=[{key:'fabric',batches:[{date:'2026-12-19',supply:'purchase',quantity:'20',allocations:[{target,quantity:'20'}]}]}]
 s.applyPlan(plan)
 const scope='["A",0]'
 s.scheduleRemark='测试排期备注'
 expect(s.savePayload(s.form).remark).toBe('测试排期备注')
 s.setScheduleStageDate(scope,'cut','start','2026-12-17')
 s.setScheduleStageDate(scope,'cut','end','2026-12-18')
 s.setScheduleStageDate(scope,'sew','start','2026-12-21')
 s.setScheduleStageDate(scope,'sew','end','2026-12-20')
 await settle()
 const rows=wrapper.findAll('.schedule-grid tbody tr[data-row-key]')
 expect(wrapper.get('#production-plan-source').text()).toContain('排期范围')
 expect(rows[0].text()).toContain('测试面布')
 expect(rows[0].text()).toContain('2026-12-19')
 expect(rows[0].text()).toContain('齐料晚于开工')
 expect(rows[1].text()).toContain('裁剪计划完成 2026-12-18')
 expect(rows[1].text()).toContain('完成日早于开始日')
 expect(rows[1].text()).not.toContain('齐料晚于开工')
})

test('颜色：回车转至名称、快捷保存真实提交字段，并锁住重复按键',async()=>{
 const s=await start(Color);await s.openAdd();await settle();const form=visibleHint().closest('form');const code=form.querySelector('input[placeholder*="自动生成"]'),name=form.querySelector('input[placeholder*="藏青"]');code.focus();key(code);await settle();expect(document.activeElement).toBe(name)
 s.form.name='键盘颜色';shared.pending=true;await settle();const note=form.querySelector('textarea');note.focus();key(note,{ctrlKey:true});await nextTick();await nextTick();key(note,{ctrlKey:true});await nextTick();expect(shared.calls.filter(c=>c[0]==='post'&&c[1]==='/system/color')).toHaveLength(1)
 expect(shared.calls.find(c=>c[0]==='post'&&c[1]==='/system/color')[2]).toMatchObject({code:'KB-001',name:'键盘颜色'});shared.release();await settle();expect(s.showDialog).toBe(false)
})

test('已有颜色编辑模式保持原有按键行为，不自动保存',async()=>{
 const s=await start(Color);s.openEdit({id:'saved',code:'KB',name:'已有颜色',color_value:'',sort_order:0,status:'0',remark:''});await settle()
 const field=document.querySelector('input[placeholder*="藏青"]');field.focus();expect(key(field).defaultPrevented).toBe(false);await settle()
 expect(shared.calls.filter(c=>c[0]==='post'||c[0]==='put')).toHaveLength(0)
})

test('人员：基本信息末项进入任职页，未先保存；快捷保存校验必填',async()=>{
 const s=await start(Person);await s.openAdd();await settle();const form=visibleHint().closest('form');const last=[...form.querySelectorAll('input')].find(x=>x.placeholder==='请输入' && x.closest('.ant-form-item')?.textContent.includes('备注'));expect(last).toBeTruthy();last.focus();key(last);await settle();expect(s.activeTab).toBe('duty');expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
 const active=document.activeElement;expect(form.contains(active)).toBe(true);key(active,{ctrlKey:true});await settle();expect(shared.calls.filter(c=>c[0]==='post'&&c[1]==='/system/person')).toHaveLength(0);expect(s.showDlg).toBe(true)
})

test('客户联系人：回车跳转并确认写回草稿，不调用客户保存接口',async()=>{
 const s=await start(Customer);s.showDlg=true;s.isEdit=false;s.openContact();await settle();const hint=[...document.querySelectorAll('.form-keyboard-hint')].find(x=>x.textContent.includes('添加到草稿'));const form=hint.closest('form');const inputs=[...form.querySelectorAll('input')];inputs[0].focus();key(inputs[0]);await settle();expect(document.activeElement).toBe(inputs[1]);s.contactDraft.contact_name='键盘联系人';s.contactDraft.phone_number='test';await settle();inputs[1].focus();key(inputs[1],{ctrlKey:true});await settle();expect(s.form.contacts).toHaveLength(1);expect(s.form.contacts[0].contact_name).toBe('键盘联系人');expect(shared.calls.filter(c=>c[0]==='post'&&c[1].includes('/system/customer'))).toHaveLength(0)
})

test('仓库：异步校验期间键盘和鼠标并发只发一次新增',async()=>{
 const s=await start(Warehouse);s.openAdd();await settle();s.form.warehouseCode='KB-WH';s.form.warehouseName='键盘仓库';await settle();shared.pending=true;const form=visibleHint().closest('form');const memo=form.querySelector('textarea');memo.focus();key(memo,{ctrlKey:true});void s.save();await nextTick();await nextTick();await new Promise(r=>setTimeout(r,20));expect(shared.calls.filter(c=>c[0]==='post'&&c[1]==='/system/warehouse')).toHaveLength(1);shared.release();await settle()
})

test('单位：辅助单位行包含在相同连续录入范围',async()=>{
 const s=await start(Unit);s.openAdd();s.childRows.push({code:'',name:'',symbol:'',decimalPlaces:0,factor:'',saved:false,detached:false,error:''});await settle();const first=document.querySelector('input[placeholder="例如 CM"]'),second=document.querySelector('input[placeholder="例如 厘米"]');expect(first).toBeTruthy();first.focus();key(first);await settle();expect(document.activeElement).toBe(second)
})

test('BOM：尚未选款式时回车可定位选择按钮，筛选批量应用不会误保存',async()=>{
 const s=await start(Bom);s.open=true;s.createEntrySession=true;s.current=undefined;s.loading=false;s.styleId=undefined;await settle();const hint=visibleHint(),form=hint.closest('form');const code=form.querySelector('input[placeholder="自动生成，可修改"]');code.focus();key(code);await settle();expect(document.activeElement.textContent.trim()).toMatch(/选择款式/);expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
})

test('BOM：快捷键只保存草稿，携带款式与制单信息',async()=>{
 const s=await start(Bom);s.open=true;s.createEntrySession=true;s.loading=false;s.styleId='style-test';s.bomCode='KB-BOM';s.preparerId='person-test'
 s.context={parts:[{id:'',label:'测试款',quantity:1,colors:[],sizes:[],excluded:[]}],specs:[]};await settle()
 const field=visibleHint().closest('form').querySelector('input[placeholder="自动生成，可修改"]');field.focus();key(field,{ctrlKey:true});await settle()
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1]==='/rd/style-bom');expect(calls).toHaveLength(1)
 expect(calls[0][2]).toMatchObject({styleId:'style-test',bomCode:'KB-BOM',preparerId:'person-test',release:false})
})

test('BOM：草稿单据头保留可编辑字段，缺少款式信息时显示空值',async()=>{
 const s=await start(Bom);s.open=true;s.createEntrySession=false;s.loading=false;s.saving=false
 s.current={id:'draft-test',status:'draft',version:2};s.bomCode='BOM-TEST';s.versionNumber=2;s.remark='测试说明';s.styleId=undefined
 await settle()
 const header=document.querySelector('.bom-header')
 expect(header.querySelector('.bom-header-code input').disabled).toBe(false)
 expect(header.querySelector('.bom-header-remark input').value).toBe('测试说明')
 expect(header.querySelector('.bom-meta-category').textContent).toContain('—')
 expect(header.querySelector('.bom-meta-customer').textContent).toContain('—')
 expect(header.querySelector('.bom-version-field').textContent).toContain('草稿')
 expect([...document.querySelectorAll('.document-footer button')].some(button=>button.textContent.includes('保存草稿'))).toBe(true)
})

test('投产计划：创建后选择订单入口可聚焦，未选订单快捷键不会保存',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();await settle();expect(visibleHint()).toBeTruthy();const select=document.querySelector('[data-form-entry]');expect(select).toBeTruthy();select.focus();key(select,{ctrlKey:true});await settle();expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
})

test('投产计划：快捷保存按原接口提交承接与加放数量',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test';s.form.orderNo='ORD-TEST'
 s.form.document.groups=[{poNumber:'PO-TEST',dueDate:'2026-12-20',stageOverrides:[],outsourcing:[],lines:[{lineKey:'line-1',styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:8,extra:1}]}]
 shared.planReply={...s.form,id:'plan-test',revision:1,document:JSON.parse(JSON.stringify(s.form.document))};await settle()
 const field=document.querySelector('.quantity-table .ant-input-number-input');expect(field).toBeTruthy();field.focus();key(field,{ctrlKey:true});await settle()
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1]==='/production/plans/from-order/order-test/output');expect(calls).toHaveLength(1)
 expect(calls[0][2]).toMatchObject({groups:[{poNumber:'PO-TEST',lines:[{lineKey:'line-1',committed:8,extra:1}]}]});expect(s.form.id).toBe('plan-test');expect(visibleHint()).toBeTruthy()
})

test('投产计划：需求单带出默认全选的 PO，试算只读，核对应用后才改承接量',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan()
 const demandBasis={id:'11',revision:3,planNo:'MRP-TEST'}
 const group=(poNumber)=>({poNumber,stageOverrides:[],outsourcing:[],lines:[
   {lineKey:'line-1',styleId:'1',styleName:'测试款',ordered:10,batchQuantity:10,available:10},
 ]})
 s.chooseSourcePos({orderId:'100',orderNo:'ORD-TEST',customerName:'测试客户',groups:[group('A'),group('B')],stages:[],demandBasis})
 expect(s.sourcePoSelection).toEqual(['A','B'])
 shared.planReply={demandBasis,materialLabels:{},shortages:[],lines:[
   {target:{poNumber:'A'},lineKey:'line-1',label:'测试款',targetQuantity:10,production:8},
   {target:{poNumber:'B'},lineKey:'line-1',label:'测试款',targetQuantity:10,production:0},
 ]}
 s.confirmOrderPos();await settle()
 expect(s.committedTotal).toBe(20)
 expect(s.demandTrialCurrent.lines.map(line=>line.production)).toEqual([8,0])
 expect(shared.calls.filter(c=>c[0]==='post').map(c=>c[1])).toEqual(['/production/plans/from-order/100/demand-capacity'])
 s.applyDemandTrial();await settle()
 expect(s.form.document.groups.map(po=>po.poNumber)).toEqual(['A'])
 expect(s.committedTotal).toBe(8)
 expect(s.savePayload(s.form).demandBasis).toEqual(demandBasis)
 s.chooseSourcePos({orderId:'100',orderNo:'ORD-TEST',customerName:'测试客户',groups:[group('A'),group('B')],stages:[],demandBasis})
 s.confirmOrderPos();await settle()
 s.demandShortfall='retain';s.applyDemandTrial();await settle()
 expect(s.committedTotal).toBe(20)
 expect(s.form.document.groups.map(po=>po.lines[0].extra)).toEqual([-2,-10])
})

test('投产计划：审核沿用原确认接口和修订校验，审核后只读',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test';s.form.orderNo='ORD-TEST'
 s.form.document.groups=[{poNumber:'PO-TEST',stageOverrides:[],outsourcing:[],lines:[{lineKey:'line-1',styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:8,extra:1}]}]
 const draft=JSON.parse(JSON.stringify({...s.form,id:'plan-test',revision:7}));s.applyPlan(draft);await settle()
 const buttons=()=>[...document.querySelectorAll('.output-footer button')].map(button=>button.textContent.replace(/\s+/g,''))
 expect(buttons()).toContain('审核');expect(buttons()).not.toContain('确认投产')
 const dialog=vi.spyOn(Modal,'confirm').mockImplementation(()=>({}))
 try {
   s.confirm();expect(dialog.mock.calls[0][0]).toMatchObject({title:'审核投产计划？',okText:'审核通过'})
   expect(dialog.mock.calls[0][0].content).toContain('审核通过后锁定')
   shared.planReply={...draft,revision:8,outputConfirmedAt:'2026-12-12T00:00:00Z'}
   await dialog.mock.calls[0][0].onOk();await settle()
   expect(shared.calls).toContainEqual(['post','/production/plans/plan-test/output/confirm',{revision:7}])
   expect(document.querySelector('.output-toolbar').textContent).toContain('已审核')
   expect(buttons()).not.toContain('审核');expect(s.quantityEditable).toBe(false)
 } finally { dialog.mockRestore() }
})

test('投产计划：本次用料试算不修改单据，数量变化后标记结果过期',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test';s.form.orderNo='ORD-TEST'
 s.form.document.groups=[{poNumber:'PO-TEST',dueDate:'2026-12-20',stageOverrides:[],outsourcing:[],lines:[{lineKey:'line-1',styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:8,extra:1}]}]
 shared.planReply={rows:[{key:'material',material:'测试面布',required:'18',unit:'米',needs:[],bomVersions:['15','16']}],issues:[],schedules:[],basis:'test',bomReferences:{15:{id:'15',version:'1',styleCode:'STYLE-A'},16:{id:'16',version:'2',styleCode:'STYLE-B'}}}
 await settle();await s.previewOutputMaterials();await settle()
 expect(document.querySelector('.output-quantity-controls').textContent).toContain('试算本次用料')
 expect(document.body.textContent).toContain('本次投产用料试算')
 expect(document.body.textContent).toContain('再到「物料需求计划」手动做单，选择该投产计划进行计算')
 const links=[...document.querySelectorAll('.ant-modal a')].filter(a=>a.textContent.includes('版本'))
 expect(links.map(a=>a.textContent)).toEqual(['STYLE-A · 版本 1','STYLE-B · 版本 2'])
 expect(links.map(a=>a.getAttribute('href'))).toEqual(['/bom?bomId=15','/bom?bomId=16'])
 expect(s.outputMaterials.rows[0].required).toBe('18')
 expect(shared.calls.find(c=>c[0]==='post'&&c[1]==='/production/plans/from-order/order-test/materials')[2].groups[0].lines[0]).toMatchObject({committed:8,extra:1})
 expect(shared.calls.some(c=>c[0]==='post'&&c[1]==='/production/plans/from-order/order-test/output')).toBe(false)
 s.form.document.groups[0].lines[0].extra=2;await settle()
 expect(document.body.textContent).toContain('投产数量已变化，请重新试算')
})

test('投产用料试算：无 BOM 权限或旧快照缺版本时不把主键当版本',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 s.form.document.groups=[{poNumber:'PO-TEST',stageOverrides:[],outsourcing:[],lines:[{lineKey:'line-1',styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:8,extra:1}]}]
 shared.planReply={rows:[{key:'material',material:'面布',required:'18',unit:'米',needs:[],bomVersions:['15','16']}],issues:[],schedules:[],basis:'test',bomReferences:{15:{id:'15',version:'1',styleCode:'STYLE-A'}}}
 perms.set=new Set(['production:plan:add']);await settle();await s.previewOutputMaterials();await settle()
 const modal=document.querySelector('.ant-modal')
 expect(modal.textContent).toContain('STYLE-A · 版本 1、版本未记录')
 expect([...modal.querySelectorAll('a')].filter(a=>a.textContent.includes('版本'))).toHaveLength(0)
})

test('投产计划：当前批次末项回车进入下一批而不提前保存',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test';s.form.orderNo='ORD-TEST'
 const line=(key)=>({lineKey:key,styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:8,extra:1})
 s.form.document.groups=[{poNumber:'PO-1',dueDate:'2026-12-20',stageOverrides:[],outsourcing:[],lines:[line('one')]},{poNumber:'PO-2',dueDate:'2026-12-21',stageOverrides:[],outsourcing:[],lines:[line('two')]}];await settle()
 let fields=[...document.querySelectorAll('.quantity-table .ant-input-number-input')];fields.at(-1).focus();key(fields.at(-1));await settle()
 expect(s.activeGroup.poNumber).toBe('PO-2');expect(document.activeElement).toBe(document.querySelector('.quantity-table .production-commitment-input'))
 expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
})

test('投产计划：订单汇总在单据头，PO 标签控制明细并保留各自内容',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test';s.form.orderNo='ORD-TEST';s.form.customerName='测试客户'
 const line=(key,n)=>({lineKey:key,styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:n,extra:1})
 s.form.document.groups=[{poNumber:'PO-1',dueDate:'2026-12-20',stageOverrides:[],outsourcing:[],lines:[line('one',8)]},{poNumber:'PO-2',dueDate:'2026-12-21',stageOverrides:[],outsourcing:[],lines:[line('two',6)]}];await settle()
 const header=document.querySelector('.output-source-pin')
 expect(header.querySelector('input[placeholder="选择订单后带出"]').value).toBe('测试客户')
 expect(header.textContent).toContain('整单投产');expect(header.textContent).not.toContain('当前 PO')
 expect(header.textContent).toContain('整单加裁');expect(header.textContent).not.toContain('整单加放')
 expect(document.querySelector('.quantity-table thead').textContent).toContain('加裁')
 expect(document.querySelector('.output-quantity-controls').textContent).toContain('批量设定加裁')
 const poNav=document.querySelector('.output-po-navigation')
 expect(poNav.textContent).toContain('当前 PO：PO-1');expect(poNav.textContent).toContain('本次承接 8')
 expect(document.querySelector('.output-po-sidebar').textContent).toContain('PO-2')
 expect(document.querySelector('.output-quantity-controls').textContent).not.toContain('整单承接')
 s.selectPo('PO-2');await settle()
 expect(poNav.textContent).toContain('当前 PO：PO-2');expect(poNav.textContent).toContain('本次承接 6')
 expect(document.querySelector('.quantity-table .production-quantity-input input').value).toBe('7')
})

test('投产计划：逐行加裁可正可负，和计划投产量双向联动并按原字段保存',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test';s.form.orderNo='ORD-TEST'
 s.form.document.groups=[{poNumber:'PO-TEST',stageOverrides:[],outsourcing:[],lines:[{lineKey:'line-1',styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:10,extra:0}]}];await settle()
 const extra=wrapper.findComponent('.production-extra-input'),production=wrapper.findComponent('.production-quantity-input')
 extra.vm.$emit('update:value',3);await settle();expect(s.form.document.groups[0].lines[0].extra).toBe(3);expect(production.props('value')).toBe(13)
 extra.vm.$emit('update:value',-4);await settle();expect(production.props('value')).toBe(6)
 extra.vm.$emit('update:value',-11);await settle();expect(s.form.document.groups[0].lines[0].extra).toBe(-4)
 production.vm.$emit('update:value',12);await settle();expect(extra.props('value')).toBe(2)
 const extraField=document.querySelector('.production-extra-input input');extraField.focus();key(extraField);await settle()
 expect(document.activeElement).toBe(document.querySelector('.production-quantity-input input'))
 shared.planReply={...s.form,id:'plan-test',revision:1,document:JSON.parse(JSON.stringify(s.form.document))}
 await s.save();await settle();const call=shared.calls.find(c=>c[0]==='post'&&c[1]==='/production/plans/from-order/order-test/output')
 expect(call[2].groups[0].lines[0]).toMatchObject({committed:10,extra:2})
 s.form.outputConfirmedAt='2026-12-12T00:00:00Z';await settle();expect(wrapper.findComponent('.production-extra-input').exists()).toBe(false)
})

test('投产计划：PO 切换保留批次、勾选及各批次未保存数量',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(key,n)=>({lineKey:key,styleId:'style',styleName:'K001 · 测试款',ordered:10,batchQuantity:10,available:10,committed:n,extra:0})
 s.form.document.groups=[{poNumber:'PO-1',deliveryIndex:0,stageOverrides:[],outsourcing:[],lines:[line('one',8)]},{poNumber:'PO-1',deliveryIndex:1,stageOverrides:[],outsourcing:[],lines:[line('two',7)]},{poNumber:'PO-2',stageOverrides:[],outsourcing:[],lines:[line('three',6)]}];await settle()
 const headers=[...document.querySelectorAll('.quantity-table th')].map(el=>el.textContent.trim())
 expect(headers).toContain('款号');expect(headers).toContain('款名')
 const cells=[...document.querySelectorAll('.quantity-table tbody tr:first-child td')].map(el=>el.textContent.trim())
 expect(cells).toContain('K001');expect(cells).toContain('测试款')
 expect(document.querySelector('.output-po-sidebar').textContent).toContain('客户 PO')
 expect(document.querySelectorAll('.output-po-item')).toHaveLength(2)
 s.selectBatch(JSON.stringify(['PO-1',1]));s.setExtraSelection(['two']);s.setProductionQuantity(s.activeGroup.lines[0],9);await settle()
 expect(document.querySelector('[aria-label="当前交付批次"]')).toBeTruthy()
 expect(document.querySelector('.output-quantity-controls').textContent).toContain('已勾选 1 个规格')
 const otherTab=[...document.querySelectorAll('.output-po-item')].find(el=>el.textContent.includes('PO-2'));otherTab.click();await settle()
 expect(s.activeGroup.poNumber).toBe('PO-2');expect(document.querySelector('.output-quantity-controls').textContent).toContain('已勾选 1 个规格')
 s.selectPo('PO-1');await settle()
 expect(s.activeGroup.deliveryIndex).toBe(1);expect(s.activeGroup.lines[0].committed+s.activeGroup.lines[0].extra).toBe(9)
 expect(document.querySelector('.output-quantity-controls').textContent).toContain('已勾选 1 个规格')
})

test('投产计划：手动多选 PO 包含所选 PO 的各批次，未选 PO 不受影响',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(key,n)=>({lineKey:key,styleId:'style',styleName:'测试款',ordered:30,batchQuantity:10,available:10,committed:n,extra:0})
 s.form.document.groups=[{poNumber:'PO-1',deliveryIndex:0,stageOverrides:[],outsourcing:[],lines:[line('shared',5)]},{poNumber:'PO-1',deliveryIndex:1,stageOverrides:[],outsourcing:[],lines:[line('shared',5)]},{poNumber:'PO-2',stageOverrides:[],outsourcing:[],lines:[line('shared',6)]},{poNumber:'PO-3',stageOverrides:[],outsourcing:[],lines:[line('shared',7)]}];await settle()
 s.openBatchQuantity();s.extraScope='chosenPos';s.chosenPoNumbers=['PO-1','PO-3'];s.extraMode='quantity';s.extraValue='2';await settle()
 expect(s.extraTargetLines).toHaveLength(3);expect(s.extraPreview.quantities).toEqual([2,2,2]);s.applyBatchQuantity();await settle()
 expect(s.form.document.groups.map(g=>g.lines[0].extra)).toEqual([2,2,0,2])
})

test('投产计划：跨 PO 勾选的规格一起批量加裁，重复行键不会串选',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(key)=>({lineKey:key,styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:10,extra:0})
 s.form.document.groups=['PO-1','PO-2','PO-3'].map(poNumber=>({poNumber,stageOverrides:[],outsourcing:[],lines:[line('same')]}));await settle()
 s.setExtraSelection(['same']);s.selectPo('PO-2');s.setExtraSelection(['same']);s.selectPo('PO-3');await settle()
 expect(s.allCheckedLines).toHaveLength(2);s.openBatchQuantity();expect(s.extraScope).toBe('selected')
 s.extraMode='quantity';s.extraValue='1';await settle();s.applyBatchQuantity();await settle()
 expect(s.form.document.groups.map(g=>g.lines[0].extra)).toEqual([1,1,0])
})

test('投产计划：批量加裁说明正负数逐行取整，预览与说明一致',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 s.form.document.groups=[{poNumber:'PO-1',stageOverrides:[],outsourcing:[],lines:[{lineKey:'one',styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:10,extra:0}]}];await settle()
 s.openBatchQuantity();s.extraValue='3';s.extraRounding='up';await settle()
 expect(document.body.textContent).toContain('先逐行取整，再汇总')
 expect(document.body.textContent).toContain('正数：0.3 件向上取整为 1 件，向下取整为 0 件')
 expect(document.body.textContent).toContain('负数：−0.3 件向上取整为 0 件，向下取整为 −1 件')
 expect(s.extraPreview.quantities).toEqual([1]);s.extraRounding='down';await settle();expect(s.extraPreview.quantities).toEqual([0])
})

test('投产计划：勾选的规格无承接量时不自动扩大加裁范围',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(key,n)=>({lineKey:key,styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:n,extra:0})
 s.form.document.groups=[{poNumber:'PO-1',stageOverrides:[],outsourcing:[],lines:[line('one',0)]},{poNumber:'PO-2',stageOverrides:[],outsourcing:[],lines:[line('two',10)]}];await settle()
 s.setExtraSelection(['one']);s.selectPo('PO-2');s.openBatchQuantity();s.extraMode='quantity';s.extraValue='1';await settle()
 expect(s.extraScope).toBe('selected');expect(s.extraTargetLines).toHaveLength(0);expect(s.extraPreview.error).toBeTruthy()
 s.applyBatchQuantity();expect(s.form.document.groups[1].lines[0].extra).toBe(0)
})

test('投产计划：逐行填写承接量，按 PO 和交付批次校验并与投产量联动',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(committed)=>({lineKey:'same',styleId:'style',styleName:'测试款',ordered:100,batchQuantity:100,available:100,orderAvailable:100,committed,extra:0})
 s.form.document.groups=[{poNumber:'PO-1',deliveryIndex:0,stageOverrides:[],outsourcing:[],lines:[line(60)]},{poNumber:'PO-1',deliveryIndex:1,stageOverrides:[],outsourcing:[],lines:[line(40)]}];await settle()
 expect(document.querySelector('.output-quantity-controls').textContent).not.toContain('批量设定承接')
 let field=document.querySelector('.production-commitment-input');field.value='50';field.dispatchEvent(new Event('blur'));await settle()
 expect(s.activeGroup.lines[0].committed).toBe(50);expect(document.querySelector('.production-quantity-input input').value).toBe('50')
 field=document.querySelector('.production-commitment-input');field.value='70';field.dispatchEvent(new Event('blur'));await settle()
 expect(s.activeGroup.lines[0].committed).toBe(50);expect(field.value).toBe('50')
 s.setManualExtra(s.activeGroup.lines[0],5);field.value='0';field.dispatchEvent(new Event('blur'));await settle()
 expect(s.activeGroup.lines[0]).toMatchObject({committed:0,extra:0});expect(s.form.document.groups[1].lines[0].committed).toBe(40)
})

test('投产计划：移出规格释放承接和加裁，本次编辑可恢复原数量',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(key,n)=>({lineKey:key,styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,orderAvailable:10,committed:n,extra:2})
 s.form.document.groups=[{poNumber:'PO-1',stageOverrides:[],outsourcing:[],lines:[line('one',8),line('two',7)]},{poNumber:'PO-2',stageOverrides:[],outsourcing:[],lines:[line('one',6)]}];await settle()
 const [first,second]=s.form.document.groups;s.setExtraSelection(['two']);s.excludeLines([{group:first,line:first.lines[1]}]);await settle()
 expect(first.lines[1]).toMatchObject({committed:0,extra:0});expect(s.visibleSpecifications.map(x=>x.lineKey)).toEqual(['one'])
 expect(s.allCheckedLines).toHaveLength(0);expect(second.lines[0].committed).toBe(6)
 s.restoreLineKeys=['two'];s.restoreSelectedLines();await settle()
 expect(first.lines[1]).toMatchObject({committed:7,extra:2});expect(s.visibleSpecifications).toHaveLength(2)
})

test('投产计划：保存后未承接规格保持移出，可按剩余量重新纳入',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(key)=>({lineKey:key,styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,orderAvailable:10,committed:10,extra:0})
 const source={poNumber:'PO-1',stageOverrides:[],outsourcing:[],lines:[line('one'),line('two')]}
 const group={...source,lines:[line('one')]}
 const plan={...s.form,id:'plan-test',status:'draft',revision:1,sourceGroups:[source],document:{...s.form.document,groups:[group]}}
 shared.planGet=plan;await s.open({id:'plan-test'});await settle();expect(s.visibleSpecifications.map(x=>x.lineKey)).toEqual(['one']);expect(s.excludedSpecifications.map(x=>x.lineKey)).toEqual(['two'])
 s.restoreLineKeys=['two'];s.restoreSelectedLines();await settle();expect(s.visibleSpecifications).toHaveLength(2);expect(s.activeGroup.lines[1].committed).toBe(10)
})

test('投产计划：只承接当前勾选包含隐藏行，其他 PO 不受影响',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=(key,color)=>({lineKey:key,styleId:'style',styleName:'测试款',colorName:color,ordered:10,batchQuantity:10,available:10,committed:10,extra:0})
 s.form.document.groups=[{poNumber:'PO-1',stageOverrides:[],outsourcing:[],lines:[line('one','白'),line('two','白'),line('three','黑')]},{poNumber:'PO-2',stageOverrides:[],outsourcing:[],lines:[line('one','白')]}];await settle()
 s.setSpecificationFilter({color:'name:白'});s.setExtraSelection(['one']);await settle()
 const confirm=vi.spyOn(Modal,'confirm').mockImplementation(options=>{options.onOk?.();return {}})
 try {
  s.retainCheckedInCurrentGroup();await settle()
  expect(confirm.mock.calls[0][0].content).toContain('包含筛选隐藏的规格')
  expect(s.form.document.groups[0].lines.map(x=>x.committed)).toEqual([10,0,0]);expect(s.form.document.groups[1].lines[0].committed).toBe(10)
 } finally { confirm.mockRestore() }
})

test('投产计划：恢复规格仍校验同一 PO 其他批次的承接余量',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 const line=n=>({lineKey:'same',styleId:'style',styleName:'测试款',ordered:100,batchQuantity:100,available:100,orderAvailable:100,committed:n,extra:0})
 s.form.document.groups=[{poNumber:'PO-1',deliveryIndex:0,stageOverrides:[],outsourcing:[],lines:[line(60)]},{poNumber:'PO-1',deliveryIndex:1,stageOverrides:[],outsourcing:[],lines:[line(40)]}];await settle()
 const [first,second]=s.form.document.groups;s.excludeLines([{group:first,line:first.lines[0]}]);second.lines[0].committed=80
 s.restoreLineKeys=['same'];s.restoreSelectedLines();await settle()
 expect(first.lines[0].committed).toBe(0);expect(s.excludedSpecifications).toHaveLength(1);expect(second.lines[0].committed).toBe(80)
})

test('投产计划：承接量未失焦时快捷保存先校验并提交新值',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 s.form.document.groups=[{poNumber:'PO-1',stageOverrides:[],outsourcing:[],lines:[{lineKey:'line-1',styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,orderAvailable:10,committed:10,extra:0}]}];await settle()
 shared.planReply={...s.form,id:'plan-test',revision:1,document:JSON.parse(JSON.stringify(s.form.document))}
 const field=document.querySelector('.production-commitment-input');field.focus();field.value='11';key(field,{ctrlKey:true});await settle()
 expect(shared.calls.filter(c=>c[0]==='post'&&c[1]==='/production/plans/from-order/order-test/output')).toHaveLength(0)
 field.value='4';key(field,{ctrlKey:true});await settle()
 const call=shared.calls.find(c=>c[0]==='post'&&c[1]==='/production/plans/from-order/order-test/output')
 expect(call[2].groups[0].lines[0].committed).toBe(4)
})

test('投产计划：旧款式快照无款号时不显示内部主键',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 s.form.document.groups=[{poNumber:'PO-1',stageOverrides:[],outsourcing:[],lines:[{lineKey:'one',styleId:'internal-id',styleName:'旧款名',ordered:10,batchQuantity:10,available:10,committed:10,extra:0}]}];await settle()
 const cells=[...document.querySelectorAll('.quantity-table tbody tr:first-child td')].map(el=>el.textContent.trim())
 expect(cells).toContain('旧款名');expect(cells).toContain('—');expect(cells).not.toContain('internal-id')
})

test('投产计划：PO 较多时可按编号搜索切换',async()=>{
 const s=await start(Plan,{outputOnly:true});s.newPlan();s.form.orderId='order-test'
 s.form.document.groups=Array.from({length:7},(_,i)=>({poNumber:`PO-${i+1}`,stageOverrides:[],outsourcing:[],lines:[{lineKey:`line-${i}`,styleId:'style',styleName:'测试款',ordered:10,batchQuantity:10,available:10,committed:10,extra:0}]}));await settle()
 expect(document.querySelector('[aria-label="搜索客户 PO"]')).toBeTruthy()
 s.poNavigationKeyword='PO-7';await settle();const item=document.querySelector('.output-po-item');expect(item.textContent).toContain('PO-7')
 item.click();await settle();expect(document.querySelector('.output-po-current').textContent).toContain('PO-7')
})

test('客户订单：新增正文含指引，业务明细筛选框不被表单保存劫持',async()=>{
 const s=await start(Order);s.open();await settle();const hint=visibleHint();expect(hint).toBeTruthy();const root=hint.closest('form');const filter=root.querySelector('[data-form-keyboard-ignore] input');expect(filter).toBeTruthy();filter.focus();key(filter);await settle();expect(document.activeElement).toBe(filter);expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
})

test('客户订单：单据操作位于底部，保存入口与已审核权限保持有效',async()=>{
 const s=await start(Order);await s.open();s.form.customerId='customer-test';s.form.companyId='company-test';s.form.salesId='person-test';s.form.pos[0].number='PO-FOOTER';s.options.approvalConfigured=true;await settle()
 const footer=document.querySelector('.order-footer');const actions=()=>[...footer.querySelectorAll('button')].map(el=>el.textContent.trim())
 expect(actions()).toEqual(expect.arrayContaining(['返回列表','保存草稿','提交审核']))
 expect(document.querySelector('.order-bar button')).toBeNull()
 ;[...footer.querySelectorAll('button')].find(el=>el.textContent.trim()==='保存草稿').click();await settle()
 expect(shared.calls.filter(c=>c[0]==='post'&&c[1]==='/order/customer-orders')).toHaveLength(1)
 s.form.status='approved';await settle();expect(actions()).not.toContain('保存草稿');expect(actions()).toContain('反审核')
})

test('订单和投产新单首次保存草稿后，当前录入会话保留键盘提示',async()=>{
 let s=await start(Order);await s.open();await settle();s.form.id='draft-order';await settle();expect(visibleHint()).toBeTruthy()
 wrapper.unmount();wrapper=undefined;document.body.innerHTML=''
 s=await start(Plan,{outputOnly:true});s.newPlan();s.form.id='draft-plan';await settle();expect(visibleHint()).toBeTruthy()
})

import Building from '../src/views/BuildingManage.vue'
import Category from '../src/views/CategoryManage.vue'
import Company from '../src/views/Company.vue'
import Country from '../src/views/CountryRegionManage.vue'
import Material from '../src/views/MaterialManage.vue'
import Notice from '../src/views/NoticeManage.vue'
import Org from '../src/views/OrgManage.vue'
import Post from '../src/views/PostManage.vue'
import Size from '../src/views/SizeDataManage.vue'
import Location from '../src/views/WarehouseLayoutManage.vue'
import Style from '../src/views/StyleManage.vue'
import Catalog from '../src/views/StyleCutCatalogManage.vue'
import Tag from '../src/views/TagManage.vue'
import ApprovalCategory from '../src/views/ApprovalCategoryManage.vue'
const pageCases = [
  { name: 'BuildingManage', component: Building, state: {"showDlg": true, "isEdit": false}, props: {} },
  { name: 'CategoryManage', component: Category, state: {"formOpen": true, "editId": ""}, props: {} },
  { name: 'Company', component: Company, state: {"showDlg": true, "isEdit": false}, props: {} },
  { name: 'CountryRegionManage', component: Country, state: {"showDlg": true, "isEdit": false}, props: {} },
  { name: 'MaterialManage', component: Material, state: {"dialog": true, "editMode": false}, props: {} },
  { name: 'NoticeManage', component: Notice, state: {"opened": true}, props: {} },
  { name: 'OrgManage', component: Org, state: {"showDlg": true, "isEdit": false}, props: {} },
  { name: 'PostManage', component: Post, state: {"showDlg": true, "isEdit": false}, props: {} },
  { name: 'SizeDataManage', component: Size, state: {"showDlg": true, "isEdit": false}, props: {kind:'size'} },
  { name: 'WarehouseLayoutManage', component: Location, state: {"dialogOpen": true, "editing": false}, props: {} },
  { name: 'StyleManage', component: Style, state: {"show": true, "editId": null}, props: {} },
  { name: 'StyleCutCatalogManage', component: Catalog, state: {"dialogOpen": true, "editing": false}, props: {kind:'piece'} },
  { name: 'TagManage', component: Tag, state: {"visible": true, "editing": false}, props: {} },
  { name: 'ApprovalCategoryManage', component: ApprovalCategory, state: {"open": true}, props: {} }
]

test.each(pageCases)('$name 新增表单的回车前进及权限撤销',async ({component,state,props})=>{
 const s=await start(component,props);Object.assign(s,state);await settle();const hint=visibleHint();expect(hint).toBeTruthy();const form=hint.closest('form');expect(form).toBeTruthy()
 const candidates=[...form.querySelectorAll('input')].filter(el=>!el.disabled&&!el.readOnly&&el.type==='text'&&el.getAttribute('role')!=='combobox'&&!el.closest('[data-form-keyboard-ignore]')&&[...function*(x){while(x){yield x;x=x.parentElement}}(el)].every(x=>!x.hidden&&getComputedStyle(x).display!=='none'))
 expect(candidates.length).toBeGreaterThanOrEqual(1);const first=candidates[0];first.focus();const event=key(first);await settle();expect(event.defaultPrevented).toBe(true);expect(document.activeElement).not.toBe(first);expect(form.contains(document.activeElement)).toBe(true)
 expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
 perms.set=new Set();await settle();first.focus();const without=key(first);await settle();expect(without.defaultPrevented).toBe(false);expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
})

test('人员：从基本信息快捷保存时仍须校验尚未打开的任职信息',async()=>{
 const s=await start(Person);await s.openAdd();s.form.jobNo='123456';s.form.name='键盘测试';s.form.ext.hireDate='';await settle();const form=visibleHint().closest('form');const field=form.querySelector('input[placeholder="登录用户名"]');field.focus();key(field,{ctrlKey:true});await settle();expect(shared.calls.filter(c=>c[0]==='post'&&c[1]==='/system/person')).toHaveLength(0);expect(s.showDlg).toBe(true);expect(s.activeTab).toBe('duty')
})

test('人员：必填项齐全后快捷保存发送工号、姓名和任职日期',async()=>{
 const s=await start(Person);await s.openAdd();s.form.jobNo='123456';s.form.name='键盘测试';s.form.ext.hireDate='2026-12-09';s.form.ext.empStatus='在职';await settle()
 const field=visibleHint().closest('form').querySelector('input[placeholder="登录用户名"]');field.focus();key(field,{ctrlKey:true});await settle()
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1]==='/system/person');expect(calls).toHaveLength(1);expect(calls[0][2]).toMatchObject({jobNo:'123456',name:'键盘测试',ext:{hireDate:'2026-12-09',empStatus:'在职'}});expect(s.showDlg).toBe(false)
})

test('客户订单：快捷保存走草稿接口并保留订单与 PO 字段',async()=>{
 const s=await start(Order);await s.open();s.form.customerId='customer-test';s.form.companyId='company-test';s.form.salesId='person-test';s.form.pos[0].number='PO-KEYBOARD';await settle()
 const field=visibleHint().closest('form').querySelector('.order-po-fields input');field.focus();key(field,{ctrlKey:true});await settle()
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1]==='/order/customer-orders');expect(calls).toHaveLength(1)
 expect(calls[0][2]).toMatchObject({customerId:'customer-test',companyId:'company-test',salesId:'person-test',pos:[{number:'PO-KEYBOARD'}]})
 expect(s.form.id).toBe('draft-order');expect(visibleHint()).toBeTruthy()
})

test('客户订单：当前 PO 末项回车进入下一个 PO 而不提前保存',async()=>{
 const s=await start(Order);await s.open();s.form.pos[0].number='PO-1';s.form.pos[0].lines.push({key:'line-1',styleName:'测试款',productionMode:'single',quantity:5,unitPrice:'2'});s.addPo();s.form.pos[1].number='PO-2';s.active='0';await settle()
 const detail=[...document.querySelectorAll('.order-style-tabs [role="tab"]')].find(item=>item.textContent.trim()==='规格明细');expect(detail).toBeTruthy();detail.click();await settle()
 const inputs=[...document.querySelectorAll('.order-table .ant-input-number-input')];expect(inputs.length).toBeGreaterThan(0);inputs.at(-1).focus();key(inputs.at(-1));await settle()
 expect(s.active).toBe('1');expect(document.activeElement).toBe(document.querySelector('.order-po-fields input'));expect(shared.calls.filter(c=>c[0]==='post')).toHaveLength(0)
})

test('客户订单：键盘和保存按钮同时触发时只提交一次草稿',async()=>{
 const s=await start(Order);await s.open();await settle();shared.pending=true
 const field=visibleHint().closest('form').querySelector('.order-po-fields input');field.focus();key(field,{ctrlKey:true});await nextTick();await nextTick();void s.saveDraft();await nextTick()
 expect(shared.calls.filter(c=>c[0]==='post'&&c[1]==='/order/customer-orders')).toHaveLength(1)
 shared.release();await settle()
})

test('客户地址：快捷确认只更新当前客户草稿',async()=>{
 const s=await start(Customer);s.showDlg=true;s.openAddress();await settle()
 s.addressDraft.address_type='办公联系';s.addressDraft.address_line='测试地址';await settle()
 const hint=[...document.querySelectorAll('.form-keyboard-hint')].find(x=>x.textContent.includes('添加到草稿'))
 const field=hint.closest('form').querySelector('input[placeholder="如：样衣收件、办公联系"]')
 field.focus();key(field,{ctrlKey:true});await settle()
 expect(s.form.addresses).toHaveLength(1);expect(s.form.addresses[0].address_line).toBe('测试地址')
 expect(shared.calls.filter(c=>c[0]==='post'&&c[1].includes('/system/customer'))).toHaveLength(0)
})

test('客户同名确认未关闭时，连续保存不会重复检查或绕过确认',async()=>{
 const s=await start(Customer);s.showDlg=true;s.form.customer_name='键盘测试客户';s.form.sales_representative_id='101';shared.duplicate=1;await settle()
 const field=visibleHint().closest('form').querySelector('textarea');field.focus();key(field,{ctrlKey:true});await settle()
 expect(s.duplicateConfirmOpen).toBe(true)
 await s.save();await settle()
 expect(shared.calls.filter(c=>c[0]==='get'&&c[1].includes('/duplicates'))).toHaveLength(1)
 expect(shared.calls.filter(c=>c[0]==='post'&&c[1].includes('/system/customer'))).toHaveLength(0)
})

test('客户：快捷保存保留联系人、地址和业务员字段',async()=>{
 const s=await start(Customer);s.showDlg=true;Object.assign(s.form,{customer_name:'键盘测试客户',sales_representative_id:'101',contacts:[{contact_name:'测试联系人',phone_number:'test'}],addresses:[]});await settle()
 const field=visibleHint().closest('form').querySelector('textarea');field.focus();key(field,{ctrlKey:true});await settle()
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1]==='/system/customer');expect(calls).toHaveLength(1)
 expect(calls[0][2]).toMatchObject({customer_name:'键盘测试客户',sales_representative_id:'101',contacts:[{contact_name:'测试联系人',phone_number:'test'}]})
})

test('标签分组：最后一项回车保存且与鼠标同时触发只提交一次',async()=>{
 const s=await start(Tag);s.managedModule={moduleKey:'keyboard_test',label:'键盘测试'};s.openGroupAdd();s.groupForm.groupName='测试分组';shared.pending=true;await settle()
 const field=visibleHint().closest('form').querySelector('input');field.focus();key(field);void s.saveGroup();await nextTick();await nextTick();await new Promise(r=>setTimeout(r,20))
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1]==='/system/tag/groups');expect(calls).toHaveLength(1);expect(calls[0][2]).toEqual({moduleKey:'keyboard_test',groupName:'测试分组'})
 shared.release();await settle();expect(s.groupFormOpen).toBe(false)
})

test('快速新增裁片：编码回车进入名称，名称回车只新增并选中一次',async()=>{
 const s=await start(CutStructure);s.structure={documentStatus:'draft',revision:'0',parts:[]};let selected=[];s.openQuickPiece(ids=>selected=ids);await settle()
 const form=visibleHint().closest('form'),code=form.querySelector('input[placeholder*="自动编码"]'),name=form.querySelector('input[placeholder="输入裁片名称"]')
 code.focus();key(code);await settle();expect(document.activeElement).toBe(name)
 s.quickPieceName='键盘裁片';await settle();key(name);await settle()
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1].endsWith('/catalog/piece'));expect(calls).toHaveLength(1);expect(calls[0][2].name).toBe('键盘裁片');expect(selected).toEqual(['KB-NEW'])
})

test('行政区：新增表单字段可连续录入，快捷保存保留必填校验',async()=>{
 const s=await start(AdministrativeRegion,{open:true,countryCode:'CN',countryName:'测试国家'});s.openForm();await settle()
 const form=visibleHint().closest('form'),fields=[...form.querySelectorAll('input')].filter(x=>!x.disabled&&x.getAttribute('role')!=='combobox')
 expect(fields.length).toBeGreaterThanOrEqual(2);fields[0].focus();key(fields[0]);await settle();expect(document.activeElement).toBe(fields[1])
 fields[1].focus();key(fields[1],{ctrlKey:true});await settle();expect(shared.calls.filter(c=>c[0]==='post'&&c[1].includes('/administrative-regions'))).toHaveLength(0)
})

// 各页面使用实际保存入口，分别核对关键业务字段，接口仅在内存中模拟。
const saveCases=[
 {name:'建筑',component:Building,prepare:s=>{s.showDlg=true;Object.assign(s.form,{plantName:'键盘建筑',categoryId:'building-category'})},url:'/system/building',body:{plantName:'键盘建筑',categoryId:'building-category'}},
 {name:'分类类型',component:Category,prepare:s=>{s.openAdd('scheme');Object.assign(s.form,{code:'KB-TYPE',name:'键盘分类'})},url:'/system/category/schemes',body:{code:'KB-TYPE',name:'键盘分类'}},
 {name:'公司',component:Company,prepare:s=>{s.openAdd();s.form.companyName='键盘公司'},url:'/system/company',body:{companyName:'键盘公司'}},
 {name:'国家地区',component:Country,prepare:s=>{s.openAdd();Object.assign(s.form,{country_code:'KB',name_zh:'键盘地区'})},url:'/system/country-region',body:{country_code:'KB',name_zh:'键盘地区'}},
 {name:'物料',component:Material,prepare:s=>{s.dialog=true;Object.assign(s.form,{code:'KB-MAT',name:'键盘物料',schemeId:'scheme',categoryId:'category',inventoryUnitId:'unit'})},url:'/inventory/material',body:{code:'KB-MAT',name:'键盘物料'}},
 {name:'公告',component:Notice,prepare:s=>{s.opened=true;s.form.noticeTitle='键盘公告'},url:'/system/notice',body:{noticeTitle:'键盘公告'}},
 {name:'组织',component:Org,prepare:s=>{s.showDlg=true;s.form.orgName='键盘组织'},url:'/system/org',body:{orgName:'键盘组织'}},
 {name:'岗位',component:Post,prepare:s=>{s.showDlg=true;s.rootOrgId='root';s.form.postName='键盘岗位'},url:'/system/post',body:{postName:'键盘岗位',orgId:'root'}},
 {name:'尺码',component:Size,props:{kind:'size'},prepare:s=>{s.showDlg=true;Object.assign(s.form,{name:'键盘尺码',code:'KB-SIZE'})},url:'/system/size-data/size',body:{name:'键盘尺码',code:'KB-SIZE'}},
 {name:'尺码组',component:Size,props:{kind:'size-group'},prepare:s=>{s.showDlg=true;Object.assign(s.form,{name:'键盘尺码组',code:'KB-GROUP',sizeIds:['size-1']})},url:'/system/size-data/size-group',body:{name:'键盘尺码组',code:'KB-GROUP',sizeIds:['size-1']}},
 {name:'仓储位置',component:Location,prepare:s=>{s.dialogOpen=true;Object.assign(s.form,{warehouseId:'warehouse',locationName:'键盘库区'})},url:'/system/warehouse-location/import-row',body:{warehouseId:'warehouse',locationName:'键盘库区'}},
 {name:'款式',component:Style,prepare:s=>{s.show=true;Object.assign(s.form,{styleCode:'KB-STYLE',name:'键盘款式',categoryId:'category'})},url:'/rd/style',body:{styleCode:'KB-STYLE',name:'键盘款式',categoryId:'category'}},
 {name:'裁片目录',component:Catalog,props:{kind:'piece'},prepare:s=>{s.dialogOpen=true;s.form.name='键盘裁片'},url:'/rd/style-cut/catalog/piece',body:{name:'键盘裁片'}},
 {name:'流程类别',component:ApprovalCategory,prepare:s=>{s.open=true;s.form.categoryName='键盘流程类别'},url:'/workflow/category',body:{categoryName:'键盘流程类别'}},
 {name:'标签',component:Tag,prepare:s=>{s.visible=true;Object.assign(s.form,{moduleKey:'keyboard_test',moduleName:'键盘测试',tagName:'键盘标签'})},url:'/system/tag',body:{moduleKey:'keyboard_test',moduleName:'键盘测试',tagName:'键盘标签'}},
 {name:'计量单位',component:Unit,prepare:s=>{s.openAdd();Object.assign(s.form,{code:'KB-UNIT',name:'键盘单位'})},url:'/system/unit',body:{code:'KB-UNIT',name:'键盘单位'}},
]
test.each(saveCases)('$name 快捷保存复用原有新增接口及字段',async ({component,props,prepare,url,body})=>{
 const s=await start(component,props||{});prepare(s);await settle();const hint=visibleHint();expect(hint).toBeTruthy()
 const root=hint.closest('form')||hint.parentElement
 const field=[...root.querySelectorAll('input,textarea')].find(x=>!x.disabled&&!x.readOnly&&!['checkbox','radio','file','color','date','hidden'].includes(x.type)&&x.getAttribute('role')!=='combobox')
 expect(field).toBeTruthy();field.focus();key(field,{ctrlKey:true});await settle()
 const calls=shared.calls.filter(c=>c[0]==='post'&&c[1]===url);expect(calls).toHaveLength(1);expect(calls[0][2]).toMatchObject(body)
})
