<!--
文件用途：提供功能操作入口的公共权限展示组件。
功能目的：根据当前用户的权限码控制插槽显示，供各业务页面复用。
设计思路：接受调用方明确声明的全部必需权限，保持权限码及业务条件由功能自身决定。
实现方法：复用权限中心的响应式 can 判断；空权限码默认拒绝。
关键约束：此组件仅控制展示，后端必须对操作独立鉴权。
依赖与引用：frontend/src/utils/perms.ts；Docs/地基/权限与组织树.md。
最近修改时间：2026-12-01；AI辅助工具：Codex。
-->
<script setup lang="ts">
import { computed } from 'vue'
import { can } from '../utils/perms'

const props = defineProps<{ permissions: string | string[] }>()
// 所有声明的权限都须具备，避免空数组或空字符串被误判为已授权。
const allowed = computed(() => {
  const required = Array.isArray(props.permissions) ? props.permissions : [props.permissions]
  return required.length > 0 && required.every(permission => !!permission.trim() && can(permission))
})
</script>

<template><slot v-if="allowed" /></template>
