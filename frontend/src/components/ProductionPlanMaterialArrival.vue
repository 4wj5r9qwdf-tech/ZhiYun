<!--
修改标记：ZY-ERP-20261221-工作台按 PO 定位到料及其交付批次
文件版本：2.2.0
文件用途：展示生产计划按物料档案汇总的到料情况，并进入批次明细。
功能目的：主表每种物料一行；批次内分别安排各颜色、规格和录入单位。
设计思路：汇总展示与批次维护分层，底层仍保留 BOM 精确物料身份及 PO 分配。
实现方法：列表按物料档案归并并显示整种物料的工段，弹窗按批次关联明细，沿用原草稿保存入口。
关键约束：不得混加不同库存单位；过滤和批量改期不能影响范围外的共用批次。
依赖与引用：ProductionPlanArrivalBatchEditor.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员：待确认
初始开发时间：2026-12-08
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
文件用途：展示生产计划按物料档案汇总的到料情况，并进入批次明细。
文件版本：2.2.0
功能目的：主表每种物料一行；批次内分别安排各颜色、规格和录入单位。
设计思路：汇总展示与批次维护分层，底层仍保留 BOM 精确物料身份及 PO 分配。
实现方法：列表按物料档案归并并显示整种物料的工段，弹窗按批次关联明细，沿用原草稿保存入口。
关键约束：不得混加不同库存单位；过滤和批量改期不能影响范围外的共用批次。
依赖与引用：ProductionPlanArrivalBatchEditor.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员、当前责任人、最近修改人员：待确认
初始开发时间：2026-12-08
最近修改时间：2026-12-09
AI辅助工具：Codex
修改标记：ZY-ERP-20261207-按物料统一首次用料工段；ZY-ERP-20261209-业务新增表单键盘录入
最近测试时间、测试人员及结果：见任务文档。
本次键盘录入：JY（Codex 辅助），2026-12-09；范围与验证见 Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
-->
<script setup lang="ts">
import { computed, ref } from 'vue'
import { DatePicker, message, Modal } from 'ant-design-vue'
import ProductionPlanArrivalBatchEditor from './ProductionPlanArrivalBatchEditor.vue'
import {
  groupArrivalMaterials,materialBatchesForDate,materialSupplyLabels,newArrivalBatchKey,
  planSourceKey,planSourceLabel,readArrivalBatches,readMaterialStage,totalMaterialQuantity,writeArrivalBatches,
  type ArrivalBatchDraft,type ArrivalMaterial,type ArrivalSupply,type MaterialArrangement,
  type MaterialNeed,type MaterialSupply,type PlanMaterialPreview,
} from '../utils/productionPlanMaterials'

const props=defineProps<{
  preview?:PlanMaterialPreview; stages:{value:string;label:string}[]; editable:boolean; loading:boolean; stale:boolean; reviewed:boolean; initialPo?:string
}>()
const arrangements=defineModel<MaterialArrangement[]>({required:true})
const emit=defineEmits<{ refresh:[boolean] }>()
const keyword=ref(''),po=ref(props.initialPo?`po:${props.initialPo}`:undefined),supply=ref<MaterialSupply>(),category=ref<string>()
const selectedPo=computed(()=>po.value?.startsWith('po:')?po.value.slice(3):undefined)
const selectedBatch=computed(()=>selectedPo.value?undefined:po.value)
const selected=ref<string[]>([])
const bulkOpen=ref(false),bulkDate=ref<string>(),overwrite=ref(false)
const editorKey=ref<string>()
const columns=[
  {key:'material',title:'物料',width:210},
  {key:'spec',title:'包含规格',width:170},
  {key:'color',title:'包含颜色',width:115},
  {key:'supply',title:'供料方式',width:120},
  {key:'quantity',title:'需用量 / 已分配',width:155},
  {key:'dates',title:'预计到料',width:125},
  {key:'ready',title:'预计齐料日',width:110},
  {key:'stage',title:'首次用料工段',width:125},
  {key:'action',title:'操作',width:100},
]
const rows=computed(()=>props.preview?.rows||[])
const byKey=computed(()=>new Map(arrangements.value.map(row=>[row.key,row])))
const rowKeys=computed(()=>new Set(rows.value.map(row=>row.key)))
const obsolete=computed(()=>props.preview ? arrangements.value.filter(row=>!rowKeys.value.has(row.key)) : [])
const materials=computed(()=>groupArrivalMaterials(rows.value))
const fullMaterialByKey=computed(()=>new Map(materials.value.map(material=>[material.key,material])))
const editorMaterial=computed(()=>editorKey.value ? fullMaterialByKey.value.get(editorKey.value) : undefined)
const supplyOptions=Object.entries(materialSupplyLabels).map(([value,label])=>({value,label}))
const poOptions=computed(()=>[
  ...(props.initialPo?[{value:`po:${props.initialPo}`,label:`${props.initialPo} · 全部批次`}]:[]),
  ...[...new Map(rows.value.flatMap(row=>row.needs.map(need=>
    [planSourceKey(need.target),planSourceLabel(need.target)] as const))).entries()].map(([value,label])=>({value,label})),
])
const categories=computed(()=>[...new Set(rows.value.map(row=>row.category).filter(Boolean))].map(value=>({value,label:value})))
function matches(need:MaterialNeed) {
  // 工作台按 PO 定位时保留该 PO 的各交付批次。展开下拉仍可改为单批次或主动清除范围。
  return (!selectedPo.value || selectedPo.value===need.target.poNumber)
    && (!selectedBatch.value || selectedBatch.value===planSourceKey(need.target)) && (!supply.value || supply.value===need.supply)
}
const filteredMaterials=computed(()=>groupArrivalMaterials(rows.value.filter(row=>
  (!keyword.value || [row.material,row.spec,row.color].some(value=>value.toLowerCase().includes(keyword.value.trim().toLowerCase())))
  && (!category.value || row.category===category.value) && row.needs.some(matches))))
