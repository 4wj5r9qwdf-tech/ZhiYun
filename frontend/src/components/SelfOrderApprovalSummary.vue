<!--
文件用途：审批工作台及消息抄送的自主订单详情。
文件版本：1.0.0
功能目的：供审批和抄送人员核对订单信息、规格、配套及计划数量。
设计思路：展示审批接口返回的业务快照，规格及数量单位沿用订单的含义。
实现方法：以订单概况和分页规格表展示，自身不发请求。
关键约束：审批快照是展示依据，正审和反审共用组件。
依赖与引用：../views/ApprovalWorkbench.vue、TopBar.vue、SelfOrderSku.vue
初始开发人员：待确认；初始开发时间：2026-12-18；当前责任人：待确认
最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-18
修改标记：ZY-ERP-20261217-自主订单，审批与抄送详情。
最近测试时间：2026-12-18；测试人员：待确认；测试状态：待办详情 DOM 回归和构建通过；测试范围与记录位置：自主订单任务记录。
-->
<script setup lang="ts">
import SelfOrderSku from './SelfOrderSku.vue'

defineProps<{ order: {
  orderNo?:string; targetDate?:string;
  document?:{companyName?:string; date?:string; batch?:string; remark?:string; reviewNote?:string; lines?:object[]};
} }>()

const columns = [
  { title:'款号', dataIndex:'styleCode', key:'styleCode' },
  { title:'款名', dataIndex:'styleName', key:'styleName' },
  { title:'品牌', dataIndex:'brandName', key:'brandName' },
  { title:'配色 / 颜色', dataIndex:'colorName', key:'colorName' },
  { title:'尺码与配套', key:'spec' },
  { title:'成品 SKU', key:'sku' },
  { title:'计划数量', key:'quantity' },
]
</script>

<template>
  <a-descriptions bordered size="small" :column="2">
    <a-descriptions-item label="自主订单号">{{ order.orderNo || '—' }}</a-descriptions-item>
    <a-descriptions-item label="归属公司">{{ order.document?.companyName || '—' }}</a-descriptions-item>
    <a-descriptions-item label="订单日期">{{ order.document?.date || '—' }}</a-descriptions-item>
    <a-descriptions-item label="目标完工日期">{{ order.targetDate || '—' }}</a-descriptions-item>
    <a-descriptions-item label="生产批次">{{ order.document?.batch || '—' }}</a-descriptions-item>
    <a-descriptions-item label="订单备注">{{ order.document?.remark || '—' }}</a-descriptions-item>
  </a-descriptions>
  <a-table class="self-order-approval-lines" :columns="columns" :data-source="order.document?.lines || []"
    :row-key="(row:any) => `${row.styleId}/${row.specKey}`" :pagination="{ pageSize:10, hideOnSinglePage:true }"
    :scroll="{x:720}" size="small" bordered>
    <template #bodyCell="{column,record}">
      <template v-if="column.key === 'spec'">
        <div>{{ record.sizeName || '—' }}</div>
        <div v-for="child in record.configuration || []" :key="child.childId">
          {{ child.childCode }} {{ child.childName }} · {{ child.colorName }} / {{ child.sizeName }} · {{ child.quantity }} 件/套
        </div>
      </template>
      <SelfOrderSku v-else-if="column.key === 'sku'" :code="record.skuCode" :supplemented-code="record.supplementedSku?.code" />
      <span v-else-if="column.key === 'quantity'">{{ record.quantity }} {{ record.productionMode === 'single' ? '件' : '套' }}</span>
      <span v-else>{{ record[String(column.key || '')] || '—' }}</span>
    </template>
  </a-table>
  <a-alert v-if="order.document?.reviewNote" type="info" show-icon message="最近处理意见" :description="order.document.reviewNote" />
</template>

<style scoped>
.self-order-approval-lines { margin:12px 0; }
</style>
