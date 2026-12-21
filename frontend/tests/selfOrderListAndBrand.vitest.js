/*
 * 文件用途：验证自主订单的品牌快照、列表规格预览及数量汇总。
 * 文件版本：1.3.0
 * 功能目的：确保自主订单选款时能看到品牌，重开时读取保存快照，列表能查看每款规格及件数、套数。
 * 设计思路：挂载自主订单页面和实际 Ant Design Vue 组件，模拟自主订单列表、详情、选款及保存接口。
 * 实现方法：通过列表和选款按钮触发页面操作，核对 DOM、保存参数及读取次数。
 * 关键约束：接口与测试订单均驻留在测试进程内。
 * 依赖与引用：../src/views/SelfOrderManage.vue；../../Docs/功能任务/ZY-ERP-20261217-自主订单.md
 * 初始开发人员：待确认；初始开发时间：2026-12-18；当前责任人：待确认
 * 最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261217-自主订单品牌、主列表规格预览与数量汇总
 * 修改标记：ZY-ERP-20261217-自主订单提审、审核及反审核前端回归
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，验证规格去重、500 行上限和同款历史件套分计。
 * 最近测试时间：2026-12-19；测试人员：待确认；测试状态：隔离回归见审查记录
 * 测试范围与记录位置：列表、品牌、规格行上限和审批的 DOM 回归；Docs/项目记录/2026-12-19-历史代码首轮审查.md。
 */
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import dayjs from 'dayjs'
import DatePicker from 'ant-design-vue/es/date-picker'
import message from 'ant-design-vue/es/message'
import BrandSelect from '../src/components/BrandSelect.vue'
import SelfOrder from '../src/views/SelfOrderManage.vue'

const api = vi.hoisted(() => ({ get: vi.fn(), request: vi.fn() }))
vi.mock('../src/api/index.ts', () => ({ default: api }))
vi.mock('../src/utils/perms', () => ({ can: permission => !allowedPermissions || allowedPermissions.includes(permission) }))

const base = '/order/self-orders'
const single = { styleId: '31', styleCode: 'QA-SINGLE', styleName: '测试上衣', productionMode: 'single',
  brandId: '11', brandName: '测试品牌甲' }
const set = { styleId: '32', styleCode: 'QA-SET', styleName: '测试套装', productionMode: 'combined',
  brandId: '12', brandName: '测试品牌乙' }
const catalog = [
  { ...single, specKey: 'single:black:m', colorName: '黑色', sizeName: 'M', skuId: '91', skuCode: 'QA-SKU-M', quantity: 12 },
  { ...single, specKey: 'single:white:l', colorName: '白色', sizeName: 'L', skuId: null, skuCode: null, quantity: 7 },
  { ...set, specKey: 'set:71', colorName: '黑白配色', sizeName: '均码', skuId: null, skuCode: null, quantity: 5,
    configuration: [{ childId: '33', childCode: 'QA-PANTS', childName: '测试下装', colorName: '黑色', sizeName: 'L', quantity: 2 }] },
]
const company = { value: '21', label: '测试承接公司' }
let order
let currentSingleBrand
let wrapper
let approvalState
let allowedPermissions

function storedOrder(lines) {
  return {
    id: '41', revision: 1, orderNo: 'QA-SELF-ORDER', companyId: company.value, targetDate: '2026-12-30', status: 'draft',
    document: { date: '2026-12-18', companyName: company.label, batch: 'QA-001', remark: '', lines },
  }
}

