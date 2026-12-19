<!--
文件用途：自主订单列表弹层和录入明细共用的成品 SKU。
文件版本：1.0.0
功能目的：区分订单原编码、当前档案后补编码和未编码规格。
设计思路与实现方法：依次取订单快照 SKU、服务端后补 SKU；无可显示编码时标明未编码。
关键约束：后补编码仅供显示。
依赖与引用：frontend/src/views/SelfOrderManage.vue；Docs/功能任务/ZY-ERP-20261217-自主订单.md
初始开发人员：待确认；初始开发时间：2026-12-18；当前责任人：JY
最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-18
修改标记：ZY-ERP-20261217-自主订单，共用成品 SKU 展示。
最近测试时间：待测；测试人员：待确认；测试状态：待测
测试范围与记录位置：订单原码、后补、未编码显示，见自主订单任务记录。
-->
<script setup lang="ts">
defineProps<{ code?: string | null; supplementedCode?: string }>()
</script>

<template>
  <span v-if="code">{{ code }}</span>
  <span v-else-if="supplementedCode" class="self-order-supplemented-sku">
    {{ supplementedCode }}
    <a-tag color="blue" title="下单时未编码，现显示款式档案中相同规格的成品 SKU">后补</a-tag>
  </span>
  <span v-else>未编码</span>
</template>

<style scoped>
.self-order-supplemented-sku { display:inline-flex; align-items:center; flex-wrap:wrap; gap:6px; }
.self-order-supplemented-sku :deep(.ant-tag) { margin-inline-end:0; }
</style>
