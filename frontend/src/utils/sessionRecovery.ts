/*
 * 文件版本：1.0.0
 * 文件用途：在当前标签页内协调登录失效、重新认证和编辑现场恢复。
 * 功能目的：原账号重新登录后继续填写单据，同时隔离其他账号。
 * 设计思路：保留已挂载页面和弹窗，仅在内存中记录页面所属用户及原地址，不序列化业务表单。
 * 实现方法：按请求令牌去重，锁定时由 App 显示全屏登录页，重新核验身份与权限后恢复。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：frontend/src/App.vue、frontend/src/views/Login.vue、frontend/src/api/index.ts、frontend/src/router/index.ts
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
// 文件用途：在当前标签页内协调登录失效、重新认证和编辑现场恢复。
// 文件版本：1.0.0
// 功能目的：原账号重新登录后继续填写单据，同时隔离其他账号。
// 设计思路：保留已挂载页面和弹窗，仅在内存中记录页面所属用户及原地址，不序列化业务表单。
// 实现方法：按请求令牌去重，锁定时由 App 显示全屏登录页，重新核验身份与权限后恢复。
// 依赖与引用：frontend/src/App.vue、frontend/src/views/Login.vue、frontend/src/api/index.ts、frontend/src/router/index.ts
// 初始开发及最近修改：JY（Codex 辅助），2026-12-15；当前责任人：JY
// 修改标记、测试范围与记录：Docs/功能任务/ZY-ERP-20261215-登录失效恢复.md
import { shallowRef } from 'vue'

interface LockedPage {
  owner: string
  url: string
  title: string
  position: number
  resumed: Promise<void>
  resume: () => void
}

export const lockedPage = shallowRef<LockedPage>()
// 只在成功进入业务路由后记录身份。冷启动权限加载失败时尚未打开单据，直接走普通登录。
let pageOwner = ''
export function rememberPageOwner(userId: string | null) {
  pageOwner = userId || ''
}

function warnOnUnload(event: BeforeUnloadEvent) {
  // 刷新或关闭将释放内存里的单据，交由浏览器提示确认。
  event.preventDefault()
  event.returnValue = true
}

function keepLoginVisible(event: PopStateEvent) {
  const page = lockedPage.value
  if (!page) return
  // 拦住后退、前进，防止底层路由的离开确认框与登录页争夺焦点。
  event.stopImmediatePropagation()
  const delta = page.position - event.state?.position
  if (delta) window.history.go(delta)
}

export function requireLogin(authorization: string | undefined) {
  const current = sessionStorage.getItem('token')
  // 已换发令牌后才到达的旧 401 不得清除新会话。并行失效的请求共用本次登录。
  if (lockedPage.value) return lockedPage.value
  if (authorization !== (current ? 'Bearer ' + current : undefined)) return
  sessionStorage.removeItem('token')
  sessionStorage.removeItem('userId')
  if (!pageOwner) return

  let resume!: () => void
  const resumed = new Promise<void>(resolve => { resume = resolve })
  lockedPage.value = {
    owner: pageOwner, url: location.pathname + location.search + location.hash,
    title: document.title, position: history.state?.position, resumed, resume,
  }
  // 只替换地址栏，Vue Router 仍持有原路由，避免触发离开守卫或销毁编辑组件。
  history.replaceState(history.state, '', '/login')
  document.title = '织云 ERP - 重新登录'
  window.addEventListener('beforeunload', warnOnUnload)
  window.addEventListener('popstate', keepLoginVisible, true)
  return lockedPage.value
}

function releaseGuards() {
  window.removeEventListener('beforeunload', warnOnUnload)
  window.removeEventListener('popstate', keepLoginVisible, true)
}

export function resumePage() {
  const page = lockedPage.value
  // 仅允许已核验的原用户恢复，其他账号不得重新展示旧组件。
  if (!page || sessionStorage.getItem('userId') !== page.owner) return
  history.replaceState(history.state, '', page.url)
  document.title = page.title
  releaseGuards()
  lockedPage.value = undefined
  page.resume()
}

export function discardPage() {
  if (!window.confirm('切换账号会放弃本页所有未保存的内容，确定继续吗？')) return
  // 始终保持遮挡，整页重新载入后旧组件和等待中的查询一起销毁。
  releaseGuards()
  window.location.replace('/login')
}