beforeEach(() => {
  order = undefined
  currentSingleBrand = single.brandName
  approvalState = { approvalConfigured: false, reverseApprovalConfigured: false }
  allowedPermissions = undefined
  localStorage.clear()
  api.get.mockReset().mockImplementation(async url => {
    const row = order && {
      id: order.id, orderNo: order.orderNo, companyName: company.label, batch: order.document.batch,
      date: order.document.date, targetDate: order.targetDate, lineCount: order.document.lines.length, lines: order.document.lines,
      status: order.status, canMaintain: order.canMaintain, reverseApprovalPending: order.reverseApprovalPending,
    }
    if (url.startsWith(base + '?')) return { code: 200, data: structuredClone({ rows: row ? [row] : [], total: row ? 1 : 0 }) }
    if (url === base + '/approval-state') return { code: 200, data: approvalState }
    if (url === base + '/options') return { code: 200, data: { ...approvalState, companies: [company], styles: [
      { id: single.styleId, styleCode: single.styleCode, name: single.styleName, productionMode: single.productionMode,
        brandId: single.brandId, brandName: currentSingleBrand },
      { id: set.styleId, styleCode: set.styleCode, name: set.styleName, productionMode: set.productionMode,
        brandId: set.brandId, brandName: set.brandName },
    ] } }
    if (url === base + '/41') return { code: 200, data: structuredClone(order) }
    const styleId = url.match(/^\/order\/self-orders\/styles\/(\d+)\/specifications$/)?.[1]
    if (styleId) {
      const specs = catalog.filter(line => line.styleId === styleId)
        .map(({ styleId, styleCode, styleName, productionMode, quantity, ...spec }) => spec)
      return { code: 200, data: structuredClone(specs) }
    }
    throw new Error(`意外读取：${url}`)
  })
  api.request.mockReset().mockImplementation(async ({ method, url, data }) => {
    if (method === 'post' && url === base + '/41/transition') {
      if (order.revision !== data.revision) return { code: 500, msg: '订单版本已变化' }
      order.revision++
      order.status = { submit: 'submitted', approve: 'approved', return: 'draft', unsubmit: 'draft' }[data.action]
      order.workflowManaged = data.action === 'submit'
      return { code: 200, data: structuredClone(order) }
    }
    if (method === 'post' && url === base + '/41/reverse-approval') {
      if (order.revision !== data.revision) return { code: 500, msg: '订单版本已变化' }
      if (approvalState.reverseApprovalConfigured) {
        order.reverseApprovalPending = true
        order.reverseApprovalInstanceId = '1765905000000010010'
      } else {
        order.status = 'draft'
        order.revision++
        order.document.reviewNote = data.reason
      }
      return { code: 200, data: structuredClone(order) }
    }
    if (method !== 'post' || url !== base) throw new Error(`意外写入：${method} ${url}`)
    // 模拟服务端依规格解析档案品牌并保存快照，详情接口随后从已保存的订单返回。
    const revision = (order?.revision || 0) + 1
    order = storedOrder(data.lines.map(line => ({
      ...catalog.find(candidate => candidate.styleId === line.styleId && candidate.specKey === line.specKey),
      ...line,
    })))
    order.revision = revision
    order.document.batch = data.batch
    order.document.date = data.date
    order.targetDate = data.targetDate
    return { code: 200, data: structuredClone(order) }
  })
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  document.body.innerHTML = ''
})

async function settle() {
  await nextTick()
  await flushPromises()
  await nextTick()
}

async function openPage(query = {}, stubs = {}) {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/orders', name: 'SelfOrderManage', component: SelfOrder },
    { path: '/approve/waiting', name: 'ApprovalWaiting', component: { template: '<div />' } },
    { path: '/approve/initiated', name: 'ApprovalInitiated', component: { template: '<div />' } },
  ] })
  await router.push({ name: 'SelfOrderManage', query })
  wrapper = mount(SelfOrder, { attachTo: document.body, global: { plugins: [router], stubs } })
  await settle()
  return router
}

const compact = text => text.replace(/\s/g, '')

async function clickButton(label, root = document.body) {
  const button = Array.from(root.querySelectorAll('button')).find(item => compact(item.textContent) === compact(label))
  expect(button, `未找到按钮 ${label}`).toBeTruthy()
  button.click()
  await settle()
}

