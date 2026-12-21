<!--
修改标记：ZY-ERP-20261221-工作台 PO 默认到料分配
文件版本：1.2.0
文件用途：在同一物料下编辑到料批次及各规格颜色明细。
功能目的：物料共用首次用料工段，一批共用日期和供料来源，各规格颜色独立录入单位、预计量及 PO 分配。
设计思路：弹窗使用批次和明细结构，保存仍复用生产计划按完整物料键的到料校验。
实现方法：打开时复制已有批次，编辑时按精确库存量分配，全部校验通过才一次应用修改。
关键约束：同批同一完整规格颜色最多一次；手工分配保留，其他规格的数量独立。
依赖与引用：frontend/src/utils/productionPlanMaterials.ts；Docs/功能任务/ZY-ERP-20261207-生产计划.md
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
文件用途：在同一物料下编辑到料批次及各规格颜色明细。
文件版本：1.2.0
功能目的：物料共用首次用料工段，一批共用日期和供料来源，各规格颜色独立录入单位、预计量及 PO 分配。
设计思路：弹窗使用批次和明细结构，保存仍复用生产计划按完整物料键的到料校验。
实现方法：打开时复制已有批次，编辑时按精确库存量分配，全部校验通过才一次应用修改。
关键约束：同批同一完整规格颜色最多一次；手工分配保留，其他规格的数量独立。
依赖与引用：frontend/src/utils/productionPlanMaterials.ts；Docs/功能任务/ZY-ERP-20261207-生产计划.md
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
import { DatePicker, message } from 'ant-design-vue'
import { convertFixedUnitQuantity } from '../utils/decimalDisplay'
import {
  allocateMaterialBatch,inventoryQuantityForEntry,materialStageChanges,materialSupplyLabels,newArrivalBatchKey,
  planSourceKey,planSourceLabel,readArrivalBatches,readMaterialStage,totalMaterialQuantity,writeArrivalBatches,
  type ArrivalBatchDraft,type ArrivalBatchLine,type ArrivalMaterial,type ArrivalSupply,type ArrivalUnit,
  type MaterialArrangement,type MaterialNeed,type MaterialSupply,type PlanMaterialRow,
} from '../utils/productionPlanMaterials'

const props=defineProps<{
  material:ArrivalMaterial; arrangements:MaterialArrangement[]; units:Record<string,ArrivalUnit[]>
  stages:{value:string;label:string}[]; po?:string; poNumber?:string; supply?:MaterialSupply; editable:boolean; stale:boolean
}>()
const emit=defineEmits<{ close:[]; apply:[MaterialArrangement[]] }>()
const rows=new Map(props.material.rows.map(row=>[row.key,row]))
const originalArrangements=new Map(props.arrangements.map(row=>[row.key,row]))
const originalStage=readMaterialStage(props.material.rows,originalArrangements)
// undefined 表示未修改，null 表示清空人工设置。仅打开弹窗或编辑批次不会改写旧单的工段。
const stageOverride=ref<string|null>()
const stageValue=computed(()=>stageOverride.value===undefined?originalStage.savedStage:stageOverride.value??undefined)
const stageLabel=computed(()=>props.stages.find(stage=>stage.value===originalStage.effectiveStage)?.label)
const stagePlaceholder=computed(()=>{
  if(stageOverride.value===null) return '选择工段'
  if(originalStage.mixed) return '已有不同安排，选择后统一'
  return stageLabel.value ? `当前使用 ${stageLabel.value}，可统一设置` : '选择工段'
})
const drafts=ref(readArrivalBatches(props.material.rows,props.arrangements))
// 保存初始序列值，后续原数量或分配对象的原地编辑不会污染比较基线。
const originalBatches=new Map([...writeArrivalBatches(drafts.value)].map(([key,batches])=>[key,JSON.stringify(batches)]))
const supplyOptions=[
  {value:'customer' as const,label:materialSupplyLabels.customer},
  {value:'purchase' as const,label:materialSupplyLabels.purchase},
].filter(({value})=>props.material.rows.some(row=>row.needs.some(need=>canSupply(need.supply,value))))

