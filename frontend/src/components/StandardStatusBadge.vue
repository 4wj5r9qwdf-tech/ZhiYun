<!--
文件版本：1.0.0
文件用途：提供文本和颜色结合的公共状态标记。
功能目的：在列表和详情中清楚区分常见状态，避免只依赖颜色表达含义。
设计思路：业务方提供状态文字及语义色，组件不定义业务状态或操作权限。
实现方法：将文字与状态圆点组合，提供中性、信息、成功、提醒和危险五种样式。
关键约束：状态文本由业务实际数据决定，不得仅靠颜色表达。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue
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
文件用途：提供文本和颜色结合的公共状态标记。
文件版本：1.0.0
功能目的：在列表和详情中清楚区分常见状态，避免只依赖颜色表达含义。
设计思路：业务方提供状态文字及语义色，组件不定义业务状态或操作权限。
实现方法：将文字与状态圆点组合，提供中性、信息、成功、提醒和危险五种样式。
关键约束：状态文本由业务实际数据决定，不得仅靠颜色表达。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板样式扩展
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
withDefaults(defineProps<{ text: string; tone?: 'neutral' | 'info' | 'success' | 'warning' | 'danger' }>(), { tone: 'neutral' })
</script>

<template><span class="status-badge" :class="`tone-${tone}`"><i aria-hidden="true" />{{ text }}</span></template>

<style scoped>
.status-badge { display:inline-flex; align-items:center; gap:6px; padding:3px 9px; border:1px solid transparent; border-radius:6px; font-size:12px; line-height:1.35; white-space:nowrap; }
.status-badge i { width:6px; height:6px; border-radius:50%; background:currentColor; }
.tone-neutral { color:#59697d; background:#f2f4f7; border-color:#e7ebf0; }
.tone-info { color:#205bb9; background:#edf4ff; border-color:#d7e6ff; }
.tone-success { color:#19754e; background:#eaf8f0; border-color:#cdeedc; }
.tone-warning { color:#9a5a08; background:#fff5e5; border-color:#ffebc5; }
.tone-danger { color:#b63838; background:#fff0f0; border-color:#ffd9d9; }
</style>
