<!--
文件版本：1.0.0
文件用途：提供带可访问名称与提示的公共图标按钮。
功能目的：让紧凑工具操作保留明确的用途提示、键盘焦点和禁用状态。
设计思路：图标通过插槽提供，文字名称由业务调用方指定；重要行操作继续使用带文字按钮。
实现方法：使用原生按钮、标题和无障碍标签，派发点击事件。
关键约束：label 必填；不得用图标替代需要明确文字的业务操作或权限校验。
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
文件用途：提供带可访问名称与提示的公共图标按钮。
文件版本：1.0.0
功能目的：让紧凑工具操作保留明确的用途提示、键盘焦点和禁用状态。
设计思路：图标通过插槽提供，文字名称由业务调用方指定；重要行操作继续使用带文字按钮。
实现方法：使用原生按钮、标题和无障碍标签，派发点击事件。
关键约束：label 必填；不得用图标替代需要明确文字的业务操作或权限校验。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板样式扩展
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
withDefaults(defineProps<{ label: string; disabled?: boolean; active?: boolean }>(), { disabled: false, active: undefined })
const emit = defineEmits<{ click: [event: MouseEvent] }>()
</script>

<template><button type="button" class="icon-button" :class="{ active }" :disabled="disabled" :title="label" :aria-label="label" :aria-pressed="active === undefined ? undefined : active" @click="emit('click', $event)"><slot /></button></template>

<style scoped>
.icon-button { display:inline-grid; place-items:center; width:34px; height:34px; padding:0; border:1px solid #e1e7ef; border-radius:7px; background:#fff; color:#5c6e84; font-size:15px; cursor:pointer; transition:background .15s, color .15s, border-color .15s; }
.icon-button:hover:not(:disabled),.icon-button.active { color:#1e5eff; border-color:#b8ceff; background:#f0f5ff; }
.icon-button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
.icon-button:disabled { color:#bec6d1; background:#f7f8fa; cursor:not-allowed; }
</style>
