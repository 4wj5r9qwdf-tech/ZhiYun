/*
 * 文件版本：1.0.0
 * 文件用途：验证品牌列表缩略图、启停开关与编辑弹窗上传入口
 * 功能目的：验证品牌列表缩略图、启停开关与编辑弹窗上传入口。
 * 设计思路：挂载品牌档案弹窗并触发公共上传组件，验证选择、预览和更换入口。
 * 实现方法：挂载品牌档案弹窗并触发公共上传组件，验证选择、预览和更换入口。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/views/BrandManage.vue、Ant Design Vue Upload、Vitest。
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
 * 功能目的：验证品牌列表缩略图、启停开关与编辑弹窗上传入口。
 * 实现方法：挂载品牌档案弹窗并触发公共上传组件，验证选择、预览和更换入口。
 * 依赖：frontend/src/views/BrandManage.vue、Ant Design Vue Upload、Vitest。
 */
import { expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import Modal from 'ant-design-vue/es/modal'
import BrandManage from '../src/views/BrandManage.vue'

const fixtures = vi.hoisted(() => {
  const records = []
  return {
    records,
    request: vi.fn(async (method, url, data) => {
      if (url.endsWith('/code-rule')) return { enabled: true }
      if (method === 'put') {
        records[0].status = data.status
        return null
      }
      return records.map(row => ({ ...row }))
    }),
    get: vi.fn(async () => new Blob(['test'], { type: 'image/png' })),
  }
})
const { records, request } = fixtures
vi.mock('../src/api/index.ts', () => ({ default: { get: fixtures.get } }))
vi.mock('../src/utils/foundation', () => ({
  foundationRequest: fixtures.request,
  foundationError: error => error.message,
  downloadFoundationFile: vi.fn(),
}))
vi.mock('../src/utils/perms', () => ({ can: () => true }))

test('品牌标志只显示标准按钮，选图后预览并切换至更换按钮', async () => {
  const preview = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:test-brand-logo')
  // 挂载真实上传组件；省去相邻列表中与弹窗无关的分页和列表行为。
  const wrapper = mount(BrandManage, {
    attachTo: document.body,
    global: {
      stubs: {
        FoundationTable: { template: '<div><slot name="actions" /></div>' },
        FoundationImport: true,
      },
    },
  })
  try {
    await wrapper.find('button').trigger('click')
    await flushPromises()
    const dialog = document.querySelector('.ant-modal')
    expect(dialog).toBeTruthy()

    const inputs = dialog.querySelectorAll('input[type="file"]')
    expect(inputs).toHaveLength(1)
    const input = inputs[0]
    expect(getComputedStyle(input).display).toBe('none')
    const uploadButton = [...dialog.querySelectorAll('button')].find(button => button.textContent.includes('上传标志'))
    expect(uploadButton).toBeTruthy()
    const picker = vi.spyOn(input, 'click').mockImplementation(() => {})
    uploadButton.click()
    expect(picker).toHaveBeenCalledOnce()

    // 模拟系统文件选择，公共组件禁止自动上传，由品牌表单持有待保存文件。
    const image = new File(['test'], 'brand.png', { type: 'image/png' })
    Object.defineProperty(input, 'files', { value: [image], configurable: true })
    input.dispatchEvent(new Event('change', { bubbles: true }))
    await flushPromises()

    expect(dialog.querySelector('img[alt="品牌标志"]')?.getAttribute('src')).toBe('blob:test-brand-logo')
    expect([...dialog.querySelectorAll('button')].find(button => button.textContent.includes('更换标志'))).toBeTruthy()
    expect(request.mock.calls.every(([method]) => method === 'get')).toBe(true)
  } finally {
    wrapper.unmount()
    preview.mockRestore()
    document.body.innerHTML = ''
  }
})

test('品牌列表显示私有标志缩略图，经确认只提交启停状态', async () => {
  records.push({ id: '17', code: '0001', name: '示例品牌', logoId: '90', status: '0' })
  const preview = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:test-brand-list-logo')
  const confirm = vi.spyOn(Modal, 'confirm').mockReturnValue({ destroy: vi.fn(), update: vi.fn() })
  const wrapper = mount(BrandManage, {
    attachTo: document.body,
    global: {
      stubs: {
        FoundationImport: true,
        FoundationTable: {
          props: ['rows', 'columns'],
          template: `<div v-for="row in rows" :key="row.id">
            <slot v-for="column in columns" :key="column.key" name="cell" :column="column" :row="row" />
            <slot name="action" :row="row" />
          </div>`,
        },
      },
    },
  })
  try {
    await flushPromises()
    expect(fixtures.get).toHaveBeenCalledWith('/order/brands/17/logo', expect.objectContaining({ responseType: 'blob' }))
    expect(wrapper.get('img[alt="示例品牌标志"]').attributes('src')).toBe('blob:test-brand-list-logo')
    expect(wrapper.text()).not.toContain('查看订单')
    expect(wrapper.get('[role="switch"]').attributes('aria-checked')).toBe('true')
    await wrapper.get('[role="switch"]').trigger('click')
    expect(confirm).toHaveBeenCalledOnce()
    expect(confirm.mock.calls[0][0].title).toBe('停用品牌')
    await confirm.mock.calls[0][0].onOk()
    await flushPromises()
    expect(request).toHaveBeenCalledWith('put', '/order/brands/17/status', { status: '1' })
    expect(wrapper.get('[role="switch"]').attributes('aria-checked')).toBe('false')
  } finally {
    wrapper.unmount()
    confirm.mockRestore()
    preview.mockRestore()
    records.length = 0
    document.body.innerHTML = ''
  }
})