function label(row:PlanMaterialRow) {
  return [row.spec || '未指定规格',row.color || '未指定颜色',row.unit].join(' · ')
}
function canSupply(need:MaterialSupply,source?:ArrivalSupply|null) {
  return !source || need==='mixed' || need===source
}
function newBatch() {
  const key=newArrivalBatchKey()
  drafts.value.push({key,batchKey:key,supply:supplyOptions.length===1?supplyOptions[0]!.value:undefined,lines:[]})
}
function matchesPo(target:MaterialNeed['target']) {
  return (!props.poNumber || props.poNumber===target.poNumber) && (!props.po || props.po===planSourceKey(target))
}
function eligibleRows(batch:ArrivalBatchDraft) {
  // 新增明细尊重列表的 PO 和供料筛选，已有批次仍完整显示以保留其他 PO 的数据。
  return props.material.rows.filter(row=>!batch.lines.some(line=>line.rowKey===row.key) && row.needs.some(need=>
    matchesPo(need.target) && (!props.supply || props.supply===need.supply) &&
    canSupply(need.supply,batch.supply)))
}
function targetOptions(row:PlanMaterialRow,source?:ArrivalSupply|null) {
  return [...new Map(row.needs.filter(need=>canSupply(need.supply,source))
    .map(need=>[planSourceKey(need.target),need.target])).entries()]
    .map(([value,target])=>({value,label:planSourceLabel(target),target}))
}
function addLine(batch:ArrivalBatchDraft,key:string) {
  const row=eligibleRows(batch).find(item=>item.key===key)
  if(!row) return
  // 历史单项批次第一次增加其他规格颜色时才需要新标识。
  batch.batchKey ||= newArrivalBatchKey()
  const options=targetOptions(row,batch.supply).filter(option=>matchesPo(option.target))
  batch.lines.push({rowKey:key,automatic:true,allocations:options.map(option=>({target:option.target}))})
}
function addAll(batch:ArrivalBatchDraft) {
  for(const row of eligibleRows(batch)) addLine(batch,row.key)
}
function removeLine(batch:ArrivalBatchDraft,line:ArrivalBatchLine) {
  batch.lines=batch.lines.filter(item=>item!==line)
  refreshAllocations(line.rowKey)
}
function removeBatch(batch:ArrivalBatchDraft) {
  drafts.value=drafts.value.filter(item=>item!==batch)
  for(const line of batch.lines) refreshAllocations(line.rowKey)
}
function setSupply(batch:ArrivalBatchDraft,source?:ArrivalSupply) {
  if(batch.lines.some(line=>!rows.get(line.rowKey)?.needs.some(need=>canSupply(need.supply,source)))) {
    message.warning('本批部分规格颜色不接受该供料来源，请移到其他批次')
    return
  }
  batch.supply=source
  for(const line of batch.lines) refreshAllocations(line.rowKey)
}
function unitLabel(unit:ArrivalUnit) {
  return `${unit.name}（${unit.purchase?unit.usage?'采购、辅助':'采购单位':'辅助单位'}${unit.mode==='VARIABLE'?' · 按实际换算':''}）`
}
function unitOptions(row:PlanMaterialRow) {
  return [{value:'stock',label:`${row.unit}（库存单位）`},...(props.units[row.key]||[])
    .map(unit=>({value:unit.unitId,label:unitLabel(unit)}))]
}
function chosenUnit(line:ArrivalBatchLine) {
  return props.units[line.rowKey]?.find(unit=>unit.unitId===line.entry?.unitId)
}
const references=computed(()=>new Map(props.material.rows.map(row=>[
  row.key,(props.units[row.key]||[]).map(unit=>{
    const ref=unit.mode==='FIXED'?convertFixedUnitQuantity(row.required,unit.inventoryFactor||''):null
    if(!ref) return `${unit.name} · ${unit.mode==='VARIABLE'?'按实际换算':'换算系数不可用'}`
    if(ref.approximate && ref.value==='0') return `小于 0.00000001 ${unit.name}`
    return `${ref.approximate?'约 ':''}${ref.value} ${unit.name}`
  }),
])))
function setUnit(line:ArrivalBatchLine,value:string) {
  if(value==='stock') line.entry=undefined
  else {
    // 切换到其他录入单位时重新填原数量，避免把原库存数量当成新单位。
    line.entry={unitId:value}
    line.quantity=null
  }
  refreshAllocations(line.rowKey)
}
function convert(line:ArrivalBatchLine) {
  const unit=chosenUnit(line)
  line.quantity=line.entry && unit?inventoryQuantityForEntry(line.entry,unit):null
  refreshAllocations(line.rowKey)
}
function setQuantity(line:ArrivalBatchLine,value:string|null) {
  if(line.entry) {
    line.entry.quantity=value
    convert(line)
  } else {
    line.quantity=value
    refreshAllocations(line.rowKey)
  }
}
function setEstimate(line:ArrivalBatchLine,value:string|null) {
  if(!line.entry) return
  line.entry.estimatedInventoryQuantity=value
  convert(line)
}
function refreshAllocations(key:string) {
  const row=rows.get(key)
  if(!row) return
  const assignments=drafts.value.flatMap(batch=>batch.lines.filter(line=>line.rowKey===key)
    .map(line=>({line,supply:batch.supply})))
  // 只看同一规格颜色，先保留人工分配，再让自动分配按批次顺序读取各 PO 的剩余用量。
  const reserved=assignments.filter(item=>!item.line.automatic).map(({line,supply})=>({...line,supply}))
  for(const {line,supply} of assignments.filter(item=>item.line.automatic)) {
    line.allocations=allocateMaterialBatch(row.needs,{...line,supply},reserved)
    reserved.push({...line,supply})
  }
}
function setTargets(batch:ArrivalBatchDraft,line:ArrivalBatchLine,keys:string[]) {
  const row=rows.get(line.rowKey)
  if(!row) return
  const old=new Map(line.allocations.map(item=>[planSourceKey(item.target),item]))
  line.allocations=targetOptions(row,batch.supply).filter(option=>keys.includes(option.value))
    .map(option=>old.get(option.value)||{target:option.target})
  refreshAllocations(line.rowKey)
}
function setAllocation(line:ArrivalBatchLine,item:ArrivalBatchLine['allocations'][number],value:string|null) {
  line.automatic=false
  item.quantity=value
  refreshAllocations(line.rowKey)
}
function remainder(line:ArrivalBatchLine) {
  return totalMaterialQuantity([line.quantity,'-'+totalMaterialQuantity(line.allocations.map(item=>item.quantity))])
}
function positive(quantity:string|null|undefined) { return !!quantity && /[1-9]/.test(quantity) }

