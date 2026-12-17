<!--
文件版本：1.0.0
文件用途：在生产计划草稿中按预计供料编制投产量。
功能目的：按物料录入预计客供和自采量，预览色码投产量及原目标缺口。
设计思路：弹窗维护临时输入，核对结果后再由生产计划写入草稿。
实现方法：展示 BOM 库存单位，调用服务端按优先顺序或比例计算的无写入试算接口。
关键约束：空白来源为未核实，零表示确认无料；预计供料用于计划试算。
依赖与引用：frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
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
文件用途：在生产计划草稿中按预计供料编制投产量。
文件版本：1.0.0
功能目的：按物料录入预计客供和自采量，预览色码投产量及原目标缺口。
设计思路：弹窗维护临时输入，核对结果后再由生产计划写入草稿。
实现方法：展示 BOM 库存单位，调用服务端按优先顺序或比例计算的无写入试算接口。
关键约束：空白来源为未核实，零表示确认无料；预计供料用于计划试算。
依赖与引用：frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员、当前责任人、最近修改人员：待确认
初始开发时间、最近修改时间：2026-12-08
AI辅助工具：Codex
修改标记：ZY-ERP-20261207-按物料量算投产
最近测试时间、测试人员及结果：见任务文档。
-->
<script setup lang="ts">
import { computed, ref } from 'vue'
import { message } from 'ant-design-vue'
import {
  planSourceKey,planSourceLabel,totalMaterialQuantity,
  type CapacityRequest,type CapacityResult,type CapacitySuggestion,type EstimatedSupply,
  type MaterialArrangement,type PlanMaterialRow,type PlanSource,
} from '../utils/productionPlanMaterials'
const props=defineProps<{
  rows:PlanMaterialRow[]; supplies:EstimatedSupply[]; targets:PlanSource[]; arrivals:MaterialArrangement[]
  estimate:(request:CapacityRequest)=>Promise<CapacityResult>
}>()
const emit=defineEmits<{
  close:[];record:[EstimatedSupply[]];apply:[EstimatedSupply[],CapacitySuggestion[]]
}>()

// 深入复制每行预计供料，取消弹窗时原计划数量和来料资料保持原样。
const working=ref(props.rows.map(row=>({...props.supplies.find(supply=>supply.key===row.key),key:row.key})))
const strategy=ref<CapacityRequest['strategy']>('priority')
const priority=ref<string[]>([])
const loading=ref(false)
const result=ref<CapacityResult>()
const showResult=ref(false)
const byKey=new Map(props.rows.map(row=>[row.key,row]))
const targets=new Map(props.targets.map(target=>[planSourceKey(target),target]))
const options=props.targets.map(target=>({value:planSourceKey(target),label:planSourceLabel(target)}))
// 签名绑定本次结果的预计数量和分配规则；改一项后须重算才能应用。
const signature=computed(()=>JSON.stringify([working.value,strategy.value,priority.value]))
const calculated=ref('')
const current=computed(()=>calculated.value===signature.value?result.value:undefined)
const hasArrivals=computed(()=>props.arrivals.some(row=>row.batches.some(batch=>batch.supply && batch.quantity!=null)))
const focusedSupply=computed(()=>showResult.value?current.value?.shortages || []:[])
const supplyColumns=[
  {key:'material',title:'物料 / 规格 / 颜色'},
  {key:'required',title:'目标需用量',width:140},
  {key:'customer',title:'预计可用客供',width:150},
  {key:'purchase',title:'预计可用自采',width:150},
]
const suggestionColumns=[
  {key:'target',title:'PO / 交付批次',width:150},
  {dataIndex:'label',title:'款式 / 颜色尺码'},
  {dataIndex:'targetQuantity',title:'原投产目标',width:105},
  {dataIndex:'production',title:'建议投产',width:105},
]

function supports(row:PlanMaterialRow,source:'customer'|'purchase') {
  return row.needs.some(need=>need.supply===source || need.supply==='mixed')
}
function filledSupply() {
  // 纯空行不参与提交，显式填零继续保留供料已核实的语义。
  return working.value.filter(row=>row.customer!=null || row.purchase!=null).map(row=>({...row}))
}
function copyArrivals() {
  for(const supply of working.value) {
    const batches=props.arrivals.find(row=>row.key===supply.key)?.batches || []
    for(const source of ['customer','purchase'] as const) {
      const quantities=batches.filter(batch=>batch.supply===source && batch.quantity!=null).map(batch=>batch.quantity)
      // 只补空白，使用已有批次的折合库存量。来源及折合数量未核实的批次保留为空。
      if(supply[source]==null && quantities.length) supply[source]=totalMaterialQuantity(quantities)
    }
  }
}
async function preview() {
  const submitted=signature.value
  loading.value=true
  try {
    const data=await props.estimate({supplies:filledSupply(),strategy:strategy.value,
      priority:priority.value.map(key=>targets.get(key)!)})
    if(submitted!==signature.value) return
    result.value=data
    calculated.value=submitted
    showResult.value=true
  } catch(error) {
    message.error(error instanceof Error?error.message:'试算未完成')
  } finally {
    loading.value=false
  }
}
</script>

