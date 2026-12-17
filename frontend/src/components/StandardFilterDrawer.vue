<!--
文件版本：1.0.0
文件用途：提供多条件筛选的公共侧边抽屉。
功能目的：在列表空间有限时集中填写筛选条件，并由用户明确应用。
设计思路：调用方维护临时条件和已应用条件；关闭抽屉不隐式执行查询。
实现方法：字段通过插槽注入，清空和应用通过事件交由业务处理。
关键约束：重置只清空调用方临时字段；应用筛选应由业务同步查询及分页状态。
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
文件用途：提供多条件筛选的公共侧边抽屉。
文件版本：1.0.0
功能目的：在列表空间有限时集中填写筛选条件，并由用户明确应用。
设计思路：调用方维护临时条件和已应用条件；关闭抽屉不隐式执行查询。
实现方法：字段通过插槽注入，清空和应用通过事件交由业务处理。
关键约束：重置只清空调用方临时字段；应用筛选应由业务同步查询及分页状态。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板样式扩展
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
withDefaults(defineProps<{ open: boolean; title?: string; loading?: boolean }>(), { title: '筛选条件', loading: false })
const emit = defineEmits<{ 'update:open': [value: boolean]; reset: []; apply: [] }>()
</script>

<template>
  <a-drawer :open="open" :title="title" width="min(440px, 100vw)" :mask-closable="false" :keyboard="!loading" :closable="!loading" @close="emit('update:open', false)">
    <slot />
    <template #footer><div class="filter-drawer-footer"><a-button :disabled="loading" @click="emit('reset')">清空条件</a-button><a-button type="primary" :loading="loading" @click="emit('apply')">应用筛选</a-button></div></template>
  </a-drawer>
</template>

<style scoped>
.filter-drawer-footer { display:flex; justify-content:flex-end; gap:8px; }
</style>
