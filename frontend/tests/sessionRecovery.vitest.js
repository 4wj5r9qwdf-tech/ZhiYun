/*
 * 文件版本：1.0.0
 * 文件用途：验证登录失效处理、原页面恢复和业务请求重试边界。
 * 功能目的：避免误退登录、丢失未保存内容和重复提交业务操作。
 * 设计思路：模拟 Axios 适配器返回的两种 401 与普通失败，校验地址、会话和请求次数。
 * 实现方法：仅使用测试环境的虚构身份，与开发数据库和真实登录解耦。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/api/index.ts、frontend/src/utils/sessionRecovery.ts、frontend/vitest.config.ts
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
/*
 * 文件用途：验证登录失效处理、原页面恢复和业务请求重试边界。
 * 文件版本：1.0.0
 * 功能目的：避免误退登录、丢失未保存内容和重复提交业务操作。
 * 设计思路：模拟 Axios 适配器返回的两种 401 与普通失败，校验地址、会话和请求次数。
 * 实现方法：仅使用测试环境的虚构身份，与开发数据库和真实登录解耦。
 * 依赖与引用：frontend/src/api/index.ts、frontend/src/utils/sessionRecovery.ts、frontend/vitest.config.ts
 * 初始开发及最近修改：JY（Codex 辅助），2026-12-15；当前责任人：JY
 * 修改标记、测试范围与记录：Docs/功能任务/ZY-ERP-20261215-登录失效恢复.md
 */
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import api from '../src/api'
import { lockedPage, rememberPageOwner, resumePage } from '../src/utils/sessionRecovery'

const url = '/rd/style-process-plans?styleId=42#edit'
function authenticate(id = 'owner', token = 'new') {
  sessionStorage.setItem('token', token)
  sessionStorage.setItem('userId', id)
}

beforeEach(() => {
  history.replaceState({ position: 2 }, '', url)
  authenticate('owner', 'old')
  rememberPageOwner('owner')
})
afterEach(() => {
  authenticate()
  resumePage()
  rememberPageOwner(null)
  sessionStorage.clear()
})

function statusFailure(status) {
  return async config => { throw { config, response: { status } } }
}

it.each(['post', 'put', 'delete', 'patch'])('业务 401 保护原页，%s 不得重发', async method => {
  const adapter = vi.fn(async config => ({ config, status: 200, data: { code: 401 } }))
  await expect(api.request({ method, url: '/test', adapter })).rejects.toThrow('登录已失效')
  expect(location.pathname).toBe('/login')
  expect(sessionStorage.getItem('token')).toBeNull()
  authenticate('another')
  resumePage()
  expect(lockedPage.value?.owner).toBe('owner')
  authenticate()
  resumePage()
  expect(location.pathname + location.search + location.hash).toBe(url)
  expect(adapter).toHaveBeenCalledTimes(1)
})

it('并发 HTTP 401 和下载 JSON 401 共用登录，恢复时每个查询只补发一次', async () => {
  const headers = []
  const adapter = async config => {
    headers.push(config.headers.Authorization)
    if (config.headers.Authorization === 'Bearer new') return { config, data: { code: 200 } }
    if (config.url === '/one') return statusFailure(401)(config)
    return { config, data: new Blob(['{"code":"401"}'], { type: 'application/json' }) }
  }
  const requests = Promise.all(['/one','/two'].map(path => api.get(path, { adapter })))
  await vi.waitFor(() => expect(lockedPage.value?.owner).toBe('owner'))
  const login = lockedPage.value
  await expect(api.post('/other', null, { adapter })).rejects.toThrow('登录已失效')
  expect(lockedPage.value).toBe(login)
  authenticate()
  resumePage()
  expect(await requests).toEqual([{ code: 200 }, { code: 200 }])
  expect(headers).toEqual(['Bearer old','Bearer old','Bearer new','Bearer new'])
})

it('对无权限、网关异常、断网和主动退出不弹出重新登录', async () => {
  for (const status of [403, 502, 503]) {
    await expect(api.get('/test', { adapter: statusFailure(status) })).rejects.toBeDefined()
  }
  await expect(api.get('/test', { adapter: async () => { throw new Error('断网') } })).rejects.toThrow('断网')
  await expect(api.post('/auth/logout', null, { adapter: statusFailure(401) })).rejects.toThrow()
  expect(lockedPage.value).toBeUndefined()
  expect(sessionStorage.getItem('token')).toBe('old')
})

it('新登录建立之后到达的旧请求不能再清理令牌', async () => {
  const adapter = async config => {
    authenticate()
    return { config, data: { code: 401 } }
  }
  await expect(api.get('/late', { adapter })).rejects.toThrow()
  expect(lockedPage.value).toBeUndefined()
  expect(sessionStorage.getItem('token')).toBe('new')
})

it('首次进入时失效由路由转普通登录，不创建空的待恢复页面', async () => {
  rememberPageOwner(null)
  await expect(api.get('/test', { adapter: statusFailure(401) })).rejects.toThrow()
  expect(lockedPage.value).toBeUndefined()
  expect(sessionStorage.getItem('token')).toBeNull()
})