function apply() {
  if(!props.editable || props.stale) return
  const byRow=writeArrivalBatches(drafts.value)
  // 弹窗拿到该物料的完整明细，PO、颜色及供料筛选只限制新增到料，不限制统一工段的范围。
  const stageChanges=new Map((stageOverride.value===undefined?[]:
    materialStageChanges(props.material.rows,originalArrangements,stageOverride.value)).map(row=>[row.key,row]))
  const changes:MaterialArrangement[]=[]
  for(const row of props.material.rows) {
    const batches=byRow.get(row.key)||[]
    const stageChange=stageChanges.get(row.key)
    if(JSON.stringify(batches)===(originalBatches.get(row.key)||'[]')) {
      if(stageChange) changes.push(stageChange)
      continue
    }
    for(const batch of batches) {
      const allocated=totalMaterialQuantity(batch.allocations.map(item=>item.quantity))
      if(batch.entry && batch.quantity==null && positive(allocated)) {
        message.warning(`${label(row)} 请先填写预计折合库存量，再分配给 PO`); return
      }
      if(batch.quantity!=null && totalMaterialQuantity([batch.quantity,'-'+allocated]).startsWith('-')) {
        message.warning(`${label(row)} 的 PO 分配超过该批预计数量`); return
      }
      if(batch.supply && batch.allocations.some(item=>positive(item.quantity) && !row.needs.some(need=>
        planSourceKey(need.target)===planSourceKey(item.target) && canSupply(need.supply,batch.supply)))) {
        message.warning(`${label(row)} 的 PO 分配与本批供料来源不符`); return
      }
    }
    changes.push({key:row.key,stageKey:stageChange ? stageChange.stageKey : originalArrangements.get(row.key)?.stageKey,batches})
  }
  // 先核对所有改动，再一次应用，避免一个批次下只有部分明细写入。
  emit('apply',changes)
}

if(!drafts.value.length && props.editable) newBatch()
</script>

