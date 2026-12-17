/*
 * 文件版本：1.0.0
 * 文件用途：验证公共表格紧凑列设置复用显隐列表，以及连续编排的业务顺序。
 * 功能目的：避免提取公共复选组件时改变列显隐及高级设置入口。
 * 设计思路：挂载公共表格，操作列设置，切换连续编排与分页模式核对业务序号、勾选和排序。
 * 实现方法：挂载公共表格，操作列设置，切换连续编排与分页模式核对业务序号、勾选和排序。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/components/FoundationTable.vue；frontend/src/components/StandardColumnVisibilityList.vue。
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
 * 文件用途：验证公共表格紧凑列设置复用显隐列表，以及连续编排的业务顺序。
 * 功能目的：避免提取公共复选组件时改变列显隐及高级设置入口。
 * 实现方法：挂载公共表格，操作列设置，切换连续编排与分页模式核对业务序号、勾选和排序。
 * 依赖与引用：frontend/src/components/FoundationTable.vue；frontend/src/components/StandardColumnVisibilityList.vue。
 * AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
 */
import {afterEach,expect,test,vi} from 'vitest'
import {flushPromises,mount} from '@vue/test-utils'
import {nextTick} from 'vue'
import FoundationTable from '../src/components/FoundationTable.vue'

let wrapper
afterEach(()=>{
  wrapper?.unmount()
  vi.restoreAllMocks()
  for(const suffix of ['',':manual-widths',':resized-widths',':action-width',':index-width']) {
    localStorage.removeItem('test-foundation-columns:anon'+suffix)
  }
})
test('紧凑模式沿用公共显隐列表并可展开宽度与顺序设置',async()=>{
  wrapper=mount(FoundationTable,{attachTo:document.body,props:{storageKey:'test-foundation-columns',columns:[{key:'code',title:'编码'},{key:'name',title:'名称'}],rows:[{id:'1',code:'M1',name:'面料'}],compactColumnSettings:true,bodyMaxHeight:300}})
  await nextTick()
  await wrapper.findAll('button').find(button=>button.text().includes('列设置')).trigger('click');await nextTick()
  const label=[...document.querySelectorAll('.column-visibility-item label')].find(element=>element.textContent.includes('名称'))
  expect(label).toBeTruthy();label.querySelector('input').click();await nextTick()
  expect(wrapper.findAll('thead th').map(th=>th.text())).not.toContain('名称')
  const advanced=[...document.querySelectorAll('button')].find(button=>button.textContent.includes('更多设置'))
  expect(advanced).toBeTruthy();advanced.click();await nextTick()
  expect(document.body.textContent).toContain('操作列')
  expect(document.querySelector('[aria-label="编码列宽"]')).toBeTruthy()
  expect(document.querySelector('[aria-label="序号列宽"]')).toBeTruthy()
})

test('连续编排保留传入顺序、业务序号与整表勾选，常规列表仍分页排序',async()=>{
  const rows=Array.from({length:25},(_,i)=>({id:String(i),name:'工序'+(25-i)}))
  wrapper=mount(FoundationTable,{props:{storageKey:'test-foundation-columns',columns:[{key:'name',title:'工序'}],rows,orderedRows:true,selectedKeys:[],customRow:row=>({'data-item':row.id})},slots:{index:({row})=>'业务序号'+row.id}})
  await nextTick()
  expect(wrapper.findAll('tbody [data-item]')).toHaveLength(25)
  expect(wrapper.find('tbody [data-item="24"]').text()).toContain('业务序号24')
  expect(wrapper.find('.ant-pagination').exists()).toBe(false)
  expect(wrapper.find('.ant-table-column-sorter').exists()).toBe(false)
  await wrapper.find('thead input[type=checkbox]').setValue(true)
  expect(wrapper.emitted('update:selectedKeys').at(-1)[0]).toHaveLength(25)
  await wrapper.setProps({orderedRows:false})
  expect(wrapper.find('.ant-pagination').exists()).toBe(true)
  expect(wrapper.find('.ant-table-column-sorter').exists()).toBe(true)
})

