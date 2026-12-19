<!--
文件版本：1.0.0
文件用途：客户订单与自主订单的 BOM 用料试算结果展示。
功能目的：在两类订单核对 BOM 物料及采购换算
设计思路：复用订单物料汇总和规格明细，供料方式由客户订单提供。
实现方法：按物料与库存单位汇总；分规格、颜色和供料拆分并保留 BOM 版本
关键约束：缺失的历史物料标识单列；采购比例不一致时不合并换算
依赖与引用：frontend/src/utils/decimalDisplay.ts
初始开发人员：待追溯
初始开发时间：2026-12-17
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审补齐文件头。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：订单物料试算汇总和明细；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed } from 'vue'
import { convertFixedUnitQuantity, sumDecimal } from '../utils/decimalDisplay'

const props = defineProps<{
  plans: any[]
  view: 'summary' | 'detail'
  scopeLabel: string
  label: (plan:any)=>string
  supplyFor?: (plan:any,detail:any)=>string | undefined
}>()
function title(plan:any) {
  return [plan.po ? 'PO '+plan.po : '',props.label(plan),plan.quantity != null ? `${plan.quantity} ${plan.unit}` : ''].filter(Boolean).join(' · ')
}

/** 按物料采购单位汇总数量，并保留库存单位数量供核对。 / Summarize purchase-unit quantities while retaining inventory quantities for reconciliation. */
function summarizePurchaseUnits(details:any[], quantity:string|null): string[] {
  if (details.some(detail=>!Array.isArray(detail.purchaseUnits))) return ['历史试算缺少采购单位快照']
  const signature=(units:any[])=>JSON.stringify(units.map(unit=>[String(unit.unitId),String(unit.unitName),String(unit.mode),sumDecimal([unit.inventoryFactor])]).sort((a,b)=>String(a[0]).localeCompare(String(b[0]))))
  const units=details[0]?.purchaseUnits || []
  if (details.some(detail=>signature(detail.purchaseUnits)!==signature(units))) return ['采购单位或换算关系不一致，请查看明细']
  if (!units.length) return ['未设置采购单位']
  return units.map((unit:any)=>{
    if (unit.mode!=='FIXED') return `${unit.unitName}：按实际换算`
    const converted=quantity==null ? null : convertFixedUnitQuantity(quantity,String(unit.inventoryFactor ?? ''))
    return converted ? `${converted.approximate ? '约 ' : ''}${converted.value} ${unit.unitName}` : `${unit.unitName}：无法换算`
  })
}
// 物料汇总按物料、库存单位、规格、颜色及供料方式分组；所有数量通过十进制字符串精确合计。
// Aggregate by material, unit, variant, color and supply mode using exact decimal-string sums.
const materialSummary = computed(() => {
  const groups=new Map<string,any>()
  for (const plan of props.plans) for (const [index,detail] of (plan.details || []).entries()) {
    // 严格按物料和库存单位汇总；缺失标识的旧数据不与其他记录合并。
    // Keep unidentifiable legacy lines separate instead of merging unrelated materials.
    const materialKey=detail.materialId ? String(detail.materialId) : `legacy:${plan.lineKey}:${index}`
    const unitKey=detail.unitId ? String(detail.unitId) : `name:${detail.unit || ''}`
    const key=JSON.stringify([materialKey,unitKey])
    if (!groups.has(key)) groups.set(key,{key,material:detail.material,unit:detail.unit,quantities:[],details:[],variants:new Map()})
    const group=groups.get(key)
    const supply=props.supplyFor?.(plan,detail) || ''
    const variantKey=JSON.stringify([detail.materialVariantId || '',detail.materialSpec || '',detail.materialColorId || '',detail.materialColor || '',supply])
    if (!group.variants.has(variantKey)) group.variants.set(variantKey,{key:variantKey,spec:detail.materialSpec,color:detail.materialColor,supply,quantities:[],details:[]})
    group.quantities.push(detail.quantity); group.details.push(detail)
    group.variants.get(variantKey).quantities.push(detail.quantity); group.variants.get(variantKey).details.push(detail)
  }
  return [...groups.values()].map(group=>{ const quantity=sumDecimal(group.quantities); return {...group,quantity,purchaseSummary:summarizePurchaseUnits(group.details,quantity),variants:[...group.variants.values()].map((variant:any)=>{ const subtotal=sumDecimal(variant.quantities); return {...variant,quantity:subtotal,purchaseSummary:summarizePurchaseUnits(variant.details,subtotal)} })} })
})
const supplyLabels:Record<string,string>={customer:'客供',purchase:'自采',mixed:'客供＋自采'}
</script>

