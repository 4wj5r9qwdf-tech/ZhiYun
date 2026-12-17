/*
 * 文件版本：1.0.0
 * 文件用途：在本机无头 Chrome 验证业务选择器和查询区。
 * 功能目的：检查真实浏览器中的业务员回填、服务端分页和模板日期时间筛选。
 * 设计思路：独立临时浏览器配置，拦截同源业务接口并使用虚构数据。
 * 实现方法：通过 Chrome DevTools Protocol 操作实际页面并核对选中结果。
 * 关键约束：不连接真实业务接口，不复用员工会话，不发出真实写请求。
 * 依赖与引用：frontend/tests/businessPickers.vitest.js；Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md；Docs/功能任务/ZY-ERP-20261209-功能模板日期时间查询.md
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
 * 文件用途：在本机无头 Chrome 验证业务选择器和查询区。
 * 文件版本：1.0.0
 * 功能目的：检查真实浏览器中的业务员回填、服务端分页和模板日期时间筛选。
 * 设计思路：独立临时浏览器配置，拦截同源业务接口并使用虚构数据。
 * 实现方法：通过 Chrome DevTools Protocol 操作实际页面并核对选中结果。
 * 关键约束：不连接真实业务接口，不复用员工会话，不发出真实写请求。
 * 依赖与引用：frontend/tests/businessPickers.vitest.js；Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md；Docs/功能任务/ZY-ERP-20261209-功能模板日期时间查询.md
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-业务选择器统一
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：见任务记录
 */
import { spawn } from 'node:child_process'
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import assert from 'node:assert/strict'

