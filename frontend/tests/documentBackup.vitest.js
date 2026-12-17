/*
 * 文件版本：1.1.0
 * 文件用途：验证单据异常恢复组件的时间、身份、清理和冲突边界。
 * 功能目的：避免误备份、跨账号恢复、丢失未完成输入、错误显示备份成功。
 * 设计思路：以虚拟时钟控制连续输入，隔离真实凭据及业务网络。
 * 实现方法：挂载实际组合函数，模拟存储事务，另以 Chrome 验证 IndexedDB。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/composables/useDocumentBackup.ts、frontend/src/utils/documentBackupHot.ts、frontend/src/utils/documentBackup.ts、frontend/vitest.config.ts。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY。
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
 * 文件用途：验证单据异常恢复组件的时间、身份、清理和冲突边界。
 * 文件版本：1.1.0
 * 功能目的：避免误备份、跨账号恢复、丢失未完成输入、错误显示备份成功。
 * 设计思路：以虚拟时钟控制连续输入，隔离真实凭据及业务网络。
 * 实现方法：挂载实际组合函数，模拟存储事务，另以 Chrome 验证 IndexedDB。
 * 依赖与引用：frontend/src/composables/useDocumentBackup.ts、frontend/src/utils/documentBackupHot.ts、frontend/src/utils/documentBackup.ts、frontend/vitest.config.ts。
 * 初始开发及最近修改：Codex，2026-12-15。当前责任人：JY。
 * 测试：2026-12-15，Codex，见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。
 */
import { expect, it, vi, beforeEach, afterEach } from 'vitest'
import { defineComponent, ref, nextTick, h, KeepAlive } from 'vue'
import { mount } from '@vue/test-utils'
import { useDocumentBackup } from '../src/composables/useDocumentBackup'
import * as store from '../src/utils/documentBackup'

// 在测试中手动划定热更新的起止，后台标签的激活与停用仍由真实 KeepAlive 触发。
const { hotPages } = vi.hoisted(() => ({ hotPages: vi.fn() }))
vi.mock('../src/utils/documentBackupHot', () => ({ hotPages }))
vi.mock('../src/utils/documentBackup', () => ({
  putBackup: vi.fn(), listBackups: vi.fn(), stageBackup: vi.fn(), removeBackup: vi.fn(),
}))
vi.mock('ant-design-vue', () => ({message:{ success:vi.fn(), warning:vi.fn() }}))
const row = { id:'new', key:'key', scope:'test', time:100, version:1, summary:'示例', payload:'{"name":"测试"}' }
let wrapper, backup, name, apply, prepare, allowed, editing
async function start({ prepareAction, cached = false } = {}) {
  name = ref('')
  allowed = true
  editing = false
  apply = vi.fn()
  prepare = vi.fn(prepareAction ?? (async () => apply))
  const editor = defineComponent({
    setup() {
      backup = useDocumentBackup({
        title:'单据示例', feature:'test', version:1, isOpen:()=>editing,
        allowed:()=>allowed, prepare,
        capture:()=> name.value ? { id:'new', summary:name.value, data:{name:name.value} } : undefined,
      })
      return () => null
    },
  })
  // 热更新重建后台页面时，Vue 先运行 mounted，切回时才收到 activated。
  // 通过外层缓存模拟切回激活，避免依赖组件私有字段。
  const visible = ref(true)
  const generation = ref(0)
  const tab = defineComponent({ setup: () => () => h(editor, { key:generation.value }) })
  wrapper = cached ? mount(defineComponent({
    setup: () => () => h(KeepAlive, null, { default: () => visible.value ? h(tab) : null }),
  })) : mount(editor)
  await vi.advanceTimersByTimeAsync(0)
  return { visible, generation }
}
beforeEach(() => {
  vi.useFakeTimers()
  vi.resetAllMocks()
  store.listBackups.mockResolvedValue([])
  store.removeBackup.mockResolvedValue()
  store.putBackup.mockResolvedValue()
  sessionStorage.setItem('userId','test-user')
})
afterEach(() => {
  wrapper?.unmount()
  sessionStorage.clear()
  vi.restoreAllMocks()
  vi.useRealTimers()
})

it('本机备份读取完成前，穿透入口可以识别等待状态', async () => {
  let finish
  store.listBackups.mockReturnValueOnce(new Promise(resolve=>{finish=resolve}))
  await start()
  expect(backup.checking.value).toBe(true)
  finish([])
  await vi.advanceTimersByTimeAsync(0)
  expect(backup.checking.value).toBe(false)
})

