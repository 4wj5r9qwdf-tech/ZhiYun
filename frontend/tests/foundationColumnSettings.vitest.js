/*
 * 文件用途：验证公共表格紧凑列设置复用显隐列表，以及连续编排的业务顺序。
 * 功能目的：避免提取公共复选组件时改变列显隐及高级设置入口。
 * 实现方法：挂载公共表格，操作列设置，切换连续编排与分页模式核对业务序号、勾选和排序。
 * 依赖与引用：FoundationTable.vue；StandardColumnVisibilityList.vue。
 * AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
 */
import {afterEach,expect,test} from 'vitest'
import {mount} from '@vue/test-utils'
import {nextTick} from 'vue'
import FoundationTable from '../src/components/FoundationTable.vue'

let wrapper
afterEach(()=>{wrapper?.unmount();localStorage.removeItem('test-foundation-columns:anon')})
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
