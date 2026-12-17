/*
 * 文件版本：1.0.0
 * 文件用途：验证品牌从款式档案选择、保存回读和筛选的完整交互
 * 功能目的：验证品牌从款式档案选择、保存回读和筛选的完整交互。
 * 设计思路：挂载真实款式档案和品牌选择器，以独立内存资料模拟接口。
 * 实现方法：覆盖单款、套装、停用品牌以及选项暂不可用时的已有关系回显。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/views/StyleManage.vue、frontend/src/components/BrandSelect.vue、frontend/src/components/FoundationTable.vue。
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
 * 功能目的：验证品牌从款式档案选择、保存回读和筛选的完整交互。
 * 设计思路：挂载真实款式档案和品牌选择器，以独立内存资料模拟接口。
 * 实现方法：覆盖单款、套装、停用品牌以及选项暂不可用时的已有关系回显。
 * 依赖：frontend/src/views/StyleManage.vue、frontend/src/components/BrandSelect.vue、frontend/src/components/FoundationTable.vue。
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import BrandSelect from '../src/components/BrandSelect.vue'
import StyleManage from '../src/views/StyleManage.vue'

const fixture = vi.hoisted(() => ({
  brands: [
    { value: '11', code: 'B01', label: '【测试】在用品牌', status: '0' },
    { value: '12', code: 'B02', label: '【测试】历史品牌', status: '1' },
  ],
  rows: [],
  hideBrandOptions: false,
  config: { members: [], setSpecs: [], colorIds: [], sizeIds: [], excludedPairs: [], restricted: false },
  save: vi.fn(),
}))

vi.mock('../src/utils/perms', () => ({ can: () => true }))
vi.mock('../src/api/index.ts', () => ({ default: {
  get: vi.fn(async path => {
    if (path === '/order/brands/options' && fixture.hideBrandOptions) return { code: 503, msg: '【测试】选项暂不可用' }
    let data = []
    if (path === '/order/brands/options') data = fixture.brands
    if (path === '/rd/style/list') data = structuredClone(fixture.rows)
    if (path === '/rd/style/category-options') data = { rows: [{ id: '301', schemeId: '300', schemeName: '款式', name: '上衣', selectable: true }], restricted: false }
    if (path === '/rd/style/default-category') data = { schemeId: '300', configured: true, invalid: false }
    if (path === '/rd/style/spec-options') data = { colors: [], sizes: [], sizeGroups: [] }
    if (path.endsWith('/configuration')) {
      const id = path.split('/').at(-2)
      data = structuredClone({ ...fixture.config, members: fixture.rows.find(row => row.id === id)?.members || [] })
    }
    return { code: 200, data }
  }),
  request: fixture.save,
} }))

const row = (id, styleCode, name, brandId, extra = {}) => ({
  ...fixture.config, id, styleCode, name, brandId,
  brandName: fixture.brands.find(item => item.value === brandId)?.label,
  categoryId: '301', categoryName: '上衣', status: '0', productionMode: 'single', sameHanger: false,
  tagIds: [], tags: [], season: '', description: '', remark: '', ...extra,
})
let wrapper
async function settle() { await nextTick(); await flushPromises(); await nextTick() }
async function openPage() {
  wrapper = mount(StyleManage, {
    attachTo: document.body,
    global: { stubs: { DefaultCategorySetup: true, TagSelect: true }, directives: { 'business-form-keyboard': {} } },
  })
  await settle()
  return wrapper.vm.$.setupState
}
const tableRow = id => wrapper.find(`tbody tr[data-row-key="${id}"]`)
const brandSelect = () => wrapper.getComponent(BrandSelect).getComponent({ name: 'ASelect' })

beforeEach(() => {
  fixture.hideBrandOptions = false
  fixture.rows = [
    row('21', 'QA-ST-OLD', '【测试】旧款', '12'),
    row('22', 'QA-ST-EMPTY', '【测试】未关联款', undefined),
    row('23', 'QA-ST-SET', '【测试】套装', undefined, { productionMode: 'combined', members: [{ childId: '22', roleName: '上衣', quantity: 1 }] }),
  ]
  fixture.save.mockReset().mockImplementation(async ({ method, url, data }) => {
    const id = method === 'post' ? '24' : url.split('/').at(-1)
    const index = fixture.rows.findIndex(item => item.id === id)
    // 模拟 JSON 传输，避免把表单中的 Vue 响应式对象当作服务端存储。
    const members = data.members.map(member => ({ ...member }))
    const persisted = row(id, data.styleCode, data.name, data.brandId || undefined, { productionMode: data.productionMode, members })
    if (index === -1) fixture.rows.unshift(persisted)
    else fixture.rows[index] = persisted
    return { code: 200, data: id }
  })
})
afterEach(() => { wrapper?.unmount(); document.body.innerHTML = '' })

test('单款和套装关联品牌后回显，支持按品牌和未关联筛选', async () => {
  const state = await openPage()
  expect(tableRow('21').text()).toContain('历史品牌')
  expect(wrapper.find('[aria-label="筛选品牌"]').exists()).toBe(true)

  state.openAdd()
  await settle()
  Object.assign(state.form, { styleCode: 'QA-ST-NEW', name: '【测试】新单款', categoryId: '301' })
  expect(brandSelect().props('options').find(item => item.value === '12').disabled).toBe(true)
  brandSelect().vm.$emit('change', '11')
  await state.save()
  await settle()
  expect(fixture.save).toHaveBeenLastCalledWith(expect.objectContaining({ method: 'post', url: '/rd/style',
    data: expect.objectContaining({ brandId: '11', productionMode: 'single' }) }))
  expect(tableRow('24').text()).toContain('在用品牌')

  await state.openEdit(state.rows.find(item => item.id === '23'))
  await settle()
  brandSelect().vm.$emit('change', '11')
  await state.save()
  await settle()
  expect(fixture.save).toHaveBeenLastCalledWith(expect.objectContaining({ method: 'put', url: '/rd/style/23',
    data: expect.objectContaining({ brandId: '11', productionMode: 'combined' }) }))
  expect(tableRow('23').text()).toContain('在用品牌')
  await state.openEdit(state.rows.find(item => item.id === '23'))
  await settle()
  expect(brandSelect().props('value')).toBe('11')
  state.close()

  state.brandFilter = '11'
  await settle()
  expect(tableRow('23').exists()).toBe(true)
  expect(tableRow('24').exists()).toBe(true)
  expect(tableRow('21').exists()).toBe(false)
  state.brandFilter = 'unassigned'
  await settle()
  expect(tableRow('22').exists()).toBe(true)
  expect(tableRow('23').exists()).toBe(false)
  state.brandFilter = undefined
  state.keyword = '历史品牌'
  await settle()
  expect(tableRow('21').exists()).toBe(true)
  expect(tableRow('24').exists()).toBe(false)
})

test('品牌选项暂不可用时显示已有名称，主动取消关联时明确提交空值', async () => {
  fixture.hideBrandOptions = true
  const state = await openPage()
  await state.openEdit(state.rows.find(item => item.id === '21'))
  await settle()
  expect(brandSelect().props('options')).toEqual([{ value: '12', label: '【测试】历史品牌', disabled: true }])
  await state.save()
  await settle()
  expect(fixture.save).toHaveBeenLastCalledWith(expect.objectContaining({ data: expect.objectContaining({ brandId: '12' }) }))
  await state.openEdit(state.rows.find(item => item.id === '21'))
  await settle()
  brandSelect().vm.$emit('change', undefined)
  await state.save()
  await settle()
  expect(fixture.save).toHaveBeenLastCalledWith(expect.objectContaining({ data: expect.objectContaining({ brandId: '' }) }))
  expect(tableRow('21').text()).not.toContain('历史品牌')
})
