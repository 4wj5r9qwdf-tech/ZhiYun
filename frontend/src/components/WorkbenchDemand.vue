<!--
文件版本：1.0.0
文件用途：生产工作台物料需求对照
功能目的：按单据与物料核对预算、已生效需求和调整原因。
设计思路：复用物料需求的权限与明细接口，按库存单位与供料范围分别展示。
实现方法：只在进入分区后加载，精确汇总原单数量，按需展开来源。
依赖与引用：MaterialDemandPlanController、decimalDisplay、Docs/API/物料需求计划API.md
关键约束：预算、正式需求分列，试算、审批中及撤销数据不累计为正式需求。
初始开发人员：JY
初始开发时间：2026-12-21
当前责任人：JY
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
AI辅助工具：Codex
修改标记：ZY-ERP-20261221-生产工作台分区
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：见生产计划任务记录
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import api from '../api'
import { sumDecimal, convertFixedUnitQuantity } from '../utils/decimalDisplay'
import { can } from '../utils/perms'

type Entry = Record<string,any>
type Source = { doc:Entry; item:Entry }
const props=defineProps<{detail:Entry;planId?:string;poNumber?:string;canCreate:boolean}>()
defineEmits<{open:[doc:any];create:[]}>()
const states:Record<string,string>={draft:'草稿',submitted:'审核中',approved:'已审核',cancelled:'已取消',ready:'已算料',pending:'待算料',incomplete:'算料有缺项',outdated:'待复算'}
const supply:Record<string,string>={customer:'客供',mixed:'客供＋自采',purchase:'自采'}
const showVariants=ref(false)
const documents=ref<Entry[]>([]), loading=ref(false), error=ref(''), keyword=ref(''), expanded=ref('')
const allowed=computed(()=>can('order:material-demand-plan:list'))
const self=computed(()=>props.detail.order.sourceType==='SELF_ORDER')
const plans=computed<Entry[]>(()=>props.detail.plans.filter((p:Entry)=>p.status!=='cancelled' && (!props.planId||p.id===props.planId)))
const quantity=computed(()=>plans.value.reduce((n,p)=>n+Number(p.productionTotal||0),0))
const live=(d:Entry)=>d.status==='approved' && d.calculationStatus==='ready' && !d.reverseApprovalPending
const formal=computed(()=>documents.value.filter(d=>d.planId&&live(d)))
let sequence=0
// 详情沿用原单分类授权，任何一单读取失败均不展示不完整的总数。限制并行请求数量。
async function load(){
  const seq=++sequence
  documents.value=[];error.value='';expanded.value='';loading.value=false
  if(!allowed.value)return
  loading.value=true
  const queue:Entry[]=(props.detail.demands||[]).filter((d:Entry)=>!props.planId||!d.planId||String(d.planId)===String(props.planId)), results:Entry[]=[]
  try{
    for(let i=0;i<queue.length && seq===sequence;i+=4){
      results.push(...await Promise.all(queue.slice(i,i+4).map(async doc=>{
        if(doc.status==='cancelled')return {...doc,items:[]}
        const res:any=await api.get('/order/material-demand-plans/'+doc.id)
        if(res.code!==200)throw Error(res.msg||'需求明细读取失败')
        const current=res.data
        if(String(current.sourceOrderId)!==String(props.detail.order.orderId)||current.sourceType!==props.detail.order.sourceType||
          String(current.outputPlanId??'')!==String(doc.planId??''))throw Error('需求来源已变化，请重新打开订单')
        // 订单预算按 PO 看全量，不将整单用量折算成所选投产的实际数量。
        const items=(current.items||[]).filter((item:Entry)=>!props.poNumber||item.poNumber===props.poNumber)
        return {...doc,...current,items}
      })))
    }
    if(seq===sequence)documents.value=results
  }catch(e){if(seq===sequence)error.value=(e as Error).message}
  finally{if(seq===sequence)loading.value=false}
}
watch([()=>props.detail,()=>props.poNumber,()=>props.planId,allowed],load,{immediate:true})
const difference=(planned:string,original:string)=>sumDecimal([planned,'-'+original])
const total=(lines:Source[],field:'original'|'planned')=>sumDecimal(lines.map(({item})=>item[field+'Raw']??item[field+'Quantity']))??'—'
const full=computed(()=>{
  const groups=new Map<string,Source[]>()
  for(const doc of documents.value)for(const item of doc.items){
    // 物料汇总始终分库存单位，切换到明细后再按规格、颜色和供料方式拆开。
    const key=JSON.stringify([item.materialId||item.materialCode||item.materialName,item.inventoryUnitId,item.inventoryUnitName,
      ...(showVariants.value?[item.materialVariantId,item.materialSpec,item.materialColorId,item.materialColorName,item.supplyMode]:[])])
    if(!groups.has(key))groups.set(key,[])
    groups.get(key)!.push({doc,item})
  }
  return [...groups].map(([key,lines])=>{
    const budget=lines.filter(l=>!l.doc.planId&&live(l.doc))
    const output=lines.filter(l=>l.doc.planId&&live(l.doc))
    const original=total(budget,'original'),planned=total(budget,'planned')
    const specs=new Set(lines.map(({item})=>[item.materialSpec,item.materialColorName].filter(Boolean).join(' · ')||'—'))
    const modes=new Set(lines.map(({item})=>supply[item.supplyMode]||item.supplyMode))
    return {key,item:lines[0].item,specs:[...specs],modes:[...modes],lines,budget:budget.length,original,planned,delta:difference(planned,original),
      formal:output.length?total(output,'planned'):null,formalBase:output.length?total(output,'original'):null}
  })
})
const materials=computed(()=>new Set(full.value.map(({item})=>item.materialId||item.materialCode||item.materialName)).size)
const rows=computed(()=>full.value.filter(({item,specs})=>[item.materialCode,item.materialName,...specs]
  .join(' ').toLowerCase().includes(keyword.value.trim().toLowerCase())))