test('公共表格拖动与列设置共用宽度，换视口和重新打开时仍保留手调列',async()=>{
  const props={
    storageKey:'test-foundation-columns',
    columns:[{key:'code',title:'编码',width:120},{key:'name',title:'名称',width:180},{key:'remark',title:'备注',width:160}],
    rows:[{id:'1',code:'M1',name:'面料'}],actionWidth:120,
  }
  const settle=async()=>{await nextTick();await flushPromises();await nextTick()}
  wrapper=mount(FoundationTable,{attachTo:document.body,props})
  Object.defineProperty(wrapper.element,'clientWidth',{configurable:true,value:440})
  await settle()
  const state=wrapper.vm.$.setupState
  const nameWidth=()=>state.columns.find(column=>column.key==='name').width
  const initialWidth=nameWidth()
  const header=wrapper.findAll('thead th').find(th=>th.text()==='名称')
  expect(header).toBeTruthy()
  vi.spyOn(header.element,'getBoundingClientRect').mockReturnValue(new DOMRect(450-initialWidth,0,initialWidth,40))
  await header.trigger('mousedown',{clientX:449,button:0})
  const guide=()=>document.querySelector('.column-resize-guide')
  expect(guide().querySelector('.guide-width').textContent).toBe(`${initialWidth} px`)
  expect(guide().style.getPropertyValue('--guide-x')).toBe('450px')
  document.dispatchEvent(new MouseEvent('mousemove',{clientX:449+260-initialWidth}))
  await wrapper.setProps({selectedKeys:[]})
  await settle()
  expect(nameWidth()).toBe(260)
  expect(guide().querySelector('.guide-width').textContent).toBe('260 px')
  expect(guide().style.getPropertyValue('--guide-x')).toBe(`${450+260-initialWidth}px`)
  document.dispatchEvent(new MouseEvent('mouseup'))
  await settle()
  expect(guide()).toBeNull()
  expect(nameWidth()).toBe(260)

  await wrapper.findAll('button').find(button=>button.text().includes('列设置')).trigger('click')
  await settle()
  expect(document.querySelector('[aria-label="名称列宽"]').textContent).toContain('260')
  document.querySelector('[aria-label="增大名称列宽"]').click()
  await settle()
  expect(nameWidth()).toBe(270)
  expect(document.querySelector('[aria-label="名称列宽"]').textContent).toContain('270')

  wrapper.unmount()
  wrapper=mount(FoundationTable,{attachTo:document.body,props:{...props,selectedKeys:[]}})
  Object.defineProperty(wrapper.element,'clientWidth',{configurable:true,value:410})
  await settle()
  expect(wrapper.vm.$.setupState.columns.find(column=>column.key==='name').width).toBe(270)
  wrapper.vm.$.setupState.autoColumns()
  await settle()
  expect(wrapper.vm.$.setupState.columns.find(column=>column.key==='name').width).toBeLessThan(270)
})

test('序号固定居中，支持表头拖动和列设置，重新打开保留宽度',async()=>{
  const props={
    storageKey:'test-foundation-columns',columns:[{key:'name',title:'名称'}],
    rows:[{id:'first',name:'面料'}],actionWidth:120,serverPage:2,serverPageSize:20,serverTotal:21,
  }
  wrapper=mount(FoundationTable,{attachTo:document.body,props})
  Object.defineProperty(wrapper.element,'clientWidth',{configurable:true,value:480})
  await flushPromises()
  const header=wrapper.get('thead th.index-th')
  expect(header.element.style.textAlign).toBe('center')
  expect(header.classes()).toContain('ant-table-cell-fix-left')
  const indexCell=wrapper.get('tbody tr[data-row-key="first"] td')
  expect(indexCell.text()).toBe('21')
  expect(indexCell.element.style.textAlign).toBe('center')
  vi.spyOn(header.element,'getBoundingClientRect').mockReturnValue(new DOMRect(100,0,64,40))
  await header.trigger('mousemove',{clientX:163})
  expect(header.element.style.cursor).toBe('col-resize')
  await header.trigger('mousedown',{clientX:163,button:0})
  document.dispatchEvent(new MouseEvent('mousemove',{clientX:189}))
  await nextTick()
  expect(document.querySelector('.guide-width').textContent).toBe('90 px')
  document.dispatchEvent(new MouseEvent('mouseup'))
  await flushPromises()
  expect(localStorage.getItem('test-foundation-columns:anon:index-width')).toBe('90')
  expect(document.querySelector('.column-resize-guide')).toBeNull()

  await wrapper.findAll('button').find(button=>button.text().includes('列设置')).trigger('click')
  await flushPromises()
  expect(document.querySelector('[aria-label="序号列宽"]').textContent).toContain('90')
  document.querySelector('[aria-label="缩小序号列宽"]').click()
  await flushPromises()
  expect(document.querySelector('[aria-label="序号列宽"]').textContent).toContain('80')
  wrapper.unmount()
  wrapper=mount(FoundationTable,{attachTo:document.body,props})
  Object.defineProperty(wrapper.element,'clientWidth',{configurable:true,value:360})
  await flushPromises()
  expect(wrapper.vm.$.setupState.columns[0]).toMatchObject({key:'index',width:80,fixed:'left',align:'center'})
  wrapper.vm.$.setupState.autoColumns()
  await flushPromises()
  expect(wrapper.vm.$.setupState.columns[0].width).toBe(64)
  expect(localStorage.getItem('test-foundation-columns:anon:index-width')).toBeNull()
})

