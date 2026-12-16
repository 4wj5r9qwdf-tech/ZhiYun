<!-- 功能目的：统一客户、款式和订单的品牌选择。停用选项只用于展示历史关联。 -->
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
