/*
 * 文件版本：1.0.0
 * 文件用途：在本机无头 Chrome 验证功能模板新增和选择示例。
 * 功能目的：验证真实浏览器填写、引用选择、跨页和编辑回显。
 * 设计思路：临时独立浏览器配置，拦截全部同源业务 API 并返回测试数据。
 * 实现方法：通过 Chrome DevTools Protocol 导航并操作实际 Vue 页面。
 * 关键约束：仅使用模拟会话；不访问或写入真实业务接口；依赖运行中的本地 Vite。
 * 依赖与引用：frontend/tests/systemTemplateCreate.vitest.js；Docs/功能任务/ZY-ERP-20261209-功能模板新增与选择示例完善.md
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
 * 文件用途：在本机无头 Chrome 验证功能模板新增和选择示例。
 * 文件版本：1.0.0
 * 功能目的：验证真实浏览器填写、引用选择、跨页和编辑回显。
 * 设计思路：临时独立浏览器配置，拦截全部同源业务 API 并返回测试数据。
 * 实现方法：通过 Chrome DevTools Protocol 导航并操作实际 Vue 页面。
 * 关键约束：仅使用模拟会话；不访问或写入真实业务接口；依赖运行中的本地 Vite。
 * 依赖与引用：frontend/tests/systemTemplateCreate.vitest.js；Docs/功能任务/ZY-ERP-20261209-功能模板新增与选择示例完善.md
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板新增与选择示例完善
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：无头 Chrome 模拟接口通过；真实账号验收待验证
 */
