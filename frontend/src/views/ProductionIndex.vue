<!--
文件用途：生产模块首页。
文件版本：1.0.0
功能目的：显示已授权的生产功能卡片。
设计思路：沿用公共功能卡片及全局权限目录。
实现方法：按生产模块键读取权限筛选后的功能入口。
关键约束：入口可见性以权限目录为准。
依赖与引用：src/config/modules.ts；Docs/功能任务/ZY-ERP-20261207-生产计划.md
初始开发人员、当前责任人、最近修改人员：待确认
初始开发时间、最近修改时间：2026-12-07
AI辅助工具：Codex
修改标记：ZY-ERP-20261207-生产模块入口
最近测试时间、测试人员及结果：见任务文档。
-->
<script setup lang="ts">
import FunctionCardGrid from '../components/FunctionCardGrid.vue'
import { functionsOf } from '../config/modules'

const cards = functionsOf('prod').map(({ key, title, icon, route }) => ({ key, title, icon, route }))
</script>

<template>
  <section class="production-home">
    <a-typography-title :level="4">生产</a-typography-title>
    <FunctionCardGrid module-key="prod" :cards="cards" />
  </section>
</template>

<style scoped>
.production-home { margin:24px; }
</style>
