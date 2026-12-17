/*
 * 文件版本：1.0.0
 * 文件用途：验证功能模板的日期和时间查询示例。
 * 功能目的：确保单日、日期范围、单个时刻和时间范围与列表结果一致。
 * 设计思路：挂载实际页面，构造固定边界的虚构记录并检查交集和清空行为。
 * 实现方法：验证整日、整分钟、开放边界、模式切换及示例记录时间回显。
 * 关键约束：只操作前端演示数据，不请求或修改真实业务记录。
 * 依赖与引用：frontend/src/views/SystemTemplate.vue；Docs/功能任务/ZY-ERP-20261209-功能模板日期时间查询.md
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
 * 文件用途：验证功能模板的日期和时间查询示例。
 * 文件版本：1.0.0
 * 功能目的：确保单日、日期范围、单个时刻和时间范围与列表结果一致。
 * 设计思路：挂载实际页面，构造固定边界的虚构记录并检查交集和清空行为。
 * 实现方法：验证整日、整分钟、开放边界、模式切换及示例记录时间回显。
 * 关键约束：只操作前端演示数据，不请求或修改真实业务记录。
 * 依赖与引用：frontend/src/views/SystemTemplate.vue；Docs/功能任务/ZY-ERP-20261209-功能模板日期时间查询.md
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板日期时间查询
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：见任务记录
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'

vi.mock('../src/api/index.ts', () => ({default:{get:vi.fn(async()=>({code:200,data:[]})),post:vi.fn(),put:vi.fn(),delete:vi.fn()}}))
import { perms } from '../src/utils/perms.ts'
import SystemTemplate from '../src/views/SystemTemplate.vue'

let wrapper
const router=createRouter({history:createMemoryHistory(),routes:[{path:'/:pathMatch(.*)*',name:'test',component:{template:'<div />'}}]})
async function settle(){await nextTick();await flushPromises();await nextTick()}
async function start(){wrapper=mount(SystemTemplate,{attachTo:document.body,global:{plugins:[router]}});await settle();return wrapper.vm.$.setupState}
beforeEach(()=>{perms.set=new Set(['*']);perms.loaded=true;localStorage.clear();sessionStorage.clear();HTMLElement.prototype.scrollIntoView=vi.fn()})
afterEach(()=>{wrapper?.unmount();wrapper=undefined;vi.restoreAllMocks();document.body.innerHTML=''})

test('创建日期与修改时间范围取交集，包含结束日期与结束分钟',async()=>{
  const s=await start()
  s.demoRows=s.demoRows.slice(0,3).map((row,index)=>({...row,
    createdAt:['2026-12-01 00:00:00','2026-12-01 23:59:59','2026-12-02 08:00:00'][index],
    updatedAt:['2026-12-02 09:30:00','2026-12-02 09:30:59','2026-12-02 09:31:00'][index],
  }))
  s.fCreatedRange=['2026-12-01','2026-12-01'];s.fUpdatedRange=['2026-12-02 09:30','2026-12-02 09:30'];await settle()
  expect(s.filteredRows.map(row=>row.code)).toEqual(['T1001','T1002'])
  expect(s.summary.count).toBe(2);expect(s.summary.amount).toBe(2037)
  s.fCreatedRange=[null,'2026-12-01'];s.fUpdatedRange=undefined;await settle();expect(s.filteredRows).toHaveLength(2)
  s.fCreatedRange=['2026-12-02',null];await settle();expect(s.filteredRows.map(row=>row.code)).toEqual(['T1003'])
  expect(s.withinDateRange('', ['2026-12-01',null])).toBe(false)
})

test('切换指定日期和时刻会清除隐藏条件，重置清空并恢复全部结果',async()=>{
  const s=await start();s.demoRows=s.demoRows.slice(0,2).map((row,index)=>({...row,createdAt:`2026-12-0${index+1} 12:00:00`,updatedAt:`2026-12-0${index+1} 09:30:59`}))
  s.fCreatedRange=['2026-12-01','2026-12-02'];s.fUpdatedRange=['2026-12-01 09:00',null];await settle()
  s.createdDateMode='day';s.updatedTimeMode='moment';await settle()
  expect(s.fCreatedRange).toBeUndefined();expect(s.fUpdatedRange).toBeUndefined()
  s.fCreatedPoint='2026-12-01';s.fUpdatedPoint='2026-12-01 09:30';s.advancedFiltersOpen=true;await settle()
  expect(s.filteredRows.map(row=>row.code)).toEqual(['T1001']);expect(s.advancedFilterCount).toBe(2)
  // 同一组控件也支持创建时间的精确范围与修改时间的日期范围。
  s.createdDateMode='time-range';s.updatedTimeMode='date-range';await settle()
  s.fCreatedRange=['2026-12-01 11:59','2026-12-01 12:00'];s.fUpdatedRange=['2026-12-01','2026-12-01'];await settle()
  expect(s.filteredRows.map(row=>row.code)).toEqual(['T1001'])
  s.createdDateMode='moment';s.updatedTimeMode='day';await settle()
  s.fCreatedPoint='2026-12-01 12:00';s.fUpdatedPoint='2026-12-01';await settle()
  expect(s.filteredRows.map(row=>row.code)).toEqual(['T1001'])
  s.resetFilters();await settle()
  expect(s.createdDateMode).toBe('date-range');expect(s.updatedTimeMode).toBe('time-range');expect(s.fCreatedPoint).toBeUndefined();expect(s.fUpdatedPoint).toBeUndefined();expect(s.summary.count).toBe(2)
})

test('新增示例设置创建和修改时间，编辑保留创建时间并刷新修改时间',async()=>{
  const s=await start();s.openAdd(false);await settle();s.form.code='DATE-TEST';s.form.name='日期示例';s.form.orgId='d111';await s.saveRow();await settle()
  const row=s.demoRows.find(item=>item.code==='DATE-TEST')
  expect(row.createdAt).toMatch(/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}$/);expect(row.updatedAt).toBe(row.createdAt)
  const created=row.createdAt;row.updatedAt='2000-01-01 00:00:00';s.openEdit(row);await settle();s.form.name='日期示例已修改';await s.saveRow();await settle()
  const edited=s.demoRows.find(item=>item.code==='DATE-TEST');expect(edited.createdAt).toBe(created);expect(edited.updatedAt).not.toBe('2000-01-01 00:00:00')
})

test('旧演示数据没有时间时，未筛选仍可显示，设置时间条件后排除',async()=>{
  const s=await start();s.demoRows=s.demoRows.slice(0,1).map(row=>({...row,createdAt:undefined,updatedAt:undefined}));await settle()
  expect(s.filteredRows).toHaveLength(1)
  s.fCreatedRange=['2026-12-01',null];await settle();expect(s.filteredRows).toHaveLength(0)
  s.fCreatedRange=undefined;s.fUpdatedRange=[null,'2026-12-01 09:30'];await settle();expect(s.filteredRows).toHaveLength(0)
})
