/*
 * 文件版本：1.0.0
 * 文件用途：验收客户订单明细的款式品牌只读带入及重新回读
 * 功能目的：验收客户订单明细的款式品牌只读带入及重新回读。
 * 设计思路：挂载实际订单页面；模拟订单接口及尚未返回的品牌候选请求。
 * 实现方法：分别选单款和套装，核对草稿写入请求、列表及从详情接口重新打开后的品牌。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/views/CustomerOrderManage.vue、frontend/src/components/BrandSelect.vue、Vitest。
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
 * 功能目的：验收客户订单明细的款式品牌只读带入及重新回读。
 * 设计思路：挂载实际订单页面；模拟订单接口及尚未返回的品牌候选请求。
 * 实现方法：分别选单款和套装，核对草稿写入请求、列表及从详情接口重新打开后的品牌。
 * 依赖：frontend/src/views/CustomerOrderManage.vue、frontend/src/components/BrandSelect.vue、Vitest。
 */
import { afterEach, expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import BrandSelect from '../src/components/BrandSelect.vue'
import Order from '../src/views/CustomerOrderManage.vue'

const fixture = vi.hoisted(() => {
  const base = '/order/customer-orders'
  const brands = [
    { value: '11', code: 'B01', label: '【测试】单款默认品牌', status: '0' },
    { value: '12', code: 'B02', label: '【测试】改选品牌', status: '0' },
    { value: '13', code: 'B03', label: '【测试】套装默认品牌', status: '0' },
  ]
  const brandLabel = id => brands.find(brand => brand.value === id)?.label ?? null
  const brandDefault = value => ({ value, label: brandLabel(value) })
  const options = {
    customers: [{ value: '21', label: '【测试】客户' }],
    companies: [{ value: '22', label: '【测试】归属公司' }],
    salesPeople: [{ value: '23', label: '【测试】业务员' }], followers: [],
    currentUser: '23', specs: { colors: [], sizes: [] },
    categories: { rows: [{ id: '25', schemeId: '24', schemeName: '产品', name: '服装', selectable: true }] },
    styles: [
      { id: '31', styleCode: 'QA-BRAND-SINGLE', name: '【测试】单款', productionMode: 'single', categoryId: '25' },
      { id: '32', styleCode: 'QA-BRAND-SET', name: '【测试】套装', productionMode: 'combined', categoryId: '25' },
    ],
  }
  let releaseBrands
  const ready = new Promise(resolve => { releaseBrands = resolve })
  let saved
  const get = vi.fn(async path => {
    let data = []
    if (path === '/order/brands/options') { await ready; data = brands }
    if (path === base + '/list') data = { rows: saved ? [structuredClone(saved)] : [], total: saved ? 1 : 0 }
    if (path === base + '/next-code') data = 'QA-ORDER-BRAND'
    if (path === base + '/options') data = options
    if (path === base + '/41') data = structuredClone(saved)
    if (path === base + '/42') data = {
      id: '42', orderNo: 'QA-OLD-ORDER-BRAND', status: 'approved', revision: 2,
      customerId: '21', salesId: '23', companyId: '22',
      document: { date: '2026-11-14', supply: 'customer', sources: {}, pos: [{ number: 'QA-PO-OLD', deliveries: [], lines: [
        { key: 'legacy', styleId: '31', styleName: '【测试】旧款', productionMode: 'single', quantity: 1, currentStyleBrandName: '【测试】款式后来补录的品牌' },
        { key: 'empty', styleId: '31', styleName: '【测试】留空款', productionMode: 'single', quantity: 1, brandId: null, brandName: null },
        { key: 'snapshot', styleId: '31', styleName: '【测试】有记录款', productionMode: 'single', quantity: 1, brandId: '12', brandName: '【测试】下单时的品牌' },
      ] }] },
    }
    if (path === base + '/styles/31') data = { defaultBrand: brandDefault('11'), specs: [], parts: [{
      colors: [{ value: '51', label: '灰色' }], excluded: [],
      sizes: [{ value: '61', label: 'S' }, { value: '62', label: 'M' }, { value: '63', label: 'L' }],
    }] }
    if (path === base + '/styles/32') data = { defaultBrand: brandDefault('13'), parts: [],
      specs: [{ id: '71', colorName: '灰色', sizeName: '均码', items: [] }] }
    return { code: 200, data }
  })
  const post = vi.fn(async (_path, form) => {
    const document = JSON.parse(JSON.stringify(form))
    for (const po of document.pos) for (const line of po.lines) {
      line.brandId = ({'31':'11','32':'13'})[line.styleId] ?? null
      line.brandName = brandLabel(line.brandId)
    }
    saved = { id: '41', revision: (saved?.revision ?? 0) + 1, status: 'draft', orderNo: form.orderNo,
      customerId: form.customerId, companyId: form.companyId, salesId: form.salesId, document }
    return { code: 200, data: structuredClone(saved) }
  })
  return { base, brands, get, post, releaseBrands }
})
vi.mock('../src/api/index.ts', () => ({ default: { get: fixture.get, post: fixture.post } }))
vi.mock('../src/utils/perms', () => ({ can: () => true }))

let wrapper
afterEach(() => { fixture.releaseBrands(); wrapper?.unmount(); document.body.innerHTML = '' })
async function settle() { await nextTick(); await flushPromises(); await nextTick() }

async function openPage() {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/orders', name: 'CustomerOrderManage', component: Order },
    { path: '/routes', name: 'StyleProcessPlanManage', component: { template: '<div />' } },
  ] })
  await router.push('/orders')
  wrapper = mount(Order, { attachTo: document.body, global: { plugins: [router] } })
  await settle()
  return wrapper.vm.$.setupState
}