it('空白不备份，静置三秒后只提交最后的内容，撤销清理旧记录', async () => {
  await start()
  await vi.advanceTimersByTimeAsync(16000)
  expect(store.putBackup).not.toHaveBeenCalled()
  editing = true
  name.value = '第一步'
  await vi.advanceTimersByTimeAsync(2000)
  name.value = '第二步'
  await vi.advanceTimersByTimeAsync(2999)
  expect(store.putBackup).not.toHaveBeenCalled()
  await vi.advanceTimersByTimeAsync(1)
  expect(store.putBackup).toHaveBeenCalledTimes(1)
  expect(store.putBackup.mock.calls[0][0].payload).toBe('{"name":"第二步"}')
  expect(backup.status.value).toContain('本机已备份')
  name.value = ''
  await nextTick()
  expect(store.removeBackup).toHaveBeenCalledTimes(1)
})

it('持续修改时十五秒提交一次，保存清理后定时器不得复活旧副本', async () => {
  await start()
  for (let i=0; i<16; i++) {
    name.value = '步骤'+i
    await vi.advanceTimersByTimeAsync(1000)
  }
  expect(store.putBackup).toHaveBeenCalledTimes(1)
  backup.clear()
  await vi.advanceTimersByTimeAsync(20000)
  expect(store.putBackup).toHaveBeenCalledTimes(1)
  expect(store.removeBackup).toHaveBeenCalledTimes(1)
})

it('提交失败不能提示已备份，页面离开时暂存最后输入', async () => {
  await start()
  store.putBackup.mockRejectedValueOnce(new Error('quota'))
  name.value = '填写中'
  await vi.advanceTimersByTimeAsync(3000)
  expect(backup.status.value).toContain('失败')
  window.dispatchEvent(new Event('pagehide'))
  expect(store.stageBackup).toHaveBeenCalledOnce()
})

it('未登录或无权操作时，不读取匿名副本、不展示已撤权摘要', async () => {
  sessionStorage.clear()
  await start()
  expect(store.listBackups).not.toHaveBeenCalled()
  wrapper.unmount()
  sessionStorage.setItem('userId','test-user')
  store.listBackups.mockImplementation(async () => { allowed=false; return [row] })
  await start()
  expect(backup.dialog.open).toBe(false)
})

it('暂缓后再次打开对应单据可恢复，切换用户时不得应用', async () => {
  store.listBackups.mockResolvedValue([row])
  await start()
  expect(backup.dialog.open).toBe(true)
  backup.defer()
  expect(backup.intercept('other')).toBe(false)
  expect(backup.intercept('new')).toBe(true)
  prepare.mockImplementation(async () => { sessionStorage.setItem('userId','other'); return apply })
  await backup.restore()
  expect(apply).not.toHaveBeenCalled()
  expect(store.removeBackup).not.toHaveBeenCalled()
})

it('格式变更及业务版本冲突均保留原副本，确认放弃才删除', async () => {
  store.listBackups.mockResolvedValue([{...row,version:2}])
  await start()
  await backup.restore()
  expect(prepare).not.toHaveBeenCalled()
  expect(backup.dialog.error).toContain('不兼容')
  wrapper.unmount()
  store.listBackups.mockResolvedValue([row])
  await start()
  prepare.mockRejectedValue(new Error('构成已审核'))
  await backup.restore()
  expect(backup.dialog.error).toBe('构成已审核')
  expect(store.removeBackup).not.toHaveBeenCalled()
  await backup.discard()
  expect(store.removeBackup).toHaveBeenCalledWith('key')
  expect(backup.dialog.open).toBe(false)
})

it('同一标签暂缓后重新挂载不重复打扰，主动编辑仍会提示，恢复后再中断仍需保护', async () => {
  store.listBackups.mockResolvedValue([row])
  await start()
  expect(backup.dialog.open).toBe(true)
  backup.defer()
  wrapper.unmount()
  await start()
  expect(backup.dialog.open).toBe(false)
  expect(backup.intercept('new')).toBe(true)
  expect(backup.dialog.open).toBe(true)
  await backup.restore()
  expect(apply).toHaveBeenCalledOnce()
  wrapper.unmount()
  await start()
  expect(backup.dialog.open).toBe(true)
  expect(store.removeBackup).not.toHaveBeenCalled()
})

