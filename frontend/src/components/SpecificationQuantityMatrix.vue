<!--
文件版本：1.0.0
文件用途：在业务表单中按行列录入规格数量。
功能目的：提供可复用的色码或配套数量矩阵、行列小计与键盘定位。
设计思路：组件只展示传入的有效格子，业务数据及保存规则由调用方管理。
实现方法：使用公共数字输入控件，空白格不产生数量，缺失组合显示不可选。
关键约束：只允许传入的有效规格键，数量与交付校验由订单页面负责
依赖与引用：Ant Design Vue；Docs/规范/前端规范.md。
初始开发人员：待追溯
初始开发时间：2026-12-17
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，补齐文件头。2026-12-17，自主订单与客户订单共用数量矩阵，见自主订单任务记录。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：代码检查、矩阵小计和键盘录入；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts">
import { computed, ref } from 'vue'
type Axis={key:string;label:string}
type Cell={key:string;row:string;column:string}
const props=defineProps<{rows:Axis[];columns:Axis[];cells:Cell[];values:Record<string,number|null>;unit:string;rowTitle:string;columnTitle:string;disabled?:boolean;commitOnBlur?:boolean;max?:number;precision?:number;quantityLabel?:string}>()
const emit=defineEmits<{(event:'change',key:string,value:number|null):void;(event:'focus',key:string):void}>()
const root=ref<HTMLElement>()
const drafts=ref<Record<string,number|null>>({})
const cellMap=computed(()=>new Map(props.cells.map(cell=>[JSON.stringify([cell.row,cell.column]),cell])))
function at(row:string,column:string){ return cellMap.value.get(JSON.stringify([row,column])) }
function valueOf(key:string){ return Object.hasOwn(drafts.value,key) ? drafts.value[key] : props.values[key] }
function amount(cell:Cell | undefined){ const n=cell ? valueOf(cell.key) : null; return typeof n==='number' && Number.isInteger(n) && n>0 ? n : 0 }
function rowTotal(key:string){ return props.columns.reduce((sum,column)=>sum+amount(at(key,column.key)),0) }
function columnTotal(key:string){ return props.rows.reduce((sum,row)=>sum+amount(at(row.key,key)),0) }
function update(key:string,value:unknown){
  const next=value==null || value==='' ? null : Number(value)
  if (props.commitOnBlur) drafts.value={...drafts.value,[key]:next}
  else emit('change',key,next)
}
function commit(key:string){
  if (!props.commitOnBlur || !Object.hasOwn(drafts.value,key)) return
  const value=drafts.value[key] ?? null
  const next={...drafts.value}; delete next[key]; drafts.value=next
  if (value!==(props.values[key] ?? null)) emit('change',key,value)
}
function navigate(rawEvent:Event,row:number,column:number){
  const event=rawEvent as KeyboardEvent
  if (event.isComposing || event.ctrlKey || event.metaKey || event.altKey || !['Enter','ArrowUp','ArrowDown','ArrowLeft','ArrowRight'].includes(event.key)) return
  const input=event.target as HTMLInputElement
  if (event.key==='ArrowLeft' && input.selectionStart!==0) return
  if (event.key==='ArrowRight' && input.selectionEnd!==input.value.length) return
  const delta=event.key==='ArrowUp' ? [-1,0] : event.key==='ArrowDown' ? [1,0] : event.key==='ArrowLeft' ? [0,-1] : [0,1]
  let r=row+delta[0]!,c=column+delta[1]!
  if (event.key==='Enter' && c>=props.columns.length) { r++; c=0 }
  while (r>=0 && r<props.rows.length && c>=0 && c<props.columns.length) {
    const next=root.value?.querySelector<HTMLInputElement>(`[data-matrix-row="${r}"][data-matrix-column="${c}"] input`)
    if (next && !next.disabled) { event.preventDefault(); next.focus(); next.select(); return }
    r+=delta[0]!; c+=delta[1]!
    if (event.key==='Enter' && c>=props.columns.length) { r++; c=0 }
  }
  if (event.key==='Enter') { event.preventDefault(); input.blur() }
}
</script>
<template>
  <div ref="root" class="quantity-matrix-scroll">
    <table class="quantity-matrix">
      <thead><tr><th scope="col">{{ rowTitle }} / {{ columnTitle }}</th><th v-for="column in columns" :key="column.key" scope="col">{{ column.label }}</th><th scope="col">小计</th></tr></thead>
      <tbody><tr v-for="(row,r) in rows" :key="row.key">
        <th scope="row">{{ row.label }}</th>
        <td v-for="(column,c) in columns" :key="column.key" class="quantity-matrix-cell" :data-matrix-row="r" :data-matrix-column="c" @click="at(row.key,column.key) && emit('focus',at(row.key,column.key)!.key)">
          <template v-if="at(row.key,column.key)"><a-input-number :value="valueOf(at(row.key,column.key)!.key) ?? undefined" :disabled="disabled" :min="0" :max="max" :precision="precision" placeholder="—" :aria-label="`${row.label} ${column.label}${quantityLabel || '订购数量'}（${unit}）`" @change="value=>update(at(row.key,column.key)!.key,value)" @focus="emit('focus',at(row.key,column.key)!.key)" @blur="commit(at(row.key,column.key)!.key)" @keydown="navigate($event,r,c)" /></template>
          <span v-else class="matrix-unavailable" aria-label="不适用">—</span>
        </td>
        <td class="matrix-total">{{ rowTotal(row.key) || '—' }}</td>
      </tr></tbody>
      <tfoot><tr><th scope="row">小计（{{ unit }}）</th><td v-for="column in columns" :key="column.key" class="matrix-total">{{ columnTotal(column.key) || '—' }}</td><td class="matrix-total">{{ rows.reduce((sum,row)=>sum+rowTotal(row.key),0) || '—' }}</td></tr></tfoot>
    </table>
  </div>
</template>
<style scoped>
.quantity-matrix-scroll { overflow:auto; max-height:380px; border:1px solid #e1e8f2; border-radius:6px; }
.quantity-matrix { width:100%; border-collapse:separate; border-spacing:0; text-align:center; font-size:13px; }
.quantity-matrix th,.quantity-matrix td { padding:7px 8px; border-right:1px solid #e8edf5; border-bottom:1px solid #e8edf5; min-width:105px; }
.quantity-matrix th { background:#f4f7fc; color:#445a78; font-weight:600; }
.quantity-matrix thead th { position:sticky; top:0; z-index:2; }
.quantity-matrix tr > :first-child { position:sticky; left:0; z-index:1; min-width:140px; text-align:left; }
.quantity-matrix thead tr > :first-child { z-index:3; }
.quantity-matrix-cell :deep(.ant-input-number) { width:100%; max-width:112px; }
.matrix-unavailable { color:#b7c1cf; }
.matrix-total { background:#f8faff; color:#3568ad; font-variant-numeric:tabular-nums; }
</style>