const profile=await mkdtemp(path.join(os.tmpdir(),'zy-picker-browser-'))
const chrome=spawn(process.env.ZY_CHROME_BIN || '/usr/bin/google-chrome',['--headless=new','--no-sandbox','--disable-gpu','--disable-dev-shm-usage','--no-first-run','--disable-background-networking','--disable-extensions','--remote-debugging-port=0',`--user-data-dir=${profile}`,'about:blank'],{stdio:'ignore'})
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms))
let socket
try {
  let port
  for(let i=0;i<100;i++) { try { port=(await readFile(path.join(profile,'DevToolsActivePort'),'utf8')).split('\n')[0];break } catch { await delay(50) } }
  assert.ok(port,'浏览器调试端口未启动')
  const pages=await (await fetch(`http://127.0.0.1:${port}/json/list`)).json()
  socket=new WebSocket(pages.find(page=>page.type==='page').webSocketDebuggerUrl)
  await new Promise((resolve,reject)=>{socket.onopen=resolve;socket.onerror=reject})
  let id=0
  const pending=new Map(),calls=[],diagnostics=[]
  function send(method,params={}) { const seq=++id; return new Promise((resolve,reject)=>{pending.set(seq,{resolve,reject});socket.send(JSON.stringify({id:seq,method,params}))}) }
  socket.onmessage=event=>{
    const msg=JSON.parse(event.data)
    if(msg.id) { const p=pending.get(msg.id); if(p) {pending.delete(msg.id);msg.error?p.reject(new Error(msg.error.message)):p.resolve(msg.result)};return }
    if(msg.method==='Runtime.exceptionThrown') diagnostics.push(msg.params.exceptionDetails?.exception?.description || msg.params.exceptionDetails?.text)
    if(msg.method!=='Fetch.requestPaused') return
    const request=msg.params.request, url=new URL(request.url), endpoint=url.pathname.replace(/^\/api/,'')
    calls.push({endpoint,method:request.method,page:url.searchParams.get('page')})
    let response={code:200,data:[]}
    if(endpoint==='/system/profile/permissions') response.data=['*']
    else if(endpoint==='/system/profile/info') response.data={user_id:'picker-test-user',nick_name:'测试用户'}
    else if(endpoint==='/system/profile/messages/unread') response.data=0
    else if(endpoint==='/public/company') response.data={name:'浏览器测试公司'}
    else if(endpoint==='/system/org/list') response.data=[{orgId:1,parentId:0,orgName:'浏览器测试总部',status:'0'},{orgId:2,parentId:1,orgName:'浏览器测试车间',status:'0'}]
    else if(endpoint==='/system/customer/sales-options') response.data=[{value:'person-1',label:'浏览器业务员一',org_id:2,org_name:'浏览器测试车间',posts:'测试岗位'},{value:'person-2',label:'浏览器业务员二',org_id:2,org_name:'浏览器测试车间'}]
    else if(endpoint==='/system/customer/category-options') response.data={rows:[],configured:true}
    else if(endpoint==='/workflow/task/pageByTaskWait') response.data={rows:[{id:'1001',businessType:'customer_order',businessTitle:'客户订单 BROWSER-APPROVAL',nodeCode:'review',flowName:'浏览器测试流程'}],total:1}
    else if(endpoint==='/approval/customer-orders/tasks/1001') response.data={businessType:'customer_order',orderNo:'BROWSER-APPROVAL',nodeName:'测试节点',history:[],document:{pos:[]}}
    else if(endpoint==='/workflow/task/getTask/1001') response.data={buttonList:[],copyList:[]}
    else if(endpoint==='/approval/customer-orders/tasks/1001/people') response.data=[{value:'user-1',label:'浏览器抄送人 · TEST-001'}]
    else if(endpoint==='/production/plans/order-options') response.data={rows:url.searchParams.get('page')==='2'?[{orderId:'order-2',orderNo:'BROWSER-ORD-2',customerName:'测试客户二',poCount:1}]:[{orderId:'order-1',orderNo:'BROWSER-ORD-1',customerName:'测试客户一',poCount:1}],total:16}
    else if(endpoint==='/production/plans/order-options/order-1') response.data={orderId:'order-1',orderNo:'BROWSER-ORD-1',customerName:'测试客户一',supply:'customer',groups:[{poNumber:'BROWSER-PO',lines:[]}],stages:[]}
    else if(endpoint==='/production/plans' || endpoint==='/system/customer/list') response.data={rows:[],total:0}
    void send('Fetch.fulfillRequest',{requestId:msg.params.requestId,responseCode:200,responseHeaders:[{name:'Content-Type',value:'application/json;charset=utf-8'}],body:Buffer.from(JSON.stringify(response)).toString('base64')})
  }
  await send('Page.enable');await send('Runtime.enable');await send('Network.enable')
  await send('Fetch.enable',{patterns:[{urlPattern:'http://127.0.0.1:5273/api/*'}]})
  await send('Page.addScriptToEvaluateOnNewDocument',{source:"try { sessionStorage.setItem('token','browser-fixture-token');sessionStorage.setItem('userId','browser-fixture-user') } catch {}"})
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:900,deviceScaleFactor:1,mobile:false})
  async function evaluate(expression) { const result=await send('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(result.exceptionDetails)throw new Error(result.exceptionDetails.text);return result.result.value }
  async function waitFor(expression,label) {
    for(let i=0;i<150;i++) {if(await evaluate(expression))return;await delay(80)}
    throw new Error(`${label} 未出现；页面: ${(await evaluate('document.body.innerText')).slice(0,600)}；请求: ${JSON.stringify(calls)}；异常: ${JSON.stringify(diagnostics)}`)
  }
  async function navigate(route) {await send('Page.navigate',{url:`http://127.0.0.1:5273${route}`});await waitFor('document.readyState === "complete"',route)}
  async function click(selector,text) {return evaluate(`(()=>{const e=[...document.querySelectorAll(${JSON.stringify(selector)})].find(x=>x.getClientRects().length&&x.textContent.replace(/\\s/g,'').includes(${JSON.stringify(text)}));if(!e)return false;e.click();return true})()`)}
  async function realClick(selector) {
    const point=await evaluate(`(()=>{const e=[...document.querySelectorAll(${JSON.stringify(selector)})].find(node=>node.getClientRects().length);if(!e)return null;const r=e.getBoundingClientRect();return {x:r.x+r.width/2,y:r.y+r.height/2}})()`)
    assert.ok(point,`没有找到可点击元素 ${selector}`)
    await send('Input.dispatchMouseEvent',{type:'mouseMoved',x:point.x,y:point.y})
    await send('Input.dispatchMouseEvent',{type:'mousePressed',x:point.x,y:point.y,button:'left',clickCount:1})
    await send('Input.dispatchMouseEvent',{type:'mouseReleased',x:point.x,y:point.y,button:'left',clickCount:1})
  }
  async function screenshot(name) {if(process.env.ZY_PICKER_SCREENSHOT_DIR) await writeFile(path.join(process.env.ZY_PICKER_SCREENSHOT_DIR,name),Buffer.from((await send('Page.captureScreenshot',{format:'png'})).data,'base64'))}

  await navigate('/order/customer')
  await waitFor(`document.querySelector('.customer-page') && [...document.querySelectorAll('.customer-actions button')].some(b=>b.innerText.replace(/\\s/g,'')==='新增')`,'客户页面')
  assert.equal(await click('.customer-actions button','新增'),true)
  await waitFor(`!!document.querySelector('input[placeholder="从人员信息中选择"]')`,'客户新增')
  await evaluate(`document.querySelector('input[placeholder="从人员信息中选择"]').click()`)
  await waitFor(`!!document.querySelector('tr[data-row-key="person-2"]')`,'业务员候选')
  await evaluate(`document.querySelector('tr[data-row-key="person-2"] td:not(.ant-table-selection-column)').click()`)
  assert.equal(await evaluate(`document.querySelector('input[placeholder="从人员信息中选择"]').value`),'')
  assert.equal(await click('.picker-view-tabs button','只看已选'),true)
  await waitFor(`document.querySelector('.picker-main tbody')?.innerText.includes('浏览器业务员二')`,'已选业务员')
  await screenshot('zhiyun-business-picker.png')
  assert.equal(await evaluate(`(()=>{const modal=document.querySelector('.picker-results-bar').closest('.ant-modal');const b=[...modal.querySelectorAll('button')].find(x=>x.innerText.replace(/\\s/g,'')==='确定');if(!b)return false;b.click();return true})()`),true)
  await waitFor(`document.querySelector('input[placeholder="从人员信息中选择"]').value==='浏览器业务员二'`,'业务员回填')
  console.log('客户业务员：整行选择、只看已选与确认回填通过')

  await navigate('/production/output-plans')
  await waitFor(`[...document.querySelectorAll('button')].some(b=>b.getClientRects().length&&b.innerText.replace(/\\s/g,'')==='新增')`,'投产列表')
  assert.equal(await click('button','新增'),true)
  await waitFor(`!!document.querySelector('button[aria-label="选择客户订单"]')`,'投产新增')
  await evaluate(`document.querySelector('button[aria-label="选择客户订单"]').click()`)
  await waitFor(`!!document.querySelector('tr[data-row-key="order-1"]')`,'订单第一页')
  await evaluate(`document.querySelector('tr[data-row-key="order-1"] td:not(.ant-table-selection-column)').click()`)
  await waitFor(`document.querySelector('.picker-selected')?.innerText.includes('BROWSER-ORD-1')`,'选中订单')
  await waitFor(`!!document.querySelector('.picker-main .ant-pagination-item-2')`,'订单第二页按钮')
  await evaluate(`document.querySelector('.picker-main .ant-pagination-item-2').click()`)
  await waitFor(`!!document.querySelector('tr[data-row-key="order-2"]')`,'订单第二页')
  assert.equal(await click('.picker-view-tabs button','只看已选'),true)
  await waitFor(`document.querySelector('.picker-main tbody')?.innerText.includes('BROWSER-ORD-1')`,'跨页已选订单')
  await screenshot('zhiyun-remote-picker.png')
  await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true})
  await delay(250)
  const narrow=await evaluate(`(()=>{const pane=document.querySelector('.picker-results-bar');const modal=pane.closest('.ant-modal');const rect=modal.getBoundingClientRect();const table=pane.parentElement.querySelector('.ant-table-content');table.scrollLeft=table.scrollWidth;return {left:rect.left,right:rect.right,width:innerWidth,scroll:table.scrollWidth,client:table.clientWidth,offset:table.scrollLeft}})()`)
  assert.ok(narrow.left>=-1 && narrow.right<=narrow.width+1 && narrow.scroll>narrow.client && narrow.offset>0,'窄屏选择弹窗应保持在视口内且能查看全部列')
  await screenshot('zhiyun-remote-picker-mobile.png')
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:900,deviceScaleFactor:1,mobile:false})
  await delay(250)
  assert.equal(await evaluate(`(()=>{const modal=document.querySelector('.picker-results-bar').closest('.ant-modal');const b=[...modal.querySelectorAll('button')].find(x=>x.innerText.replace(/\\s/g,'')==='选用');if(!b)return false;b.click();return true})()`),true)
  await waitFor(`document.body.innerText.includes('BROWSER-PO')`,'订单 PO 回填')
  assert.ok(calls.some(call=>call.endpoint==='/production/plans/order-options' && call.page==='2'))
  assert.ok(calls.some(call=>call.endpoint==='/production/plans/order-options/order-1'))
  console.log('投产来源：服务端翻页、跨页保留选择、窄屏及订单 PO 回填通过')

  await navigate('/approve/waiting')
  await waitFor(`[...document.querySelectorAll('button')].some(b=>b.getClientRects().length&&b.innerText.trim()==='办理')`,'审批待办')
  assert.equal(await click('button','办理'),true)
  await waitFor(`[...document.querySelectorAll('button')].some(b=>b.getClientRects().length&&b.innerText.replace(/\\s/g,'')==='选择抄送人')`,'审批详情')
  assert.equal(await click('button','选择抄送人'),true)
  await waitFor(`!!document.querySelector('button[aria-label="选择审批人员"]')`,'审批操作')
  await evaluate(`document.querySelector('button[aria-label="选择审批人员"]').click()`)
  await waitFor(`!!document.querySelector('tr[data-row-key="user-1"]')`,'审批人员选择')
  await evaluate(`document.querySelector('tr[data-row-key="user-1"] td:not(.ant-table-selection-column)').click()`)
  assert.equal(await evaluate(`(()=>{const modal=document.querySelector('.picker-results-bar').closest('.ant-modal');const b=[...modal.querySelectorAll('button')].find(x=>x.innerText.replace(/\\s/g,'')==='确定');if(!b)return false;b.click();return true})()`),true)
  await waitFor(`document.querySelector('.reference-field')?.innerText.includes('浏览器抄送人')`,'抄送人回填')
  assert.deepEqual(calls.filter(call=>call.method!=='GET'),[])
  console.log('审批选人：只回填外层操作，未触发审批提交')

  await navigate('/system/template')
  await waitFor(`!!document.querySelector('.head-filters')`,'功能模板查询区')
  assert.equal(await click('.head-filters button','更多筛选'),true)
  await waitFor(`!!document.querySelector('input[aria-label="金额下限"]')`,'金额筛选')
  await screenshot('zhiyun-query-area.png')
  assert.equal(await evaluate(`document.querySelector('.head-filters').innerText.includes('审核状态')`),true)
  // 使用真实日历的快捷范围和单日期输入，确认表格随日期筛选变化。
  await realClick('input[placeholder="创建开始日期"]')
  await waitFor(`[...document.querySelectorAll('.ant-picker-presets li')].some(e=>e.getClientRects().length && e.innerText==='近7天')`,'创建日期快捷范围')
  await screenshot('zhiyun-date-calendar.png')
  assert.equal(await click('.ant-picker-presets li','近7天'),true)
  await waitFor(`document.querySelector('input[placeholder="创建开始日期"]').value && document.querySelector('input[placeholder="创建结束日期"]').value`,'日期范围回填')
  await waitFor(`document.querySelector('.summary-cell')?.innerText.includes('6 条')`,'日期范围筛选')
  await realClick('.advanced-time-field:first-child .ant-select-selector')
  await waitFor(`[...document.querySelectorAll('.ant-select-item-option')].some(e=>e.getClientRects().length&&e.innerText.trim()==='指定日期')`,'单日筛选方式')
  assert.equal(await click('.ant-select-item-option','指定日期'),true)
  await delay(300)
  await screenshot('zhiyun-date-single-mode.png')
  await waitFor(`!!document.querySelector('input[placeholder="选择创建日期"]')`,'单日日期输入')
  await waitFor(`document.querySelector('.summary-cell')?.innerText.includes('23 条')`,'切换方式清空原日期范围')
  const yesterday=await evaluate(`(()=>{const d=new Date();d.setDate(d.getDate()-1);const p=n=>String(n).padStart(2,'0');return d.getFullYear()+'-'+p(d.getMonth()+1)+'-'+p(d.getDate())})()`)
  await realClick('input[placeholder="选择创建日期"]')
  await waitFor(`!!document.querySelector('.ant-picker-dropdown:not(.ant-picker-dropdown-hidden) td[title="${yesterday}"]')`,'指定日期日历')
  await delay(400)
  await screenshot('zhiyun-date-one-popup.png')
  await realClick(`.ant-picker-dropdown:not(.ant-picker-dropdown-hidden) td[title="${yesterday}"]`)
  await delay(300)
  await screenshot('zhiyun-date-after-day.png')
  await waitFor(`document.querySelector('.summary-cell')?.innerText.includes('1 条')`,'指定日期筛选')
  await realClick('.advanced-time-field:nth-child(2) .ant-select-selector')
  await waitFor(`[...document.querySelectorAll('.ant-select-item-option')].some(e=>e.getClientRects().length&&e.innerText.trim()==='指定时刻')`,'单个时刻筛选方式')
  assert.equal(await click('.ant-select-item-option','指定时刻'),true)
  await waitFor(`!!document.querySelector('input[placeholder="选择修改日期和时间"]')`,'单个时刻输入')
  await realClick('input[placeholder="选择修改日期和时间"]')
  await waitFor(`!!document.querySelector('.ant-picker-dropdown:not(.ant-picker-dropdown-hidden) td[title="${yesterday}"]')`,'修改时刻日历')
  await delay(400)
  await screenshot('zhiyun-time-open.png')
  await realClick(`.ant-picker-dropdown:not(.ant-picker-dropdown-hidden) td[title="${yesterday}"]`)
  await delay(200)
  await screenshot('zhiyun-time-day.png')
  await waitFor(`[...document.querySelectorAll('.ant-picker-dropdown:not(.ant-picker-dropdown-hidden) .ant-picker-time-panel-column')].filter(e=>e.getClientRects().length).length >= 2`,'修改时刻时间选择')
  for(const [index,value] of [[0,'08'],[1,'00']]) {
    assert.equal(await evaluate(`(()=>{const columns=[...document.querySelectorAll('.ant-picker-dropdown:not(.ant-picker-dropdown-hidden) .ant-picker-time-panel-column')].filter(node=>node.getClientRects().length);const item=[...columns[${index}].querySelectorAll('li')].find(node=>node.innerText.trim()===${JSON.stringify(value)});if(!item)return false;item.click();return true})()`),true)
    await delay(100)
  }
  await screenshot('zhiyun-time-dialog.png')
  assert.equal(await click('.ant-picker-dropdown:not(.ant-picker-dropdown-hidden) .ant-picker-ok button','确定'),true)
  await delay(300)
  await waitFor(`document.querySelector('input[placeholder="选择修改日期和时间"]').value.endsWith('08:00') && document.querySelector('.summary-cell')?.innerText.includes('1 条')`,'指定时刻筛选')
  await screenshot('zhiyun-date-filter.png')
  assert.equal(await click('.filter-bar button','重置'),true)
  await waitFor(`document.querySelector('.summary-cell')?.innerText.includes('23 条')`,'日期筛选重置')
  assert.equal(await click('.head-filters button','更多筛选'),true)
  await waitFor(`!!document.querySelector('input[placeholder="创建开始日期"]')`,'重新展开日期范围')
  await realClick('input[placeholder="创建开始日期"]')
  await waitFor(`!![...document.querySelectorAll('.ant-picker-dropdown td[title="${yesterday}"]')].find(e=>e.getClientRects().length)`,'只填开始日期的日历')
  await delay(400)
  await realClick(`.ant-picker-dropdown td[title="${yesterday}"]`)
  await realClick('.advanced-filter-label')
  await waitFor(`document.querySelector('input[placeholder="创建开始日期"]').value==='${yesterday}' && document.querySelector('.summary-cell')?.innerText.includes('1 条')`,'只填开始日期筛选')
  assert.equal(await click('.filter-bar button','重置'),true)
  await waitFor(`document.querySelector('.summary-cell')?.innerText.includes('23 条')`,'开放范围重置')
  assert.equal(await click('.head-filters button','更多筛选'),true)
  await waitFor(`!!document.querySelector('input[placeholder="修改开始时间"]')`,'修改时间范围')
  await realClick('input[placeholder="修改开始时间"]')
  await waitFor(`[...document.querySelectorAll('.ant-picker-presets li')].some(e=>e.getClientRects().length && e.innerText==='近7天')`,'修改时间快捷范围')
  assert.equal(await click('.ant-picker-presets li','近7天'),true)
  await waitFor(`document.querySelector('input[placeholder="修改开始时间"]').value.endsWith('00:00') && document.querySelector('input[placeholder="修改结束时间"]').value.endsWith('23:59') && document.querySelector('.summary-cell')?.innerText.includes('6 条')`,'修改时间范围筛选')
  assert.equal(await click('.filter-bar button','重置'),true)
  await waitFor(`document.querySelector('.summary-cell')?.innerText.includes('23 条')`,'修改时间范围重置')
  // 再交换两个字段的查询方式，实际操作各自的时间范围和日期范围。
  assert.equal(await click('.head-filters button','更多筛选'),true)
  await realClick('.advanced-time-field:first-child .ant-select-selector')
  await waitFor(`[...document.querySelectorAll('.ant-select-item-option')].some(e=>e.getClientRects().length&&e.innerText.trim()==='时间范围')`,'创建时间范围方式')
  assert.equal(await click('.ant-select-item-option','时间范围'),true)
  await waitFor(`!!document.querySelector('input[placeholder="创建开始时间"]')`,'创建时间范围输入')
  await realClick('input[placeholder="创建开始时间"]')
  await waitFor(`[...document.querySelectorAll('.ant-picker-presets li')].some(e=>e.getClientRects().length && e.innerText==='近7天')`,'创建时间快捷范围')
  assert.equal(await click('.ant-picker-presets li','近7天'),true)
  await waitFor(`document.querySelector('input[placeholder="创建开始时间"]').value.endsWith('00:00') && document.querySelector('input[placeholder="创建结束时间"]').value.endsWith('23:59') && document.querySelector('.summary-cell')?.innerText.includes('6 条')`,'创建时间范围筛选')
  await realClick('.advanced-time-field:nth-child(2) .ant-select-selector')
  await waitFor(`[...document.querySelectorAll('.ant-select-item-option')].some(e=>e.getClientRects().length&&e.innerText.trim()==='日期范围')`,'修改日期范围方式')
  assert.equal(await click('.ant-select-item-option','日期范围'),true)
  await waitFor(`!!document.querySelector('input[placeholder="修改开始日期"]')`,'修改日期范围输入')
  await realClick('input[placeholder="修改开始日期"]')
  await waitFor(`[...document.querySelectorAll('.ant-picker-presets li')].some(e=>e.getClientRects().length && e.innerText==='近7天')`,'修改日期快捷范围')
  assert.equal(await click('.ant-picker-presets li','近7天'),true)
  await waitFor(`document.querySelector('input[placeholder="修改开始日期"]').value && document.querySelector('input[placeholder="修改结束日期"]').value && document.querySelector('.summary-cell')?.innerText.includes('6 条')`,'创建时间和修改日期组合筛选')
  assert.equal(await click('.filter-bar button','重置'),true)
  await waitFor(`document.querySelector('.summary-cell')?.innerText.includes('23 条')`,'组合筛选重置')
  assert.deepEqual(calls.filter(call=>call.method!=='GET'),[])
  console.log('功能模板日期范围、时间范围、单日、单个时刻、开放边界与重置通过；所有业务接口均为模拟且无写入')
} finally {socket?.close();chrome.kill('SIGTERM');await delay(300);await rm(profile,{recursive:true,force:true})}
