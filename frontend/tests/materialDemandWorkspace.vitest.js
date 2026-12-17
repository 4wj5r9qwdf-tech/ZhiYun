/*
 * 文件版本：1.0.0
 * 文件用途：验证物料需求工作区的 PO 汇总与分配交互。
 * 功能目的：防止筛选误改整单口径、PO 合计不一致或不同来源被覆盖。
 * 设计思路：虚构两个 PO、三个来源行，挂载实际组件并检查分配事件。
 * 实现方法：虚构两个 PO、三个来源行，挂载实际组件并检查分配事件。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/components/MaterialDemandWorkspace.vue；frontend/src/utils/materialDemandAllocation.ts。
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
 * 文件用途：验证物料需求工作区的 PO 汇总与分配交互。
 * 功能目的：防止筛选误改整单口径、PO 合计不一致或不同来源被覆盖。
 * 实现方法：虚构两个 PO、三个来源行，挂载实际组件并检查分配事件。
 * 依赖与引用：frontend/src/components/MaterialDemandWorkspace.vue；frontend/src/utils/materialDemandAllocation.ts。
 * 初始开发人员、责任人：待确认；AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
 */
import {afterEach,expect,test,vi} from 'vitest'
import {mount} from '@vue/test-utils'
import {nextTick} from 'vue'
import message from 'ant-design-vue/es/message'
import MaterialDemandWorkspace from '../src/components/MaterialDemandWorkspace.vue'
let wrapper
const line=(id,po,quantity)=>({itemId:id,poNumber:po,originalQuantity:quantity,plannedQuantity:quantity,unitPlaces:0,inventoryUnitName:'米'})
afterEach(()=>{wrapper?.unmount();vi.restoreAllMocks()})
test('按物料汇总并在筛选 PO 时保留整单数量，目标与分配不一致不得应用',async()=>{
  const items=[line('a','PO1','60'),line('b','PO1','40'),line('c','PO2','50')]
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items,summary:[{key:'fabric',materialCode:'TEST',materialName:'面布',inventoryUnitName:'米',sources:items}]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const state=wrapper.vm.$.setupState
  expect(state.allGroups[0].originalQuantity).toBe('150')
  expect(state.allGroups[0].pos.map(po=>po.planned)).toEqual(['100','50'])
  state.po='PO1';await nextTick()
  expect(state.groups[0].plannedQuantity).toBe('150')
  state.openAllocation(state.groups[0]);state.drafts.PO1='120';await nextTick()
  const warn=vi.spyOn(message,'error').mockImplementation(()=>{})
  state.applyAllocation()
  expect(warn).toHaveBeenCalled();expect(wrapper.emitted('change')).toBeUndefined()
  state.target='165';state.drafts.PO1='100';state.distributeTarget();state.applyAllocation();await nextTick()
  const updates=wrapper.emitted('change')[0][0]
  expect([...updates]).toEqual([['a','66'],['b','44'],['c','55']])
})
test('单个 PO 按基础量设置加备，只改变该 PO 并记录调整原因',async()=>{
  const items=[line('a','PO1','60'),line('b','PO1','40'),line('c','PO2','50')]
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items,summary:[{key:'fabric',materialCode:'TEST',materialName:'面布',inventoryUnitName:'米',sources:items}]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const state=wrapper.vm.$.setupState
  state.openAllocation(state.allGroups[0]);state.openPoPreparation('PO1')
  state.poPreparationValue='10';state.applyPoPreparation(state.current.pos[0]);await nextTick()
  expect(state.drafts.PO1).toBe('110');expect(state.drafts.PO2).toBe('50');expect(state.target).toBe('160')
  state.applyAllocation();await nextTick()
  const [updates,reason]=wrapper.emitted('change')[0]
  expect([...updates]).toEqual([['a','66'],['b','44'],['c','50']])
  expect(reason).toContain('PO1 按基础用量加备 10%')
})