it('暂缓只针对当前账号、单据和备份时间，新内容和新标签仍会提醒', async () => {
  store.listBackups.mockResolvedValue([row])
  await start()
  backup.defer()
  wrapper.unmount()
  sessionStorage.setItem('userId','another-user')
  await start()
  expect(backup.dialog.open).toBe(true)
  wrapper.unmount()
  sessionStorage.setItem('userId','test-user')
  store.listBackups.mockResolvedValue([{...row,time:row.time+1}])
  await start()
  expect(backup.dialog.open).toBe(true)
  backup.defer()
  wrapper.unmount()
  sessionStorage.clear()
  sessionStorage.setItem('userId','test-user')
  await start()
  expect(backup.dialog.open).toBe(true)
})

it('暂缓最近一份不影响其他单据，临时标记不含输入或单据摘要', async () => {
  const other={...row,id:'second',key:'second',summary:'另一份',time:90}
  store.listBackups.mockResolvedValue([row,other])
  await start()
  backup.defer()
  wrapper.unmount()
  await start()
  expect(backup.dialog.summary).toBe(other.summary)
  expect(JSON.stringify(sessionStorage)).not.toContain('示例')
  expect(JSON.stringify(sessionStorage)).not.toContain('测试')
})


// 交接只能指向同一份本机内容，键和值均沿用正式账号范围。
const scope = JSON.stringify(['test-user','test'])
const hotRow = { ...row, scope, key:scope + ':new' }
it('前台编辑热更新时保存未到三秒的输入，原页重建后继续编辑且不闪弹窗', async () => {
  await start()
  editing = true
  name.value = '刚刚输入'
  await nextTick()
  const pages = new Map()
  hotPages.mockReturnValue(pages)
  wrapper.unmount()
  const staged = store.stageBackup.mock.calls[0][0]
  expect(staged.summary).toBe('刚刚输入')
  expect(JSON.stringify([...pages])).not.toContain('刚刚输入')
  store.listBackups.mockResolvedValue([staged])
  await start()
  expect(pages.size).toBe(0)
  expect(apply).toHaveBeenCalledOnce()
  expect(backup.dialog.open).toBe(false)
  expect(store.removeBackup).not.toHaveBeenCalled()
})

it('后台热更新不打断前台，切回相应缓存页才核验和恢复', async () => {
  const { visible, generation } = await start({ cached:true })
  editing = true
  name.value = '后台内容'
  await nextTick()
  visible.value = false
  await vi.advanceTimersByTimeAsync(0)
  const pages = new Map()
  hotPages.mockReturnValue(pages)
  const written = store.putBackup.mock.calls[0][0]
  store.listBackups.mockResolvedValue([written])
  // 保持外层功能标签处于后台，仅替换内部单据组件，模拟开发服务器推送新代码。
  generation.value++
  await vi.advanceTimersByTimeAsync(0)
  expect(store.listBackups).toHaveBeenCalledTimes(2)
  expect(backup.dialog.open).toBe(false)
  expect(prepare).not.toHaveBeenCalled()
  hotPages.mockReturnValue(undefined)
  editing = false
  visible.value = true
  await vi.advanceTimersByTimeAsync(0)
  expect(apply).toHaveBeenCalledOnce()
  expect(backup.dialog.open).toBe(false)
})

it('列表热更新或备份时间变化不主动弹窗，也不覆盖待处理的其他输入', async () => {
  store.listBackups.mockResolvedValue([hotRow])
  for (const position of [{}, {key:hotRow.key, time:hotRow.time-1}]) {
    hotPages.mockReturnValue(new Map([[scope,{active:true, url:location.href, ...position}]]))
    await start()
    expect(backup.dialog.open).toBe(false)
    expect(prepare).not.toHaveBeenCalled()
    expect(backup.intercept('new')).toBe(true)
    expect(backup.dialog.open).toBe(true)
    wrapper.unmount()
  }
})

it('刷新核验期间不闪弹窗，核验冲突才提示并保留本机副本', async () => {
  vi.spyOn(performance,'getEntriesByType').mockReturnValue([{ type:'reload' }])
  sessionStorage.setItem('zy:backup:reload:'+scope,JSON.stringify([hotRow.key,location.href]))
  store.listBackups.mockResolvedValue([hotRow])
  let fail
  await start({ prepareAction:() => new Promise((_, reject) => { fail=reject }) })
  expect(backup.dialog.busy).toBe(true)
  expect(backup.dialog.open).toBe(false)
  fail(new Error('已被修改'))
  await vi.advanceTimersByTimeAsync(0)
  expect(backup.dialog.open).toBe(true)
  expect(backup.dialog.error).toBe('已被修改')
  expect(apply).not.toHaveBeenCalled()
  expect(store.removeBackup).not.toHaveBeenCalled()
})
