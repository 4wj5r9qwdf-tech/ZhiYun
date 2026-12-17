<!--
文件版本：1.0.0
文件用途：统一列表启停的等待反馈，点击后在原操作位置转圈
功能目的：统一列表启停的等待反馈，点击后在原操作位置转圈。
设计思路：开关使用服务端状态，确认或保存期间锁定本项，其他行各自独立。
实现方法：等待业务回调结束后解除加载；多状态字段可通过 control 插槽复用。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：Ant Design Vue Switch 与 statusConfirmation。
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
