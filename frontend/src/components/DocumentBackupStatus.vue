<!--
文件用途：单据底部本机备份状态。
文件版本：1.0.0
功能目的：区分本机备份与业务保存，存储失败时提示人员。
设计思路：状态靠左，不打断录入，不占用额外表单行。
实现方法：接收 useDocumentBackup 返回的状态文字，失败时强调。
依赖与引用：useDocumentBackup.ts。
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
