<!--
文件版本：1.1.0
文件用途：客户订单与自主订单共用款式分组、数量矩阵和规格明细。
功能目的：按款式组织明细及数量矩阵
设计思路：分组展示完整汇总，用独立插槽呈现两种视图
实现方法：维护各款的折叠与标签，汇总和业务数据由调用页提供
关键约束：切换视图、筛选和折叠不修改订单行
依赖与引用：frontend/src/utils/orderStyleGroups.ts；frontend/src/components/SpecificationQuantityMatrix.vue
初始开发人员：待追溯
初始开发时间：2026-12-17
当前责任人：待确认
最近修改人员：待确认
AI辅助工具：Codex
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审按下单时的生产方式显示规格分组。
最近测试时间：2026-12-19
测试人员：待确认
测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
测试范围与记录位置：分组、矩阵和规格明细切换；Docs/功能任务/ZY-ERP-20261217-自主订单.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
-->
<script setup lang="ts" generic="T extends {key:string;styleCode:string;styleName:string;productionMode?:string;brands?:string[];visible:unknown[];lines:unknown[];summary:{pieces:number;sets:number;missing:number}}">
import { productionModeLabel } from '../utils/orderStyleGroups'
import { computed } from 'vue'
const props=defineProps<{groups:T[]}>()
const collapsedStyleGroups=defineModel<string[]>('collapsed',{required:true})
const styleTabs=defineModel<Record<string,string>>('tabs',{required:true})
const expandedStyleGroups=computed(()=>props.groups.filter(group=>!collapsedStyleGroups.value.includes(group.key)).map(group=>group.key))
function updateExpandedStyleGroups(keys:string | number | (string | number)[]) {
  const expanded=new Set((Array.isArray(keys) ? keys : [keys]).map(String))
  const visible=new Set(props.groups.map(group=>group.key))
  // 仅更新当前筛选范围，暂时隐藏的款式仍保留自己的展开状态。
  collapsedStyleGroups.value=[...collapsedStyleGroups.value.filter(key=>!visible.has(key)),...props.groups.filter(group=>!expanded.has(group.key)).map(group=>group.key)]
}
</script>
<template>
  <a-collapse class="order-style-groups" :active-key="expandedStyleGroups" @change="updateExpandedStyleGroups">
    <a-collapse-panel v-for="group in groups" :key="group.key">
      <template #header><div class="order-style-group-heading">
        <div class="order-style-identity"><strong class="order-style-code">{{ group.styleCode || '—' }}</strong><span>{{ group.styleName || '未命名款式' }}</span><a-tag v-if="group.productionMode">{{ productionModeLabel(group.productionMode) }}</a-tag><span v-if="group.brands" class="order-group-brand">品牌：{{ group.brands.length===1 ? group.brands[0] : '多种，见明细' }}</span></div>
        <div class="order-style-group-summary"><span>{{ group.visible.length===group.lines.length ? `${group.lines.length} 个规格` : `显示 ${group.visible.length} / ${group.lines.length} 个规格` }}</span><span v-if="group.summary.pieces">{{ group.summary.pieces }} 件</span><span v-if="group.summary.sets">{{ group.summary.sets }} 套</span><span v-if="group.summary.missing">{{ group.summary.missing }} 项待填写</span></div>
      </div></template>
      <a-tabs :active-key="styleTabs[group.key] || 'detail'" class="order-style-tabs" @change="key=>styleTabs[group.key]=String(key)">
        <a-tab-pane key="matrix" tab="数量矩阵" force-render>
          <slot name="matrix" :group="group" />
        </a-tab-pane>
        <a-tab-pane key="detail" tab="规格明细" force-render>
          <slot name="detail" :group="group" />
        </a-tab-pane>
      </a-tabs>
    </a-collapse-panel>
  </a-collapse>
</template>
<style scoped>
.order-style-groups { background:transparent; border:0; }
.order-style-groups :deep(.ant-collapse-item) { margin-bottom:10px; overflow:hidden; border:1px solid #dfe7f2; border-radius:6px; background:#fff; }
.order-style-groups :deep(.ant-collapse-header) { align-items:center !important; padding:10px 12px !important; background:#f7faff; }
.order-style-groups :deep(.ant-collapse-header-text) { min-width:0; }
.order-style-groups :deep(.ant-collapse-content) { border-top:1px solid #e5ebf3; }
.order-style-groups :deep(.ant-collapse-content-box) { padding:0 !important; }
.order-style-tabs :deep(.ant-tabs-nav) { margin:0; padding:0 12px; }
.order-style-tabs :deep(.ant-tabs-tab) { padding:8px 0; }
.order-style-group-heading { display:flex; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:6px 16px; }
.order-style-identity,.order-style-group-summary { display:flex; flex-wrap:wrap; align-items:center; gap:6px 14px; }
.order-style-identity strong { color:#245fe7; }
.order-group-brand,.order-style-group-summary { color:#647791; font-size:12px; }
:deep(.matrix-set-detail) { margin-top:12px; padding:10px 12px; border:1px solid #dce7f7; border-radius:6px; background:#f7faff; color:#425572; line-height:1.9; font-size:13px; }
:deep(.matrix-set-detail strong) { display:block; color:#245fe7; }
:deep(.matrix-set-detail small) { display:block; color:#8090a7; }
</style>
