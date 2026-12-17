/*
 * 文件版本：1.0.0
 * 文件用途：在本机无头 Chrome 验证组织树实际页面交互。
 * 功能目的：补充模拟 DOM 测试，验证真实浏览器首次加载和重试。
 * 设计思路：临时独立浏览器配置，拦截全部同源业务 API 并返回测试数据。
 * 实现方法：通过 Chrome DevTools Protocol 导航并操作实际 Vue 页面。
 * 关键约束：仅使用模拟会话；不访问或写入真实业务接口；依赖运行中的本地 Vite。
 * 依赖与引用：frontend/tests/otherOrgTrees.vitest.js；Docs/功能任务/ZY-ERP-20261209-组织树加载排查.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-09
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
 * 文件用途：在本机无头 Chrome 验证组织树实际页面交互。
 * 文件版本：1.0.0
 * 功能目的：补充模拟 DOM 测试，验证真实浏览器首次加载和重试。
 * 设计思路：临时独立浏览器配置，拦截全部同源业务 API 并返回测试数据。
 * 实现方法：通过 Chrome DevTools Protocol 导航并操作实际 Vue 页面。
 * 关键约束：仅使用模拟会话；不访问或写入真实业务接口；依赖运行中的本地 Vite。
 * 依赖与引用：frontend/tests/otherOrgTrees.vitest.js；Docs/功能任务/ZY-ERP-20261209-组织树加载排查.md
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-组织树加载排查
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：无头 Chrome 模拟接口通过；真实账号验收待验证
 */
import { spawn } from 'node:child_process'
import { mkdtemp, readFile, rm } from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import assert from 'node:assert/strict'

