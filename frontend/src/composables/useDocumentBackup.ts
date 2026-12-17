/*
 * 文件版本：1.1.0
 * 文件用途：公共单据自动备份、异常恢复与生命周期管理。
 * 功能目的：异常中断后继续录入，不触发业务保存、发号或审核。
 * 设计思路：业务页面只返回可备份的已应用字段，恢复前重新读取来源与权限，核验后一次性应用。
 * 实现方法：静置 3 秒、连续 15 秒及页面离开时写入，刷新优先恢复，重新进入询问。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：frontend/src/utils/documentBackup.ts、frontend/src/utils/documentBackupHot.ts、frontend/src/components/DocumentRecovery.vue、前端规范。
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
// 文件用途：公共单据自动备份、异常恢复与生命周期管理。
// 文件版本：1.1.0
// 功能目的：异常中断后继续录入，不触发业务保存、发号或审核。
// 设计思路：业务页面只返回可备份的已应用字段，恢复前重新读取来源与权限，核验后一次性应用。
// 实现方法：静置 3 秒、连续 15 秒及页面离开时写入，刷新优先恢复，重新进入询问。
// 2026-12-15，Codex：按浏览器标签、账号、功能与单据记录暂缓时间，重载列表不重复弹出同一份备份。
// 2026-12-15，Codex：识别开发热更新导致的同页重建。自动恢复在校验通过前不弹窗，冲突保留人工处理。
// 2026-12-15，Codex：提供只读检查状态，让单据穿透入口等自动恢复结束后再决定是否加载。
// 依赖与引用：frontend/src/utils/documentBackup.ts、frontend/src/utils/documentBackupHot.ts、frontend/src/components/DocumentRecovery.vue、前端规范。
// 初始开发及最近修改：Codex，2026-12-15。当前责任人：JY。
// 测试：2026-12-15，Codex，范围及结果见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。
import { onActivated, onBeforeUnmount, onDeactivated, onMounted, reactive, readonly, ref, watch } from 'vue'
import { message } from 'ant-design-vue'
import { listBackups, putBackup, removeBackup, stageBackup, type BackupRecord } from '../utils/documentBackup'
import { hotPages, type HotPage } from '../utils/documentBackupHot'

interface BackupOptions<T> {
  feature: string
  title: string
  version: number
  isOpen: () => boolean
  allowed: (id: string) => boolean
  capture: () => { id: string; summary: string; data: T } | undefined
  // 异步校验完成后返回应用函数。网络失败或版本冲突时不得改变现有页面。
  prepare: (data: T, id: string) => Promise<() => void>
}

export function useDocumentBackup<T>(options: BackupOptions<T>) {
  // 固定在组件创建时的账号，退出清理 sessionStorage 时仍能完成该账号最后一次备份。
  const owner = sessionStorage.getItem('userId')
  const scope = JSON.stringify([owner, options.feature])
  const marker = 'zy:backup:reload:' + scope
  const status = ref('')
  const pending = new Map<string, BackupRecord>()
  const dialog = reactive({ title: options.title, open: false, busy: false, summary: '', time: 0, error: '' })
  let candidate: BackupRecord | undefined
  let current: BackupRecord | undefined
  let saved: BackupRecord | undefined
  let idle: ReturnType<typeof setTimeout> | undefined
  let limit: ReturnType<typeof setTimeout> | undefined
  const checking = ref(!!owner)
  // 缓存标签在后台也会热更新。交接其激活状态及最近一次可见地址，避免把后台弹窗挂到当前页面。
  let active = true
  let activeUrl = location.href
  let replacement: HotPage | undefined
  let disposed = false
  const sameOwner = () => !!owner && owner === sessionStorage.getItem('userId')
  function cancelTimers() {
    clearTimeout(idle)
    clearTimeout(limit)
    idle = limit = undefined
  }

  function showSaved(time: number) {
    status.value = '本机已备份 ' + new Date(time).toLocaleTimeString('zh-CN', { hour12: false })
  }

  function flush() {
    cancelTimers()
    const row = current
    if (!row || row === saved) return
    void putBackup(row).then(() => {
      if (current !== row) return
      saved = row
      showSaved(row.time)
    }).catch(() => {
      if (current === row) status.value = '本机备份失败，请及时保存'
    })
  }

  function clear() {
    cancelTimers()
    const row = current
    current = saved = undefined
    status.value = ''
    if (row) void removeBackup(row.key).catch(() => message.warning('本机备份清理失败，请核对后再恢复'))
  }

  // 用不可变 JSON 快照隔离后续输入，排除组件引用、网络状态和临时选择器。
  watch(() => {
    if (!owner) return
    const snapshot = options.capture()
    if (!snapshot) return
    return { id: snapshot.id, summary: snapshot.summary, payload: JSON.stringify(snapshot.data) }
  }, snapshot => {
    if (!snapshot) {
      // 撤销到原值也要清掉副本。关闭或切换页面则保留，只有明确保存、放弃才主动清理。
      if (current && options.isOpen() && sameOwner() && options.allowed(current.id)) clear()
      return
    }
    if (!sameOwner() || !options.allowed(snapshot.id)) return
    // 刷新恢复本身不产生新备份，保留上一次真实输入的时间。
    if (current && current.id === snapshot.id && current.payload === snapshot.payload) return
    if (current && current.id !== snapshot.id) { flush(); current = saved = undefined }
    current = { ...snapshot, scope, key: scope + ':' + snapshot.id, version: options.version, time: Date.now() }
    status.value = '等待本机备份'
    clearTimeout(idle)
    idle = setTimeout(flush, 3000)
    limit ??= setTimeout(flush, 15000)
  })

  // 只暂缓本标签内同一份副本的自动提示。新备份或新标签仍提醒，手动打开单据始终经过 intercept。
  const deferredKey = (id: string) => 'zy:backup:deferred:' + scope + ':' + id
  function deferred(row: BackupRecord) {
    try { return sessionStorage.getItem(deferredKey(row.id)) === String(row.time) }
    catch { return false }
  }

  function rememberDeferral(row: BackupRecord, defer: boolean) {
    // 不复制摘要、字段和凭据。临时标记不可用时仍以保护输入为先，不影响正式备份及恢复。
    try {
      if (defer) sessionStorage.setItem(deferredKey(row.id), String(row.time))
      else sessionStorage.removeItem(deferredKey(row.id))
    } catch { /* 浏览器禁止写临时存储时，重载后可能再次提示。 */ }
  }

  function defer() {
    if (dialog.busy || !candidate) return
    if (sameOwner()) rememberDeferral(candidate, true)
    dialog.open = false
  }

  function present(row: BackupRecord) {
    candidate = row
    Object.assign(dialog, { open: true, summary: row.summary, time: row.time, error: '' })
  }

  // 进入已有副本的特定单据时也要提醒，不能用空表单覆盖另一份尚未处理的副本。
  function intercept(id: string) {
    // 首次读取有延迟时，不能抢先打开编辑器覆盖本机尚未检查的内容。
    if (checking.value) { message.info('正在检查本机备份，请稍后再试'); return true }
    const row = pending.get(id)
    if (!row || !sameOwner() || !options.allowed(id)) return false
    present(row)
    return true
  }

  // 主动恢复与同页自动恢复经过相同的身份、权限、格式及服务端版本校验。
  // 自动恢复期间不先打开对话框，防止网络稍慢时误以为需要操作。
  async function recover(row: BackupRecord, quiet = false) {
    if (dialog.busy || !sameOwner() || !active || disposed || options.isOpen()) return
    dialog.busy = true
    try {
      if (row.version !== options.version) throw new Error('备份格式与当前版本不兼容，已保留原备份。')
      if (!options.allowed(row.id)) throw new Error('当前账号已无编辑权限。')
      const apply = await options.prepare(JSON.parse(row.payload), row.id)
      // 等待服务端期间可能已登出、换页或手动打开其他单据。
      if (!sameOwner() || disposed || !active || options.isOpen() || !options.allowed(row.id)) return
      apply()
      rememberDeferral(row, false)
      pending.delete(row.id)
      current = saved = row
      showSaved(row.time)
      dialog.open = false
      if (!quiet) message.success('已恢复本机备份，请核对后保存')
    } catch (error) {
      // 校验失败时保留原始备份和重试入口，不能在已切换的账号、其他页面或新编辑器上弹出摘要。
      if (!sameOwner() || disposed || !active || options.isOpen() || !options.allowed(row.id)) return
      present(row)
      dialog.error = error instanceof Error && !(error instanceof SyntaxError || error instanceof TypeError)
        ? error.message : '无法读取备份，请核对数据或稍后重试。'
    } finally { dialog.busy = false }
  }

  async function restore() {
    if (candidate) await recover(candidate)
  }

  async function discard() {
    const row = candidate
    if (!row || dialog.busy || !sameOwner()) return
    dialog.busy = true
    try {
      await removeBackup(row.key)
      rememberDeferral(row, false)
      pending.delete(row.id)
      dialog.open = false
    } catch { dialog.error = '清除失败，请稍后重试。' }
    finally { dialog.busy = false }
  }

  // 保留最后一次尚未完成异步写入的修改，避免重建后的读取抢在 IndexedDB 写入之前。
  function stageLatest() {
    if (current && current !== saved) {
      try { stageBackup(current) } catch { /* 同步暂存不可用时仍尝试异步写入。 */ }
    }
  }

  function leave() {
    if (!current) return
    stageLatest()
    try {
      // 标签页标记只记录键。普通重新进入、换账号和其他路由都不能静默恢复。
      if (active && sameOwner()) sessionStorage.setItem(marker, JSON.stringify([current.key, location.href]))
    } catch { /* 同步存储可能已满，仍尝试提交 IndexedDB。 */ }
    flush()
  }
  function visibility() { if (document.hidden) flush() }

  // 热更新只复原刚才正在编辑的同一份输入。列表不因代码更新主动询问其他备份，
  // 用户点新增或编辑时仍由 intercept 核对。离开页面或又发生热更新时，保留交接位置。
  async function resumeEditor() {
    if (!replacement || !active || disposed || !sameOwner() || options.isOpen()) return
    const page = replacement
    const row = [...pending.values()].find(item => item.key === page.key && item.time === page.time)
    if (row && page.url === location.href && options.allowed(row.id)) await recover(row, true)
    if (active) replacement = undefined
  }

  onMounted(async () => {
    if (!owner) return
    document.addEventListener('visibilitychange', visibility)
    window.addEventListener('pagehide', leave)
    try {
      // 必须在异步读取前取走一次性标记，避免新一次挂载复用旧编辑位置。
      replacement = hotPages()?.get(scope)
      hotPages()?.delete(scope)
      if (replacement) {
        active = replacement.active
        activeUrl = replacement.url
      }
      const previous = sessionStorage.getItem(marker)
      sessionStorage.removeItem(marker)
      const rows = await listBackups(scope)
      if (disposed || !sameOwner()) return
      for (const row of rows) if (options.allowed(row.id)) pending.set(row.id, row)
      if (!active || options.isOpen() || !pending.size) return
      if (replacement) return await resumeEditor()
      const reload = performance.getEntriesByType('navigation')[0] as PerformanceNavigationTiming | undefined
      const exact = reload?.type === 'reload' && rows.find(row => pending.has(row.id) && previous === JSON.stringify([row.key, location.href]))
      // 编辑中按 F5 直接核验原单。普通进入功能才询问是否恢复其他未暂缓的副本。
      if (exact) return await recover(exact)
      const row = rows.find(item => pending.has(item.id) && !deferred(item))
      if (row) present(row)
    } catch { message.warning('无法读取本机备份，请及时手动保存') }
    finally { checking.value = false }
  })
  onActivated(() => {
    active = true
    activeUrl = location.href
    // 首次激活时读取尚未完成，由 onMounted 继续。后台已经完成读取时，在切回本标签后再核验。
    if (!checking.value && replacement) {
      checking.value = true
      void resumeEditor().finally(() => { checking.value = false })
    }
  })
  onDeactivated(() => { active = false; flush() })
  onBeforeUnmount(() => {
    disposed = true
    const pages = hotPages()
    // 激活页已有的确认弹窗仍要保留。后台页只交接自己的位置，绝不借用当前前台地址。
    if (pages && sameOwner() && (!active || !dialog.open)) {
      stageLatest()
      pages.set(scope, { active, url: active ? location.href : activeUrl,
        key: current?.key ?? replacement?.key, time: current?.time ?? replacement?.time })
    }
    flush()
    document.removeEventListener('visibilitychange', visibility)
    window.removeEventListener('pagehide', leave)
  })
  return { status, dialog, checking:readonly(checking), clear, flush, intercept, defer, restore, discard }
}