test('加备、采购取整和后续手工调整分开显示，旧单不猜测来源',async()=>{
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[],summary:[]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const state=wrapper.vm.$.setupState
  const current={originalQuantity:'492',plannedQuantity:'600',backupSetting:{baseQuantity:'492',preparationQuantity:'14.76',roundingIncrement:'93.24',resultQuantity:'600',rounded:true}}
  expect(state.breakdown(current)).toEqual({preparation:'14.76',rounding:'93.24',other:'0'})
  expect(state.breakdown({...current,plannedQuantity:'610'})).toEqual({preparation:'14.76',rounding:'93.24',other:'10'})
  const legacy={originalQuantity:'492',plannedQuantity:'600',backupSetting:{rounded:true,resultQuantity:'600'},backupRounding:{increment:'93.24'}}
  expect(state.breakdown(legacy)).toEqual({preparation:'14.76',rounding:'93.24',other:'0'})
  expect(state.breakdown({...legacy,plannedQuantity:'610',backupRounding:undefined})).toEqual({preparation:null,rounding:null,other:'118',unclassified:true})
  const ratio={originalQuantity:'492',plannedQuantity:'600',backupSetting:{baseQuantity:'492',preparationQuantity:'14.76',roundingIncrement:'0',resultQuantity:'506.76'}}
  expect(state.breakdown(ratio)).toEqual({preparation:'14.76',rounding:'0',other:'93.24'})
})

test('采购单位填写 5 卷表示总需用 500 米，并清晰显示比基础增加 8 米',async()=>{
  const item={...line('a','PO1','492'),unitPlaces:3}
  const group={key:'fabric',materialCode:'MAT',inventoryUnitName:'米',sources:[item],roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'100',unitPlaces:'0'}]}
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[item],summary:[group]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const state=wrapper.vm.$.setupState
  const input=wrapper.find('input[aria-label="MAT 采购单位计划总量"]')
  await input.trigger('focus');await input.setValue('5');await input.trigger('blur');await nextTick()
  expect([...wrapper.emitted('change')[0][0]]).toEqual([['a','500']])
  expect(state.totalPreparation({plannedQuantity:'500',originalQuantity:'492',inventoryUnitName:'米',unitPlaces:3})).toBe('8 米')
  expect(state.breakdown({...state.groups[0],plannedQuantity:'500'})).toEqual({preparation:'0',rounding:'0',other:'8'})
})

test('加备量显示计划与基础的差额，取整增量仅显示仍适用的记录',async()=>{
  const item={...line('a','PO1','2470'),inventoryUnitName:'个'}
  const group={key:'material',materialCode:'MAT',inventoryUnitName:'个',sources:[item],roundingUnits:[{unitId:'1',unitName:'盒',inventoryFactor:'20',unitPlaces:'0'}]}
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[item],summary:[group]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const state=wrapper.vm.$.setupState
  const input=wrapper.find('input[aria-label="MAT 采购单位计划总量"]')
  await input.trigger('focus');await input.setValue('124');await input.trigger('blur');await nextTick()
  expect([...wrapper.emitted('change')[0][0]]).toEqual([['a','2480']])
  expect(state.totalPreparation({...state.groups[0],plannedQuantity:'2480'})).toBe('10 个')
  expect(state.totalPreparation({...state.groups[0],plannedQuantity:'2460'})).toBe('减少 10 个')
  const rounded={...state.groups[0],plannedQuantity:'2480',backupSetting:{rounded:true,baseQuantity:'2470',preparationQuantity:'0',roundingIncrement:'10',resultQuantity:'2480'}}
  expect(state.currentRoundingIncrement(rounded)).toBe('10 个')
  expect(state.roundingExplanation(rounded)).toContain('取整增加 10 个')
  expect(state.currentRoundingIncrement({...rounded,plannedQuantity:'2500'})).toBe('—')
  expect(state.roundingExplanation({...rounded,plannedQuantity:'2500'})).toContain('不推测')
  const headings=wrapper.findAll('thead th').map(th=>th.text())
  expect(headings).toContain('加备量');expect(headings).not.toContain('其中取整增加');expect(headings).not.toContain('其他调整')
})

test('旧显隐偏好中已移除的取整列自动忽略，其余偏好保留',()=>{
  const originalUser=localStorage.getItem('userId'),key='material_demand_workspace_columns_v1:old-column-test'
  localStorage.setItem('userId','old-column-test');localStorage.setItem(key,JSON.stringify(['rounding','materialCategory']))
  try{
    const item=line('a','PO1','100')
    wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[item],summary:[{key:'g',sources:[item]}]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
    expect(wrapper.vm.$.setupState.hiddenColumns).toEqual(['materialCategory'])
    expect(wrapper.findAll('thead th').map(th=>th.text())).not.toContain('其中取整增加')
  }finally{localStorage.removeItem(key);localStorage.removeItem(key+':layout');if(originalUser===null)localStorage.removeItem('userId');else localStorage.setItem('userId',originalUser)}
})

