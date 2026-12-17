<!--
文件版本：1.0.0
文件用途：统一物料和款式列表的可用颜色展示。
功能目的：展示颜色圆点、数量及完整颜色信息。
设计思路：调用方提供颜色及历史状态，组件保留传入顺序。
实现方法：展示前三个圆点，悬停、聚焦或点击显示全部明细。
关键约束：缺失色值显示透明圆点，缺失资料仍保留数量。
依赖与引用：Docs/规范/前端规范.md
初始开发人员：待追溯
初始开发时间：2026-12-07
当前责任人：项目维护人员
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
文件用途：统一物料和款式列表的可用颜色展示。
文件版本：1.0.0
功能目的：展示颜色圆点、数量及完整颜色信息。
设计思路：调用方提供颜色及历史状态，组件保留传入顺序。
实现方法：展示前三个圆点，悬停、聚焦或点击显示全部明细。
关键约束：缺失色值显示透明圆点，缺失资料仍保留数量。
依赖与引用：Docs/规范/前端规范.md
初始开发人员：Codex（智能体）
初始开发时间：2026-12-07
当前责任人：项目维护人员
最近修改人员：Codex（智能体）
最近修改时间：2026-12-07
修改标记：ZY-ERP-20261207-统一档案颜色展示
测试范围与记录位置：前端构建及页面验证
-->
<script setup lang="ts">
defineProps<{ colors: { id: string; name: string; code?: string; value?: string; status?: string }[] }>()
</script>

<template>
  <a-popover v-if="colors.length" title="可用颜色" :trigger="['hover', 'focus', 'click']">
    <template #content>
      <div class="color-detail">
        <div v-for="color in colors" :key="color.id" class="color-detail-row">
          <strong><i class="color-dot" :style="{ backgroundColor: color.value || 'transparent' }" />{{ color.name }}</strong>
          <span>{{ color.code }}{{ color.status === '1' ? ' · 停用' : '' }}</span>
        </div>
      </div>
    </template>
    <button type="button" class="color-trigger">
      <i v-for="color in colors.slice(0, 3)" :key="color.id" class="color-dot" :style="{ backgroundColor: color.value || 'transparent' }" />
      {{ colors.length }} 色
    </button>
  </a-popover>
  <span v-else>—</span>
</template>

<style scoped>
.color-trigger { display: inline-flex; align-items: center; gap: 4px; padding: 2px 6px; border: 0; border-radius: 4px; color: #245ab0; background: #eef4ff; cursor: pointer; white-space: nowrap; }
.color-dot { display: inline-block; width: 10px; height: 10px; margin-inline-end: 3px; border: 1px solid #ccd4df; border-radius: 50%; vertical-align: middle; }
.color-detail { min-width: 150px; max-width: min(360px, 80vw); max-height: 320px; overflow: auto; overflow-wrap: anywhere; }
.color-detail-row { display: grid; grid-template-columns: 1fr auto; gap: 3px 12px; padding: 5px 0; border-bottom: 1px solid #edf0f5; }
</style>
