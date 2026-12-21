<!--
修改标记：ZY-ERP-20261221-生产任务执行
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
文件版本：1.0.0
文件用途：生产工作台的工段任务面板。
功能目的：按工段查看可派范围、任务进度并办理执行和交接。
设计思路：数量与限制以服务端返回为准，工段分别展示，写入后重新查询。
实现方法：读取任务和下达选项，确认后调用任务接口；请求序号阻止旧范围覆盖新范围。
关键约束：无权限或数据未返回时不推算数量，权限及并发由服务端复核。
依赖与引用：frontend/src/views/ProductionWorkbench.vue；/production/tasks。
初始开发人员：JY；初始开发时间：2026-12-21；当前责任人：JY
最近修改人员：JY（Codex 辅助）；最近修改时间：2026-12-21
最近测试时间：2026-12-21；测试人员：待确认（Codex 自动化验证）；测试状态：定向测试，具体结果以交付记录为准。
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { message, Modal } from 'ant-design-vue'
import api from '../api'
import { can } from '../utils/perms'

type Line = { lineKey:string; styleNo?:string; colorName?:string; sizeName?:string; plannedQuantity:number; issuedQuantity:number; materialQuantity?:number|null; predecessorQuantity?:number|null; availableQuantity:number; processVersions?:{id:string;label:string}[]; materials?:{materialKey:string;label:string;supply:string;perUnit:number;allocatedQuantity:number}[] | null }
type Scope = { scheduleId:string; scheduleNo:string; poNumber:string; deliveryIndex:number; stageKey:string; stageName:string; start?:string; end?:string; lines:Line[] }
type Group = { workshopId:string; workshopName:string; groupId:string; groupName:string }
type Task = { id:string; taskNo:string; planId:string; poNumber:string; deliveryIndex:number; stageKey:string; stageName:string; styleNo?:string; colorName?:string; sizeName?:string; workshopName?:string; groupName?:string; quantity:number; reportedQuantity:number; qualifiedQuantity:number; transferredQuantity:number; receivedQuantity:number; start?:string; end?:string; status:string; revision:number; canExecute:boolean; needsMaterial?:boolean; canReceive?:boolean; receivableQuantity?:number; receiveGroupId?:string; materialIssued?:boolean; nextStageKey?:string|null }
const props = withDefaults(defineProps<{orderId?:string; sourceType?:string; planId?:string; poNumber?:string; schedules?:any[]; plans?:any[]; standalone?:boolean}>(), {schedules:()=>[], plans:()=>[], standalone:false})
const emit = defineEmits<{refresh:[]; gotoSchedule:[]; 'select-plan':[id:string]}>()
const planStatusLabels:Record<string,string>={draft:'草稿',confirmed:'已审核',cancelled:'已取消',saved:'已保存',approved:'已审核',pending:'待审核',reviewing:'审批中'}
const rows = ref<Task[]>([]), scopes = ref<Scope[]>([]), groups = ref<Group[]>([])
const stage = ref(''), mine = ref(false), loading = ref(false), error = ref('')
const dialog = ref(false), busy = ref(false), action = ref(''), selectedTask = ref<Task>(), selectedScope = ref<Scope>(), selectedLine = ref<Line>()
const groupId = ref<string>(), processVersionId=ref<string>(), quantity = ref<number>(), reason = ref('')
const materialsOpen=ref(false), materialLoading=ref(false), materialError=ref('')
const receipts=ref<any[]>([]), allocations=ref<any[]>([]), warehouses=ref<any[]>([])
const materialForm=ref<any>({}), allocationForm=ref<any>({}), releaseReason=ref('')
let request = 0
const stageOptions = computed(() => {
  const found = new Map<string,string>()
  scopes.value.forEach(s => found.set(s.stageKey, s.stageName))
  rows.value.forEach(t => found.set(t.stageKey, t.stageName))
  return [...found].map(([value,label]) => ({value,label}))
})
// 与投产原单一致，交付批次从索引 0 起，展示从第 1 批起。
function scopeName(s:{poNumber?:string;deliveryIndex?:number|null}){
  return (s.poNumber || '自主订单') + (s.deliveryIndex==null?'':' · 第'+(Number(s.deliveryIndex)+1)+'批')
}
const visibleScopes = computed(() => scopes.value.filter(s => (!stage.value || s.stageKey === stage.value) && (!props.poNumber || s.poNumber === props.poNumber)))
const visibleRows = computed(() => rows.value.filter(t => (!stage.value || t.stageKey === stage.value) && (props.standalone || !props.poNumber || t.poNumber === props.poNumber)))
// 只在指定工段统计，避免不同工段数量叠加造成误读。
const totals = computed(() => {
  if (!stage.value) return null
  const lines = visibleScopes.value.flatMap(s => s.lines)
  const tasks = visibleRows.value
  return { planned: lines.reduce((n,l) => n + Number(l.plannedQuantity || 0),0), issued: lines.reduce((n,l) => n + Number(l.issuedQuantity || 0),0), available: lines.reduce((n,l) => n + Number(l.availableQuantity || 0),0), completed: tasks.reduce((n,t) => n + Number(t.qualifiedQuantity || 0),0), transferred: tasks.reduce((n,t) => n + Number(t.transferredQuantity || 0),0) }
})
const labels:Record<string,string> = {issued:'已下达', started:'进行中', completed:'已完工', cancelled:'已取消'}
const actionLabels:Record<string,string> = {'issue-material':'领料','return-material':'退料',issue:'下达任务', start:'开工', report:'报工', complete:'完工', transfer:'移交', receive:'接收', cancel:'取消任务'}
function result(r:any) { if (r?.code !== 200) throw new Error(r?.msg || '请求失败'); return r.data }
async function load() {
  const id = ++request
  rows.value = []; scopes.value = []; groups.value = []; error.value = ''
  if (!props.planId && !props.standalone) { loading.value = false; return }
  loading.value = true
  try {
    const calls:Promise<any>[] = []
    const myTasks=props.standalone || mine.value
    const canList = myTasks ? can('production:task:execute') : ((can('production:task:list') || can('production:task:material')) && can('production:plan:list'))
    calls.push(canList ? api.get(myTasks ? '/production/tasks/mine' : '/production/tasks', props.planId && !props.standalone ? {params:{planId:props.planId}} : {}) : Promise.resolve(null))
    calls.push((!props.standalone && props.planId && (can('production:task:issue') || can('production:task:material'))) ? api.get(`/production/tasks/options/${encodeURIComponent(props.planId)}`) : Promise.resolve(null))
    calls.push((can('production:task:execute') || (!props.standalone && can('production:task:issue'))) ? api.get('/production/tasks/groups') : Promise.resolve(null))
    const [tasks, options, groupResponse] = await Promise.all(calls)
    if (id !== request) return
    if (tasks) { const data = result(tasks); rows.value = (Array.isArray(data) ? data : data?.rows || []).filter((t:Task) => props.standalone || String(t.planId) === String(props.planId)) }
    if (options) { const data = result(options); scopes.value = data?.scopes || []; groups.value = data?.groups || [] }
    if (groupResponse) groups.value = result(groupResponse) || []
  } catch (e:any) { if (id === request) error.value = e?.message || '任务加载失败' }
  finally { if (id === request) loading.value = false }
}
watch(() => [props.orderId, props.sourceType, props.planId, props.poNumber], () => { dialog.value=false; materialsOpen.value=false; receipts.value=[]; allocations.value=[]; materialForm.value={}; allocationForm.value={} })
watch(() => [props.orderId, props.sourceType, props.planId, props.standalone, mine.value], () => { stage.value = ''; void load() }, {immediate:true})
const scopeLines=computed(()=>scopes.value.flatMap(s=>s.lines.map(l=>({key:JSON.stringify([s.scheduleId,s.poNumber,s.deliveryIndex,s.stageKey,l.lineKey]),scope:s,line:l}))))
const materialChoices=computed(()=>[...new Map(scopes.value.flatMap(s=>s.lines.flatMap(l=>l.materials || [])).map(m=>[m.materialKey,m])).values()])
async function loadMaterials() {
  if (!props.planId) return
  const plan=props.planId; materialLoading.value=true; materialError.value=''
  try { const d=result(await api.get(`/production/tasks/materials/${encodeURIComponent(plan)}`)); if(plan!==props.planId)return; receipts.value=d.receipts || []; allocations.value=d.allocations || []; warehouses.value=d.warehouses || [] }
  catch(e:any) { materialError.value=e?.message || '物料加载失败' } finally { materialLoading.value=false }
}
function openMaterials() { voidReason.value=''; materialsOpen.value=true; materialForm.value={}; allocationForm.value={}; void loadMaterials() }
async function saveMaterial(kind:'receipts'|'allocations') {
  if(busy.value)return
  const f=kind==='receipts'?materialForm.value:allocationForm.value
  if(kind==='receipts' && (!f.warehouseId || !f.receiptNo?.trim() || !f.batchNo?.trim() || !f.remark?.trim() || !f.materialKey || !f.supply || !Number.isFinite(f.receivedQuantity) || f.receivedQuantity<=0 || !Number.isFinite(f.qualifiedQuantity) || f.qualifiedQuantity<0 || f.qualifiedQuantity>f.receivedQuantity)) { message.warning('请填写仓库、实收单号、批号、验收说明、物料、来源和有效数量'); return }
  const target=scopeLines.value.find(x=>x.key===f.scopeKey)
  if(kind==='allocations' && (!f.receiptId || !target || !Number.isFinite(f.quantity) || f.quantity<=0)) { message.warning('请选择实收批次、分配范围并填写数量'); return }
  const body=kind==='receipts'?{...f,planId:props.planId}:{planId:props.planId,receiptId:f.receiptId,poNumber:target!.scope.poNumber,deliveryIndex:target!.scope.deliveryIndex,stageKey:target!.scope.stageKey,lineKey:target!.line.lineKey,quantity:f.quantity}
  busy.value=true
  try { result(await api.post(`/production/tasks/materials/${kind}`,body)); message.success('保存成功'); if(kind==='receipts')materialForm.value={}; else allocationForm.value={}; await loadMaterials(); await load(); emit('refresh') }
  catch(e:any) { message.error(e?.message || '保存失败，请核对后重试') } finally { busy.value=false }
}
const voidReason=ref('')
// 实收冲销只处理没有有效分配的批次，确认时由服务端重新加锁检查。
function confirmVoid(r:any){
  const reason=voidReason.value.trim(), plan=props.planId
  if(!reason){message.warning('请填写冲销原因');return}
  Modal.confirm({title:'冲销实收批次 '+r.batchNo+'？',content:reason,okText:'确认冲销',cancelText:'返回',async onOk(){
    if(busy.value||plan!==props.planId||!materialsOpen.value)return
    busy.value=true
    try{
      result(await api.post('/production/tasks/materials/receipts/'+encodeURIComponent(r.id)+'/void',{reason}))
      voidReason.value='';allocationForm.value={};await loadMaterials();await load();emit('refresh')
    }catch(e:any){message.error(e?.message||'冲销失败')}finally{busy.value=false}
  }})
}
function confirmRelease(a:any) {
  if(!releaseReason.value.trim()) { message.warning('请填写释放原因'); return }
  Modal.confirm({title:'释放未领料余额？',content:'释放后需要重新分配才能领用。',okText:'确认释放',cancelText:'返回',onOk:()=>releaseAllocation(a)})
}
async function releaseAllocation(a:any) {
  if(!releaseReason.value.trim()) { message.warning('请填写释放原因'); return }
  busy.value=true
  try { result(await api.post(`/production/tasks/materials/allocations/${encodeURIComponent(a.id)}/release`,{reason:releaseReason.value.trim()})); releaseReason.value=''; message.success('释放成功'); await loadMaterials(); await load(); emit('refresh') }
  catch(e:any) { message.error(e?.message || '释放失败') } finally { busy.value=false }
}
function openIssue(s:Scope,l:Line) { selectedScope.value=s; selectedLine.value=l; selectedTask.value=undefined; action.value='issue'; groupId.value=undefined; processVersionId.value=undefined; quantity.value=undefined; reason.value=''; dialog.value=true }
function openAction(t:Task,a:string) { selectedTask.value=t; action.value=a; quantity.value=undefined; groupId.value=undefined; reason.value=''; dialog.value=true }
const needsQuantity = computed(() => ['issue','report','complete','transfer','receive'].includes(action.value))
async function submit() {
  if (busy.value) return
  if (['cancel','return-material'].includes(action.value) && !reason.value.trim()) { message.warning(action.value === 'cancel' ? '请填写取消原因' : '请填写退料原因'); return }
  if (needsQuantity.value && (!Number.isInteger(quantity.value) || Number(quantity.value) < (action.value === 'complete' ? 0 : 1))) { message.warning(action.value === 'complete' ? '请输入不小于零的整数合格数量' : '请输入大于零的整数数量'); return }
  if (['issue','transfer'].includes(action.value) && !groupId.value) { message.warning('请选择车间班组'); return }
  if (action.value === 'issue' && (!groupId.value || !groups.value.some(g=>g.groupId===groupId.value) || !selectedScope.value || !selectedLine.value)) { message.warning('请选择车间班组'); return }
  if (action.value === 'issue' && (selectedLine.value?.processVersions?.length || 0)>1 && !processVersionId.value) { message.warning('请选择工艺版本'); return }
  if (action.value === 'issue' && Number(quantity.value) > Number(selectedLine.value?.availableQuantity)) { message.warning('数量不能超过当前可派数量'); return }
  busy.value=true
  try {
    let response:any
    if (action.value === 'issue') {
      const s=selectedScope.value!, l=selectedLine.value!, g=groups.value.find(x=>x.groupId===groupId.value)!
      response=await api.post('/production/tasks',{scheduleId:s.scheduleId,poNumber:s.poNumber,deliveryIndex:s.deliveryIndex,stageKey:s.stageKey,lineKey:l.lineKey,workshopId:g.workshopId,groupId:g.groupId,quantity:quantity.value,processVersionId:processVersionId.value})
    } else {
      const t=selectedTask.value!
      const body:any={revision:t.revision}
      if (action.value==='complete') body.qualifiedQuantity=quantity.value
      else if (needsQuantity.value) body.quantity=quantity.value
      if (action.value === 'transfer') body.groupId=groupId.value
      if (action.value === 'receive') body.groupId=t.receiveGroupId
      if (reason.value.trim()) body.reason=reason.value.trim()
      response=await api.post(`/production/tasks/${encodeURIComponent(t.id)}/${action.value}`,body)
    }
    result(response); dialog.value=false; message.success('操作成功'); emit('refresh'); await load()
  } catch(e:any) { message.error(e?.message || '操作失败，请核对后重试') }
  finally { busy.value=false }
}
function bottleneck(l:Line) {
  const parts:string[]=[]
  if (l.materialQuantity == null) parts.push('物料可用量待核实')
  else if (l.materialQuantity < l.plannedQuantity - l.issuedQuantity) parts.push(`物料可用 ${l.materialQuantity}`)
  if (l.predecessorQuantity != null && l.predecessorQuantity < l.plannedQuantity - l.issuedQuantity) parts.push(`前序可用 ${l.predecessorQuantity}`)
  return parts.join('；') || '—'
}
</script>
<template>
  <section class="task-panel">
    <div class="task-heading"><div><span v-if="!standalone" class="number">05</span><strong>{{ standalone?'我的生产任务':'生产任务' }}</strong><small>按工段查看与办理</small></div><a-button size="small" @click="load" :loading="loading">刷新</a-button></div>
    <a-alert v-if="error" type="error" show-icon :message="error"><template #action><a-button size="small" @click="load">重试</a-button></template></a-alert>
    <div v-if="!planId && !standalone" class="notice">请选择投产计划。<div v-if="plans.length" class="plan-choices"><span v-for="p in plans" :key="p.id"><a @click="emit('select-plan', String(p.id))">{{ p.outputNo || p.planNo || p.id }}</a>（{{ planStatusLabels[p.status] || p.status || '—' }}）</span></div><p v-else>暂无投产计划，请先创建投产计划。</p></div>
    <template v-else>
      <div v-if="!standalone && !schedules.length" class="notice">当前没有排期，请先安排生产排期。 <a @click="emit('gotoSchedule')">前往工段排期</a></div>
      <div class="controls"><a-select v-model:value="stage" style="width: 160px" aria-label="工段"><a-select-option value="">选择工段查看统计</a-select-option><a-select-option v-for="s in stageOptions" :key="s.value" :value="s.value">{{ s.label }}</a-select-option></a-select><a-switch v-if="!standalone && can('production:task:execute')" v-model:checked="mine" /> <span v-if="!standalone && can('production:task:execute')">我的任务</span><a-button v-if="!standalone && can('production:task:material')" size="small" @click="openMaterials">实收与分配</a-button></div>
      <div v-if="totals && !error" class="metrics"><span>计划 <b>{{ !standalone && can('production:task:issue') ? totals.planned : '—' }}</b></span><span>已下达 <b>{{ !standalone && can('production:task:issue') ? totals.issued : '—' }}</b></span><span>可派 <b>{{ !standalone && can('production:task:issue') ? totals.available : '—' }}</b></span><span>完工 <b>{{ ((standalone || mine) ? can('production:task:execute') : ((can('production:task:list') || can('production:task:material')) && can('production:plan:list'))) ? totals.completed : '—' }}</b></span><span>已移交 <b>{{ ((standalone || mine) ? can('production:task:execute') : ((can('production:task:list') || can('production:task:material')) && can('production:plan:list'))) ? totals.transferred : '—' }}</b></span><small v-if="standalone || mine">完工与移交仅统计我的任务</small></div>
      <p v-else-if="!error" class="hint">选择工段后查看数量，各工段不合计。</p>
      <template v-if="!standalone && can('production:task:issue')"><h4>可派范围</h4><div class="table-wrap"><table><thead><tr><th>排期单</th><th>PO / 批次</th><th>工段</th><th>款号 / 色码</th><th>计划</th><th>已下达</th><th>可派</th><th>限制提示</th><th>操作</th></tr></thead><tbody><template v-for="s in visibleScopes" :key="`${s.scheduleId}-${s.poNumber}-${s.deliveryIndex}-${s.stageKey}`"><tr v-for="l in s.lines" :key="l.lineKey"><td>{{ s.scheduleNo }}</td><td>{{ scopeName(s) }}</td><td>{{ s.stageName }}</td><td>{{ l.styleNo || '—' }} / {{ l.colorName || '—' }} / {{ l.sizeName || '—' }}</td><td>{{ l.plannedQuantity }}</td><td>{{ l.issuedQuantity }}</td><td>{{ l.availableQuantity }}</td><td>{{ bottleneck(l) }}</td><td><a-button type="link" size="small" :disabled="!l.availableQuantity || l.materialQuantity == null" @click="openIssue(s,l)">下达</a-button></td></tr></template></tbody></table><a-empty v-if="!visibleScopes.length && !loading && !error" description="暂无可派范围" /></div></template>
      <h4>任务记录</h4><div v-if="!((standalone || mine) ? can('production:task:execute') : ((can('production:task:list') || can('production:task:material')) && can('production:plan:list')))" class="notice">当前账号无任务列表权限</div><div v-else class="table-wrap"><table><thead><tr><th>状态</th><th>任务单号</th><th>PO / 批次</th><th>工段</th><th>款号 / 色码</th><th>车间 / 班组</th><th>任务 / 报工 / 完工</th><th>移交 / 接收</th><th>计划日期</th><th>操作</th></tr></thead><tbody><tr v-for="t in visibleRows" :key="t.id"><td>{{ labels[t.status] || t.status }}</td><td>{{ t.taskNo }}</td><td>{{ scopeName(t) }}</td><td>{{ t.stageName }}</td><td>{{ t.styleNo || '—' }} / {{ t.colorName || '—' }} / {{ t.sizeName || '—' }}</td><td>{{ t.workshopName }} / {{ t.groupName }}</td><td>{{ t.quantity }} / {{ t.reportedQuantity }} / {{ t.qualifiedQuantity }}</td><td>{{ t.transferredQuantity }} / {{ t.receivedQuantity }}</td><td>{{ t.start || '—' }}～{{ t.end || '—' }}</td><td class="actions"><template v-if="can('production:task:execute') && t.canExecute"><a v-if="t.status==='issued' && (!t.needsMaterial || t.materialIssued)" @click="openAction(t,'start')">开工</a><a v-if="t.status==='started'" @click="openAction(t,'report')">报工</a><a v-if="t.status==='started' && t.reportedQuantity === t.quantity" @click="openAction(t,'complete')">完工</a><span v-if="t.status==='started' && t.reportedQuantity < t.quantity" class="hint">报满后可完工</span><a v-if="t.status==='completed' && t.nextStageKey && t.qualifiedQuantity > t.transferredQuantity" @click="openAction(t,'transfer')">移交</a></template><a v-if="can('production:task:execute') && t.canReceive" @click="openAction(t,'receive')">接收</a><a v-if="!standalone && can('production:task:material') && t.needsMaterial && !t.materialIssued && t.status==='issued'" @click="openAction(t,'issue-material')">领料</a><a v-if="!standalone && can('production:task:material') && t.needsMaterial && t.materialIssued && t.status==='issued'" @click="openAction(t,'return-material')">退料</a><a v-if="!standalone && can('production:task:issue') && !t.materialIssued && t.status==='issued'" @click="openAction(t,'cancel')">取消</a></td></tr></tbody></table><a-empty v-if="!visibleRows.length && !loading && !error" description="暂无任务" /></div>
    </template>
    <a-drawer v-model:open="materialsOpen" title="实收与分配" width="900">
      <a-alert v-if="materialError" type="error" :message="materialError"><template #action><a-button @click="loadMaterials">重试</a-button></template></a-alert>
      <a-spin :spinning="materialLoading"><h4>实收批次</h4><a-input v-if="receipts.length" v-model:value="voidReason" placeholder="冲销时填写原因，已分配的批次请先退料并释放余额" :maxlength="500" /><div class="table-wrap"><table><thead><tr><th>仓库</th><th>实收单 / 批次</th><th>物料 / 来源</th><th>实收 / 合格 / 可用</th><th>状态</th></tr></thead><tbody><tr v-for="r in receipts" :key="r.id"><td>{{ warehouses.find(w=>w.value===r.warehouseId)?.label || r.warehouseId }}</td><td>{{ r.receiptNo }} / {{ r.batchNo || '—' }}</td><td>{{ r.materialKey }} / {{ r.supply }}</td><td>{{ r.receivedQuantity }} / {{ r.qualifiedQuantity }} / {{ r.availableQuantity }}</td><td>{{ r.voidedAt ? '已冲销' : '有效' }} <a-button v-if="!r.voidedAt" type="link" danger size="small" :disabled="busy || Number(r.availableQuantity)!==Number(r.qualifiedQuantity)" @click="confirmVoid(r)">冲销</a-button></td></tr></tbody></table><a-empty v-if="!receipts.length" description="暂无实收批次" /></div>
      <h4>登记实收</h4><div class="material-form"><a-select v-model:value="materialForm.warehouseId" :options="warehouses" placeholder="仓库" /><a-input v-model:value="materialForm.receiptNo" placeholder="实收单号" /><a-input v-model:value="materialForm.batchNo" placeholder="批次号（必填）" /><a-select v-model:value="materialForm.materialKey" placeholder="物料"><a-select-option v-for="m in materialChoices" :key="m.materialKey" :value="m.materialKey">{{ m.label }}</a-select-option></a-select><a-select v-model:value="materialForm.supply" placeholder="供料来源"><a-select-option value="customer">客供</a-select-option><a-select-option value="purchase">采购</a-select-option></a-select><a-input-number v-model:value="materialForm.receivedQuantity" :min="0.000001" :precision="6" placeholder="实收数量" /><a-input-number v-model:value="materialForm.qualifiedQuantity" :min="0" :precision="6" placeholder="合格数量" /><a-input v-model:value="materialForm.remark" placeholder="收货及验收说明（必填）" /><a-button type="primary" :loading="busy" @click="saveMaterial('receipts')">保存实收</a-button></div>
      <h4>分配明细</h4><div class="table-wrap"><table><thead><tr><th>批次 ID</th><th>PO / 批次</th><th>工段 / 色码范围</th><th>分配 / 已领 / 已释放</th><th>操作</th></tr></thead><tbody><tr v-for="a in allocations" :key="a.id"><td>{{ a.receiptId }}</td><td>{{ scopeName(a) }}</td><td>{{ a.stageKey }} / {{ a.lineKey }}</td><td>{{ a.quantity }} / {{ a.issuedQuantity }} / {{ a.releasedQuantity }}</td><td><a-button size="small" :disabled="busy || Number(a.quantity) <= Number(a.issuedQuantity) + Number(a.releasedQuantity)" @click="confirmRelease(a)">释放余额</a-button></td></tr></tbody></table><a-empty v-if="!allocations.length" description="暂无分配" /></div><a-input v-model:value="releaseReason" placeholder="释放余额前填写原因" />
      <h4>分配物料</h4><div class="material-form"><a-select v-model:value="allocationForm.receiptId" placeholder="实收批次"><a-select-option v-for="r in receipts" :key="r.id" :value="r.id" :disabled="!!r.voidedAt || r.availableQuantity <= 0">{{ r.receiptNo }} / {{ r.batchNo }} / {{ r.materialKey }}（可用 {{ r.availableQuantity }}）</a-select-option></a-select><a-select v-model:value="allocationForm.scopeKey" placeholder="排期工段色码"><a-select-option v-for="x in scopeLines" :key="x.key" :value="x.key">{{ x.scope.scheduleNo }} / {{ x.scope.poNumber }} / {{ x.scope.stageName }} / {{ x.line.colorName }} / {{ x.line.sizeName }}</a-select-option></a-select><a-input-number v-model:value="allocationForm.quantity" :min="0.000001" :precision="6" placeholder="分配数量" /><a-button type="primary" :loading="busy" @click="saveMaterial('allocations')">保存分配</a-button></div></a-spin>
    </a-drawer>
    <a-modal v-model:open="dialog" :title="actionLabels[action]" :confirm-loading="busy" :mask-closable="false" ok-text="确认" cancel-text="返回" @ok="submit"><p v-if="selectedTask">{{ selectedTask.taskNo }} · {{ selectedTask.stageName }} · {{ selectedTask.groupName }}</p><p v-if="action==='issue' && selectedScope && selectedLine">{{ selectedScope.scheduleNo }} · {{ selectedScope.poNumber }} · {{ selectedScope.stageName }} · {{ selectedLine.colorName }} / {{ selectedLine.sizeName }}，当前可派 {{ selectedLine.availableQuantity }}</p><a-form layout="vertical"><a-form-item v-if="action==='issue' || action==='transfer'" :label="action==='transfer' ? '接收车间 / 班组' : '车间 / 班组'" required><a-select v-model:value="groupId" placeholder="请选择车间班组"><a-select-option v-for="g in groups" :key="g.groupId" :value="g.groupId">{{ g.workshopName }} / {{ g.groupName }}</a-select-option></a-select></a-form-item><a-form-item v-if="action==='issue' && (selectedLine?.processVersions?.length || 0)>1" label="工艺版本" required><a-select v-model:value="processVersionId" :options="selectedLine?.processVersions?.map(v=>({value:v.id,label:v.label}))" placeholder="请选择工艺版本" /></a-form-item><a-form-item v-if="needsQuantity" :label="action==='complete' ? '合格数量' : '数量'" required><a-input-number v-model:value="quantity" :min="action==='complete' ? 0 : 1" :precision="0" style="width:100%" /></a-form-item><a-form-item v-if="action==='cancel' || action==='return-material'" :label="action==='cancel' ? '取消原因' : '退料原因'" required><a-input v-model:value="reason" :maxlength="500" /></a-form-item></a-form></a-modal>
  </section>
