<!--
文件用途：在表格列设置中统一展示显示列的勾选项。
功能目的：让人员按需要选择可见列，复用功能模板中的紧凑列设置样式。
设计思路：组件只展示调用方提供的列和勾选状态，偏好持久化和业务约束由表格管理。
实现方法：使用 Ant Design Vue 复选框逐列发出显隐事件。
关键约束：不得自行修改单据数据、列顺序或用户权限。
依赖与引用：FoundationTable.vue；MaterialDemandWorkspace.vue；Docs/规范/前端规范.md。
初始开发人员、责任人：待确认；AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
-->
<script setup lang="ts">
defineProps<{items:{key:string;title:string;visible:boolean}[]}>()
const emit=defineEmits<{change:[key:string,visible:boolean]}>()
</script>

<template>
  <div class="column-visibility-list">
    <div v-for="item in items" :key="item.key" class="column-visibility-item">
      <a-checkbox :checked="item.visible" @change="emit('change',item.key,$event.target.checked)">{{ item.title }}</a-checkbox>
    </div>
  </div>
</template>

<style scoped>
.column-visibility-list{display:flex;flex-direction:column;gap:6px}.column-visibility-item{min-height:22px;display:flex;align-items:center}
</style>
