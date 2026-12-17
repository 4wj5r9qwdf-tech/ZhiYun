<!--
文件版本：1.2.0
文件用途：编辑生产排期单内各 PO 或交付批次的工段日期。
功能目的：在同一页面填写各工段计划时间、核对预计可发货日及风险。
设计思路：默认逐个交付范围编辑，同交期可以显式复制，日期分别写入各来源。
实现方法：左侧切换 PO／批次，右侧使用紧凑工段表并列展示开工条件、日期和排期提示。
关键约束：交期只读；切换范围不丢草稿；顺排只调整选中的来源。
依赖与引用：frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员：待追溯
初始开发时间：2026-12-12
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
既有文件头记录（仅供追溯）
-->
<!--
文件用途：编辑生产排期单内各 PO 或交付批次的工段日期。
文件版本：1.2.0
功能目的：在同一页面填写各工段计划时间、核对预计可发货日及风险。
设计思路：默认逐个交付范围编辑，同交期可以显式复制，日期分别写入各来源。
实现方法：左侧切换 PO／批次，右侧使用紧凑工段表并列展示开工条件、日期和排期提示。
关键约束：交期只读；切换范围不丢草稿；顺排只调整选中的来源。
依赖与引用：frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员、当前责任人：待确认
初始开发时间、最近修改时间：2026-12-12
AI辅助工具：Codex；最近修改人员：Codex
修改标记：ZY-ERP-20261212-单据头备注及公共排期表；ZY-ERP-20261212-按排期效果图调整信息密度和逐工段提示
最近测试时间、测试状态：见生产计划任务文档。
-->
<script lang="ts">
export type ScheduleDates = {key:string;start?:string;end?:string}
export type ScheduleStage = ScheduleDates & {
  name:string; readyDate?:string; waitingMaterials?:string[]; limitingMaterial?:string
}
export type ScheduleSource = {
  key:string; poNumber:string; label:string; quantity:number; dueDate?:string; shippingDate?:string
  stages:ScheduleStage[]; arrivalIssues:string[]; arrivalPending?:boolean; outsourcingRisk:boolean
}
export type ScheduleUpdate = {key:string; stages:ScheduleDates[]; shippingDate?:string}
</script>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import DatePicker from 'ant-design-vue/es/date-picker'
import message from 'ant-design-vue/es/message'
import dayjs from 'dayjs'
import FoundationTable from './FoundationTable.vue'

const props=defineProps<{
  groups:ScheduleSource[]
  options:{value:string;label:string;disabled?:boolean}[]
  editable:boolean
  busy:boolean
}>()
const scope=defineModel<string[]>('scope',{required:true})
const emit=defineEmits<{
  stageDate:[key:string,stageKey:string,field:'start'|'end',value?:string]
  shippingDate:[key:string,value?:string]
  applyDates:[update:ScheduleUpdate]
  copyDates:[sourceKey:string,targets:string[]]
}>()

const activeKey=ref('')
const copyOpen=ref(false),copyTargets=ref<string[]>([])
const preview=ref<ScheduleUpdate>()
const active=computed(()=>props.groups.find(group=>group.key===activeKey.value) || props.groups[0])
const shorts=(date?:string)=>date ? date.slice(5).replace('-','/') : '—'
const stageColumns=[
  {key:'stage',title:'工段',width:130},
  {key:'condition',title:'开工条件',width:300},
  {key:'start',title:'计划开始',width:132},
  {key:'end',title:'计划完成',width:132},
  {key:'hint',title:'排期提示'},
]
const stageTableHeight='max(136px, calc(100dvh - 405px))'
// 仅从本单所选范围推荐已知且相同客户交期的对象。复制之后各来源仍独立维护。
const sameDueGroups=computed(()=>{
  const current=active.value
  return current?.dueDate
    ? props.groups.filter(group=>group.key!==current.key && group.dueDate===current.dueDate) : []
})
const currentDatesValid=computed(()=>{
  const group=active.value
  return !!group && !!(group.shippingDate || group.stages.some(stage=>stage.start || stage.end)) && !invalidStage(group)
})
const hasAvailableScope=computed(()=>props.options.some(option=>!option.disabled))
const shiftable=computed(()=>{
  const current=active.value
  return !!current?.stages.length && current.stages.every(stage=>!!stage.start && !!stage.end) &&
    !invalidStage(current) && current.stages.some(stage=>!!stage.readyDate && stage.readyDate>stage.start!)
})
watch(active,()=>{
  preview.value=undefined
  copyTargets.value=copyTargets.value.filter(key=>sameDueGroups.value.some(group=>group.key===key))
  if(!sameDueGroups.value.length) copyOpen.value=false
})