test('从操作列左侧拖动时，参考线和像素使用实际宽度下限',async()=>{
  wrapper=mount(FoundationTable,{attachTo:document.body,props:{
    storageKey:'test-foundation-columns',columns:[{key:'name',title:'名称'}],
    rows:[{id:'first',name:'面料'}],actionWidth:120,actionMinWidth:80,
  }})
  await nextTick()
  const header=wrapper.findAll('thead th').find(th=>th.text()==='操作')
  vi.spyOn(header.element,'getBoundingClientRect').mockReturnValue(new DOMRect(400,0,120,40))
  await header.trigger('mousedown',{clientX:401,button:0})
  document.dispatchEvent(new MouseEvent('mousemove',{clientX:500}))
  await nextTick()
  const guide=document.querySelector('.column-resize-guide')
  expect(guide.querySelector('.guide-width').textContent).toBe('80 px')
  expect(guide.style.getPropertyValue('--guide-x')).toBe('440px')
  document.dispatchEvent(new MouseEvent('mouseup'))
  await nextTick()
  expect(document.querySelector('.column-resize-guide')).toBeNull()
  expect(localStorage.getItem('test-foundation-columns:anon:action-width')).toBe('80')
})

test('公共表格定位表体内的已保存行，保持高亮后自动结束',async()=>{
  wrapper=mount(FoundationTable,{props:{
    storageKey:'test-foundation-columns',columns:[{key:'name',title:'名称'}],
    rows:[{id:'first',name:'面料'},{id:2,name:'里料'}],serverTotal:3,serverPage:2,serverPageSize:2,bodyMaxHeight:300,
  }})
  await flushPromises()
  const body=wrapper.get('.ant-table-body').element
  const row=wrapper.get('tbody tr[data-row-key="2"]').element
  vi.spyOn(body,'getBoundingClientRect').mockReturnValue(new DOMRect(0,100,500,200))
  vi.spyOn(row,'getBoundingClientRect').mockReturnValue(new DOMRect(0,310,500,40))
  Object.defineProperty(body,'clientHeight',{configurable:true,value:200})
  body.scrollLeft=48
  vi.useFakeTimers()
  try {
    const highlighted=()=>wrapper.findAll('tbody .zy-saved-row').map(row=>row.attributes('data-row-key'))
    await wrapper.vm.highlightSavedRow('2')
    await nextTick()
    expect(highlighted()).toEqual(['2'])
    expect(body.scrollTop).toBe(50)
    expect(body.scrollLeft).toBe(48)
    await vi.advanceTimersByTimeAsync(1000)
    expect(highlighted()).toEqual(['2'])
    await vi.advanceTimersByTimeAsync(400)
    await nextTick()
    expect(highlighted()).toEqual([])
    await wrapper.vm.highlightSavedRow('another-page')
    await nextTick()
    expect(highlighted()).toEqual([])
    expect(wrapper.emitted('page-change')).toBeUndefined()
  } finally {
    vi.useRealTimers()
  }
})

test('已有的列宽、顺序和显隐能保留，操作列使用调用方下限',async()=>{
  const key='test-foundation-columns:anon'
  localStorage.setItem(key,JSON.stringify([
    {key:'name',visible:true,width:250},{key:'code',visible:true,width:100},{key:'remark',visible:false,width:124},
  ]))
  localStorage.setItem(key+':manual-widths','1')
  localStorage.setItem(key+':action-width','84')
  wrapper=mount(FoundationTable,{props:{
    storageKey:'test-foundation-columns',columns:[{key:'code',title:'编码'},{key:'name',title:'名称'},{key:'remark',title:'备注'}],
    rows:[],actionWidth:120,actionMinWidth:80,
  }})
  Object.defineProperty(wrapper.element,'clientWidth',{configurable:true,value:340})
  await flushPromises()
  const state=wrapper.vm.$.setupState
  expect(state.columns.map(column=>column.key)).toEqual(['index','name','code','action'])
  expect(state.columns.find(column=>column.key==='name').width).toBe(250)
  expect(state.columns.find(column=>column.key==='action').width).toBe(84)
  state.adjustActionWidth(-10)
  await flushPromises()
  expect(state.columns.find(column=>column.key==='action').width).toBe(80)
  state.autoColumns()
  await flushPromises()
  expect(state.columns.map(column=>column.key)).toEqual(['index','name','code','action'])
  expect(JSON.parse(localStorage.getItem(key))).toEqual([
    {key:'name',visible:true},{key:'code',visible:true},{key:'remark',visible:false},
  ])
})