test('一次点击 PO 查看明细即展示所有 PO 色码来源',async()=>{
  const items=[{...line('a','PO1','60'),sourceStyleCode:'T1',colorName:'灰色',sizeName:'M'},
    {...line('b','PO2','50'),sourceStyleCode:'T1',colorName:'黑色',sizeName:'L'}]
  wrapper=mount(MaterialDemandWorkspace,{attachTo:document.body,props:{document:{items,summary:[{key:'fabric',materialCode:'TEST',materialName:'面布',inventoryUnitName:'米',sources:items}]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  expect(wrapper.findAll('thead th').map(th=>th.text())).not.toContain('PO 分配')
  await wrapper.findAll('button').find(button=>button.text()==='PO 明细').trigger('click');await nextTick()
  expect(document.body.textContent).toContain('订单色码来源')
  expect(document.body.textContent).toContain('PO1');expect(document.body.textContent).toContain('PO2')
  expect(document.body.textContent).toContain('灰色 / M');expect(document.body.textContent).toContain('黑色 / L')
  wrapper.vm.$.setupState.detailPo='PO2';await nextTick()
  expect(document.querySelector('.allocation-details').textContent).toContain('黑色 / L')
  expect(document.querySelector('.allocation-details').textContent).not.toContain('灰色 / M')
  expect(wrapper.find('.ant-table-row-expand-icon').exists()).toBe(false)
})

test('采购单位按选择展示换算，手工填写的是准备总量',async()=>{
  const items=[line('a','PO1','100')]
  const group={key:'fabric',materialCode:'TEST',materialName:'面布',materialSpec:'60英寸',materialColorName:'灰色',inventoryUnitName:'米',sources:items,
    roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'100'},{unitId:'2',unitName:'包',inventoryFactor:'10'}],
    purchaseUnits:[{unitId:'1',unitName:'卷',mode:'FIXED'},{unitId:'3',unitName:'匹',mode:'VARIABLE'}]}
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items,summary:[group]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  expect(wrapper.text()).toContain('规格');expect(wrapper.text()).toContain('颜色')
  expect(wrapper.text()).toContain('60英寸');expect(wrapper.text()).toContain('灰色')
  expect(wrapper.text()).toContain('匹：无共同固定换算')
  const state=wrapper.vm.$.setupState
  expect(state.purchaseUnitId(state.groups[0])).toBeUndefined()
  expect(wrapper.find('input[aria-label="TEST · 面布 采购单位计划总量"]').element.disabled).toBe(true)
  expect(wrapper.emitted('change')).toBeUndefined()
  state.selectedPurchase.fabric='1';await nextTick()
  const input=wrapper.find('input[aria-label="TEST · 面布 采购单位计划总量"]')
  expect(input.element.disabled).toBe(false)
  expect(wrapper.text()).toContain('1 卷 = 100 米')
  expect(input.element.value).toBe('1')
  await input.trigger('focus');await input.setValue('2');await input.trigger('blur');await nextTick()
  const [changes,reason]=wrapper.emitted('change')[0]
  expect([...changes]).toEqual([['a','200']]);expect(reason).toContain('计划准备 2 卷')
  expect(wrapper.emitted('manualUnit')[0]).toEqual(['fabric','1'])
  expect(wrapper.emitted('manualPending').at(-1)).toEqual([false])
  wrapper.unmount()
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items,summary:[group]},editable:true,busy:false,canConfigure:true,fullPrecision:false,manualUnits:{fabric:'2'}}})
  expect(wrapper.vm.$.setupState.purchaseUnitId(wrapper.vm.$.setupState.groups[0])).toBe('2')
  await wrapper.setProps({manualUnits:{fabric:'999'}})
  expect(wrapper.vm.$.setupState.purchaseUnitId(wrapper.vm.$.setupState.groups[0])).toBeUndefined()
})

