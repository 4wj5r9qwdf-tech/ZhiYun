<!--
文件版本：1.0.0
文件用途：提供列表和筛选结果的公共空状态。
功能目的：说明没有内容的原因，并在适用时提供下一步操作。
设计思路：标题、说明和操作文字由业务页面提供，不推测空数据原因或权限。
实现方法：通过插槽展示图标，通过事件触发可选操作。
关键约束：无权限和加载失败等状态应由业务单独说明，不默认当成空数据。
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
文件用途：提供列表和筛选结果的公共空状态。
文件版本：1.0.0
功能目的：说明没有内容的原因，并在适用时提供下一步操作。
设计思路：标题、说明和操作文字由业务页面提供，不推测空数据原因或权限。
实现方法：通过插槽展示图标，通过事件触发可选操作。
关键约束：无权限和加载失败等状态应由业务单独说明，不默认当成空数据。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板样式扩展
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
withDefaults(defineProps<{ title: string; description?: string; actionText?: string }>(), { description: '', actionText: '' })
const emit = defineEmits<{ action: [] }>()
</script>

<template>
  <div class="empty-state"><div class="empty-icon" aria-hidden="true"><slot name="icon">⌕</slot></div><strong>{{ title }}</strong><p v-if="description">{{ description }}</p><a-button v-if="actionText" size="small" @click="emit('action')">{{ actionText }}</a-button></div>
</template>

<style scoped>
.empty-state { display:flex; align-items:center; flex-direction:column; justify-content:center; padding:30px 16px; text-align:center; }
.empty-icon { display:grid; place-items:center; width:44px; height:44px; margin-bottom:12px; border-radius:14px; background:#edf4ff; color:#527fce; font-size:23px; }
.empty-state strong { color:#344660; font-size:14px; }.empty-state p { margin:6px 0 12px; color:#8896a8; font-size:12px; line-height:1.6; }
</style>