function choose(key:string) {
  activeKey.value=key
  copyOpen.value=false
}

function removeActivePo() {
  const current=active.value
  if(!current || !props.editable || props.busy) return
  // 整 PO 移出本单已纳入的所有批次。先切换到剩余范围；重新纳入时仍可找回本次填写的日期。
  const remaining=props.groups.filter(group=>group.poNumber!==current.poNumber)
  choose(remaining[0]?.key || '')
  scope.value=remaining.map(group=>group.key)
}

function stageDateErrors(group:ScheduleSource) {
  const errors=new Map<string,string>()
  let previousStart:string|undefined
  for(const stage of group.stages) {
    // 服务端按前序开始时间校验，允许有实际分批交接依据的工段排期重叠。
    if(stage.start && stage.end && stage.end<stage.start) errors.set(stage.key,'完成日早于开始日')
    else if(stage.start && previousStart && stage.start<previousStart) errors.set(stage.key,'开始日早于前序工段开始日')
    else if(stage.end && group.shippingDate && stage.end>group.shippingDate) errors.set(stage.key,'完成日晚于预计可发货日')
    previousStart=stage.start || previousStart
  }
  return errors
}
function invalidStage(group:ScheduleSource) {
  const errors=stageDateErrors(group)
  const first=group.stages.find(stage=>errors.has(stage.key))
  return first ? first.name+errors.get(first.key) : ''
}
function materialLate(stage:ScheduleStage) {
  return !!(stage.start && stage.readyDate && stage.start<stage.readyDate)
}
const stageRows=computed(()=>{
  const group=active.value
  if(!group) return []
  const errors=stageDateErrors(group)
  return group.stages.map((stage,index)=>{
    const dateError=errors.get(stage.key)
    const late=materialLate(stage)
    const datesEntered=stage.start && stage.end
    // 前道只展示本单计划时间。逐行提示分别反映日期冲突、预计到料和录入进度。
    const hint=dateError || (late ? '齐料晚于开工' : stage.waitingMaterials?.length ? '到料待安排' :
      !datesEntered ? '待补日期' : group.arrivalPending ? '到料待核对' : '日期已填')
    return {...stage,id:stage.key,previous:group.stages[index-1],hint,warning:!!dateError || late || !!stage.waitingMaterials?.length}
  })
})
function riskBadge(group:ScheduleSource) {
  if(invalidStage(group) || group.stages.some(materialLate) || group.outsourcingRisk ||
    group.shippingDate && group.dueDate && group.shippingDate>group.dueDate) return '有排期风险'
  if(group.arrivalPending || group.arrivalIssues.length || group.stages.some(stage=>stage.waitingMaterials?.length)) return '到料待核对'
  return group.shippingDate && group.stages.every(stage=>stage.start && stage.end) ? '已填写' : '待补日期'
}
const activeRisks=computed(()=>{
  const group=active.value
  if(!group) return []
  const risks:string[]=[]
  const dateError=invalidStage(group)
  if(dateError) risks.push(dateError)
  for(const stage of group.stages) {
    if(materialLate(stage)) risks.push(`${stage.name} · ${stage.limitingMaterial||'物料'} · 预计 ${shorts(stage.readyDate)} 齐料，晚于计划开工。`)
  }
  if(group.shippingDate && group.dueDate && group.shippingDate>group.dueDate) {
    risks.push(`预计 ${shorts(group.shippingDate)} 可发货，晚于客户交期 ${dayjs(group.shippingDate).diff(group.dueDate,'day')} 天。`)
  }
  if(group.outsourcingRisk) risks.push('预计外协回厂日期与工段或交期冲突。')
  if(group.arrivalPending) risks.push('预计到料待核对，可先填写排期。')
  return [...new Set([...risks,...group.arrivalIssues])]
})
const previewLate=computed(()=>{
  const due=active.value?.dueDate, shipping=preview.value?.shippingDate
  return due && shipping && shipping>due ? dayjs(shipping).diff(due,'day') : 0
})