<template>
  <a-modal :open="true" :title="`到料安排 · ${material.material}`" :width="1000"
    :mask-closable="false" :keyboard="false" @cancel="emit('close')">
    <div class="arrival-editor">
      <div class="stages">
        <strong>首次用料工段</strong>
        <a-select v-if="editable" :value="stageValue" :options="stages" :disabled="stale" allow-clear
          aria-label="首次用料工段" :placeholder="stagePlaceholder"
          @update:value="value=>stageOverride=typeof value==='string'?value:null" />
        <span v-else>{{ originalStage.mixed?'按明细设置':stageLabel || '待安排' }}</span>
        <span v-if="editable" class="detail-text">应用到该物料的全部规格和颜色</span>
        <details v-if="originalStage.mixed && stageOverride===undefined" class="original-stages">
          <summary>查看原工段</summary>
          <div v-for="row in material.rows" :key="row.key">
            {{ label(row) }} · {{ stages.find(stage=>stage.value===(originalArrangements.get(row.key)?.stageKey || row.suggestedStage))?.label || '待安排' }}
          </div>
        </details>
      </div>
      <section v-for="(batch,index) in drafts" :key="batch.key" class="arrival-batch">
        <div class="batch-heading">
          <strong>到料第 {{ index+1 }} 批</strong>
          <a-button v-if="editable" size="small" danger @click="removeBatch(batch)">移除批次</a-button>
        </div>
        <div class="batch-fields">
          <label><span>预计到料日</span>
            <DatePicker v-if="editable" :value="batch.date ?? undefined" value-format="YYYY-MM-DD" aria-label="预计到料日"
              @update:value="value=>batch.date=typeof value==='string'?value:undefined" />
            <strong v-else>{{ batch.date || '待安排' }}</strong>
          </label>
          <label><span>供料来源</span>
            <a-select v-if="editable" :value="batch.supply ?? undefined" :options="supplyOptions" allow-clear
              placeholder="选择客供或自采" @change="(value:any)=>setSupply(batch,value)" />
            <strong v-else>{{ batch.supply?materialSupplyLabels[batch.supply]:'待确定来源' }}</strong>
          </label>
        </div>
        <div v-if="editable" class="line-actions" data-form-keyboard-ignore>
          <a-select :value="undefined" :options="eligibleRows(batch).map(row=>({value:row.key,label:label(row)}))"
            :disabled="!eligibleRows(batch).length" show-search option-filter-prop="label" placeholder="添加规格 / 颜色"
            aria-label="添加规格或颜色" @select="(value:any)=>addLine(batch,value)" />
          <a-button :disabled="!eligibleRows(batch).length" @click="addAll(batch)">添加全部可选明细</a-button>
        </div>
        <template v-for="line in batch.lines" :key="line.rowKey">
          <div v-if="rows.get(line.rowKey)" class="arrival-line" :data-row-key="line.rowKey">
            <div class="batch-heading">
              <strong>{{ label(rows.get(line.rowKey)!) }}</strong>
              <a-button v-if="editable" danger size="small" @click="removeLine(batch,line)">移除明细</a-button>
            </div>
            <p class="line-demand">本单需用 {{ rows.get(line.rowKey)!.required }} {{ rows.get(line.rowKey)!.unit }}
              <span v-if="references.get(line.rowKey)?.length"> · {{ references.get(line.rowKey)?.join(' / ') }}</span>
            </p>
            <div class="batch-fields">
              <label><span>录入单位</span>
                <a-select v-if="editable" :value="line.entry?.unitId || 'stock'" :options="unitOptions(rows.get(line.rowKey)!)"
                  aria-label="录入单位" @change="(value:any)=>setUnit(line,value)" />
                <strong v-else>{{ line.entry ? chosenUnit(line)?.name || '原录入单位' : rows.get(line.rowKey)!.unit }}</strong>
              </label>
              <label><span>本批预计量</span>
                <a-input-number v-if="editable" :value="(line.entry ? line.entry.quantity : line.quantity) ?? undefined"
                  string-mode :min="0" :controls="false" aria-label="本批预计量" @update:value="(value:any)=>setQuantity(line,value)" />
                <strong v-else>{{ (line.entry ? line.entry.quantity : line.quantity) ?? '待填写' }}</strong>
              </label>
              <label v-if="chosenUnit(line)?.mode==='VARIABLE'"><span>预计折合库存量（{{ rows.get(line.rowKey)!.unit }}）</span>
                <a-input-number v-if="editable" :value="line.entry?.estimatedInventoryQuantity ?? undefined"
                  string-mode :min="0" :controls="false" aria-label="预计折合库存量" @update:value="(value:any)=>setEstimate(line,value)" />
                <strong v-else>{{ line.entry?.estimatedInventoryQuantity ?? '待填写' }}</strong>
              </label>
              <div v-if="line.entry && chosenUnit(line)?.mode!=='VARIABLE'" class="conversion">
                <span>折合库存量</span><strong>{{ line.quantity==null?'待填写':`${line.quantity} ${rows.get(line.rowKey)!.unit}` }}</strong>
              </div>
            </div>
            <div class="batch-heading allocation">
              <strong>分配到 PO / 交付批次</strong>
              <a-space wrap>
                <span v-if="line.quantity!=null" :class="{'allocation-error':remainder(line).startsWith('-')}">
                  {{ remainder(line).startsWith('-')?'超出':'未分配' }} {{ remainder(line).replace('-','') }} {{ rows.get(line.rowKey)!.unit }}
                </span>
                <a-button v-if="editable" size="small" :disabled="!batch.supply || line.quantity==null || !line.allocations.length"
                  @click="line.automatic=true; refreshAllocations(line.rowKey)">按剩余需求分配</a-button>
              </a-space>
            </div>
            <a-select v-if="editable && targetOptions(rows.get(line.rowKey)!,batch.supply).length>1" mode="multiple"
              :options="targetOptions(rows.get(line.rowKey)!,batch.supply)" :value="line.allocations.map(item=>planSourceKey(item.target))"
              placeholder="选择本批供应的 PO / 批次" @change="(keys:any)=>setTargets(batch,line,keys)" />
            <div class="allocation-fields">
              <label v-for="item in line.allocations" :key="planSourceKey(item.target)">
                {{ planSourceLabel(item.target) }}
                <a-input-number v-if="editable" :value="item.quantity ?? undefined" string-mode :min="0" :controls="false"
                  :disabled="!!line.entry && line.quantity==null" placeholder="分配量" @update:value="(value:any)=>setAllocation(line,item,value)" />
                <span v-else>{{ item.quantity ?? '—' }}</span> {{ rows.get(line.rowKey)!.unit }}
              </label>
            </div>
          </div>
        </template>
      </section>
      <a-button v-if="editable" :disabled="stale" @click="newBatch">新增到料批次</a-button>
      <a-empty v-else-if="!drafts.length" description="待安排到料批次" />
    </div>
    <template #footer>
      <a-button @click="emit('close')">{{ editable?'取消':'关闭' }}</a-button>
      <a-button v-if="editable" type="primary" :disabled="stale" @click="apply">应用到草稿</a-button>
    </template>
  </a-modal>
