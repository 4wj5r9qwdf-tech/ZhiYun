<!--
文件版本：1.0.1
文件用途：为投产计划提供客户订单查询和选用界面。
功能目的：在订单选择弹窗中，以相同方式搜索和选用来源订单。
设计思路：订单和分页由调用页面管理，选择器展示查询状态及查询结果。
实现方法：将服务端分页的订单结果传入公共选择器，查询和选用仍由调用页面处理。
关键约束：查询和选用依赖调用页面权限与服务端校验；失败不能显示为无数据。
依赖与引用：StandardPicker.vue；frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员：待确认
初始开发时间：2026-12-09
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
文件用途：为投产计划提供客户订单查询和选用界面。
文件版本：1.0.1
功能目的：在订单选择弹窗中，以相同方式搜索和选用来源订单。
设计思路：订单和分页由调用页面管理，选择器展示查询状态及查询结果。
实现方法：将服务端分页的订单结果传入公共选择器，查询和选用仍由调用页面处理。
关键约束：查询和选用依赖调用页面权限与服务端校验；失败不能显示为无数据。
依赖与引用：StandardPicker.vue；frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员、当前责任人、最近修改人员：待确认
初始开发时间、最近修改时间：2026-12-09
AI辅助工具：Codex
修改标记：ZY-ERP-20261209-订单弹窗选择说明
本次业务选择器统一：JY（Codex 辅助），2026-12-09；测试与范围见 Docs/功能任务/ZY-ERP-20261209-业务选择器统一.md
最近测试时间、测试人员及结果：见生产计划任务记录。
-->
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import StandardPicker from './StandardPicker.vue'
type OrderOption = {orderId:string;orderNo:string;customerName:string;poCount:number}

const props = defineProps<{
  open:boolean; keyword:string; rows:OrderOption[]; page:number; total:number; loading:boolean; busy:boolean; error:string
}>()
const emit=defineEmits<{
  'update:open':[boolean]; 'update:keyword':[string]; search:[]; reset:[]; changePage:[number]; select:[OrderOption]
}>()
const selected = ref<string[]>([])
watch(() => props.open, open => { if (open) selected.value = [] })
// 不转换订单 ID 为数值；原始订单字段随已选记录跨页保留，仍交由原选用逻辑核验。
const items = computed(() => props.rows.map(row => ({ ...row, id:String(row.orderId), name:row.orderNo, orgId:'', selectedLabel:[row.orderNo, row.customerName].filter(Boolean).join(' · ') })))
const columns=[
  {title:'客户订单',dataIndex:'orderNo',key:'orderNo',width:200},
  {title:'客户',dataIndex:'customerName',key:'customerName',width:180},
  {title:'客户 PO 数',dataIndex:'poCount',key:'poCount',width:120},
]
function confirmOrder(ids:string[], records:any[]) {
  const row = records.find(item => item.id === ids[0])
  if (row) emit('select', row as OrderOption)
}
</script>

<template>
  <StandardPicker :open="open" v-model="selected" title="选择已审核客户订单"
    :width="'min(780px, calc(100vw - 32px))'" :tree="[]" :items="items" :columns="columns"
    :table-scroll-x="520" :page-size="15" :remote-keyword="keyword" :remote-page="page" :remote-total="total"
    :items-loading="loading" :remote-error="error" :confirm-disabled="busy || loading || !!error" :close-disabled="busy"
    remote hide-tree row-select show-selected-filter keep-open-on-confirm ok-text="选用"
    search-placeholder="搜索订单号、客户或 PO" description="查询已审核订单，选择后将读取可承接的订单明细。"
    @update:open="emit('update:open', $event)" @update:remote-keyword="emit('update:keyword', $event)"
    @search="emit('search')" @reset="emit('reset')" @page-change="emit('changePage', $event)" @retry="emit('changePage', page)"
    @confirm="confirmOrder" />
</template>