function buildPreview() {
  const group=active.value
  if(!group || !shiftable.value) return
  let delay=0
  // 已排定的工段时长和间隔保持一致；后续工段遇到更晚的齐料日时继续累计顺延。
  const dates=group.stages.map(stage=>{
    if(stage.readyDate) delay=Math.max(delay,dayjs(stage.readyDate).diff(stage.start,'day'))
    return {key:stage.key,start:dayjs(stage.start).add(delay,'day').format('YYYY-MM-DD'),
      end:dayjs(stage.end).add(delay,'day').format('YYYY-MM-DD')}
  })
  preview.value={key:group.key,stages:dates,
    shippingDate:group.shippingDate?dayjs(group.shippingDate).add(delay,'day').format('YYYY-MM-DD'):undefined}
}
function openCopy() {
  copyTargets.value=[]
  copyOpen.value=true
}
function applyPreview() {
  if(!preview.value || props.busy) return
  emit('applyDates',preview.value)
  preview.value=undefined
}
function submitCopy() {
  if(props.busy || !active.value || !copyTargets.value.length || !currentDatesValid.value) return
  const eligible=new Set(sameDueGroups.value.map(group=>group.key))
  const targets=copyTargets.value.filter(key=>eligible.has(key))
  if(!targets.length) return
  emit('copyDates',active.value.key,targets)
  copyOpen.value=false
  message.success(`已应用到 ${targets.length} 个 PO / 批次，保存后生效`)
}
</script>