test('列表按款式归并规格，预览单款及套装配套，整单分别汇总件数和套数', async () => {
  order = storedOrder([
    catalog[0],
    { ...catalog[1], supplementedSku: { id: '92', code: 'QA-SKU-L-LATER' } },
    catalog[2],
  ])
  await openPage()

  const row = wrapper.get('tr[data-row-key="41"]')
  expect(row.text()).toContain('测试品牌甲、测试品牌乙')
  expect(compact(row.text())).toContain('19件/5套')
  expect(row.text()).toContain('QA-SELF-ORDER')
  const requestsBeforePreview = api.get.mock.calls.length
  await clickButton('2 款式 · 3 个规格', row.element)

  const popover = Array.from(document.querySelectorAll('.ant-popover')).find(item => item.textContent.includes('订单款式与规格'))
  expect(popover).toBeTruthy()
  expect(popover.textContent).toContain('QA-SINGLE')
  expect(popover.textContent).toContain('QA-SET')
  expect(popover.textContent).toContain('测试上衣')
  expect(popover.textContent).toContain('测试套装')
  const subtotals = Array.from(popover.querySelectorAll('.self-order-style-total'), cell => compact(cell.textContent))
  expect(subtotals).toEqual(['本款合计19件2个规格', '本款合计5套1个规格'])
  const specs = Array.from(popover.querySelectorAll('.self-order-list-spec'), spec => compact(spec.textContent))
  expect(specs).toHaveLength(3)
  expect(specs[0]).toMatch(/颜色：黑色尺码：M.*测试品牌甲.*QA-SKU-M.*12件/)
  expect(specs[1]).toMatch(/颜色：白色尺码：L.*测试品牌甲.*QA-SKU-L-LATER后补.*7件/)
  expect(specs[2]).toMatch(/套装配色：黑白配色套装尺码：均码.*测试品牌乙.*未编码.*5套/)
  expect(specs[2]).toMatch(/QA-PANTS.*测试下装.*黑色.*L.*2件\/套/)
  expect(wrapper.find('.self-order').exists()).toBe(false)
  expect(api.get).toHaveBeenCalledTimes(requestsBeforePreview)
  expect(api.request).not.toHaveBeenCalled()
})

test('同款的历史单款和新套装各自显示 7 件、5 套及子款配套', async()=>{
  const old={...catalog[1]}
  const set={...catalog[2],styleId:old.styleId,styleCode:old.styleCode,styleName:old.styleName}
  order=storedOrder([old,set])
  await openPage()

  const row=wrapper.get('tr[data-row-key="41"]')
  await clickButton('1 款式 · 2 个规格',row.element)
  const popover=Array.from(document.querySelectorAll('.ant-popover')).find(item=>item.textContent.includes('订单款式与规格'))
  expect([...popover.querySelectorAll('.self-order-style-total')].map(cell=>compact(cell.textContent))).toEqual(['本款合计7件1个规格','本款合计5套1个规格'])

  await clickButton('编辑',wrapper.element)
  const headings=wrapper.findAll('.order-style-group-heading').map(group=>compact(group.text()))
  expect(headings).toHaveLength(2)
  expect(headings[0]).toContain('单款')
  expect(headings[0]).toContain('7件')
  expect(headings[1]).toContain('合并生产套装')
  expect(headings[1]).toContain('5套')
  expect(wrapper.get('.matrix-set-detail').text()).toContain('共 10 件')
})

test('选款显示品牌，另行填写数量并保存后仍读取订单品牌快照', async () => {
  await openPage()
  await clickButton('新增')
  await clickButton('选择款式与规格', wrapper.element)

  const card = Array.from(document.querySelectorAll('button.style-result')).find(item => item.textContent.includes('QA-SINGLE'))
  expect(card).toBeTruthy()
  expect(card.textContent).toContain('测试品牌甲')
  card.click()
  await settle()
  const checkbox = document.querySelector('input[type="checkbox"][aria-label="黑色 M 选择规格"]')
  expect(checkbox).toBeTruthy()
  checkbox.click()
  await settle()
  await clickButton('加入订单')

  const details = wrapper.get('.order-style-groups .ant-table')
  expect(details.get('thead').text()).toContain('品牌')
  expect(details.get('tbody').text()).toContain('测试品牌甲')
  expect(wrapper.findComponent(BrandSelect).exists()).toBe(false)
  const quantity = details.get('input[aria-label="计划数量"]')
  expect(quantity.element.value).toBe('')
  await quantity.setValue('12')
  await quantity.trigger('blur')
  wrapper.findAllComponents(DatePicker)[1].vm.$emit('update:value', dayjs().add(1, 'day').format('YYYY-MM-DD'))
  await settle()
  await clickButton('保存草稿', wrapper.element)
  expect(api.request).toHaveBeenCalledTimes(1)
  expect(api.request.mock.lastCall[0]).toMatchObject({
    method: 'post', url: base, data: { companyId: company.value, lines: [
      { styleId: single.styleId, specKey: 'single:black:m', skuId: '91', skuCode: 'QA-SKU-M', quantity: 12 },
    ] },
  })
  expect(api.request.mock.lastCall[0].data.lines[0]).not.toHaveProperty('brandId')
  expect(api.request.mock.lastCall[0].data.lines[0]).not.toHaveProperty('brandName')

  currentSingleBrand = '档案后来改用的品牌'
  await clickButton('返回列表', wrapper.element)
  expect(wrapper.get('tr[data-row-key="41"]').text()).toContain('测试品牌甲')
  await clickButton('编辑', wrapper.element)
  expect(api.get).toHaveBeenCalledWith(base + '/41', expect.anything())
  expect(wrapper.get('.order-style-groups .ant-table-tbody').text()).toContain('测试品牌甲')
  expect(wrapper.get('.order-style-groups .ant-table-tbody').text()).not.toContain(currentSingleBrand)
  expect(wrapper.get('input[aria-label="计划数量"]').element.value).toBe('12')
})