<template>
  <template v-if="view==='summary'">
    <a-alert v-for="plan in plans.filter((item:any)=>item.issue || item.gaps?.length)" :key="plan.lineKey" type="warning" show-icon :message="title(plan)+'：'+(plan.issue || plan.gaps.join('；'))" />
    <p class="demand-view-hint">{{ scopeLabel }}。按物料和库存单位汇总，各颜色、规格{{ supplyFor ? '及供料方式' : '' }}分别列出。采购单位数量为换算参考。</p>
    <div v-for="group in materialSummary" :key="group.key" class="order-batch demand-summary">
      <div class="demand-summary-header"><strong>{{ group.material }}</strong><div class="demand-summary-totals"><span>库存总需求 <b>{{ group.quantity ?? '数量异常，无法汇总' }}</b> {{ group.unit }}</span><span v-for="purchase in group.purchaseSummary" :key="purchase">采购单位参考：{{ purchase }}</span></div></div>
      <div class="order-table"><table><thead><tr><th>物料规格</th><th>物料颜色</th><th v-if="supplyFor">供料方式</th><th>库存单位需求小计</th><th>采购单位参考小计</th></tr></thead><tbody><tr v-for="variant in group.variants" :key="variant.key"><td>{{ variant.spec || '—' }}</td><td>{{ variant.color || '—' }}</td><td v-if="supplyFor">{{ supplyLabels[variant.supply] || '待确定' }}</td><td>{{ variant.quantity ?? '数量异常' }} {{ group.unit }}</td><td><div v-for="purchase in variant.purchaseSummary" :key="purchase">{{ purchase }}</div></td></tr></tbody></table></div>
    </div>
    <a-empty v-if="!materialSummary.length" description="当前试算没有可汇总的物料" />
  </template>
  <p v-if="view==='detail'" class="demand-view-hint">{{ scopeLabel }}</p>
  <div v-for="plan in view==='detail' ? plans : []" :key="plan.lineKey" class="order-batch">
    <strong>{{ title(plan) }}</strong>
    <a-tag v-if="plan.bomVersion != null" class="bom-version">{{ plan.bomCode }} · 版本 {{ plan.bomVersion }}</a-tag>
    <a-alert v-if="plan.issue || plan.gaps?.length" type="warning" :message="plan.issue || plan.gaps.join('；')" />
    <div v-if="plan.details?.length" class="order-table"><table><thead><tr><th>物料</th><th>规格</th><th>物料颜色</th><th>部位</th><th>库存单位需求</th><th>采购单位参考</th><th v-if="supplyFor">供料方式</th></tr></thead>
      <tbody><tr v-for="(d,i) in plan.details" :key="i">
        <td>{{ d.material }}</td><td>{{ d.materialSpec }}</td><td>{{ d.materialColor }}</td><td>{{ d.part }}</td><td>{{ d.quantity }} {{ d.unit }}</td><td><template v-if="d.purchaseUnits?.length"><div v-for="unit in d.purchaseUnits" :key="unit.unitId">{{ unit.quantity == null ? '按实际换算' : (unit.approximate ? '约 ' : '') + unit.quantity }} {{ unit.unitName }}</div></template><span v-else>按库存单位 {{ d.unit }}</span></td>
        <td v-if="supplyFor"><slot name="supply" :plan="plan" :detail="d" /></td>
      </tr></tbody></table></div>
  </div>
</template>

<style scoped>
.demand-view-hint { margin:12px 0; color:#7b8a9e; font-size:12px; }
.demand-summary-header { display:flex; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:8px; margin-bottom:10px; }
.demand-summary-header span { color:#53657d; }
.demand-summary-header b { color:#1e5eff; font-size:16px; }
.demand-summary-totals { display:flex; align-items:center; flex-wrap:wrap; justify-content:flex-end; gap:8px 16px; }
.demand-summary .order-table { margin-bottom:0; }
.bom-version { margin-inline-start:8px; }
.order-batch { padding:12px; border:1px solid #e5e7eb; margin-bottom:10px; border-radius:6px; }
.order-table { overflow:auto; margin-bottom:12px; border-radius:6px; }
.order-table table { width:100%; border-collapse:collapse; }
.order-table th,.order-table td { padding:7px 10px; border:1px solid #e5e7eb; text-align:left; }
.order-table th { background:#f2f5fa; color:#425572; font-weight:600; white-space:nowrap; }
.order-table tr:nth-child(even) { background:#f7f9fc; }
</style>