function purchase(item:Entry){
  return (item.purchaseUnits||[]).map((u:Entry)=>{
    const ref=convertFixedUnitQuantity(String(item.plannedRaw??item.plannedQuantity),String(u.inventoryFactor))
    return ref?(ref.approximate?'约 ':'')+ref.value+' '+u.unitName:''
  }).filter(Boolean).join('、')||'—'
}
</script>
<template>
<section class="demand">
  <header><strong>02　物料需求</strong>
    <span v-if="allowed && !loading && !error">{{ materials }} 种物料 · {{ documents.filter(d=>!d.planId&&live(d)).length }} 张有效预算 · {{ formal.length }} 张生效投产需求</span>
    <a-button v-if="canCreate" type="primary" size="small" @click="$emit('create')">新建物料需求</a-button>
  </header>
  <a-empty v-if="!allowed" description="当前账号暂无物料需求查看权限"/>
  <a-alert v-else-if="error" type="error" :message="error"><template #action><a-button @click="load">重试</a-button></template></a-alert>
  <a-spin v-else :spinning="loading">
    <template v-if="!loading">
      <div class="notice">
        计划投产 {{ quantity }}<template v-if="plans.some(p=>p.status==='draft')">（含草稿）</template>。
        <template v-if="!plans.length">请先建立投产计划。</template>
        <template v-else-if="!plans.some(p=>p.status==='confirmed')">投产尚未审核，审核后按实际投产量核算正式需求。</template>
        <template v-else-if="!formal.length">暂无生效的正式需求，请核对投产算料和审核状态。</template>
        <template v-if="!self">预算按{{ poNumber?'所选 PO':'订单' }}统计，正式需求按{{ planId?'所选':'各' }}投产统计，不能相加备料。</template>
        草稿和缺项可展开查看，不计入生效量。
      </div>
      <div class="toolbar"><b>物料用量</b><a-radio-group v-model:value="showVariants" size="small" button-style="solid" @change="expanded=''"><a-radio-button :value="false">按物料汇总</a-radio-button><a-radio-button :value="true">按规格和供料方式</a-radio-button></a-radio-group><a-input v-model:value="keyword" allow-clear placeholder="搜索编码、物料、规格或颜色" style="width:240px"/></div>
      <div v-if="rows.length" class="scroll"><table>
        <thead><tr><th>物料 / 来源明细</th><th>规格 · 颜色</th><th>供料方式</th><th>单位</th>
          <template v-if="!self"><th>预算 BOM 量</th><th>预算调整量</th><th>预算计划量</th></template>
          <th>投产 BOM 量</th><th>正式计划量</th></tr></thead>
        <tbody><template v-for="r in rows" :key="r.key">
          <tr><td><button :aria-expanded="expanded===r.key" @click="expanded=expanded===r.key?'':r.key">{{ expanded===r.key?'▾':'▸' }} {{ r.item.materialName }} · {{ r.lines.length }} 条</button></td>
            <td>{{ r.specs.length>1?r.specs.length+' 种组合':r.specs[0] }}</td>
            <td>{{ r.modes.join(' / ') }}</td><td>{{ r.item.inventoryUnitName }}</td>
            <template v-if="!self"><td>{{ r.budget?r.original:'—' }}</td><td>{{ r.budget?r.delta:'—' }}</td><td>{{ r.budget?r.planned:'—' }}</td></template>
            <td>{{ r.formalBase??'—' }}</td><td>{{ r.formal??'—' }}</td>
          </tr>
          <tr v-if="expanded===r.key"><td :colspan="self?6:9"><div class="sources"><table>
            <thead><tr><th>来源单据</th><th>PO / 批次</th><th>物料规格 / 颜色 / 供料</th><th>款式 / 子款</th><th>色码 / 部位</th><th>BOM 版本</th><th>单耗</th><th>计算量</th><th>计划量</th><th>采购参考</th><th>调整原因</th></tr></thead>
            <tbody><tr v-for="{item,doc} in r.lines" :key="doc.id+':'+item.itemId">
              <td><button @click="$emit('open',doc)">{{ doc.planNo }}</button> {{ live(doc)?'': '未计入' }}</td>
              <td>{{ item.poNumber||'—' }} {{ item.deliveryIndex==null?'':'第'+(item.deliveryIndex+1)+'批' }}</td>
              <td>{{ [item.materialSpec,item.materialColorName,supply[item.supplyMode]].filter(Boolean).join(' / ') }}</td><td>{{ item.sourceStyleCode||item.sourceStyleName }} {{ item.childStyleCode||item.childStyleName }}</td>
              <td>{{ [item.setSpecName,item.colorName,item.sizeName,item.partName].filter(Boolean).join(' / ') }}</td>
              <td>{{ item.bomVersion??'—' }}</td><td>{{ item.usageRaw??item.perUnitUsage }}</td><td>{{ item.originalRaw??item.originalQuantity }}</td>
              <td>{{ item.plannedRaw??item.plannedQuantity }}</td><td>{{ purchase(item) }}</td><td>{{ item.adjustmentReason||'—' }}</td>
            </tr></tbody>
          </table></div></td></tr>
        </template></tbody>
      </table></div>
      <a-empty v-else :description="keyword?'没有匹配的物料':'当前范围暂无算料明细'"/>
      <template v-if="documents.length"><h4>关联需求单</h4><div class="scroll"><table>
        <thead><tr><th>需求单号</th><th>计算依据</th><th>算料状态</th><th>审核状态</th><th>覆盖范围（订单数量，不含加裁）</th></tr></thead>
        <tbody><tr v-for="d in documents" :key="d.id"><td><button @click="$emit('open',d)">{{ d.planNo }}</button></td>
          <td>{{ d.planId?d.outputNo||'投产计划':'订单预算' }}</td><td>{{ states[d.calculationStatus]||'待核对' }} {{ d.calculationMessage }}</td>
          <td>{{ d.reverseApprovalPending?'反审核中':states[d.status]||d.status }}</td>
          <td><template v-if="!d.planId&&live(d)&&d.budgetCoverage?.length"><div v-for="b in d.budgetCoverage" :key="b.poNumber+':'+b.batch">{{ b.poNumber }} {{ b.batch?'第'+b.batch+'批':'' }} · 已覆盖 {{ b.covered }} · 待覆盖 {{ b.remaining }}</div></template><template v-else>{{ d.poNumbers?.join('、')||'—' }}</template></td>
        </tr></tbody>
      </table></div></template>
    </template>
  </a-spin>
</section>
</template>
<style scoped>
.demand{padding:14px 18px;background:white;border:1px solid #dee7f5;border-radius:8px;font-size:12px;min-width:0}
header,.toolbar{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
header strong{font-size:15px;border-left:3px solid #2461ff;padding-left:8px}
header span{color:#536889}header .ant-btn{margin-left:auto}
.notice{background:#f2f7ff;color:#35547b;padding:8px 12px;margin:12px 0;border-radius:6px}
.toolbar,h4{margin:12px 0 8px}
.scroll,.sources{overflow:auto;max-height:48vh}.sources{max-height:32vh}
table{border-collapse:separate;border-spacing:0;width:100%;white-space:nowrap}
th,td{text-align:left;border-bottom:1px solid #e6ecf5;padding:8px 12px}
th{background:#f4f7fc;position:sticky;top:0;z-index:1}
tr:hover>td{background:#f7faff}
button{border:none;padding:0;background:none;color:#1454da;cursor:pointer;font:inherit}
</style>