import { spawn } from 'node:child_process'
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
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
  async function screenshot(name) { if (process.env.ZY_TEMPLATE_SCREENSHOT_DIR) await writeFile(path.join(process.env.ZY_TEMPLATE_SCREENSHOT_DIR, name), Buffer.from((await send('Page.captureScreenshot',{format:'png'})).data,'base64')) }

  await send('Emulation.setDeviceMetricsOverride', { width:1440, height:900, deviceScaleFactor:1, mobile:false })
  await navigate('/system/template')
  await waitFor(`document.querySelector('.tpl-container') && [...document.querySelectorAll('button')].some(b=>b.innerText.replace(/\\s/g,'')==='新增')`, '功能模板')
  assert.equal(await evaluate(`[...document.querySelectorAll('.filter-bar button')].some(b=>b.innerText.replace(/\\s/g,'')==='新增页面模式二')`), false)
  assert.equal(await clickByText('.filter-bar button', '更多样式示例'), true)
  await waitFor(`[...document.querySelectorAll('button')].some(b=>b.getClientRects().length && b.innerText.replace(/\\s/g,'')==='体验分区新增')`, '更多样式中的分区新增')
  assert.equal(await clickByText('button', '体验分区新增'), true)
  await waitFor(`document.querySelector('.mode-two-layout')?.getClientRects().length`, '模式二弹窗')
  assert.equal(await clickByText('.mode-two-footer button', '取消'), true)
  await waitFor(`!document.querySelector('.mode-two-layout')?.getClientRects().length`, '模式二关闭')
  assert.equal(await clickByText('.filter-bar button', '新增'), true)
  await waitFor(`!!document.querySelector('.basic-form-intro') && document.querySelector('.basic-form-intro').getClientRects().length`, '新增弹窗')
  async function setInput(selector, value) {
    assert.equal(await evaluate(`(()=>{const el=document.querySelector(${JSON.stringify(selector)});if(!el)return false;Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(el,${JSON.stringify(value)});el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));return true})()`),true)
  }
  async function choose(label) {
    assert.equal(await evaluate(`(()=>{const el=[...document.querySelectorAll('button')].find(b=>b.getAttribute('aria-label')===${JSON.stringify(label)}&&b.getClientRects().length);if(!el)return false;el.click();return true})()`),true)
    await waitFor(`document.querySelector('.picker-results-bar')?.getClientRects().length`, '选择弹窗')
  }
  async function confirmPicker() {
    assert.equal(await evaluate(`(()=>{const modal=document.querySelector('.picker-results-bar').closest('.ant-modal');const b=[...modal.querySelectorAll('button')].find(x=>x.innerText.replace(/\\s/g,'')==='确定');if(!b)return false;b.click();return true})()`),true)
    await waitFor(`![...document.querySelectorAll('.picker-results-bar')].some(e=>e.getClientRects().length)`, '选择器关闭')
  }
  await setInput('input[placeholder="请输入唯一编码"]','BROWSER-NEW')
  await setInput('input[placeholder="请输入记录名称"]','浏览器示例')
  await choose('选择所属组织')
  assert.equal(await evaluate(`(()=>{const row=document.querySelector('tr[data-row-key="d111"] td:not(.ant-table-selection-column)');if(!row)return false;row.click();return true})()`),true)
  await confirmPicker()
  await waitFor(`document.querySelector('.basic-reference-summary')?.innerText.includes('一车间')`, '组织回填')
  await choose('选择负责人')
  await waitFor(`!!document.querySelector('tr[data-row-key="p1"]')`, '人员列表')
  await evaluate(`document.querySelector('tr[data-row-key="p1"] td:not(.ant-table-selection-column)').click()`)
  await waitFor(`document.querySelector('.picker-selected')?.innerText.includes('D001')`, '第一页人员选择')
  assert.equal(await evaluate(`(()=>{const p=[...document.querySelectorAll('.picker-main .ant-pagination-item-2')].find(e=>e.getClientRects().length);if(!p)return false;p.click();return true})()`),true)
  await waitFor(`!!document.querySelector('tr[data-row-key="p9"]')`, '第二页人员')
  await evaluate(`document.querySelector('tr[data-row-key="p12"] td:not(.ant-table-selection-column)').click()`)
  assert.equal(await evaluate(`document.querySelector('.picker-selected')?.innerText.includes('D012')`),false)
  await evaluate(`document.querySelector('tr[data-row-key="p9"] td:not(.ant-table-selection-column)').click()`)
  await waitFor(`document.querySelector('.picker-selected')?.innerText.includes('D009')`, '跨页人员选择')
  assert.equal(await clickByText('.picker-view-tabs button','只看已选'),true)
  await waitFor(`document.querySelectorAll('.picker-main tbody tr[data-row-key]').length === 2`, '只看已选')
  await delay(300)
  await screenshot('zhiyun-template-people.png')
  await confirmPicker()
  await waitFor(`document.body.innerText.includes('张三 · D001') && document.body.innerText.includes('张三 · D009')`, '同名人员回填')
  assert.equal(await clickByText('.basic-detail-section button','添加明细'),true)
  await waitFor(`!!document.querySelector('input[aria-label="第1项明细名称"]')`, '明细输入')
  await setInput('input[aria-label="第1项明细名称"]','包装要求')
  await setInput('input[aria-label="第1项明细数量"]','12')
  await evaluate(`(()=>{const el=document.querySelector('input[aria-label="第1项明细数量"]');el.dispatchEvent(new Event('blur',{bubbles:true}));const name=document.querySelector('input[placeholder="请输入记录名称"]');name.focus();name.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',keyCode:13,ctrlKey:true,bubbles:true,cancelable:true}))})()`)
  await waitFor(`![...document.querySelectorAll('.basic-form-intro')].some(e=>e.getClientRects().length)`, '快捷保存')
  await waitFor(`[...document.querySelectorAll('.tpl-table tbody tr')].some(row=>row.innerText.includes('BROWSER-NEW'))`, '保存后的列表记录')
  assert.equal(await evaluate(`(()=>{const row=[...document.querySelectorAll('.tpl-table tbody tr')].find(r=>r.innerText.includes('BROWSER-NEW'));const b=[...row.querySelectorAll('button')].find(x=>x.innerText.replace(/\\s/g,'')==='编辑');if(!b)return false;b.click();return true})()`),true)
  await waitFor(`!!document.querySelector('input[aria-label="第1项明细名称"]') && document.querySelector('input[aria-label="第1项明细名称"]').value==='包装要求'`, '编辑回显明细')
  assert.equal(await evaluate(`document.querySelector('input[aria-label="第1项明细数量"]').value`),'12')
  assert.equal(await evaluate(`document.body.innerText.includes('张三 · D001') && document.body.innerText.includes('张三 · D009')`),true)
  assert.equal(await evaluate(`document.querySelector('.basic-form-intro').closest('.ant-modal-body').scrollTop`),0)
  console.log('模式二入口、新增、组织选择、跨页多选、快捷保存及编辑回显通过')
  await send('Emulation.setDeviceMetricsOverride', { width:390, height:844, deviceScaleFactor:1, mobile:true })
  await delay(500)
  await screenshot('zhiyun-template-mobile.png')
  const bounds=await evaluate(`(()=>{const intro=[...document.querySelectorAll('.basic-form-intro')].find(e=>e.getClientRects().length);const modal=intro.closest('.ant-modal');const rect=modal.getBoundingClientRect();return {left:rect.left,right:rect.right,width:innerWidth}})()`)
  assert.ok(bounds.left>=-1 && bounds.right<=bounds.width+1,'窄屏表单超出视口')
  await choose('选择负责人')
  await delay(300)
  await screenshot('zhiyun-template-picker-mobile.png')
  const pickerBounds=await evaluate(`(()=>{const pane=[...document.querySelectorAll('.picker-results-bar')].find(e=>e.getClientRects().length);const modal=pane.closest('.ant-modal');const rect=modal.getBoundingClientRect();return {left:rect.left,right:rect.right,width:innerWidth}})()`)
  assert.ok(pickerBounds.left>=-1 && pickerBounds.right<=pickerBounds.width+1,'窄屏选择弹窗超出视口')
  const tableMetrics=await evaluate(`(()=>{const table=[...document.querySelectorAll('.picker-main .ant-table-content')].find(e=>e.getClientRects().length);if(!table)return null;table.scrollLeft=table.scrollWidth;return {client:table.clientWidth,scroll:table.scrollWidth,left:table.scrollLeft}})()`)
  assert.ok(tableMetrics && tableMetrics.scroll>tableMetrics.client && tableMetrics.left>0,'窄屏结果表应可横向滚动查看完整列')
  console.log('窄屏新增与选择弹窗视口检查通过')
  assert.deepEqual(calls.filter(c=>c.method!=='GET'),[])
  console.log('业务接口均为模拟数据，没有真实业务写入')
} finally {
  socket?.close(); chrome.kill('SIGTERM'); await delay(300); await rm(profile, { recursive: true, force: true })
}
