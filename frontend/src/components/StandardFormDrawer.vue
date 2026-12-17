<!--
文件版本：1.0.0
文件用途：提供侧边新增或编辑表单的公共容器。
功能目的：让用户在保留列表上下文的同时填写短表单，并在底部完成保存。
设计思路：容器只管理关闭和操作入口；字段、校验、保存结果及权限由调用方负责。
实现方法：通过插槽承载表单，通过事件请求保存；有未保存内容时关闭前提示。
关键约束：保存期间禁止重复操作和关闭；不得将前端提示当作权限或数据校验。
依赖与引用：Docs/规范/前端规范.md；frontend/src/utils/formKeyboard.ts；frontend/src/components/StandardFormKeyboardHint.vue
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
文件用途：提供侧边新增或编辑表单的公共容器。
文件版本：1.0.0
功能目的：让用户在保留列表上下文的同时填写短表单，并在底部完成保存。
设计思路：容器只管理关闭和操作入口；字段、校验、保存结果及权限由调用方负责。
实现方法：通过插槽承载表单，通过事件请求保存；有未保存内容时关闭前提示。
关键约束：保存期间禁止重复操作和关闭；不得将前端提示当作权限或数据校验。
依赖与引用：Docs/规范/前端规范.md；frontend/src/utils/formKeyboard.ts；frontend/src/components/StandardFormKeyboardHint.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
2026-12-15，Codex：支持单据明细自定义连续录入按钮，区分应用明细与保存整单。验证见款式工艺要求任务。
修改标记：ZY-ERP-20261209-新增表单键盘录入；按需启用连续录入与说明
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
import Modal from 'ant-design-vue/es/modal'
import StandardFormKeyboardHint from './StandardFormKeyboardHint.vue'
import { handleFormEntryKey } from '../utils/formKeyboard'

const props=withDefaults(defineProps<{
  open: boolean
  title: string
  description?: string
  dirty?: boolean
  loading?: boolean
  showContinue?: boolean
  continueText?: string
  submitText?: string
  width?: string | number
  keyboardEntry?: boolean
}>(), { description: '', dirty: false, loading: false, showContinue: false, continueText: '保存并新增', submitText: '保存', width: 'min(560px, 100vw)', keyboardEntry: false })
const emit = defineEmits<{ 'update:open': [value: boolean]; submit: [continueAdding: boolean] }>()
// 仅调用方明确开启时处理回车；真正保存仍由 submit 的业务处理器负责。
function onEntryKey(event:KeyboardEvent) { handleFormEntryKey(event,()=>emit('submit',false),props.keyboardEntry && !props.loading) }

// 有改动时由调用方告知容器，防止关闭抽屉时丢失尚未保存的填写内容。
function requestClose(dirty: boolean, loading: boolean) {
  if (loading) return
  if (!dirty) { emit('update:open', false); return }
  Modal.confirm({
    title: '放弃未保存的内容？', content: '关闭后，本次填写的内容将不会保留。',
    okText: '放弃内容', cancelText: '继续填写',
    onOk: () => emit('update:open', false),
  })
}
</script>

<template>
  <a-drawer :open="open" :width="width" :mask-closable="false" :keyboard="!loading" :closable="!loading" class="zy-form-drawer" @close="requestClose(dirty, loading)">
    <template #title>
      <div class="drawer-title"><strong>{{ title }}</strong><span v-if="description">{{ description }}</span></div>
    </template>
    <div class="drawer-content" @keydown.capture="onEntryKey"><StandardFormKeyboardHint v-if="keyboardEntry" :action="submitText" /><slot /></div>
    <template #footer>
      <div class="drawer-footer">
        <a-button :disabled="loading" @click="requestClose(dirty, loading)">取消</a-button>
        <a-button v-if="showContinue" :disabled="loading" @click="emit('submit', true)">{{ continueText }}</a-button>
        <a-button type="primary" :loading="loading" @click="emit('submit', false)">{{ submitText }}</a-button>
      </div>
    </template>
  </a-drawer>
</template>

<style scoped>
.drawer-title { display:flex; flex-direction:column; gap:4px; padding:2px 0; }
.drawer-title strong { color:#172b4d; font-size:16px; }
.drawer-title span { color:#77869b; font-size:12px; font-weight:400; line-height:1.5; }
.drawer-content { min-width:0; }
.drawer-footer { display:flex; justify-content:flex-end; flex-wrap:wrap; gap:8px; }
</style>