test('规格去重后第 500 行可加入，第 501 行不落草稿并保留原数量', async () => {
  const existing = [catalog[0], ...Array.from({ length: 498 }, (_, index) => ({
    ...catalog[0], specKey: `single:legacy:${index}`, quantity: 1,
  }))]
  order = storedOrder(existing)
  // 只替换大明细表的渲染，保留真实选款弹窗和页面追加逻辑。
  await openPage({}, { OrderStyleGroups: true, OrderStyleDetailsPopover: true })
  await clickButton('编辑', wrapper.element)
  await clickButton('选择款式与规格', wrapper.element)
  const state = wrapper.vm.$.setupState
  const extra = { ...catalog[1], specKey: 'single:white:xl', sizeName: 'XL' }
  api.get.mockResolvedValueOnce({ code: 200, data: [catalog[0], catalog[1], extra] })
  await state.selectStyle(single.styleId)
  const { specKey: saved } = catalog[0]
  const { specKey: newSpec } = catalog[1]
  const warning = vi.spyOn(message, 'warning').mockImplementation(() => {})
  try {
    state.picked = [saved, newSpec, newSpec, extra.specKey]
    state.addSelected()
    expect(warning).toHaveBeenCalledWith(expect.stringContaining('最多 500 条规格'))
    expect(state.form.lines).toHaveLength(499)
    expect(state.pickerOpen).toBe(true)
    expect(state.picked).toEqual([saved, newSpec, newSpec, extra.specKey])

    state.picked = [saved, newSpec, newSpec]
    state.addSelected()
    expect(state.form.lines).toHaveLength(500)
    expect(state.form.lines.filter(line => line.specKey === saved).map(line => line.quantity)).toEqual([12])
    expect(state.form.lines.filter(line => line.specKey === newSpec).map(line => line.quantity)).toEqual([null])
    expect(state.pickerOpen).toBe(false)
    expect(api.request).not.toHaveBeenCalled()
  } finally {
    warning.mockRestore()
  }
})

test('历史订单的档案参考品牌与明确留空、已保存快照区分展示', async () => {
  const { brandId, brandName, ...legacy } = catalog[0]
  order = storedOrder([
    { ...legacy, currentStyleBrandId: brandId, currentStyleBrandName: '后来补录的档案品牌' },
    { ...catalog[1], brandId: null, brandName: null, currentStyleBrandName: '后来补录的档案品牌' },
    catalog[2],
  ])
  await openPage()
  expect(wrapper.get('tr[data-row-key="41"]').text()).toContain('后来补录的档案品牌（资料参考）、测试品牌乙')
  await clickButton('编辑', wrapper.element)

  const contents = wrapper.findAll('.order-style-groups .ant-table-tbody tr[data-row-key]').map(row => row.text())
  expect(contents).toHaveLength(3)
  expect(contents[0]).toContain('后来补录的档案品牌')
  expect(contents[0]).toMatch(/资料参考|款式当前品牌/)
  expect(contents[1]).toContain('未指定')
  expect(contents[1]).not.toContain('后来补录的档案品牌')
  expect(contents[2]).toContain('测试品牌乙')
  expect(wrapper.findComponent(BrandSelect).exists()).toBe(false)
  expect(api.request).not.toHaveBeenCalled()
})