const selectedMaterials=computed(()=>filteredMaterials.value.filter(material=>selected.value.includes(material.key)))
// 批量填写覆盖当前筛选下的明细，包含其他分页选中的物料。
const bulkMaterials=computed(()=>selectedMaterials.value.length?selectedMaterials.value:filteredMaterials.value)
const selection=computed(()=>props.editable?{
  selectedRowKeys:selectedMaterials.value.map(material=>material.key),
  preserveSelectedRowKeys:true,
  onChange:(keys:(string|number)[])=>{selected.value=keys.map(String)},
}:undefined)

function propertyLabels(material:ArrivalMaterial,field:'spec'|'color') {
  return [...new Set(material.rows.map(row=>row[field] || (field==='spec'?'未指定规格':'未指定颜色')))]
}
function supplyModes(material:ArrivalMaterial) {
  return [...new Set(material.rows.flatMap(row=>row.needs.map(need=>need.supply)))]
}
function quantities(material:ArrivalMaterial) {
  const units=new Map<string,{unit:string;required:string[];allocated:string[]}>()
  for(const row of material.rows) {
    // 完整物料键的第四段是库存单位 ID，同名但不同单位的数量也分别汇总。
    const unitKey=row.key.split(':')[3] || row.unit
    const bucket=units.get(unitKey)||{unit:row.unit,required:[],allocated:[]}
    bucket.required.push(row.required)
    bucket.allocated.push(...(byKey.value.get(row.key)?.batches||[]).flatMap(batch=>
      batch.allocations.map(item=>item.quantity||'0')))
    units.set(unitKey,bucket)
  }
  return [...units.entries()].map(([key,bucket])=>({key,unit:bucket.unit,
    required:totalMaterialQuantity(bucket.required),allocated:totalMaterialQuantity(bucket.allocated)}))
}
function arrivalSummary(material:ArrivalMaterial) {
  const dates=[...new Set(material.rows.flatMap(row=>(byKey.value.get(row.key)?.batches||[])
    .flatMap(batch=>batch.date?[batch.date]:[])))].sort()
  return dates.length>1?`${dates.length} 个到料日期`:dates[0]||'待安排'
}
function readiness(material:ArrivalMaterial) {
  if(!props.reviewed) return '待核对'
  const dates=material.rows.flatMap(row=>props.preview?.materialReady?.[row.key]||[])
  if(!dates.length) return '待安排'
  // 整种物料所有规格和颜色都齐料才展示最后一个预计齐料日。
  return dates.length===material.rows.length?[...dates].sort().at(-1):'部分待齐'
}
function stageSummary(material:ArrivalMaterial) {
  // 物料工段覆盖全部规格和颜色，主表即使只筛到一个颜色也显示整种物料的状态。
  const full=fullMaterialByKey.value.get(material.key) || material
  const stage=readMaterialStage(full.rows,byKey.value)
  if(stage.mixed) return '按明细设置'
  return props.stages.find(option=>option.value===stage.effectiveStage)?.label||'待安排'
}
function applyChanges(changes:MaterialArrangement[]) {
  if(!changes.length) return
  // 增量替换本次修改的完整规格颜色键，其他物料和未改动记录继续沿用。
  const next=new Map(arrangements.value.map(row=>[row.key,row]))
  for(const row of changes) next.set(row.key,row)
  arrangements.value=[...next.values()]
}
function applyEditor(changes:MaterialArrangement[]) {
  applyChanges(changes)
  editorKey.value=undefined
}
function openBulk() { bulkDate.value=undefined; overwrite.value=false; bulkOpen.value=true }
function coveredTargets(drafts:ArrivalBatchDraft[]) {
  const covered=new Map<string,Set<string>>()
  for(const batch of drafts) for(const line of batch.lines) {
    const targets=covered.get(line.rowKey)||new Set<string>()
    for(const item of line.allocations) targets.add(planSourceKey(item.target))
    covered.set(line.rowKey,targets)
  }
  return covered
}
function inBulkScope(batch:ArrivalBatchDraft,scope:Map<string,Set<string>>) {
  // 共用批次必须同时覆盖所有明细和分配到的 PO，才允许批量修改其共享到料日。
  return batch.lines.every(line=>scope.has(line.rowKey) && line.allocations.length &&
    line.allocations.every(item=>scope.get(line.rowKey)?.has(planSourceKey(item.target))))
    && (!supply.value || batch.supply===supply.value || supply.value==='mixed' && !batch.supply)
}
function bulkChanges(material:ArrivalMaterial,date:string):MaterialArrangement[] {
  const full=fullMaterialByKey.value.get(material.key)
  if(!full) return []
  const drafts=readArrivalBatches(full.rows,arrangements.value)
  const scope=new Map(material.rows.map(row=>[row.key,new Set(row.needs.filter(matches).map(need=>planSourceKey(need.target)))]))
  const before=new Map([...writeArrivalBatches(drafts)].map(([key,batches])=>[key,JSON.stringify(batches)]))
  const covered=coveredTargets(drafts)
  for(const batch of drafts) {
    if((!batch.date || overwrite.value) && inBulkScope(batch,scope)) batch.date=date
  }
  const added=new Map<ArrivalSupply|null,ArrivalBatchDraft>()
  for(const row of material.rows) {
    const needs=row.needs.filter(need=>matches(need) && !covered.get(row.key)?.has(planSourceKey(need.target)))
    for(const item of materialBatchesForDate(needs,date)) {
      // 批量新增时同物料、同日、同来源合成一批，具体数量仍按各规格颜色分配。
      const source=item.supply??null
      let batch=added.get(source)
      if(!batch) {
        const key=newArrivalBatchKey()
        batch={key,batchKey:key,date,supply:source,lines:[]}
        added.set(source,batch)
        drafts.push(batch)
      }
      batch.lines.push({rowKey:row.key,quantity:item.quantity,allocations:item.allocations,automatic:false})
    }
  }
  return [...writeArrivalBatches(drafts)].flatMap(([key,batches])=>JSON.stringify(batches)===(before.get(key)||'[]')?[]:[
    {key,batches,stageKey:byKey.value.get(key)?.stageKey},
  ])
}
function applyBulk() {
  const date=bulkDate.value
  if(!date || !props.editable || props.stale) return
  const changes=bulkMaterials.value.flatMap(material=>bulkChanges(material,date))
  applyChanges(changes)
  bulkOpen.value=false
  message.info(changes.length?`已填写 ${changes.length} 条到料明细的预计到料日`:'所选物料没有符合条件的到料日期')
}
function clearObsolete() {
  Modal.confirm({title:'移除失效物料的到料安排？',content:'本次修改保存草稿后生效。',okText:'移除',cancelText:'返回',
    onOk:()=>{arrangements.value=arrangements.value.filter(row=>rowKeys.value.has(row.key))}})
}
</script>

