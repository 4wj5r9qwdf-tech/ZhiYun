<!--
文件版本：1.0.0
文件用途：展示报表顶部的一组指标。
功能目的：统一指标名称、数值、单位与自适应布局。
设计思路：组件只负责展示；数值和统计口径由调用方提供。
实现方法：按传入顺序渲染指标，小屏幕自动换行。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/views/SystemTemplateReports.vue；Docs/规范/前端规范.md
初始开发人员：JY
初始开发时间：2026-12-09
当前责任人：JY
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
文件用途：展示报表顶部的一组指标。
文件版本：1.0.0
功能目的：统一指标名称、数值、单位与自适应布局。
设计思路：组件只负责展示；数值和统计口径由调用方提供。
实现方法：按传入顺序渲染指标，小屏幕自动换行。
依赖与引用：frontend/src/views/SystemTemplateReports.vue；Docs/规范/前端规范.md
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板报表示例
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建、SVG 渲染与组件交互检查通过；浏览器目视待验收
-->
<script setup lang="ts">
defineProps<{ items: { label: string; value: string | number; unit?: string; hint?: string }[] }>()
</script>

<template>
  <dl class="report-metrics" aria-label="报表指标">
    <div v-for="item in items" :key="item.label" :title="item.hint">
      <dt>{{ item.label }}</dt><dd>{{ item.value }} <small v-if="item.unit">{{ item.unit }}</small></dd>
    </div>
  </dl>
</template>

<style scoped>
.report-metrics { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:10px; margin:14px 0 0; }
.report-metrics > div { padding:13px 16px; border:1px solid #e8edf5; border-radius:9px; background:#fff; }
.report-metrics dt { color:#748398; font-size:12px; }
.report-metrics dd { margin:4px 0 0; color:#263b56; font-size:20px; font-weight:600; }
.report-metrics small { color:#76869a; font-size:12px; font-weight:400; }
@media(max-width:760px) { .report-metrics { grid-template-columns:repeat(2,minmax(0,1fr)); } }
</style>