test('绑定审批时，保存失败保留修改，保存成功后按新修订号提审并锁定编辑', async () => {
  order = storedOrder([catalog[0]])
  approvalState.approvalConfigured = true
  await openPage()
  await clickButton('编辑', wrapper.element)
  await wrapper.get('input[aria-label="生产批次"]').setValue('QA-UPDATED')
  api.request.mockResolvedValueOnce({ code: 500, msg: '测试保存失败' })
  await clickButton('提交审核', wrapper.element)
  expect(api.request).toHaveBeenCalledTimes(1)
  expect(wrapper.get('input[aria-label="生产批次"]').element.value).toBe('QA-UPDATED')
  expect(wrapper.get('.self-order-header').text()).toContain('草稿')

  await clickButton('提交审核', wrapper.element)
  expect(api.request.mock.calls.slice(1).map(([request]) => ({ url: request.url, ...request.data }))).toEqual([
    expect.objectContaining({ url: base, revision: 1, batch: 'QA-UPDATED' }),
    expect.objectContaining({ url: base + '/41/transition', action: 'submit', revision: 2 }),
  ])
  expect(wrapper.get('.self-order-header').text()).toContain('待审核')
  expect(wrapper.get('.self-order-footer').text()).toContain('查看审批待办')
  expect(wrapper.get('.self-order-footer').text()).not.toMatch(/保存草稿|审核通过|反提交/)
  expect(wrapper.find('input[aria-label="计划数量"]').exists()).toBe(false)
})

test('审批穿透后有审核权的人员可直接审核他人草稿，不能修改该订单', async () => {
  order = { ...storedOrder([catalog[0]]), canMaintain: false }
  allowedPermissions = ['order:self-order:list', 'order:self-order:edit', 'order:self-order:review']
  const router = await openPage({ orderId: order.id })
  expect(api.get).toHaveBeenCalledWith(base + '/41', expect.anything())
  expect(api.get).toHaveBeenCalledWith(base + '/approval-state', expect.anything())
  expect(wrapper.get('.self-order-footer').text()).not.toMatch(/保存草稿|提交审核/)
  expect(wrapper.find('input[aria-label="计划数量"]').exists()).toBe(false)
  await clickButton('审核通过', wrapper.element)
  expect(api.request.mock.lastCall[0]).toMatchObject({ url: base + '/41/transition', data: { revision: 1, action: 'approve' } })
  expect(wrapper.get('.self-order-header').text()).toContain('已审核')
  expect(wrapper.get('.self-order-footer').text()).not.toContain('反审核')

  await clickButton('返回列表', wrapper.element)
  expect(router.currentRoute.value.query).toEqual({})
  expect(wrapper.get('tr[data-row-key="41"]').text()).toContain('已审核')
})

test.each([false, true])('反审核绑定状态为 %s 时提交原因并显示服务端返回的状态', async configured => {
  order = { ...storedOrder([catalog[0], catalog[2]]), status: 'approved' }
  approvalState.reverseApprovalConfigured = configured
  await openPage()
  await clickButton('查看', wrapper.element)
  await clickButton('反审核', wrapper.element)
  const submit = Array.from(document.querySelectorAll('.ant-modal-footer button'))
    .find(button => compact(button.textContent) === (configured ? '提交审批' : '确认反审核'))
  expect(submit.disabled).toBe(true)
  const reason = document.querySelector('textarea[aria-label="反审核原因"]')
  reason.value = '  QA 调整生产批次  '
  reason.dispatchEvent(new Event('input', { bubbles: true }))
  await settle()
  expect(submit.disabled).toBe(false)
  submit.click()
  await settle()
  expect(api.request.mock.lastCall[0]).toMatchObject({ url: base + '/41/reverse-approval', data: { revision: 1, reason: 'QA 调整生产批次' } })

  const header = wrapper.get('.self-order-header')
  if (configured) {
    expect(header.text()).toContain('已审核')
    expect(header.text()).toContain('反审核审批中')
    expect(header.get('a').attributes('href')).toBe('/approve/initiated?instanceId=1765905000000010010')
    expect(wrapper.get('.self-order-footer').text()).not.toContain('反审核')
  } else {
    expect(header.text()).toContain('草稿')
    expect(wrapper.text()).toContain('QA 调整生产批次')
    expect(wrapper.get('.self-order-footer').text()).toContain('保存草稿')
  }
})

test('反审核保护目标日期但保留数量编辑', async () => {
  order = {...storedOrder([catalog[0]]), approvedScheduleLocked:true}
  await openPage({orderId:order.id})
  expect(wrapper.get('#self-order-target-date').element.disabled).toBe(true)
  expect(wrapper.get('input[aria-label="计划数量"]').element.disabled).toBe(false)
  expect(wrapper.text()).toContain('改期请使用订单调整单')
})