test('单款和套装选款只读展示品牌，保存并重新打开后回显', async () => {
  const state = await openPage()
  await state.open()
  state.form.customerId = '21'
  state.form.pos[0].number = 'QA-PO-BRAND'
  await settle()

  const addStyle = async code => {
    state.pick()
    await settle()
    const button = Array.from(document.querySelectorAll('button.style-result')).find(item => item.textContent.includes(code))
    expect(button).toBeTruthy()
    button.click()
    await settle()
    state.addLines()
    await settle()
  }
  const labels = () => wrapper.findAll('td.order-brand-cell').map(cell => cell.text())
  const reopen = async () => {
    await state.close()
    await settle()
    await state.open({ id: '41' })
    await settle()
  }

  await addStyle('QA-BRAND-SINGLE')
  await addStyle('QA-BRAND-SET')
  expect(state.brandOptions).toHaveLength(0)
  const expected = ['【测试】单款默认品牌', '【测试】单款默认品牌', '【测试】单款默认品牌', '【测试】套装默认品牌']
  expect(labels()).toEqual(expected)
  expect(wrapper.findAllComponents(BrandSelect)).toHaveLength(0)
  fixture.releaseBrands()
  await settle()
  await state.saveDraft()
  await reopen()
  expect(fixture.get).toHaveBeenCalledWith(fixture.base + '/41', expect.anything())
  expect(labels()).toEqual(expected)
  expect(wrapper.findAllComponents(BrandSelect)).toHaveLength(0)
  await state.close()
  expect(state.rows[0].brandNames).toBe('【测试】单款默认品牌、【测试】套装默认品牌')
})

test('已审核的历史行显示后来补录的款式品牌，并区分订单留空和历史快照', async () => {
  const state = await openPage()
  await state.open({ id: '42' })
  await settle()
  const cells = wrapper.findAll('td.order-brand-cell')
  expect(cells).toHaveLength(3)
  expect(cells[0].text()).toContain('【测试】款式后来补录的品牌')
  expect(cells[0].get('.order-brand-source').text()).toBe('款式当前品牌')
  expect(cells[1].text()).toBe('未指定')
  expect(cells[2].text()).toBe('【测试】下单时的品牌')
  expect(wrapper.findAllComponents(BrandSelect)).toHaveLength(0)
})