<template>
  <section class="schedule-editor" aria-label="生产排期">
    <div v-if="active" class="schedule-layout">
      <nav class="schedule-navigation" aria-label="切换排期 PO 或批次">
        <strong>PO / 交付批次</strong>
        <button v-for="group in props.groups" :key="group.key" type="button"
          :class="{active:active.key===group.key}" :aria-pressed="active.key===group.key"
          @click="choose(group.key)">
          <strong>{{ group.label }}</strong>
          <span>投产 {{ group.quantity }} 件</span>
          <span>交期 {{ group.dueDate || '待确认' }}</span>
          <span :class="{'schedule-risk-text':riskBadge(group)!=='已填写'}">{{ riskBadge(group) }}</span>
        </button>
      </nav>
      <div class="schedule-detail">
        <div class="schedule-heading">
          <strong>{{ active.label }} · {{ active.quantity }} 件</strong>
          <span class="schedule-due">客户交期 <b>{{ active.dueDate || '待确认' }}</b></span>
          <div v-if="props.editable" class="schedule-heading-actions">
            <a-tooltip v-if="sameDueGroups.length" :title="currentDatesValid ? '' : '填写排期日期并核对日期顺序后，即可应用到同交期范围'">
              <span><a-button size="small" :disabled="props.busy || !currentDatesValid" @click="openCopy">同交期一起排</a-button></span>
            </a-tooltip>
            <a-button size="small" danger :disabled="props.busy"
              :title="'移除 ' + active.poNumber + ' 在本单的全部交付范围'" @click="removeActivePo">移除 PO</a-button>
          </div>
        </div>
        <a-alert v-if="activeRisks.length" class="schedule-notice" type="warning" show-icon>
          <template #message><div v-for="risk of activeRisks" :key="risk">{{ risk }}</div></template>
          <template v-if="props.editable && shiftable && !preview" #action>
            <a-button type="primary" size="small" :disabled="props.busy" @click="buildPreview">查看顺排建议</a-button>
          </template>
        </a-alert>
        <div v-if="preview" class="schedule-preview">
          <strong>按预计齐料日顺排</strong>
          <div class="schedule-preview-dates">
            <span v-for="(stage,index) of preview.stages" :key="stage.key">
              {{ active.stages[index]?.name }} {{ shorts(stage.start) }}–{{ shorts(stage.end) }}
            </span>
            <strong v-if="preview.shippingDate">预计可发货 {{ shorts(preview.shippingDate) }}</strong>
            <span v-if="previewLate" class="schedule-risk-text">晚于客户交期 {{ previewLate }} 天</span>
          </div>
          <a-space wrap><a-button type="primary" size="small" :disabled="props.busy" @click="applyPreview">应用到本 PO / 批次</a-button>
            <a-button size="small" @click="preview=undefined">保留原排期</a-button></a-space>
        </div>
        <FoundationTable class="schedule-grid" storage-key="production_schedule_stages" :columns="stageColumns"
          :rows="stageRows" :body-max-height="stageTableHeight">
          <template #cell="{column, row:record}">
            <strong v-if="column.key==='stage'">{{ record.name }}</strong>
            <div v-else-if="column.key==='condition'" class="schedule-conditions">
              <a-popover v-if="record.waitingMaterials?.length" title="到料待安排" :trigger="['hover','focus','click']">
                <template #content><div v-for="name of record.waitingMaterials" :key="name">{{ name }}</div></template>
                <a-button size="small" type="link" class="schedule-issue-link">待安排 {{ record.waitingMaterials.length }} 项</a-button>
              </a-popover>
              <span v-else-if="record.readyDate" class="schedule-ready">
                <span v-if="record.limitingMaterial" class="schedule-material" :title="record.limitingMaterial">{{ record.limitingMaterial }}</span>
                <span>预计 <span class="schedule-date">{{ record.readyDate }}</span> 齐料</span>
              </span>
              <span v-else-if="active.arrivalPending" class="schedule-muted">预计到料待核对</span>
              <span v-if="record.previous" class="schedule-muted">
                {{ record.previous.end ? `${record.previous.name}计划完成 ${record.previous.end}` : `待排${record.previous.name}完成日` }}
              </span>
              <span v-else-if="!record.readyDate && !record.waitingMaterials?.length && !active.arrivalPending" class="schedule-muted">—</span>
            </div>
            <template v-else-if="column.key==='start' || column.key==='end'">
              <DatePicker v-if="props.editable" size="small" :disabled="props.busy" :value="record[column.key]" value-format="YYYY-MM-DD"
                :aria-label="record.name+(column.key==='start' ? '计划开始' : '计划完成')"
                :placeholder="column.key==='start' ? '计划开始' : '计划完成'"
                @change="(_,date)=>emit('stageDate',active!.key,record.key,column.key==='start' ? 'start' : 'end',date || undefined)" />
              <span v-else>{{ record[column.key] || '待排期' }}</span>
            </template>
            <span v-else-if="column.key==='hint'" :class="record.warning ? 'schedule-risk-text' : 'schedule-muted'">{{ record.hint }}</span>
          </template>
        </FoundationTable>
        <div class="schedule-shipping"><label>预计可发货日
          <DatePicker v-if="props.editable" :disabled="props.busy" :value="active.shippingDate" value-format="YYYY-MM-DD"
            aria-label="预计可发货日" @change="(_,date)=>emit('shippingDate',active!.key,date || undefined)" />
          <strong v-else>{{ active.shippingDate || '待排期' }}</strong>
        </label></div>
      </div>
    </div>
    <a-empty v-else :description="props.options.length && !hasAvailableScope
      ? '本投产范围已全部排期，可打开生产计划单查看原排期单'
      : (props.editable && hasAvailableScope ? '本单暂无排期范围，可从上方重新纳入' : '本单暂无排期范围')" />
    <a-modal v-model:open="copyOpen" title="同交期一起排" ok-text="应用到所选范围" cancel-text="取消"
      :ok-button-props="{disabled:!copyTargets.length || !currentDatesValid}" @ok="submitCopy">
      <p v-if="active">选中的 PO / 批次将使用 {{ active.label }} 的排期。当前排期中的空白项也会覆盖选中范围的已有日期。</p>
      <a-checkbox-group v-model:value="copyTargets" class="schedule-copy-options" aria-label="同交期排期范围">
        <a-checkbox v-for="group of sameDueGroups" :key="group.key" :value="group.key">{{ group.label }} · {{ group.dueDate }}</a-checkbox>
      </a-checkbox-group>
    </a-modal>
  </section>