</template>

<style scoped>
.arrival-editor { display:grid; gap:12px; max-height:68vh; overflow:auto; padding:2px; }
.arrival-editor > .ant-btn { justify-self:start; }
.stages { display:flex; flex-wrap:wrap; align-items:center; gap:8px 12px; border:1px solid #e5ebf5; border-radius:6px; padding:8px 12px; }
.stages :deep(.ant-select) { width:min(100%,240px); }
.original-stages { flex-basis:100%; color:#62748f; }
.original-stages summary { cursor:pointer; }
.detail-text { color:#62748f; }
.arrival-batch,.arrival-line { display:grid; gap:8px; min-width:0; border-radius:6px; }
.arrival-batch { padding:12px; background:#f4f7fc; border:1px solid #e3eaf5; }
.arrival-line { padding:10px 12px; background:#fff; border:1px solid #e3eaf5; }
.batch-heading,.line-actions,.allocation-fields { display:flex; align-items:center; flex-wrap:wrap; gap:8px; }
.batch-heading { justify-content:space-between; }
.batch-fields { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(100%,170px),1fr)); gap:8px 12px; }
.batch-fields label,.conversion { display:grid; gap:4px; min-width:0; }
.batch-fields :deep(:is(.ant-input-number,.ant-picker,.ant-select)) { width:100%; }
.line-actions :deep(.ant-select) { width:min(100%,270px); }
.line-demand,.conversion span { margin:0; color:#62748f; }
.allocation { padding-top:6px; border-top:1px solid #edf0f6; }
.allocation-fields label { display:inline-flex; align-items:center; gap:5px; }
.allocation-fields :deep(.ant-input-number) { width:100px; }
.allocation-error { color:#b42318; }
</style>