<template>
  <a-modal :open="true" title="按物料量算投产" :width="900" :mask-closable="false" @cancel="emit('close')">
    <a-alert type="info" show-icon message="填写本计划可用的预计供料数量，单位为库存单位。留空表示待核实。" />
    <div class="capacity-tools">
      <a-radio-group v-model:value="strategy" aria-label="分配方式">
        <a-radio value="priority">按 PO 优先顺序</a-radio>
        <a-radio value="ratio">按当前目标比例</a-radio>
      </a-radio-group>
      <a-button v-if="hasArrivals" :disabled="loading" @click="copyArrivals">从本单到料带入</a-button>
    </div>
    <a-select v-if="strategy==='priority' && options.length>1" v-model:value="priority" :options="options" mode="multiple"
      class="priority-select" placeholder="按顺序选择优先 PO（可选）" aria-label="优先 PO 或交付批次" />
    <a-table :columns="supplyColumns" :data-source="working" row-key="key" size="small"
      :pagination="{pageSize:8,hideOnSinglePage:true}">
      <template #bodyCell="{column,record}">
        <template v-if="column.key==='material'">
          <strong>{{ byKey.get(record.key)?.material }}</strong>
          <div>{{ [byKey.get(record.key)?.spec,byKey.get(record.key)?.color].filter(Boolean).join(' · ') }}</div>
        </template>
        <span v-else-if="column.key==='required'">{{ byKey.get(record.key)?.required }} {{ byKey.get(record.key)?.unit }}</span>
        <template v-else-if="column.key==='customer' || column.key==='purchase'">
          <a-input-number v-if="supports(byKey.get(record.key)!,column.key)" v-model:value="record[column.key]"
            :aria-label="column.key==='customer'?'预计可用客供':'预计可用自采'" :min="0" string-mode :controls="false" />
          <span v-else>—</span>
        </template>
      </template>
    </a-table>
    <template v-if="showResult && current">
      <h3>投产建议</h3>
      <a-table :columns="suggestionColumns" :data-source="current.lines" size="small" :pagination="{pageSize:8,hideOnSinglePage:true}"
        :row-key="(row:CapacitySuggestion)=>JSON.stringify([planSourceKey(row.target),row.lineKey])">
        <template #bodyCell="{column,record}">
          <span v-if="column.key==='target'">{{ planSourceLabel(record.target) }}</span>
        </template>
      </a-table>
      <div v-if="focusedSupply.length" class="shortage-list">
        <strong>原目标的供料缺口</strong>
        <ul>
          <li v-for="row in focusedSupply" :key="row.key">
            {{ byKey.get(row.key)?.material }} {{ byKey.get(row.key)?.spec }} {{ byKey.get(row.key)?.color }}
            <template v-if="row.customer!=='0'"> · 客供缺 {{ row.customer }} {{ byKey.get(row.key)?.unit }}</template>
            <template v-if="row.purchase!=='0'"> · 自采缺 {{ row.purchase }} {{ byKey.get(row.key)?.unit }}</template>
            <template v-if="row.mixed!=='0'"> · 混合需求缺 {{ row.mixed }} {{ byKey.get(row.key)?.unit }}</template>
            <template v-if="row.unverified"> · 有来源待核实</template>
          </li>
        </ul>
      </div>
    </template>
    <template #footer>
      <a-button @click="emit('close')">取消</a-button>
      <a-button :disabled="loading" @click="emit('record',filledSupply())">保留供料录入</a-button>
      <a-button :loading="loading" @click="preview">试算投产</a-button>
      <a-button type="primary" :disabled="loading || !current?.lines.some(line=>line.production>0)"
        @click="current && emit('apply',filledSupply(),current.lines)">应用到草稿</a-button>
    </template>
  </a-modal>
</template>

<style scoped>
.capacity-tools { display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:8px; margin:12px 0; }
.priority-select { width:100%; margin-bottom:12px; }
.shortage-list { margin-top:12px; padding:12px; background:#fff7e6; border-radius:6px; }
.shortage-list ul { margin-bottom:0; }
</style>
