<!--
文件版本：1.0.0
文件用途：订单调整审批摘要。
功能目的：展示授权返回的变更和影响。
设计思路：客户订单和自主订单使用统一的调整单契约。
实现方法：复用公共权限、请求和列表组件，按单展示处理结果。
关键约束：展示不替代服务端授权。
依赖与引用：Docs/规范/前端规范.md；frontend/src/api/orderAdjustment.ts
初始开发人员：JY
初始开发时间：2026-12-19
当前责任人：JY
最近修改人员：JY
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-公共订单调整
最近测试时间：2026-12-19
测试人员：JY（Codex 辅助）
测试状态：本轮前端验证进行中，结果见交付记录。
测试范围与记录位置：Docs/项目记录/功能实现状态.md
-->
<script setup lang="ts">
defineProps<{ order: any }>();
</script>
<template>
  <a-descriptions bordered size="small" :column="2"
    ><a-descriptions-item label="调整单号">{{
      order?.adjustmentNo || "—"
    }}</a-descriptions-item
    ><a-descriptions-item label="原订单">{{
      order?.orderNo || "—"
    }}</a-descriptions-item
    ><a-descriptions-item label="调整原因">{{
      order?.reason || "—"
    }}</a-descriptions-item
    ><a-descriptions-item
      v-if="
        order?.sourceType === 'CUSTOMER_ORDER' &&
        order?.changes?.some((c: any) => c.afterDate)
      "
      label="客户确认"
      >{{ order?.customerConfirmation || "—" }}</a-descriptions-item
    ></a-descriptions
  >
  <h4>变更内容</h4>
  <p v-for="(c, i) in order?.changes || []" :key="i">
    {{ c.scopeLabel }} {{ c.lineLabel }}：{{
      c.beforeQuantity ?? c.beforeDate ?? "—"
    }}
    → {{ c.afterQuantity ?? c.afterDate ?? "—" }}
  </p>
  <h4>受影响单据</h4>
  <p v-for="(impact, i) in order?.impacts || []" :key="i">
    {{ impact.targetType }} {{ impact.targetNo }} · {{ impact.targetStatus }} ·
    {{ impact.disposition }} · {{ impact.message }}
  </p>
</template>