test('库存与采购总量均可填写，没有固定换算时只允许填写库存单位',async()=>{
  const first=line('a','PO1','100'),second=line('b','PO1','100')
  const groups=[{key:'roll',materialCode:'M1',inventoryUnitName:'米',sources:[first],roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'100'}]},
    {key:'no-fixed',materialCode:'M2',inventoryUnitName:'个',sources:[second],roundingUnits:[],purchaseUnits:[{unitId:'2',unitName:'箱',mode:'VARIABLE'}]}]
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[first,second],summary:groups},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const state=wrapper.vm.$.setupState
  expect(state.purchaseUnitId(state.groups[0])).toBe('1')
  expect(wrapper.find('input[aria-label="M2 采购单位计划总量"]').element.disabled).toBe(true)
  const purchase=wrapper.find('input[aria-label="M1 采购单位计划总量"]')
  await purchase.trigger('focus');await purchase.setValue('2');await purchase.trigger('keydown',{key:'Enter',code:'Enter',keyCode:13});await nextTick()
  expect([...wrapper.emitted('change')[0][0]]).toEqual([['a','200']])
  const inventory=wrapper.find('input[aria-label="M1 库存单位计划总量"]')
  await inventory.trigger('focus');await inventory.setValue('5');await inventory.trigger('blur');await nextTick()
  expect([...wrapper.emitted('change')[1][0]]).toEqual([['a','5']])
})

test('回车按库存、采购和下一行顺序跳转并全选，跳过禁用项和输入法组字',async()=>{
  vi.spyOn(HTMLElement.prototype,'getClientRects').mockReturnValue([{width:100,height:20}])
  const a=line('a','PO1','100'),b=line('b','PO1','20'),c=line('c','PO1','30')
  const groups=[{key:'a',materialCode:'A',inventoryUnitName:'米',sources:[a],roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'10'}]},
    {key:'b',materialCode:'B',inventoryUnitName:'米',sources:[b],roundingUnits:[]},
    {key:'c',materialCode:'C',inventoryUnitName:'米',sources:[c],roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'10'}]}]
  wrapper=mount(MaterialDemandWorkspace,{attachTo:document.body,props:{document:{items:[a,b,c],summary:groups},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const input=(code,mode)=>wrapper.find(`input[aria-label="${code} ${mode}单位计划总量"]`)
  const first=input('A','库存'),purchase=input('A','采购'),next=input('B','库存'),third=input('C','库存')
  first.element.focus();await first.trigger('keydown',{key:'Enter',keyCode:13,isComposing:true});await nextTick()
  expect(document.activeElement).toBe(first.element)
  await first.trigger('keydown',{key:'Enter',keyCode:13});await nextTick();await nextTick()
  expect(document.activeElement).toBe(purchase.element);expect(purchase.element.selectionStart).toBe(0);expect(purchase.element.selectionEnd).toBe(purchase.element.value.length)
  await purchase.trigger('keydown',{key:'Enter',keyCode:13});await nextTick();await nextTick()
  expect(document.activeElement).toBe(next.element);expect(next.element.selectionEnd).toBe(next.element.value.length)
  await next.trigger('keydown',{key:'Enter',keyCode:13});await nextTick();await nextTick()
  expect(document.activeElement).toBe(third.element);expect(third.element.selectionEnd).toBe(third.element.value.length)
  expect(wrapper.emitted('change')).toBeUndefined()
})

test('非法、空值不覆盖数量，保留错误并阻止保存；近似值未编辑不会回写',async()=>{
  const item={...line('a','PO1','1'),unitPlaces:2}
  const group={key:'g',materialCode:'M',inventoryUnitName:'米',sources:[item],roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'3',unitPlaces:2}]}
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[item],summary:[group]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const purchase=wrapper.find('input[aria-label="M 采购单位计划总量"]')
  expect(purchase.element.value).toBe('0.33333333');expect(wrapper.text()).toContain('约')
  await purchase.trigger('focus');await purchase.trigger('blur')
  expect(wrapper.emitted('change')).toBeUndefined()
  let inventory=wrapper.find('input[aria-label="M 库存单位计划总量"]')
  await inventory.trigger('focus');await inventory.setValue('');await inventory.trigger('blur')
  expect(wrapper.text()).toContain('请填写有效的非负数量')
  expect(wrapper.emitted('manualPending').at(-1)).toEqual([true]);expect(wrapper.emitted('change')).toBeUndefined()
  inventory=wrapper.find('input[aria-label="M 库存单位计划总量"]')
  await inventory.trigger('focus');await inventory.setValue('1.234');await inventory.trigger('blur')
  expect(wrapper.text()).toContain('最多允许 2 位小数')
  inventory=wrapper.find('input[aria-label="M 库存单位计划总量"]')
  await inventory.trigger('focus');await inventory.trigger('keydown',{key:'Escape'});await nextTick()
  expect(wrapper.emitted('manualPending').at(-1)).toEqual([false])
  expect(wrapper.find('input[aria-label="M 库存单位计划总量"]').element.value).toBe('1')
})

