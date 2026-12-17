<!--
文件版本：1.0.0
文件用途：公共单据异常恢复提示。
功能目的：显示本机备份摘要、备份时间、恢复结果及冲突原因。
设计思路：仅在进入所属功能后提示，支持暂缓、核对恢复和确认放弃。
实现方法：复用 Ant Design Vue 弹窗与提示组件，业务校验交给接入页面。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/composables/useDocumentBackup.ts。关闭、Esc 和稍后处理统一暂缓当前副本，保留手动恢复入口。
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：JY。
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
文件用途：公共单据异常恢复提示。
文件版本：1.0.0
功能目的：显示本机备份摘要、备份时间、恢复结果及冲突原因。
设计思路：仅在进入所属功能后提示，支持暂缓、核对恢复和确认放弃。
实现方法：复用 Ant Design Vue 弹窗与提示组件，业务校验交给接入页面。
依赖与引用：frontend/src/composables/useDocumentBackup.ts。关闭、Esc 和稍后处理统一暂缓当前副本，保留手动恢复入口。
初始开发及最近修改：Codex，2026-12-15。当前责任人：JY。
测试：2026-12-15，Codex，范围及结果见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。
-->
<script setup lang="ts">
import { ref, watch } from 'vue'
import type { useDocumentBackup } from '../composables/useDocumentBackup'
const props = defineProps<{ backup: ReturnType<typeof useDocumentBackup> }>()
const state = props.backup.dialog
const confirming = ref(false)
watch(() => state.open, () => { confirming.value = false })
</script>
<template>
  <a-modal :open="state.open" :title="confirming ? '放弃这份本机备份？' : '发现未保存的内容'"
    :mask-closable="false" :closable="!state.busy" :keyboard="!state.busy" :width="480" @cancel="backup.defer()">
    <div class="backup-summary">
      <strong>{{ state.title }}</strong>
      <div>{{ state.summary }}</div>
      <small>本机备份于 {{ new Date(state.time).toLocaleString('zh-CN', {hour12: false}) }}</small>
    </div>
    <a-alert v-if="state.error" type="warning" show-icon :message="state.error" />
    <p v-if="confirming">删除后无法恢复本次输入，服务器上已保存的单据不受影响。</p>
    <p v-else>恢复后可以继续填写，核对后请手动保存。</p>
    <template #footer>
      <div class="backup-actions">
        <template v-if="confirming">
          <a-button :disabled="state.busy" @click="confirming=false">取消</a-button>
          <a-button danger type="primary" :loading="state.busy" @click="backup.discard()">确认放弃</a-button>
        </template>
        <template v-else>
          <a-button type="text" danger style="margin-right:auto" :disabled="state.busy" @click="confirming=true">放弃备份</a-button>
          <a-button :disabled="state.busy" @click="backup.defer()">稍后处理</a-button>
          <a-button type="primary" :loading="state.busy" @click="backup.restore()">恢复并继续填写</a-button>
        </template>
      </div>
    </template>
  </a-modal>
</template>
<style scoped>
.backup-summary { margin: 16px 0; display: grid; gap: 6px; padding: 13px 16px; background: #f5f8ff; border-radius: 8px; overflow-wrap: anywhere; }
.backup-summary small { font-size: 12px; color: #60708a; }
.backup-actions { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: 8px; }
p { margin: 12px 0; color: #556681; }
</style>
