<!--
文件版本：1.0.0
文件用途：提供基础档案共用的品牌选择器
功能目的：统一客户和款式档案的品牌选择。停用选项只用于展示历史关联。
设计思路：按选项 ID 匹配或展示快照，同步选择与清空事件
实现方法：按选项 ID 匹配或展示快照，同步选择与清空事件
关键约束：停用品牌只用于兼容已有引用，订单使用只读展示
依赖与引用：frontend/src/utils/brands.ts
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
既有文件头记录（仅供追溯）
-->
<!-- 功能目的：统一客户和款式档案的品牌选择。停用选项只用于展示历史关联。 -->
<script setup lang="ts">
import { computed } from 'vue'
import type { BrandOption } from '../utils/brands'

const props = defineProps<{
  value?: string | string[]
  options: BrandOption[]
  multiple?: boolean
  disabled?: boolean
  snapshotLabel?: string
  placeholder?: string
}>()
const emit = defineEmits<{ 'update:value': [value: string | string[] | undefined]; change: [value: string | string[] | undefined] }>()
const choices = computed(() => {
  const list = props.options.map(option => ({
    value: option.value,
    label: option.value === props.value && props.snapshotLabel
      ? props.snapshotLabel
      : option.code + ' · ' + option.label + (option.status === '1' ? '（已停用）' : ''),
    // 已选的停用品牌仍可解除关联；解除后立即恢复为不可选。
    disabled: option.status === '1' && !(Array.isArray(props.value) && props.value.includes(option.value)),
  }))
  // 订单名称为开单快照。品牌选择目录加载失败时仍显示原名称。
  if (typeof props.value === 'string' && props.value && props.snapshotLabel && !list.some(item => item.value === props.value)) {
    list.push({ value: props.value, label: props.snapshotLabel, disabled: true })
  }
  return list
})

function change(value: unknown) {
  const selected = Array.isArray(value)
    ? value.filter((item): item is string => typeof item === 'string')
    : typeof value === 'string' ? value : undefined
  emit('update:value', selected)
  emit('change', selected)
}
</script>

<template>
  <a-select :value="value || undefined" :options="choices" :mode="multiple ? 'multiple' : undefined"
    :disabled="disabled" :placeholder="placeholder || '选择品牌（选填）'" aria-label="品牌"
    allow-clear show-search option-filter-prop="label" style="width:100%" @change="change" />
</template>