test('物料编码、名称、分类分列并兼容名称中重复编码的历史快照',async()=>{
  const items=[line('a','PO1','100')]
  const group={key:'fabric',materialCode:'MAT001',materialName:'MAT001 · 面布',categoryName:'物料 / 面料',inventoryUnitName:'米',sources:items}
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items,summary:[group]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const headings=wrapper.findAll('thead th').map(th=>th.text())
  expect(headings).toContain('物料编码');expect(headings).toContain('物料名称');expect(headings).toContain('物料分类')
  const cells=wrapper.findAll('tbody tr.ant-table-row')[0].findAll('td')
  expect(cells[1].text()).toBe('MAT001');expect(cells[2].text()).toBe('面布');expect(cells[3].text()).toBe('物料 / 面料')
  const state=wrapper.vm.$.setupState
  expect(state.materialName({materialCode:'MAT001',materialName:'MAT001X 面布'})).toBe('MAT001X 面布')
})

test('单位及换算合并一列，基础用量和计划数量按库存、采购上下展示',async()=>{
  const item=line('a','PO1','150')
  const group={key:'fabric',materialCode:'MAT001',materialName:'面布',categoryName:'面料',materialColorName:'灰色',materialSpec:'60英寸',inventoryUnitName:'米',sources:[item],roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'100'},{unitId:'2',unitName:'匹',inventoryFactor:'50'}]}
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[item],summary:[group]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
  const headings=wrapper.findAll('thead th').map(th=>th.text()).filter(Boolean)
  expect(headings.slice(0,8)).toEqual(['物料编码','物料名称','物料分类','颜色','规格','单位与换算','供料方式','基础用量'])
  const state=wrapper.vm.$.setupState
  const cell=key=>wrapper.find('tbody tr.ant-table-row').findAll('td')[headings.indexOf(key)+1].text()
  expect(cell('单位与换算')).toContain('库存单位米')
  expect(cell('基础用量')).toContain('库存单位150 米')
  expect(cell('基础用量')).toContain('采购单位—')
  state.selectPurchaseUnit('fabric','1');await nextTick()
  expect(cell('单位与换算')).toContain('1 卷 = 100 米')
  expect(cell('基础用量')).toContain('采购单位1.5 卷')
  state.selectPurchaseUnit('fabric','2');await nextTick()
  expect(cell('单位与换算')).toContain('1 匹 = 50 米')
  expect(cell('基础用量')).toContain('采购单位3 匹')
  const inputs=wrapper.find('.manual-total').findAll('input')
  expect(inputs[0].attributes('aria-label')).toContain('库存单位计划总量')
  expect(inputs[1].attributes('aria-label')).toContain('采购单位计划总量')
  expect(wrapper.find('.plan-summary').exists()).toBe(false)
})

test('只读单据仍以库存、采购两行显示计划数量',()=>{
  const item=line('a','PO1','150')
  const group={key:'fabric',materialCode:'MAT',inventoryUnitName:'米',sources:[item],roundingUnits:[{unitId:'1',unitName:'卷',inventoryFactor:'100'}]}
  wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[item],summary:[group]},editable:false,busy:false,canConfigure:false,fullPrecision:false}})
  const headings=wrapper.findAll('thead th').map(th=>th.text()).filter(Boolean)
  const cells=wrapper.find('tbody tr.ant-table-row').findAll('td')
  const planned=cells[headings.indexOf('计划准备总量')].text()
  expect(planned).toContain('库存单位150 米');expect(planned).toContain('采购单位1.5 卷')
  expect(wrapper.find('.plan-summary').exists()).toBe(false)
})

