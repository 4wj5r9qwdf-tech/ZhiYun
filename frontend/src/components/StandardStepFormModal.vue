<!--
文件版本：1.0.0
文件用途：提供分步填写表单的公共弹窗容器。
功能目的：让有明确先后关系的表单逐步填写、返回修改并确认提交。
设计思路：步骤进度由调用方控制，容器不推断字段有效性或业务流程。
实现方法：显示步骤和当前插槽，派发上一步、下一步及提交事件；关闭时保护未保存内容。
关键约束：进入下一步和提交之前必须由调用方校验；保存期间禁止关闭及重复提交。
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
文件用途：提供分步填写表单的公共弹窗容器。
文件版本：1.0.0
功能目的：让有明确先后关系的表单逐步填写、返回修改并确认提交。
设计思路：步骤进度由调用方控制，容器不推断字段有效性或业务流程。
实现方法：显示步骤和当前插槽，派发上一步、下一步及提交事件；关闭时保护未保存内容。
关键约束：进入下一步和提交之前必须由调用方校验；保存期间禁止关闭及重复提交。
依赖与引用：Docs/规范/前端规范.md；frontend/src/utils/formKeyboard.ts；frontend/src/components/StandardFormKeyboardHint.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-新增表单键盘录入；按需启用分步录入与说明
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
import { computed } from 'vue'
import Modal from 'ant-design-vue/es/modal'
import StandardFormKeyboardHint from './StandardFormKeyboardHint.vue'
import { handleFormEntryKey } from '../utils/formKeyboard'

const props = withDefaults(defineProps<{
  open: boolean
  title: string
  steps: { title: string; description?: string }[]
  current: number
  dirty?: boolean
  loading?: boolean
  submitText?: string
  keyboardEntry?: boolean
}>(), { dirty: false, loading: false, submitText: '确认保存', keyboardEntry: false })
const emit = defineEmits<{ 'update:open': [value: boolean]; previous: []; next: []; submit: [] }>()
const lastStep = computed(() => props.current >= props.steps.length - 1)
// 回车到末项只请求下一步或提交；调用方仍负责当前步骤的业务校验。
function onEntryKey(event:KeyboardEvent) { handleFormEntryKey(event,()=>{if(lastStep.value)emit('submit');else emit('next')},props.keyboardEntry && !props.loading) }

// 未保存的分步表单关闭前确认；流程验证由调用页面在 next 和 submit 事件中执行。
function requestClose() {
  if (props.loading) return
  if (!props.dirty) { emit('update:open', false); return }
  Modal.confirm({
    title: '放弃未保存的内容？', content: '关闭后，本次填写的内容将不会保留。',
    okText: '放弃内容', cancelText: '继续填写',
    onOk: () => emit('update:open', false),
  })
}
</script>

<template>
  <a-modal :open="open" :title="title" :width="760" :footer="null" :mask-closable="false" :keyboard="!loading" :closable="!loading" @cancel="requestClose">
    <div class="step-form">
      <ol class="step-track" aria-label="填写进度">
        <li v-for="(step, index) in steps" :key="index" :class="{ active: index === current, done: index < current }" :aria-current="index === current ? 'step' : undefined">
          <span class="step-number">{{ index < current ? '✓' : index + 1 }}</span>
          <span class="step-copy"><strong>{{ step.title }}</strong><small v-if="step.description">{{ step.description }}</small></span>
        </li>
      </ol>
      <div class="step-body" @keydown.capture="onEntryKey"><StandardFormKeyboardHint v-if="keyboardEntry" :action="lastStep ? '保存' : '下一步'" /><slot :current="current" /></div>
      <div class="step-footer">
        <span class="step-hint">第 {{ current + 1 }} / {{ steps.length }} 步</span>
        <a-button :disabled="loading" @click="requestClose">取消</a-button>
        <a-button v-if="current > 0" :disabled="loading" @click="emit('previous')">上一步</a-button>
        <a-button v-if="!lastStep" type="primary" :disabled="loading" @click="emit('next')">下一步</a-button>
        <a-button v-else type="primary" :loading="loading" @click="emit('submit')">{{ submitText }}</a-button>
      </div>
    </div>
  </a-modal>
</template>

<style scoped>
.step-form { display:flex; flex-direction:column; min-height:0; }
.step-track { display:flex; gap:8px; margin:4px 0 20px; padding:0; list-style:none; }
.step-track li { display:flex; align-items:center; gap:9px; flex:1; min-width:0; padding:10px; border:1px solid #eef1f6; border-radius:9px; background:#f8fafc; }
.step-track li.active { border-color:#c7d9ff; background:#eef4ff; }
.step-number { display:grid; place-items:center; width:28px; height:28px; flex:none; border-radius:50%; background:#e7ecf3; color:#6c7b90; font-weight:600; }
.active .step-number,.done .step-number { color:#fff; background:#1e5eff; }
.step-copy { display:flex; min-width:0; flex-direction:column; gap:2px; }
.step-copy strong { color:#344660; font-size:13px; }
.step-copy small { color:#8794a7; font-size:11px; }
.step-body { min-height:180px; max-height:min(52vh, 520px); overflow:auto; padding:2px 4px; }
.step-footer { display:flex; align-items:center; justify-content:flex-end; gap:8px; padding-top:16px; border-top:1px solid #edf0f5; }
.step-hint { margin-right:auto; color:#8492a6; font-size:12px; }
@media(max-width:600px) { .step-track { gap:4px; } .step-track li { padding:8px 5px; } .step-copy small { display:none; } .step-number { width:24px; height:24px; } }
</style>
