/*
 * 文件版本：1.0.0
 * 文件用途：集中实现前端index请求或共享处理能力。
 * 功能目的：处理 ERP 业务请求、登录核验与失效响应。
 * 设计思路：分离登录请求与业务请求，统一识别业务码和 HTTP 状态码。
 * 实现方法：仅补发中断的 GET 读取，写操作由用户重新确认。
 * 关键约束：不得伪造业务成功或改变服务端数据口径。
 * 依赖与引用：Docs/规范/前端规范.md；Docs/API/API文档.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
// 文件用途：集中实现前端index请求或共享处理能力。
// 文件版本：1.0.0
// 功能目的：处理 ERP 业务请求、登录核验与失效响应。
// 设计思路：分离登录请求与业务请求，统一识别业务码和 HTTP 状态码。
// 实现方法：仅补发中断的 GET 读取，写操作由用户重新确认。
// 关键约束：不得伪造业务成功或改变服务端数据口径。
// 依赖与引用：Docs/规范/前端规范.md；Docs/API/API文档.md
// 初始开发人员：JY（织云项目自研内容）
// 初始开发时间：待追溯（不以补录时间代替原始开发时间）
// 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
// 既有修改人员：JY
// AI辅助工具：Codex（智能体）
// 既有修改时间：2026-11-20
// 修改标记：ZY-ERP-20261120-注释整理；补齐文件说明和业务逻辑注释，不改变运行行为
// 既有测试时间：本次整理未执行功能测试
// 测试人员：本次整理未执行
// 测试状态：待功能回归；历史测试记录待追溯
// 测试范围与记录位置：本次为注释/元信息整理；见 Docs/功能任务/ZY-ERP-20261120-既有功能注释整理.md
// 最近修改人员：JY（Codex 辅助）；最近修改时间：2026-12-15
// 修改标记：ZY-ERP-20261215-登录失效恢复；最近测试时间、人员及结果见 Docs/功能任务/ZY-ERP-20261215-登录失效恢复.md
import axios, { type InternalAxiosRequestConfig } from 'axios'
import { lockedPage, requireLogin } from '../utils/sessionRecovery'

// RuoYi-Vue-Plus 6.x 登录客户端ID（sys_client 表 pc 客户端，登录与请求都要带）
export const CLIENT_ID = 'e5cd7e4891bf95d1d19206ce24a7b32e'

// 后端地址（开发阶段直连，代理见 vite.config.ts）
const api = axios.create({
  baseURL: '/api',
  timeout: 10000,
})

// 登录与身份核验独立发送，临时令牌在确认身份前不能被后台轮询或业务请求使用。
export const loginApi = axios.create({ baseURL: '/api', timeout: 10000, headers: { clientid: CLIENT_ID } })

api.interceptors.request.use((config) => {
  if (lockedPage.value) throw new Error('登录已失效，请重新登录')
  const token = sessionStorage.getItem('token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  config.headers.clientid = CLIENT_ID
  return config
})

// 不自动重放保存、审核、上传等操作。原登录恢复后，只为被中断的读取补发一次请求。
async function unauthorized(config: InternalAxiosRequestConfig & { retriedAfterLogin?: boolean }) {
  if (config.url === '/auth/logout') throw new Error('已退出登录')
  const page = requireLogin(config.headers.Authorization as string | undefined)
  if (page && config.method === 'get' && !config.retriedAfterLogin) {
    await page.resumed
    config.retriedAfterLogin = true
    return api.request(config)
  }
  throw new Error('登录已失效，本次操作未完成，请重新操作')
}

// 普通业务接口通常以 HTTP 200 返回业务码 401，下载接口还可能将 JSON 封装为 Blob。
api.interceptors.response.use(
  async (res) => {
    let body = res.data
    if (body instanceof Blob && body.type.includes('json')) {
      try { body = JSON.parse(await body.text()) } catch { /* 非错误信封仍交给下载调用方。 */ }
    }
    if (body?.code === 401 || body?.code === '401') return unauthorized(res.config)
    return res.data
  },
  (err) => {
    // 无权限、网络中断和服务重启均不能作为账号失效的依据。
    if (err.response?.status === 401 && err.config) return unauthorized(err.config)
    return Promise.reject(err)
  },
)

export default api