test('列设置可勾选、按账号恢复，隐藏不改变数量且无效输入不能被隐藏',async()=>{
  const originalUser=localStorage.getItem('userId')
  const keyA='material_demand_workspace_columns_v1:column-test-a',keyB='material_demand_workspace_columns_v1:column-test-b'
  localStorage.removeItem(keyA);localStorage.removeItem(keyB);localStorage.removeItem(keyA+':layout');localStorage.removeItem(keyB+':layout');localStorage.setItem('userId','column-test-a')
  try{
    const item=line('a','PO1','100')
    const props={document:{items:[item],summary:[{key:'g',materialCode:'MAT',inventoryUnitName:'米',sources:[item]}]},editable:true,busy:false,canConfigure:true,fullPrecision:false}
    wrapper=mount(MaterialDemandWorkspace,{attachTo:document.body,props})
    const state=wrapper.vm.$.setupState
    await wrapper.findAll('button').find(button=>button.text().includes('列设置')).trigger('click');await nextTick()
    const label=[...document.querySelectorAll('.column-visibility-item label')].find(element=>element.textContent.includes('物料分类'))
    expect(label).toBeTruthy();label.querySelector('input').click();await nextTick()
    expect(wrapper.findAll('thead th').map(th=>th.text())).not.toContain('物料分类')
    expect(JSON.parse(localStorage.getItem(keyA))).toEqual(['materialCategory'])
    expect(state.allGroups[0].plannedQuantity).toBe('100')
    const advanced=[...document.querySelectorAll('button')].find(button=>button.textContent.includes('更多设置'))
    expect(advanced).toBeTruthy();advanced.click();await nextTick()
    const widen=document.querySelector('[aria-label="增大物料编码列宽"]')
    expect(widen).toBeTruthy();widen.click();await nextTick()
    expect(JSON.parse(localStorage.getItem(keyA+':layout')).widths.materialCode).toBeGreaterThan(100)
    const move=document.querySelector('[aria-label="将物料名称上移"]');move.click();await nextTick()
    expect(state.columnOrder.slice(0,2)).toEqual(['materialName','materialCode'])
    state.autoColumns();await nextTick()
    expect(state.columnOrder.slice(0,2)).toEqual(['materialName','materialCode']);expect(state.hiddenColumns).toContain('materialCategory')
    expect(state.preferredWidths).toEqual({})
    state.beginManualTotal(state.groups[0],'fixed');state.editManualTotal(state.groups[0],'fixed','')
    vi.spyOn(message,'warning').mockImplementation(()=>{})
    state.setColumnVisible('planned',false)
    expect(state.hiddenColumns).not.toContain('planned')
    state.cancelManualTotal('g')
    wrapper.unmount();localStorage.setItem('userId','column-test-b')
    wrapper=mount(MaterialDemandWorkspace,{props})
    expect(wrapper.findAll('thead th').map(th=>th.text())).toContain('物料分类')
    wrapper.unmount();localStorage.setItem('userId','column-test-a')
    wrapper=mount(MaterialDemandWorkspace,{props})
    expect(wrapper.findAll('thead th').map(th=>th.text())).not.toContain('物料分类')
    wrapper.vm.$.setupState.resetColumns();await nextTick()
    expect(wrapper.findAll('thead th').map(th=>th.text())).toContain('物料分类')
    expect(wrapper.vm.$.setupState.columnOrder.slice(0,2)).toEqual(['materialCode','materialName'])
  }finally{
    localStorage.removeItem(keyA);localStorage.removeItem(keyB);localStorage.removeItem(keyA+':layout');localStorage.removeItem(keyB+':layout')
    if(originalUser===null)localStorage.removeItem('userId');else localStorage.setItem('userId',originalUser)
  }
})

test('表头可拖动调整列顺序，操作列保持固定位置',async()=>{
  const originalUser=localStorage.getItem('userId'),key='material_demand_workspace_columns_v1:drag-test'
  localStorage.setItem('userId','drag-test');localStorage.removeItem(key);localStorage.removeItem(key+':layout')
  try{
    const item=line('a','PO1','100')
    wrapper=mount(MaterialDemandWorkspace,{props:{document:{items:[item],summary:[{key:'g',sources:[item]}]},editable:true,busy:false,canConfigure:true,fullPrecision:false}})
    const header=title=>wrapper.findAll('thead th').find(th=>th.text()===title)
    await header('物料编码').trigger('dragstart');await header('物料名称').trigger('drop');await nextTick()
    expect(wrapper.vm.$.setupState.columnOrder.slice(0,2)).toEqual(['materialName','materialCode'])
    expect(JSON.parse(localStorage.getItem(key+':layout')).order.slice(0,2)).toEqual(['materialName','materialCode'])
    wrapper.vm.$.setupState.moveColumn(0,wrapper.vm.$.setupState.columnOrder.length-1)
    expect(wrapper.vm.$.setupState.columnOrder.at(-1)).toBe('action')
  }finally{localStorage.removeItem(key);localStorage.removeItem(key+':layout');if(originalUser===null)localStorage.removeItem('userId');else localStorage.setItem('userId',originalUser)}
})