<template>
  <div class="arrival-materials">
    <div class="materials-title">
      <a-space v-if="editable">
        <a-button :loading="loading" @click="emit('refresh',true)">{{ preview?'重新带出用料':'从 BOM 带出' }}</a-button>
        <a-button v-if="preview" :disabled="stale || !!obsolete.length" :loading="loading" @click="emit('refresh',false)">核对到料</a-button>
      </a-space>
    </div>
    <a-alert v-if="stale" type="warning" show-icon message="投产范围或数量有变化，请重新带出用料。" />
    <a-alert v-if="obsolete.length" type="warning" show-icon :message="`有 ${obsolete.length} 条到料明细已不在本次用料范围`">
      <template #action><a-button v-if="editable" size="small" danger @click="clearObsolete">移除失效安排</a-button></template>
    </a-alert>
    <a-alert v-if="preview?.issues.length" type="warning" show-icon message="部分用料待核对">
      <template #description>
        <ul class="material-issues"><li v-for="(issue,index) in preview.issues" :key="index">{{ planSourceLabel(issue.target) }} · {{ issue.message }}</li></ul>
      </template>
    </a-alert>
    <template v-if="rows.length">
      <div class="material-tools" data-form-keyboard-ignore>
        <a-input v-model:value="keyword" allow-clear placeholder="物料名称、规格或颜色" class="keyword" />
        <a-select v-model:value="po" :options="poOptions" allow-clear placeholder="全部 PO / 批次" />
        <a-select v-model:value="category" :options="categories" allow-clear placeholder="全部物料分类" />
        <a-select v-model:value="supply" :options="supplyOptions" allow-clear placeholder="全部供料方式" />
        <a-button v-if="editable" :disabled="!bulkMaterials.length || stale" @click="openBulk">批量填到料日{{ selectedMaterials.length ? `（${selectedMaterials.length}）` : '' }}</a-button>
      </div>
      <a-table :columns="columns" :data-source="filteredMaterials" :row-selection="selection" row-key="key" size="small"
        bordered :scroll="{x:1230}" :pagination="{pageSize:12,hideOnSinglePage:true,showSizeChanger:false,showTotal:(total:number)=>`共 ${total} 种物料`}">
        <template #bodyCell="{column,record}">
          <template v-if="column.key==='material'">
            <strong>{{ record.material }}</strong>
            <small v-if="record.category" class="detail-text">{{ record.category }}</small>
          </template>
          <template v-else-if="column.key==='spec' || column.key==='color'">
            <a-popover :trigger="['hover','focus','click']" :title="column.key==='spec'?'包含规格':'包含颜色'"
              v-if="propertyLabels(record as ArrivalMaterial,column.key).length>3">
              <template #content>
                <div class="all-properties">
                  <a-tag v-for="value in propertyLabels(record as ArrivalMaterial,column.key)" :key="value">{{ value }}</a-tag>
                </div>
              </template>
              <button type="button" class="property-summary">
                {{ propertyLabels(record as ArrivalMaterial,column.key).slice(0,3).join('、') }} 等 {{ propertyLabels(record as ArrivalMaterial,column.key).length }} 项
              </button>
            </a-popover>
            <span v-else>{{ propertyLabels(record as ArrivalMaterial,column.key).join('、') }}</span>
          </template>
          <template v-else-if="column.key==='supply'">
            <a-tag v-for="mode in supplyModes(record as ArrivalMaterial)" :key="mode">{{ materialSupplyLabels[mode] }}</a-tag>
          </template>
          <template v-else-if="column.key==='quantity'">
            <div v-for="amount in quantities(record as ArrivalMaterial)" :key="amount.key">{{ amount.required }} / {{ amount.allocated }} {{ amount.unit }}</div>
          </template>
          <span v-else-if="column.key==='dates'">{{ arrivalSummary(record as ArrivalMaterial) }}</span>
          <span v-else-if="column.key==='ready'">{{ readiness(record as ArrivalMaterial) }}</span>
          <span v-else-if="column.key==='stage'">{{ stageSummary(record as ArrivalMaterial) }}</span>
          <a-button v-else-if="column.key==='action'" size="small" :disabled="editable && stale"
            @click="editorKey=record.key">{{ editable?'安排到料':'查看批次' }}</a-button>
        </template>
      </a-table>
    </template>
    <a-empty v-else-if="!loading" :description="preview?'当前投产范围暂无可带出的物料':'从 BOM 带出本次投产用料'" />

    <ProductionPlanArrivalBatchEditor v-if="editorMaterial" :key="editorMaterial.key" :material="editorMaterial"
      :arrangements="arrangements" :units="preview?.units || {}" :stages="stages" :po="selectedBatch" :po-number="selectedPo" :supply="supply"
      :editable="editable" :stale="stale" @apply="applyEditor" @close="editorKey=undefined" />

    <a-modal v-model:open="bulkOpen" title="批量填写预计到料日" :mask-closable="false" :keyboard="false"
      ok-text="应用" cancel-text="取消" :ok-button-props="{disabled:!bulkDate || !bulkMaterials.length || stale}" @ok="applyBulk">
      <a-space direction="vertical">
        <span>{{ selectedMaterials.length ? '所选' : '当前筛选范围内全部' }} {{ bulkMaterials.length }} 种物料</span>
        <DatePicker v-model:value="bulkDate" value-format="YYYY-MM-DD" placeholder="预计到料日" />
        <a-checkbox v-model:checked="overwrite">同时覆盖已有日期</a-checkbox>
      </a-space>
    </a-modal>
  </div>
</template>

<style scoped>
.arrival-materials { display:grid; gap:10px; margin:14px 0; min-width:0; }
.materials-title,.material-tools { display:flex; align-items:center; flex-wrap:wrap; gap:8px; }
.materials-title { justify-content:flex-end; }
.material-tools .ant-select,.keyword { width:165px; }
.detail-text { display:block; color:#62748f; }
.material-issues { margin:0; padding-left:18px; max-height:112px; overflow:auto; }
.property-summary { appearance:none; padding:0; text-align:left; border:0; background:none; color:#245eca; cursor:pointer; }
.all-properties { display:flex; flex-wrap:wrap; gap:6px; max-width:350px; max-height:220px; overflow:auto; }
</style>