// 独立临时浏览器配置，全部业务接口由内存测试数据接管，不连接业务数据库或复用员工会话。
const profile = await mkdtemp(path.join(os.tmpdir(), 'zy-org-browser-'))
const chrome = spawn(process.env.ZY_CHROME_BIN || '/usr/bin/google-chrome', ['--headless=new', '--no-sandbox', '--disable-gpu', '--disable-dev-shm-usage', '--no-first-run', '--disable-background-networking', '--disable-extensions', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore' })
const delay = ms => new Promise(resolve => setTimeout(resolve, ms))
let socket
try {
  let port
  for (let i = 0; i < 100; i++) { try { port = (await readFile(path.join(profile, 'DevToolsActivePort'), 'utf8')).split('\n')[0]; break } catch { await delay(50) } }
  assert.ok(port, '浏览器调试端口未启动')
  const pages = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json()
  socket = new WebSocket(pages.find(page => page.type === 'page').webSocketDebuggerUrl)
  await new Promise((resolve, reject) => { socket.onopen = resolve; socket.onerror = reject })
  let id = 0
  const pending = new Map(), calls = [], diagnostics = []
  let failOrg = false
  function send(method, params = {}) {
    const seq = ++id
    return new Promise((resolve, reject) => { pending.set(seq, { resolve, reject }); socket.send(JSON.stringify({ id: seq, method, params })) })
  }
  socket.onmessage = event => {
    const msg = JSON.parse(event.data)
    if (msg.id) { const p = pending.get(msg.id); if (p) { pending.delete(msg.id); msg.error ? p.reject(new Error(msg.error.message)) : p.resolve(msg.result) }; return }
    if (msg.method === 'Runtime.exceptionThrown') diagnostics.push(msg.params.exceptionDetails?.exception?.description || msg.params.exceptionDetails?.text); if (msg.method === 'Network.loadingFailed') diagnostics.push('Network: '+msg.params.errorText); if (msg.method !== 'Fetch.requestPaused') return
    const request = msg.params.request
    const endpoint = new URL(request.url).pathname.replace(/^\/api/, '')
    calls.push({ endpoint, method: request.method })
    const orgs = [{ orgId: 1, parentId: 0, orgName: '浏览器测试总部', orgCategory: '部门', status: '0' }, { orgId: 2, parentId: 1, orgName: '浏览器测试车间', orgCategory: '科室', status: '0' }]
    let response = { code: 200, data: [] }
    if (endpoint === '/system/profile/permissions') response.data = ['*']
    else if (endpoint === '/system/profile/info') response.data = { user_id: 'test-user', nick_name: '测试用户' }
    else if (endpoint === '/system/profile/messages/unread') response.data = 0
    else if (endpoint === '/public/company') response.data = { name: '浏览器测试公司' }
    else if (endpoint === '/system/org/list') response = failOrg ? { code: 500, msg: '测试加载失败' } : { code: 200, data: orgs }
    else if (endpoint === '/system/person/org-counts') response.data = { 1: 1, 2: 1 }
    else if (endpoint === '/system/customer/sales-options') response.data = [{ value: 'user1', label: '浏览器测试业务员', org_id: 2, org_name: '浏览器测试车间' }]
    else if (endpoint === '/system/customer/category-options') response.data = { rows: [], configured: true }
    else if (['/system/person/list', '/system/customer/list', '/system/role/list', '/system/post/list'].includes(endpoint)) response.data = { rows: [], total: 0 }
    else if (endpoint === '/system/org/manage-counts') response.data = {}
    void send('Fetch.fulfillRequest', { requestId: msg.params.requestId, responseCode: 200, responseHeaders: [{ name: 'Content-Type', value: 'application/json;charset=utf-8' }], body: Buffer.from(JSON.stringify(response)).toString('base64') })
  }
  await send('Page.enable'); await send('Runtime.enable'); await send('Network.enable')
  await send('Fetch.enable', { patterns: [{ urlPattern: 'http://127.0.0.1:5273/api/*' }] })
  await send('Page.addScriptToEvaluateOnNewDocument', { source: "try { sessionStorage.setItem('token','browser-fixture-token'); sessionStorage.setItem('userId','browser-fixture-user') } catch {}" })
  async function evaluate(expression) {
    const result = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })
    if (result.exceptionDetails) throw new Error(result.exceptionDetails.text)
    return result.result.value
  }
  async function waitFor(expression, label) {
    for (let i = 0; i < 150; i++) { if (await evaluate(expression)) return; await delay(80) }
    const excerpt = (await evaluate('document.body.innerText')).slice(0, 500)
    throw new Error(`${label} 未出现；当前页面: ${excerpt}; 位置: ${await evaluate('location.href')}; API: ${JSON.stringify(calls)}; 诊断: ${JSON.stringify(diagnostics)}`)
  }
  async function navigate(route) { await send('Page.navigate', { url: `http://127.0.0.1:5273${route}` }); await waitFor('document.readyState === "complete"', route) }
  async function clickByText(selector, text) { return evaluate(`(() => { const e=[...document.querySelectorAll(${JSON.stringify(selector)})].find(x=>x.textContent.replace(/\\s/g, '').includes(${JSON.stringify(text)}) && x.getClientRects().length); if(!e)return false; e.click(); return true })()`) }

  await navigate('/person/person-info')
  await waitFor(`document.querySelector('.org-tree-panel')?.innerText.includes('浏览器测试车间')`, '人员首屏组织树')
  assert.equal(await evaluate(`document.querySelectorAll('.org-tree-panel .ant-tree-title').length`), 2)
  console.log('人员信息：首次进入直接显示完整组织树')

  await navigate('/person/org')
  await waitFor(`document.querySelector('.org-tree-panel')?.innerText.includes('浏览器测试车间')`, '组织管理首屏组织树')
  await clickByText('.org-tree-panel .ant-tree-title', '浏览器测试车间')
  await waitFor(`document.querySelector('.org-tree-panel .ant-tree-node-selected')?.innerText.includes('浏览器测试车间')`, '组织节点选择')
  console.log('组织管理：首次进入显示组织树并可选择节点')

  await navigate('/order/customer')
  await waitFor(`document.querySelector('.customer-page') && [...document.querySelectorAll('button')].some(b=>b.innerText.replace(/\\s/g,'')==='新增')`, '客户页面')
  assert.equal(await clickByText('.customer-page button', '新增'), true)
  await waitFor(`!!document.querySelector('input[placeholder="从人员信息中选择"]')`, '客户新增表单')
  await evaluate(`document.querySelector('input[placeholder="从人员信息中选择"]').click()`)
  await waitFor(`[...document.querySelectorAll('.standard-tree-panel')].some(p=>p.innerText.includes('浏览器测试总部')&&p.innerText.includes('浏览器测试车间'))`, '客户业务员组织树')
  await waitFor(`document.body.innerText.includes('浏览器测试业务员')`, '客户业务员列表')
  console.log('客户档案：首次打开业务员选择器显示组织与人员')

  await navigate('/system/role')
  await waitFor(`[...document.querySelectorAll('button')].some(b=>b.innerText.includes('新增角色'))`, '角色页面')
  assert.equal(await clickByText('button', '新增角色'), true)
  await waitFor(`[...document.querySelectorAll('.ant-modal-title')].some(e=>e.innerText.includes('新增角色'))`, '角色新增')
  await evaluate(`(() => { const f=[...document.querySelectorAll('.ant-form-item')].find(x=>x.innerText.includes('数据范围')); const s=f.querySelector('.ant-select-selector'); s.dispatchEvent(new MouseEvent('mousedown',{bubbles:true})); })()`)
  await waitFor(`[...document.querySelectorAll('.ant-select-item-option')].some(e=>e.innerText.includes('自定义节点')&&e.getClientRects().length)`, '角色自定义选项')
  assert.equal(await clickByText('.ant-select-item-option', '自定义节点'), true)
  await waitFor(`document.body.innerText.includes('选择数据范围节点') && [...document.querySelectorAll('.ant-tree-title')].some(e=>e.innerText.includes('浏览器测试车间'))`, '角色组织树')
  console.log('角色管理：首次选择自定义范围即显示组织树')

  failOrg = true
  await navigate('/person/org')
  await waitFor(`document.querySelector('.org-tree-panel')?.innerText.includes('组织架构加载失败')`, '组织错误提示')
  failOrg = false
  assert.equal(await clickByText('.org-tree-panel button', '重试'), true)
  await waitFor(`document.querySelector('.org-tree-panel')?.innerText.includes('浏览器测试车间')`, '组织错误重试')
  console.log('组织管理：加载失败后页面内重试恢复')
  assert.ok(calls.filter(c => c.endpoint === '/system/org/list').length >= 5)
  assert.deepEqual(calls.filter(c => c.method !== 'GET'), [])
  console.log('验证完成：全部业务接口为测试数据，无真实业务写入')
} finally {
  socket?.close(); chrome.kill('SIGTERM'); await delay(300); await rm(profile, { recursive: true, force: true })
}
