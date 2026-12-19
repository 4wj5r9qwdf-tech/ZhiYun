<!--
文件用途：在客户订单与自主订单列表中查看款式和下单规格。
文件版本：1.0.0
功能目的：以简短摘要进入各款式的明细，支持悬停、键盘聚焦及点击。
设计思路：共用摘要触发、滚动容器与款式标题，业务页通过插槽提供各自的明细。
实现方法：按款式顺序呈现款号、款名和生产方式；展开时渲染调用页提供的详情。
关键约束：仅展示调用页提供的订单数据。
依赖与引用：frontend/src/utils/orderStyleGroups.ts；Docs/功能任务/ZY-ERP-20261217-自主订单.md
初始开发人员：待确认；初始开发时间：2026-12-18；当前责任人：JY
最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-18
修改标记：ZY-ERP-20261217-自主订单，两类订单共用款式规格弹层。
最近测试时间：待测；测试人员：待确认；测试状态：待测
测试范围与记录位置：订单列表摘要、规格弹层及件套显示，见自主订单任务记录。
-->
<script setup lang="ts" generic="T extends { key: string; code?: string; name: string; productionMode: string }">
import { productionModeLabel } from '../utils/orderStyleGroups'

defineProps<{ summary: string; styles: T[] }>()
defineSlots<{ default(props:{ style:T }): unknown }>()
</script>

<template>
  <a-popover title="订单款式与规格" :trigger="['hover', 'focus', 'click']">
    <template #content>
      <div class="order-style-detail">
        <section v-for="style in styles" :key="style.key">
          <div class="order-associated-style-title">
            <div class="order-associated-style-identity">
              <span v-if="style.code" class="order-associated-code">{{ style.code }}</span>
              <strong>{{ style.name }}</strong>
            </div>
            <a-tag>{{ productionModeLabel(style.productionMode) }}</a-tag>
          </div>
          <slot :style="style" />
        </section>
        <a-empty v-if="!styles.length" description="暂无款式规格" />
      </div>
    </template>
    <button type="button" class="order-associated-trigger">{{ summary }}</button>
  </a-popover>
</template>

<style scoped>
.order-associated-trigger { max-width:100%; padding:0; border:0; background:transparent; color:#1e5eff; cursor:pointer; font:inherit; text-align:left; white-space:nowrap; }
.order-associated-trigger:hover,.order-associated-trigger:focus-visible { color:#1648c5; text-decoration:underline; outline:none; }
.order-style-detail { width:min(520px, calc(100vw - 56px)); max-height:min(440px, 65vh); overflow:auto; padding:2px 4px 2px 0; }
.order-style-detail > section { min-width:0; padding:14px 0; border-bottom:1px solid #eef1f5; }
.order-style-detail > section:first-child { padding-top:0; }
.order-style-detail > section:last-child { border-bottom:0; padding-bottom:0; }
.order-associated-style-title { display:flex; align-items:flex-start; justify-content:space-between; gap:12px; }
.order-associated-style-identity { min-width:0; display:flex; flex-direction:column; gap:3px; overflow-wrap:anywhere; }
.order-associated-code { color:#456796; font-size:12px; font-weight:500; line-height:1.4; }
.order-associated-style-title :deep(.ant-tag) { margin:0; flex:none; color:#4266a0; background:#f0f5ff; border-color:#dbe7fb; }
</style>
