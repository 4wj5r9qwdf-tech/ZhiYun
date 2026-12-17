/*
 * 文件版本：1.0.0
 * 文件用途：验收客户多选品牌、保存回读和品牌档案的反向关联
 * 功能目的：验收客户多选品牌、保存回读和品牌档案的反向关联。
 * 设计思路：在同一个 KeepAlive 中挂载两张实际页面，用独立测试数据模拟服务端响应。
 * 实现方法：保留真实品牌选择器和标签页生命周期，检查保存请求及切回后的列表显示。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/views/CustomerManage.vue、frontend/src/views/BrandManage.vue、frontend/src/components/BrandSelect.vue、Vitest。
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
 * 功能目的：验收客户多选品牌、保存回读和品牌档案的反向关联。
 * 设计思路：在同一个 KeepAlive 中挂载两张实际页面，用独立测试数据模拟服务端响应。
 * 实现方法：保留真实品牌选择器和标签页生命周期，检查保存请求及切回后的列表显示。
 * 依赖：frontend/src/views/CustomerManage.vue、frontend/src/views/BrandManage.vue、frontend/src/components/BrandSelect.vue、Vitest。
 */
import { expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { KeepAlive, h, nextTick, shallowRef } from 'vue'
import BrandSelect from '../src/components/BrandSelect.vue'
import BrandManage from '../src/views/BrandManage.vue'
import CustomerManage from '../src/views/CustomerManage.vue'

const fixture = vi.hoisted(() => {
  const customer = {
    id: '41', customer_name: '【测试】多品牌客户', customer_code: 'TEST', sales_representative_id: '8',
    brandIds: [], contacts: [], addresses: [], tagIds: [],
  }
  const brands = [
    { value: '11', code: 'A01', label: '【测试】品牌甲', status: '0' },
    { value: '12', code: 'A02', label: '【测试】品牌乙', status: '0' },
  ]
  const get = vi.fn(async path => {
    let data = []
    if (path === '/order/brands/options') data = brands
    if (path === '/order/brands') data = brands.map(brand => ({
      id: brand.value, code: brand.code, name: brand.label, status: brand.status,
      customerNames: customer.brandIds.includes(brand.value) ? customer.customer_name : null,
    }))
    if (path === '/system/customer/category-options') data = { configured: true, rows: [] }
    if (path === '/system/customer/sales-options') data = [{ value: '8', label: '【测试】业务员' }]
    if (path === '/system/customer/list') data = {
      total: 1, rows: [{ ...customer, brand_names: brands.filter(brand => customer.brandIds.includes(brand.value)).map(brand => brand.label).join('、') }],
    }
    if (path === '/system/customer/41') data = structuredClone(customer)
    if (path === '/system/customer/duplicates') data = 0
    return { code: 200, data }
  })
  const put = vi.fn(async (_path, body) => {
    customer.brandIds = [...body.brandIds]
    return { code: 200, data: customer.id }
  })
  return { get, put, customer }
})
vi.mock('../src/api/index.ts', () => ({ default: { get: fixture.get, put: fixture.put } }))
vi.mock('../src/utils/perms', () => ({ can: () => true }))

test('客户多选并保存后，已打开的品牌标签重新显示关联客户', async () => {
  const active = shallowRef(BrandManage)
  const wrapper = mount({ setup: () => () => h(KeepAlive, null, { default: () => h(active.value) }) }, {
    attachTo: document.body,
    global: {
      stubs: {
        DefaultCategorySetup: true,
        FoundationImport: true,
        FoundationTable: {
          props: ['rows', 'columns'],
          template: `<div v-for="row in rows" :key="row.id" :data-brand-id="row.id">
            <slot v-for="column in columns" :key="column.key" name="cell" :column="column" :row="row" />
          </div>`,
        },
      },
    },
  })
  const settle = async () => { await nextTick(); await flushPromises(); await nextTick() }
  const go = async (page) => { active.value = page; await settle() }
  const brandRow = id => wrapper.get(`[data-brand-id="${id}"]`).text()
  const edit = async () => {
    const customer = wrapper.getComponent(CustomerManage)
    await customer.vm.$.setupState.openEdit({ id: fixture.customer.id })
    await settle()
    return customer
  }
  const select = async (customer, ids) => {
    const picker = customer.getComponent(BrandSelect)
    expect(picker.props('multiple')).toBe(true)
    const dropdown = picker.getComponent({ name: 'ASelect' })
    expect(dropdown.props('mode')).toBe('multiple')
    dropdown.vm.$emit('change', ids)
    await settle()
    expect(picker.props('value')).toEqual(ids)
  }
  const save = async customer => { await customer.vm.$.setupState.save(); await settle() }

  try {
    await settle()
    expect(brandRow('11')).not.toContain(fixture.customer.customer_name)
    expect(brandRow('12')).not.toContain(fixture.customer.customer_name)
    await go(CustomerManage)
    let customer = await edit()
    await select(customer, ['11', '12'])
    await save(customer)
    expect(fixture.put).toHaveBeenLastCalledWith('/system/customer/41', expect.objectContaining({ brandIds: ['11', '12'] }))
    customer = await edit()
    expect(customer.getComponent(BrandSelect).props('value')).toEqual(['11', '12'])
    customer.vm.$.setupState.closeCustomer()
    await go(BrandManage)
    expect(brandRow('11')).toContain(fixture.customer.customer_name)
    expect(brandRow('12')).toContain(fixture.customer.customer_name)

    await go(CustomerManage)
    customer = await edit()
    await select(customer, ['12'])
    await save(customer)
    await go(BrandManage)
    expect(brandRow('11')).not.toContain(fixture.customer.customer_name)
    expect(brandRow('12')).toContain(fixture.customer.customer_name)
  } finally {
    wrapper.unmount()
    document.body.innerHTML = ''
    fixture.customer.brandIds = []
  }
})