</template>

<style scoped>
.schedule-editor { min-width:0; font-size:13px; color:#243b59; }
.schedule-layout { display:grid; grid-template-columns:192px minmax(0,1fr); align-items:stretch; }
.schedule-navigation { min-width:0; max-height:max(160px,calc(100dvh - 235px)); overflow:auto; display:flex; flex-direction:column; gap:3px; padding:9px 8px; background:#f7f9fc; border-right:1px solid #e5ebf4; }
.schedule-navigation > strong { padding:2px 5px; color:#172b4d; font-size:13px; }
.schedule-navigation button { display:grid; gap:2px; text-align:left; cursor:pointer; width:100%; padding:6px 7px; border-radius:5px; border:1px solid transparent; background:transparent; color:#172b4d; line-height:1.38; overflow-wrap:anywhere; }
.schedule-navigation button:hover { background:#f5f8fd; }
.schedule-navigation button.active { border-color:#b6ccff; background:#eaf1ff; color:#1e54b7; }
.schedule-navigation button span { white-space:normal; overflow-wrap:anywhere; color:#526681; font-size:12px; }
.schedule-navigation button span.schedule-risk-text { color:#895109; }
.schedule-shipping { padding:12px 8px; border-bottom:1px solid #e5ebf4; }
.schedule-shipping label { display:flex; align-items:center; gap:10px; font-weight:600; }
.schedule-detail { min-width:0; padding:8px 12px 10px; }
.schedule-heading,.schedule-heading-actions,.schedule-preview-dates { display:flex; align-items:center; gap:5px 12px; flex-wrap:wrap; }
.schedule-heading { padding:0 0 7px; min-height:28px; }
.schedule-heading > strong { color:#172b4d; font-size:15px; margin-right:8px; }
.schedule-heading label { display:flex; align-items:center; gap:6px; flex-wrap:wrap; color:#526681; }
.schedule-heading-actions { margin-left:auto; gap:6px; }
.schedule-heading :deep(.ant-picker) { width:122px; }
.schedule-due { color:#526681; }
.schedule-due b,.schedule-date { color:#253858; font-weight:600; white-space:nowrap; }
.schedule-notice,.schedule-preview { margin-bottom:8px; }
.schedule-notice { font-size:13px; }
.schedule-preview { padding:8px 10px; border-radius:6px; background:#edf3ff; font-size:13px; }
.schedule-preview-dates { margin:5px 0 8px; }
.schedule-muted { color:#62748f; }
.schedule-risk-text { color:#895109; font-weight:600; }
.schedule-grid :deep(.ant-table) { font-size:13px; }
.schedule-grid :deep(.ant-picker) { width:min(116px,100%); }
.schedule-conditions { display:flex; flex-direction:column; align-items:flex-start; gap:2px; }
.schedule-ready { display:flex; align-items:baseline; gap:5px; min-width:0; max-width:100%; }
.schedule-ready > span:last-child { flex:none; }
.schedule-material { min-width:0; max-width:100%; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.schedule-conditions .schedule-muted { font-size:12px; }
.schedule-issue-link { height:auto; padding:0; line-height:inherit; }
.schedule-copy-options { display:flex; flex-direction:column; gap:8px; max-height:245px; overflow:auto; }
@media(max-width:900px) {
  .schedule-layout { grid-template-columns:minmax(0,1fr); }
  .schedule-navigation { flex-direction:row; align-items:center; border-right:0; border-bottom:1px solid #e5ebf4; }
  .schedule-navigation > strong,.schedule-navigation button { flex:none; }
  .schedule-navigation button { width:auto; min-width:144px; }
  .schedule-ready { flex-direction:column; gap:1px; }
}
@media(max-width:560px) {
  .schedule-heading-actions { margin-left:0; }
}
</style>
