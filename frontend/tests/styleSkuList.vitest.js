/*
 * 文件版本：1.0.0
 * 文件用途：款式规格和 SKU 编辑器 DOM 回归
 * 功能目的：保护规格启停、已有编码和发号入口的边界
 * 设计思路：模拟款式规格与 SKU 服务，用实际组件触发控件
 * 实现方法：检查商品规格表显示、草稿状态和调用参数
 * 关键约束：测试中不请求实库，也不占用真实编码号段
 * 依赖与引用：frontend/src/components/StyleSkuEditor.vue；frontend/src/utils/foundation.ts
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
 * 测试范围与记录位置：SKU 规格矩阵的启停与编码；Docs/功能任务/ZY-ERP-20261108-款式档案.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import { expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import StyleSkuEditor from '../src/components/StyleSkuEditor.vue'
import { foundationRequest } from '../src/utils/foundation'

vi.mock('../src/utils/foundation', () => ({
  foundationRequest: vi.fn(async () => [
    { id: '1', code: '000001', status: '0', specKey: 'single:1:2', colorName: '黑色', sizeName: 'M', eligible: true },
    { specKey: 'single:1:3', colorName: '黑色', sizeName: 'L', eligible: true },
  ]),
  foundationError: error => error.message,
}))

test('单款只启停规格草稿，原 SKU 编码继续展示', async () => {
  const wrapper = mount(StyleSkuEditor, { attachTo: document.body, props: {
    styleId: '10', isSet: false, readonly: false, dirty: false,
    colors: [{ value: '1', label: '黑色' }], sizes: [{ value: '2', label: 'M' }, { value: '3', label: 'L' }], excludedPairs: [],
  } })
  const input = () => wrapper.get('input[aria-label="黑色 M SKU 编码"]')
  const row = () => wrapper.get('tr[data-row-key="single:1:2"]')
  const toggle = () => row().get('button[aria-label="黑色 M 规格启停"]')
  try {
    await flushPromises()
    expect(wrapper.findAll('thead th').map(column => column.text()).filter(Boolean)).toEqual(['颜色', '尺码', 'SKU 编码', '规格状态'])
    expect(input().element.value).toBe('000001')
    expect(wrapper.findAll('[role="switch"]')).toHaveLength(2)
    expect(toggle().attributes('aria-checked')).toBe('true')
    await toggle().trigger('click')
    expect(wrapper.emitted('togglePair')[0]).toEqual(['1', '2', false])
    await wrapper.setProps({ excludedPairs: [{ colorId: '1', sizeId: '2' }], dirty: true })
    expect(toggle().attributes('aria-checked')).toBe('false')
    expect(input().element.value).toBe('000001')
    await toggle().trigger('click')
    expect(wrapper.emitted('togglePair')[1]).toEqual(['1', '2', true])
    await wrapper.setProps({ excludedPairs: [], dirty: false })
    expect(row().get('[role="switch"]').attributes('aria-checked')).toBe('true')
    expect(foundationRequest).toHaveBeenLastCalledWith('get', '/rd/style/10/skus')
  } finally {
    wrapper.unmount()
  }
})

test('没有发码的停用套装规格仍可在明细中启用', async () => {
  vi.mocked(foundationRequest).mockResolvedValueOnce([])
  const wrapper = mount(StyleSkuEditor, { props: {
    styleId: '10', isSet: true, readonly: false,
    setSpecs: [{ id: '71', colorName: '藏蓝', sizeName: 'M', disabled: true }],
  } })
  try {
    await flushPromises()
    const toggle = wrapper.get('button[aria-label="藏蓝 M 规格启停"]')
    expect(toggle.attributes('aria-checked')).toBe('false')
    await toggle.trigger('click')
    expect(wrapper.emitted('toggleSetSpec')).toEqual([['71', true]])
    expect(foundationRequest).toHaveBeenLastCalledWith('get', '/rd/style/10/skus')
  } finally {
    wrapper.unmount()
  }
})

test.each([
  ['单款', false, 'single:1:2'],
  ['套装', true, 'set:71'],
])('%s 录入和改码提交当前编码，失败后保留输入，曾用编码能搜索', async (_, isSet, specKey) => {
  const original = { specKey, colorName: '黑色', sizeName: 'M', eligible: true }
  const created = { ...original, id: '4', code: 'QA-M', status: '0', previousCodes: [] }
  vi.mocked(foundationRequest)
    .mockResolvedValueOnce([original])
    .mockResolvedValueOnce([created])
    .mockRejectedValueOnce(new Error('该 SKU 编码已被其他规格使用或保留'))
    .mockResolvedValueOnce([{ ...created, code: '000123', previousCodes: ['QA-M'] }])
  const wrapper = mount(StyleSkuEditor, { attachTo: document.body, props: {
    styleId: '10', isSet, readonly: false,
    colors: [{ value: '1', label: '黑色' }], sizes: [{ value: '2', label: 'M' }],
    setSpecs: isSet ? [{ id: '71', colorName: '黑色', sizeName: 'M' }] : undefined,
  } })
  const input = () => wrapper.get('input[aria-label="黑色 M SKU 编码"]')
  const changeCode = async (code, confirm = 'blur') => {
    await input().setValue(code)
    await input().trigger(confirm)
    await flushPromises()
  }
  try {
    await flushPromises()
    await changeCode('QA-M', 'keydown.enter')
    expect(foundationRequest).toHaveBeenLastCalledWith('put', '/rd/style/10/skus/code', { specKey, code: 'QA-M', currentCode: null })
    expect(input().element.value).toBe('QA-M')

    await changeCode('TAKEN')
    expect(wrapper.get('[role="alert"]').text()).toContain('已被其他规格使用')
    expect(input().element.value).toBe('TAKEN')
    await changeCode('000123')
    expect(foundationRequest).toHaveBeenLastCalledWith('put', '/rd/style/10/skus/code', { specKey, code: '000123', currentCode: 'QA-M' })
    await wrapper.get('input[placeholder="搜索 SKU、颜色或尺码"]').setValue('qa-m')
    expect(input().element.value).toBe('000123')
  } finally {
    wrapper.unmount()
  }
})
