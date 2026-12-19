/*
 * 文件版本：1.0.0
 * 文件用途：规格数量矩阵 DOM 回归
 * 功能目的：验证公共数量矩阵的不可用组合、合计和键盘录入。
 * 设计思路：使用真实输入组件，覆盖输入中途及离开单元格的业务事件。
 * 实现方法：挂载矩阵，验证数量、不可用格、合计与焦点联动
 * 关键约束：测试使用内存数据；不修改实际订单
 * 依赖与引用：frontend/src/components/SpecificationQuantityMatrix.vue
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-17
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审补齐文件头。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
 * 测试范围与记录位置：矩阵有效格、合计和键盘录入；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import { expect, test } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import Matrix from '../src/components/SpecificationQuantityMatrix.vue'

test('无效组合不显示输入框，数量暂存至失焦后提交', async () => {
  const wrapper=mount(Matrix,{attachTo:document.body,props:{
    rows:[{key:'black',label:'黑色'},{key:'white',label:'白色'}],
    columns:[{key:'s',label:'S'},{key:'m',label:'M'}],
    cells:[{key:'bs',row:'black',column:'s'},{key:'bm',row:'black',column:'m'},{key:'ws',row:'white',column:'s'}],
    values:{bs:100},unit:'件',rowTitle:'颜色',columnTitle:'尺码',commitOnBlur:true,
  }})
  try {
    expect(wrapper.findAll('input')).toHaveLength(3)
    expect(wrapper.get('[data-matrix-row="1"][data-matrix-column="1"]').text()).toBe('—')
    const input=wrapper.get('[data-matrix-row="0"][data-matrix-column="0"] input')
    input.element.focus()
    await input.setValue('240')
    expect(wrapper.emitted('change')).toBeUndefined()
    input.element.blur()
    await nextTick()
    expect(wrapper.emitted('change')).toEqual([['bs',240]])
    const next=wrapper.get('[data-matrix-row="0"][data-matrix-column="1"] input')
    input.element.focus()
    await input.trigger('keydown',{key:'Enter'})
    expect(document.activeElement).toBe(next.element)
  } finally { wrapper.unmount() }
})
