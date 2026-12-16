<!--
功能目的：统一列表启停的等待反馈，点击后在原操作位置转圈。
设计思路：开关使用服务端状态，确认或保存期间锁定本项，其他行各自独立。
实现方法：等待业务回调结束后解除加载；多状态字段可通过 control 插槽复用。
依赖：Ant Design Vue Switch 与 statusConfirmation。
-->
<script setup lang="ts">
import { ref } from 'vue'
import message from 'ant-design-vue/es/message'
import { foundationError } from '../utils/foundation'

defineOptions({ inheritAttrs: false })
defineSlots<{ control?(props: { pending: boolean; run: (operation: () => void | Promise<void>) => Promise<void> }): any }>()

const props = defineProps<{
  checked?: boolean
  disabled?: boolean
  changeStatus?: (checked: boolean) => void | Promise<void>
}>()
const pending = ref(false)

async function run(operation: () => void | Promise<void>) {
  if (props.disabled || pending.value) return
  pending.value = true
  try {
    await operation()
  } catch (error) {
    message.error(foundationError(error))
  } finally {
    pending.value = false
  }
}

function change(value: boolean | string | number) {
  if (typeof value === 'boolean' && props.changeStatus) {
    void run(() => props.changeStatus?.(value))
  }
}
</script>

<template>
  <slot name="control" :pending="pending" :run="run">
    <a-switch v-bind="$attrs" :checked="checked" :disabled="disabled || pending" :loading="pending" :aria-busy="pending || undefined"
      checked-children="启用" un-checked-children="停用" @change="change" />
  </slot>
</template>
