<!--
文件版本：1.0.0
文件用途：单据底部本机备份状态。
功能目的：区分本机备份与业务保存，存储失败时提示人员。
设计思路：状态靠左，不打断录入，不占用额外表单行。
实现方法：接收 useDocumentBackup 返回的状态文字，失败时强调。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/composables/useDocumentBackup.ts。
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：JY。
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
文件用途：单据底部本机备份状态。
文件版本：1.0.0
功能目的：区分本机备份与业务保存，存储失败时提示人员。
设计思路：状态靠左，不打断录入，不占用额外表单行。
实现方法：接收 useDocumentBackup 返回的状态文字，失败时强调。
依赖与引用：frontend/src/composables/useDocumentBackup.ts。
初始开发及最近修改：Codex，2026-12-15。当前责任人：JY。
测试：2026-12-15，Codex，范围及结果见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。
-->
<script setup lang="ts">
defineProps<{ text: string }>()
</script>
<template>
  <span v-if="text" role="status" class="backup-status" :class="{ failed: text.includes('失败') }"
    title="仅保留在当前浏览器，仍需手动保存单据">{{ text }}</span>
</template>
<style scoped>
.backup-status { margin-right: auto; color: #58718a; font-size: 12px; font-weight: 400; }
.failed { color: #b34805; }
</style>