</template>
<style scoped>
.task-panel{background:#fff;padding:16px;min-width:0}.task-heading,.controls,.metrics{display:flex;align-items:center;gap:12px}.task-heading{justify-content:space-between;border-bottom:1px solid #e8edf3;padding-bottom:10px}.number{color:#1677ff;margin-right:10px;font-weight:700}.task-heading small{color:#8491a1;margin-left:12px}.controls{margin:14px 0}.metrics{background:#f4f8fd;padding:12px;flex-wrap:wrap}.metrics span{min-width:110px;color:#637386}.metrics b{font-size:18px;color:#1d334c;margin-left:8px}.metrics small,.hint{color:#8491a1}.plan-choices{display:flex;flex-wrap:wrap;gap:12px;margin-top:8px}.notice{padding:12px;background:#f5f8fc;color:#5e7085;margin-top:12px}.task-panel h4{margin:18px 0 8px}.table-wrap{overflow:auto;max-height:360px;border:1px solid #e8edf3}table{border-collapse:collapse;width:100%;min-width:1000px;font-size:13px}th,td{padding:8px;border-bottom:1px solid #edf0f4;text-align:left;white-space:nowrap}th{background:#f7f9fc;color:#637386;position:sticky;top:0}.actions a{margin-right:10px}.material-form{display:grid;grid-template-columns:repeat(3,minmax(150px,1fr));gap:8px;margin-bottom:16px}.material-form :deep(.ant-input-number){width:100%}
</style>
