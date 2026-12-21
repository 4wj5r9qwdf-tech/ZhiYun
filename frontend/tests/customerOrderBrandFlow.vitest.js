/*
 * 文件版本：1.1.0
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
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，验证同款历史单款和套装各自汇总。
 * 修改标记：ZY-ERP-20261219-公共订单调整，验证分批 PO 默认交期在反审核后锁定。
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：JY 负责，Codex 执行 Vitest 模拟接口回归 16 项通过。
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
import Modal from 'ant-design-vue/es/modal'
import OrderDestinationRegion from '../src/components/OrderDestinationRegion.vue'
import SpecificationQuantityMatrix from '../src/components/SpecificationQuantityMatrix.vue'
import OrderSpecificationPickerTable from '../src/components/OrderSpecificationPickerTable.vue'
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
        { key: 'legacy', styleId: '99', styleName: 'OLD-99 · 【测试】旧款 · 上衣', productionMode: 'single', quantity: 1, currentStyleBrandName: '【测试】款式后来补录的品牌' },
        { key: 'empty', styleId: '31', styleName: '【测试】留空款', productionMode: 'single', quantity: 1, brandId: null, brandName: null },
        { key: 'snapshot', styleId: '31', styleName: '【测试】有记录款', productionMode: 'single', quantity: 1, brandId: '12', brandName: '【测试】下单时的品牌' },
      ] }, { number:'QA-PO-SET', deliveries:[], lines:[
        { key:'set', styleId:'32', styleName:'QA-BRAND-SET · 套装', productionMode:'combined', quantity:1, setSpecId:'71',
          configuration:[{childId:'31',childLabel:'QA-BRAND-SINGLE · 单款'},{childId:'77',childLabel:'QA-77 · 套装子款'}] },
      ] }] },
    }
    if (path === base + '/43') data = {
      id:'43', orderNo:'QA-LEGACY', status:'draft', revision:1,
      customerId:'21', salesId:'23', companyId:'22',
      document:{date:'2026-11-14',supply:'customer',sources:{},pos:[{number:'QA-LEGACY-PO',deliveries:[],lines:[
        {key:'legacy',styleId:'31',styleName:'QA-BRAND-SINGLE · 【测试】单款',productionMode:'single',quantity:1,
          currentStyleBrandId:'11',currentStyleBrandName:'【测试】单款默认品牌'},
        {key:'empty',styleId:'31',styleName:'QA-BRAND-SINGLE · 【测试】单款',productionMode:'single',quantity:1,brandId:null,brandName:null},
        {key:'saved',styleId:'31',styleName:'QA-BRAND-SINGLE · 【测试】单款',productionMode:'single',quantity:1,brandId:'12',brandName:'【测试】改选品牌'},
      ]}]},
    }
    if (path === base + '/44') data = {
      id:'44', orderNo:'QA-LOCK',status:'draft',revision:2,approvedScheduleLocked:true,customerId:'21',salesId:'23',companyId:'22',
      document:{date:'2026-11-14',supply:'customer',sources:{},pos:[
        {number:'ONE',due:'2026-12-20',deliveries:[],lines:[{key:'one',styleId:'31',styleName:'QA · 单款',productionMode:'single',quantity:10}]},
        {number:'TWO',due:'2026-12-20',deliveries:[{batchKey:'stable-1',date:'2026-12-22',allocations:{two:10}}],lines:[{key:'two',styleId:'31',styleName:'QA · 单款',productionMode:'single',quantity:10}]},
      ]},
    }
    if (path === base + '/styles/31') data = { defaultBrand: brandDefault('11'), specs: [], parts: [{
      colors: [{ value: '51', label: '灰色' }], excluded: [],
      sizes: [{ value: '61', label: 'S' }, { value: '62', label: 'M' }, { value: '63', label: 'L' }],
    }] }
    if (path === base + '/styles/32') data = { defaultBrand: brandDefault('13'), parts: [],
      specs: [{ id: '71', colorName: '灰色', sizeName: '均码', items: [
        {childId:'31',childLabel:'上衣',colorName:'黑色',sizeName:'M',quantity:2},
        {childId:'77',childLabel:'裤子',colorName:'灰色',sizeName:'L',quantity:1},
      ] }] }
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
    { path: '/system/print-pdfme', name: 'PrintPdfmeComparison', component: { template: '<div />' } },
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
    state.pickedSpecs=state.pairs.map(pair=>String(pair.value))
    state.addLines()
    for (const line of state.po.lines.filter(line=>line.quantity===null)) state.setLineQuantity(line,1)
    await settle()
  }
  const groupHeaders = () => wrapper.findAll('.order-style-group-heading').map(group => group.text())
  const reopen = async () => {
    await state.close()
    await settle()
    await state.open({ id: '41' })
    await settle()
  }

  await addStyle('QA-BRAND-SINGLE')
  await addStyle('QA-BRAND-SET')
  expect(groupHeaders()).toHaveLength(2)
  expect(groupHeaders()[0]).toContain('QA-BRAND-SINGLE')
  expect(groupHeaders()[0]).toContain('【测试】单款')
  expect(groupHeaders()[1]).toContain('QA-BRAND-SET')
  expect(groupHeaders()[1]).toContain('【测试】套装')
  expect(state.brandOptions).toHaveLength(0)
  expect(wrapper.findAllComponents(BrandSelect)).toHaveLength(0)
  expect(groupHeaders()[0]).toContain('【测试】单款默认品牌')
  expect(groupHeaders()[1]).toContain('【测试】套装默认品牌')

  fixture.releaseBrands()
  await settle()
  await state.saveDraft()
  await settle()
  expect(fixture.post.mock.lastCall[1].pos[0].lines.map(line => line.brandId)).toEqual(['11', '11', '11', '13'])
  await reopen()
  expect(fixture.get).toHaveBeenCalledWith(fixture.base + '/41', expect.anything())
  expect(groupHeaders()[0]).toContain('【测试】单款默认品牌')
  expect(groupHeaders()[1]).toContain('【测试】套装默认品牌')
  expect(wrapper.findAllComponents(BrandSelect)).toHaveLength(0)
  await state.close()
  expect(state.rows[0].brandNames).toBe('【测试】单款默认品牌、【测试】套装默认品牌')
})

test('已审核的历史行显示后来补录的款式品牌，并区分订单留空和历史快照', async () => {
  const state = await openPage()
  await state.open({ id: '42' })
  await settle()
  const cells = wrapper.findAll('td.order-brand-cell')
  expect(wrapper.get('.order-style-code').text()).toBe('OLD-99')
  expect(wrapper.findAll('.order-style-group-heading')[0].text()).toContain('【测试】旧款 · 上衣')
  expect(wrapper.findAll('.order-style-group-heading')[0].text()).toContain('【测试】款式后来补录的品牌（款式当前品牌）')
  expect(cells).toHaveLength(2)
  expect(cells[0].text()).toBe('未指定')
  expect(cells[1].text()).toBe('【测试】下单时的品牌')
  expect(wrapper.findAllComponents(BrandSelect)).toHaveLength(0)
})

test('旧草稿区分款式当前品牌、已留空和订单品牌快照，均不可手动选择', async () => {
  const state=await openPage()
  fixture.releaseBrands()
  await state.open({id:'43'})
  await settle()
  const cells=wrapper.findAll('td.order-brand-cell')
  expect(cells[0].text()).toContain('【测试】单款默认品牌')
  expect(cells[0].text()).toContain('款式当前品牌')
  expect(cells[1].text()).toBe('未指定')
  expect(cells[2].text()).toBe('【测试】改选品牌')
  expect(wrapper.findAllComponents(BrandSelect)).toHaveLength(0)
})

test('同款历史单款与新套装按生产方式拆分 PO 及款式汇总，套装矩阵仍展示配套', async()=>{
  const state=await openPage()
  await state.open({id:'43'})
  const po=state.form.pos[0]
  po.lines=[
    {key:'old',styleId:'32',styleName:'QA-BRAND-SET · 套装档案',productionMode:'single',quantity:7,colorId:'52',sizeId:'62'},
    {key:'new',styleId:'32',styleName:'QA-BRAND-SET · 套装档案',productionMode:'combined',quantity:5,setSpecId:'71',
      configuration:[{childId:'31',childLabel:'上衣',colorName:'黑色',sizeName:'M',quantity:2}]},
  ]
  await settle()
  expect(state.orderPoStyleSummaries(po).map(style=>[style.quantity,style.unit])).toEqual([[7,'件'],[5,'套']])
  expect(state.orderStyleDetails([po]).map(style=>[style.poGroups[0].quantity,style.poGroups[0].unit])).toEqual([[7,'件'],[5,'套']])
  expect(wrapper.get('.order-spec-summary').text()).toContain('1 款')
  const headings=wrapper.findAll('.order-style-group-heading').map(group=>group.text())
  expect(headings).toHaveLength(2)
  expect(headings[0]).toContain('7 件')
  expect(headings[1]).toContain('5 套')
  expect(wrapper.getComponent(SpecificationQuantityMatrix).props('unit')).toBe('套')
  expect(wrapper.get('.matrix-set-detail').text()).toContain('共 10 件')
})

test('当前 PO 按款式汇总件与套，筛选和折叠不改变明细或汇总', async () => {
  const state=await openPage()
  await state.open({id:'43'})
  const lines=state.form.pos[0].lines
  lines[0].quantity=10
  lines[0].colorId='51'
  lines[1].quantity=20
  lines[1].colorId='52'
  lines[2].quantity=30
  lines[2].colorId='51'
  lines.push({key:'set-new',styleId:'32',styleName:'QA-BRAND-SET · 套装',productionMode:'combined',quantity:4,
    setSpecId:'71',configuration:[{childId:'31',childLabel:'上衣',quantity:2}]})
  await settle()
  const summary=()=>wrapper.get('.order-spec-summary').text()
  expect(summary()).toContain('2 款')
  expect(summary()).toContain('4 个规格')
  expect(summary()).toContain('60 件')
  expect(summary()).toContain('4 套')
  expect(wrapper.findAll('.order-style-group-heading')).toHaveLength(2)
  expect(wrapper.findAll('.order-style-group-heading')[0].text()).toContain('品牌：多种，见明细')
  state.lineColorFilter='51'
  await settle()
  expect(summary()).toContain('60 件')
  expect(summary()).toContain('4 套')
  expect(wrapper.findAll('.order-style-group-heading')).toHaveLength(1)
  expect(wrapper.get('.order-style-group-heading').text()).toContain('显示 2 / 3 个规格')
  const before=JSON.stringify(state.form.pos[0].lines)
  await wrapper.get('.order-style-groups .ant-collapse-header').trigger('click')
  await settle()
  expect(JSON.stringify(state.form.pos[0].lines)).toBe(before)
  expect(summary()).toContain('60 件')
})

test('移除规格需确认，取消保留数据，确认只清除该规格的交付分配', async () => {
  const state=await openPage()
  await state.open({id:'43'})
  const current=state.form.pos[0]
  current.lines[0].quantity=12
  current.deliveries=[{date:'2026-12-30',allocations:{legacy:5,empty:7}},{date:'2027-01-01',allocations:{legacy:3}}]
  await settle()
  const confirm=vi.spyOn(Modal,'confirm').mockImplementation(()=>({destroy(){},update(){}}))
  try {
    await wrapper.findAll('.order-style-groups button').find(button=>button.text()==='移除').trigger('click')
    const dialog=confirm.mock.lastCall[0]
    expect(dialog.content).toContain('订购 12 件')
    expect(dialog.content).toContain('批次 1（2026-12-30）：5 件')
    expect(dialog.content).toContain('批次 2（2027-01-01）：3 件')
    expect(current.lines).toHaveLength(3)
    expect(current.deliveries[0].allocations).toEqual({legacy:5,empty:7})
    // 取消不会调用 onOk；过期确认也不能删除变化后的交付分配。
    current.deliveries[0].allocations.legacy=6
    dialog.onOk()
    expect(current.lines).toHaveLength(3)
    expect(current.deliveries[0].allocations.legacy).toBe(6)
    await wrapper.findAll('.order-style-groups button').find(button=>button.text()==='移除').trigger('click')
    const freshDialog=confirm.mock.lastCall[0]
    expect(freshDialog.content).toContain('批次 1（2026-12-30）：6 件')
    // 重新确认才修改当前草稿，保留其他规格分配。
    freshDialog.onOk()
    await settle()
    expect(current.lines.map(line=>line.key)).toEqual(['empty','saved'])
    expect(current.deliveries[0].allocations).toEqual({empty:7})
    expect(current.deliveries[1].allocations).toEqual({})
    await state.saveDraft()
    await settle()
    const payload=fixture.post.mock.lastCall[1].pos[0]
    expect(payload.lines.map(line=>line.key)).toEqual(['empty','saved'])
    expect(payload.deliveries[0].allocations).toEqual({empty:7})
    await state.close()
    await state.open({id:'41'})
    await settle()
    expect(state.form.pos[0].lines.map(line=>line.key)).toEqual(['empty','saved'])
    expect(state.form.pos[0].deliveries[0].allocations).toEqual({empty:7})
  } finally { confirm.mockRestore() }
})

test('交付批次按规格展示套装配码，汇总已分配与剩余并保持原行键', async () => {
  const state=await openPage()
  await state.open({id:'43'})
  const po=state.form.pos[0]
  po.lines=[{key:'qa-set',styleId:'32',styleName:'QA-BRAND-SET · 套装',productionMode:'combined',quantity:13,
    setSpecId:'71',setSpecColorName:'黑白搭配',setSpecSizeName:'M/L',configuration:[
      {childId:'31',childLabel:'上衣',colorName:'黑色',sizeName:'M',quantity:1},
      {childId:'77',childLabel:'裤子',colorName:'白色',sizeName:'L',quantity:1},
    ]}]
  po.deliveries=[{date:'2026-12-30',allocations:{'qa-set':4}},{date:'2027-01-01',allocations:{'qa-set':6}}]
  await settle()
  const tables=wrapper.findAll('.delivery-table')
  expect(tables).toHaveLength(2)
  for (const table of tables) {
    expect(table.text()).toContain('黑白搭配 / M/L')
    expect(table.text()).toContain('查看配套')
    expect(table.text()).toContain('13 套')
    expect(table.text()).toContain('10 套')
    expect(table.text()).toContain('3 套')
  }
  expect(tables[0].get('input').element.value).toBe('4')
  expect(tables[1].get('input').element.value).toBe('6')
  await tables[0].get('input').setValue('5')
  await settle()
  expect(po.deliveries[0].allocations['qa-set']).toBe(5)
  expect(wrapper.findAll('.delivery-table')[1].text()).toContain('2 套')
  await state.saveDraft()
  await settle()
  expect(fixture.post.mock.lastCall[1].pos[0].deliveries.map(batch=>batch.allocations['qa-set'])).toEqual([5,6])
  await state.close()
  await state.open({id:'41'})
  await settle()
  expect(state.form.pos[0].deliveries.map(batch=>batch.allocations['qa-set'])).toEqual([5,6])
})

test('选规格只追加勾选行且数量留空，原数量与交付分配保留', async () => {
  const state=await openPage()
  await state.open()
  state.form.pos[0].number='MATRIX-PO'
  state.pick()
  await state.selectStyle('31')
  await settle()
  const picker=wrapper.getComponent(OrderSpecificationPickerTable)
  expect(picker.props('rows').map(row=>row.key)).toEqual(['51/61','51/62','51/63'])
  expect(picker.find('input[type="text"]').exists()).toBe(false)
  picker.vm.$emit('update:selected',['51/61','51/62'])
  state.addLines()
  await settle()
  const po=state.form.pos[0]
  expect(po.lines.map(line=>line.quantity)).toEqual([null,null])
  expect(po.lines.map(line=>line.sizeId)).toEqual(['61','62'])
  expect(wrapper.get('.order-spec-summary').text()).toContain('2 项数量待填写')
  const savesBefore=fixture.post.mock.calls.length
  await state.saveDraft()
  expect(fixture.post).toHaveBeenCalledTimes(savesBefore)
  expect(state.form.pos[0].lines.map(line=>line.quantity)).toEqual([null,null])
  state.setLineQuantity(po.lines[0],100)
  const key=po.lines[0].key
  po.deliveries=[{date:'2026-12-30',allocations:{[key]:40}}]
  state.pick()
  await state.selectStyle('31')
  await settle()
  expect(wrapper.getComponent(OrderSpecificationPickerTable).props('rows').find(row=>row.key==='51/61').disabledReason).toBe('已加入当前 PO')
  state.pickedSpecs=['51/61','51/63']
  state.addLines()
  expect(po.lines.map(line=>line.quantity)).toEqual([100,null,null])
  expect(po.lines[0].key).toBe(key)
  expect(po.deliveries[0].allocations).toEqual({[key]:40})
  for (const invalid of [39,1.5,10000001,null]) expect(state.setLineQuantity(po.lines[0],invalid)).toBe(false)
  expect(po.lines[0].quantity).toBe(100)
  expect(state.setLineQuantity(po.lines[0],60)).toBe(true)
  expect(po.lines[0].quantity).toBe(60)
})

test('套装选中后加入明细，保留异码子款及每套件数', async () => {
  const state=await openPage()
  await state.open()
  state.form.pos[0].number='SET-PO'
  state.pick()
  await state.selectStyle('32')
  await settle()
  state.pickedSpecs=['71']
  state.addLines()
  await settle()
  const line=state.form.pos[0].lines[0]
  expect(line.quantity).toBeNull()
  expect(line.setSpecId).toBe('71')
  expect(line.configuration.map(child=>[child.sizeName,child.quantity])).toEqual([['M',2],['L',1]])
  state.setLineQuantity(line,3)
  await settle()
  expect(wrapper.getComponent(SpecificationQuantityMatrix).props('unit')).toBe('套')
  expect(wrapper.get('.order-inline-matrix .matrix-set-detail').text()).toContain('共 6 件')
  expect(wrapper.get('.order-inline-matrix .matrix-set-detail').text()).toContain('裤子')
  line.configuration[0].sizeId='historical-size'
  await settle()
  expect(wrapper.get('.order-inline-matrix .matrix-set-detail').text()).toContain('档案配套已变化')
  expect(line.configuration[0].sizeId).toBe('historical-size')
})

test('切换款式前保护尚未提交的勾选，取消弹窗不会写入 PO', async () => {
  const state=await openPage()
  await state.open()
  state.pick()
  await state.selectStyle('31')
  state.pickedSpecs=['51/61']
  const confirm=vi.spyOn(Modal,'confirm').mockImplementation(()=>({destroy(){},update(){}}))
  try {
    state.selectStyle('32')
    expect(confirm.mock.lastCall[0].title).toBe('切换款式？')
    expect(state.styleId).toBe('31')
    expect(state.pickedSpecs).toEqual(['51/61'])
    state.closePicker()
    expect(state.stylePicker).toBe(false)
    expect(state.form.pos[0].lines).toHaveLength(0)
  } finally { confirm.mockRestore() }
})

test('分组内矩阵更新原明细并保护交付分配，明细视图使用相同数据', async () => {
  const state=await openPage()
  await state.open()
  state.form.pos[0].number='INLINE-MATRIX'
  state.pick()
  await state.selectStyle('31')
  state.pickedSpecs=['51/61']
  state.addLines()
  state.setLineQuantity(state.form.pos[0].lines.at(-1),100)
  await settle()
  const po=state.form.pos[0],line=po.lines[0],key=line.key
  po.deliveries=[{date:'2026-12-30',allocations:{[key]:40}}]
  await settle()
  const matrix=()=>wrapper.find('.order-inline-matrix').getComponent(SpecificationQuantityMatrix)
  expect(matrix().props('values')['51/61']).toBe(100)
  matrix().vm.$emit('change','51/61',39)
  await settle()
  expect(line.quantity).toBe(100)
  matrix().vm.$emit('change','51/61',60)
  await settle()
  expect(line.key).toBe(key)
  expect(line.quantity).toBe(60)
  expect(po.deliveries[0].allocations[key]).toBe(40)
  expect(wrapper.get('.order-spec-summary').text()).toContain('60 件')
  expect(matrix().props('cells').map(cell=>cell.key)).toEqual(['51/61'])
  matrix().vm.$emit('change','51/62',20)
  await settle()
  expect(po.lines.map(item=>item.quantity)).toEqual([60])
  expect(po.deliveries[0].allocations[key]).toBe(40)
  state.lineSizeFilter='61'
  await settle()
  expect(matrix().props('columns').map(column=>column.label)).toEqual(['S'])
  expect(wrapper.get('.matrix-filter-hint').text()).toContain('矩阵及其小计只包含当前筛选范围')
  expect(wrapper.get('.order-spec-summary').text()).toContain('60 件')
  state.lineSizeFilter=undefined
  await settle()
  matrix().vm.$emit('change','51/61',null)
  await settle()
  expect(line.quantity).toBe(60)
  expect(po.lines.map(item=>item.key)).toContain(key)
  expect(po.deliveries[0].allocations[key]).toBe(40)
})

test('矩阵输入未失焦时保存草稿仍提交最新数量', async () => {
  const state=await openPage()
  await state.open()
  state.form.customerId='21'
  state.form.pos[0].number='INLINE-SAVE'
  state.pick()
  await state.selectStyle('31')
  state.pickedSpecs=['51/61']
  state.addLines()
  state.setLineQuantity(state.form.pos[0].lines.at(-1),100)
  await settle()
  state.styleTabs[state.displayedGroups[0].key]='matrix'
  await settle()
  const input=wrapper.get('.order-inline-matrix input')
  input.element.focus()
  await input.setValue('240')
  await settle()
  await state.saveDraft()
  await settle()
  expect(fixture.post.mock.lastCall[1].pos[0].lines[0].quantity).toBe(240)
})

test('整单工艺方案按款式去重并包含其他 PO 的套装子款，单款时直接跳转', async () => {
  const state = await openPage()
  await state.open({ id:'42' })
  await settle()
  const actions=wrapper.findAll('footer.order-footer button').filter(button=>button.text().replace(/s/g,'')==='工艺方案')
  expect(actions).toHaveLength(1)
  await actions[0].trigger('click')
  await settle()
  const choices=Array.from(document.querySelectorAll('.order-process-styles button'))
  expect(choices).toHaveLength(3)
  choices.find(button=>button.textContent?.includes('套装子款')).click()
  await settle()
  expect(wrapper.vm.$router.currentRoute.value).toMatchObject({ name:'StyleProcessPlanManage',query:{styleId:'77'} })

  state.form.pos.splice(1)
  state.form.pos[0].lines.splice(0,1)
  await settle()
  await actions[0].trigger('click')
  await settle()
  expect(wrapper.vm.$router.currentRoute.value).toMatchObject({ name:'StyleProcessPlanManage',query:{styleId:'31'} })
})

test('查看已审核订单时点击打印，直接打开 PDF 模板并带入当前订单', async () => {
  const state = await openPage()
  await state.open({ id: '42' })
  await settle()

  const print = wrapper.findAll('footer.order-footer button').find(button => button.text().replace(/\s/g, '') === '打印')
  expect(print).toBeTruthy()
  await print.trigger('click')
  await settle()

  expect(wrapper.vm.$router.currentRoute.value).toMatchObject({
    name: 'PrintPdfmeComparison', query: { orderId: '42' },
  })
})

test('PO 自动显示订单地址，修改单个 PO 后保留独立地址并可回读', async () => {
  const state=await openPage()
  await state.open()
  state.form.customerId='21'
  state.form.pos[0].number='PO-1'
  state.form.destination='订单地址'
  state.form.destinationRegion={countryCode:'CN',regionId:'100',countryName:'中国',regionPath:'河北省'}
  await settle()
  const poRegion=()=>wrapper.findAllComponents(OrderDestinationRegion)[1]
  expect(poRegion().props('modelValue').regionId).toBe('100')
  expect(wrapper.find('.order-po-fields input[placeholder="填写详细地址"]').element.value).toBe('订单地址')
  state.addPo()
  state.form.pos[1].number='PO-2'
  await settle()
  expect(poRegion().props('modelValue').countryCode).toBe('CN')
  poRegion().vm.$emit('update:modelValue',{countryCode:'CN',regionId:'200'})
  await wrapper.find('.order-po-fields input[placeholder="填写详细地址"]').setValue('PO 独立地址')
  await settle()
  expect(state.form.destinationRegion.regionId).toBe('100')
  expect(state.form.pos[1].destinationRegion.regionId).toBe('200')
  expect(state.form.pos[1].destination).toBe('PO 独立地址')
  expect(wrapper.get('.order-po-card .order-style-card .order-section-heading').text()).toContain('PO PO-2')
  state.active='0'
  await settle()
  expect(poRegion().props('modelValue').regionId).toBe('100')
  expect(wrapper.get('.order-style-card .order-section-heading').text()).toContain('PO PO-1')
  // 两个 PO 都加入规格，验证地址随正常草稿保存及重新打开。
  for(const index of ['0','1']) {
    state.active=index
    await settle()
    state.pick()
    await settle()
    await state.selectStyle('31')
    await settle()
    state.pickedSpecs=state.pairs.map(pair=>String(pair.value))
    state.addLines()
    for (const line of state.po.lines.filter(line=>line.quantity===null)) state.setLineQuantity(line,1)
    await settle()
  }
  await state.saveDraft()
  await settle()
  expect(fixture.post.mock.lastCall[1].pos[1].destination).toBe('PO 独立地址')
  expect(fixture.post.mock.lastCall[1].pos[1].destinationRegion.regionId).toBe('200')
  await state.close()
  await settle()
  await state.open({id:'41'})
  await settle()
  state.active='1'
  await settle()
  expect(poRegion().props('modelValue').regionId).toBe('200')
  expect(wrapper.find('.order-po-fields input[placeholder="填写详细地址"]').element.value).toBe('PO 独立地址')
})


test('反审核后锁定所有 PO 默认交期和分批日期，数量仍可编辑', async()=>{
  const state=await openPage();fixture.releaseBrands();await state.open({id:'44'});await settle()
  const inputFor=(label)=>{const node=[...wrapper.element.querySelectorAll('.ant-form-item')].find(x=>x.querySelector('label')?.textContent.includes(label));return node?.querySelector('input')}
  expect(inputFor('默认交期').disabled).toBe(true)
  expect(inputFor('客户 PO 号').disabled).toBe(true)
  expect(wrapper.text()).toContain('改期请使用订单调整单')
  expect(wrapper.text()).not.toContain('新增交付批次')
  expect(wrapper.get('input[aria-label*="订购数量"]').element.disabled).toBe(false)
  state.active='1';await settle()
  expect(state.form.pos[1].deliveries[0].batchKey).toBe('stable-1')
  expect(inputFor('默认交期').disabled).toBe(true)
  expect(wrapper.get('input[placeholder="交付日期"]').element.disabled).toBe(true)
  expect(wrapper.text()).not.toContain('移除批次')
})
