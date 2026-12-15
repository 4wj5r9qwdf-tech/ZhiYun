/**
 * 文件用途：生产业务关联双入口回归，验证权限和保存时的参数。
 * 功能目的：避免跨工段选择丢失，防止普通档案编辑覆盖他人设置。
 * 设计思路与实现：挂载真实参数窗口和工序表单，以模拟数据核对联动及默认项。
 * 依赖与引用：ProductionBusinessLinks.vue、ProductionCatalogManage.vue。
 * 维护责任 JY，Codex 辅助，2026-12-15。验证记录见生产业务关联设置功能任务。
 */
import { afterEach, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { Modal } from 'ant-design-vue'
import Links from '../src/components/ProductionBusinessLinks.vue'
import Catalog from '../src/views/ProductionCatalogManage.vue'

const mock = vi.hoisted(() => ({request:vi.fn(),edit:true}))
vi.mock('../src/utils/foundation', () => ({foundationRequest:mock.request,foundationError:String}))
vi.mock('../src/utils/perms', () => ({can:key => key!=='system:config:edit'||mock.edit}))
let wrapper
afterEach(() => {
  wrapper?.unmount()
  vi.restoreAllMocks()
  mock.request.mockReset()
  document.body.innerHTML = ''
})
const actions=[{key:'relax',name:'松布',usage:'松布登记'},{key:'spread',name:'拉布',usage:'拉布记录'}]
async function start(edit=true) {
  mock.edit = edit
  mock.request.mockResolvedValueOnce({
    actions,operations:['11','12','13','14'].map(id=>({id,name:'工序'+id,code:'TEST'+id,stageId:id==='14'?'30':'20',stageName:id==='14'?'准备':'裁床',mnemonicCode:'GX'+id})),
    settings:{revision:3,operations:{relax:{ids:['11'],defaultId:'11'},spread:{ids:[],defaultId:''}}},
  })
  wrapper=mount(Links)
  await wrapper.get('button').trigger('click')
  await flushPromises()
  return wrapper.vm.$.setupState
}

it('直接回显已有工序及默认项，跨工段选择后所属工段自动去重，禁止跨业务重复使用',async()=>{
  const state=await start()
  expect(document.body.textContent).not.toContain('工段关联')
  expect(state.draft.operations.relax.defaultId).toBe('11')
  expect(state.stageNames('relax')).toBe('裁床')
  expect(state.operationOptions('spread')[0].options[0].disabled).toBe(true)
  expect(state.operationOptions('relax')[1].options[0].search).toContain('GX14')
  state.changeOperations('relax',['11','12','14'])
  expect(state.stageNames('relax')).toBe('裁床、准备')
  expect(state.draft.operations.relax.defaultId).toBe('11')
  state.changeOperations('relax',['12','14'])
  expect(state.missing.name).toBe('松布')
  await state.save()
  expect(mock.request).toHaveBeenCalledTimes(1)
  state.draft.operations.relax.defaultId='14'
  mock.request.mockResolvedValueOnce(state.source)
  await state.save()
  expect(mock.request).toHaveBeenLastCalledWith('put','/production/business-links',{revision:3,operations:{relax:{ids:['12','14'],defaultId:'14'},spread:{ids:[],defaultId:''}}})
  expect(state.open).toBe(false)
})

it('只读账号不可编辑或提交',async()=>{
  const state=await start(false)
  expect(wrapper.text()).toContain('查看关联')
  state.changeOperations('relax',[])
  expect(state.changed).toBe(false)
  expect(document.body.textContent).not.toContain('保存关联')
  await state.save()
  expect(mock.request).toHaveBeenCalledTimes(1)
})

it('并发冲突不自动覆盖，关闭窗口需确认',async()=>{
  const state=await start()
  state.changeOperations('spread',['14'])
  mock.request.mockRejectedValueOnce(new Error('配置已被修改'))
  await state.save()
  expect(state.error).toContain('配置已被修改')
  expect(state.draft.operations.spread.defaultId).toBe('14')
  const confirm=vi.spyOn(Modal,'confirm').mockImplementation(()=>({}))
  state.discard(false)
  expect(state.open).toBe(true)
  confirm.mock.calls[0][0].onOk()
  expect(state.open).toBe(false)
})

async function catalog(edit=true){
  mock.edit=edit
  const row={id:'11',revision:1,code:'T01',name:'人工松布',stageId:'20',status:'0',businessKey:'relax',businessName:'松布',linkRevision:3}
  mock.request.mockImplementation(async (method,url,data)=>{
    if(method!=='get') return {...row,...data}
    if(url.endsWith('/business-options'))return actions
    if(url.endsWith('/stage-options'))return [{id:'20',status:'0',name:'裁床',code:'T'}]
    if(url.endsWith('/next-code'))return {enabled:true,code:'T02'}
    return [row]
  })
  wrapper=mount(Catalog,{props:{kind:'operation'},global:{stubs:{FoundationTable:true,StandardListLayout:true,FoundationImport:true},directives:{businessFormKeyboard:{}}}})
  await flushPromises()
  return wrapper.vm.$.setupState
}
it('从工序资料改绑或解除明确提交版本，未动关联的普通保存不传变更',async()=>{
  const state=await catalog()
  for(const [choice,change] of [['relax',undefined],['spread',{key:'spread',revision:3}],[undefined,{key:'',revision:3}]]){
    state.edit(state.rows[0])
    await flushPromises()
    expect(state.form.businessKey).toBe('relax')
    state.form.businessKey=choice
    mock.request.mockClear()
    await state.save()
    expect(mock.request.mock.calls[0][2].businessLink).toEqual(change)
  }
})
it('工序新增和连续新增带入关联，普通新增不复用',async()=>{
  const state=await catalog()
  state.edit()
  await flushPromises()
  Object.assign(state.form,{name:'测试松布',stageId:'20',businessKey:'relax'})
  mock.request.mockClear()
  await state.save(true)
  expect(mock.request.mock.calls[0][2].businessLink.key).toBe('relax')
  expect(state.form.businessKey).toBe('relax')
  expect(state.form.id).toBeUndefined()
  state.edit()
  expect(state.form.businessKey).toBeUndefined()
})
it('无参数编辑权限的工序人员只能查看原关联',async()=>{
  const state=await catalog(false)
  state.edit(state.rows[0])
  await flushPromises()
  expect(state.canLink).toBe(false)
  expect(state.form.businessName).toBe('松布')
  expect(mock.request.mock.calls.some(c=>c[1].endsWith('/business-options'))).toBe(false)
  await state.save()
  expect(mock.request.mock.calls.find(c=>c[0]==='put')[2].businessLink).toBeUndefined()
})
