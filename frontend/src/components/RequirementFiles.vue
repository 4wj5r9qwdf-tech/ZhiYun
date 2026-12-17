<!--
文件版本：1.0.0
文件用途：工艺要求附件安全查看与移除入口。
功能目的：工艺要求附件安全查看与移除入口
设计思路：按款式及文件标识通过会话代理读取，临时地址只用于当前预览或下载，关闭时回收。
实现方法：按款式及文件标识通过会话代理读取，临时地址只用于当前预览或下载，关闭时回收。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：StyleRequirementController、api。维护责任 JY，Codex 辅助，2026-12-15。验证见款式工艺要求任务。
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
文件用途：工艺要求附件安全查看与移除入口。
设计与实现：按款式及文件标识通过会话代理读取，临时地址只用于当前预览或下载，关闭时回收。
依赖：StyleRequirementController、api。维护责任 JY，Codex 辅助，2026-12-15。验证见款式工艺要求任务。
-->
<script setup lang="ts">
import { onBeforeUnmount,ref } from 'vue'
import { message } from 'ant-design-vue'
import api from '../api'
import type { Attachment } from '../utils/styleRequirements'
defineProps<{files:Attachment[];editable?:boolean}>()
defineEmits<{ remove:[id:string] }>()
const url=ref('')
const name=ref('')
let ticket=0
function close() {
  ticket++
  if (url.value) URL.revokeObjectURL(url.value)
  url.value=''
}
onBeforeUnmount(close)
async function view(file:Attachment) {
  close()
  const current=ticket
  try {
    const blob=await api.get('/rd/style-requirements/styles/'+file.styleId+'/attachments/'+file.ossId,{responseType:'blob'}) as unknown as Blob
    if (current!==ticket) return
    if (!['image/jpeg','image/png','application/pdf'].includes(blob.type)) throw new Error()
    const href=URL.createObjectURL(blob)
    if (blob.type==='application/pdf') {
      const link=document.createElement('a')
      link.href=href
      link.download=file.fileName
      link.click()
      setTimeout(()=>URL.revokeObjectURL(href),1000)
    } else { url.value=href; name.value=file.fileName }
  } catch { message.error('无法读取附件，请核对权限或重试') }
}
</script>
<template>
  <a-space v-if="files?.length" wrap>
    <a-tag v-for="file in files" :key="file.ossId" :closable="editable" @close.prevent="$emit('remove',file.ossId)">
      <button type="button" @click="view(file)">{{ file.fileName }}</button>
    </a-tag>
  </a-space>
  <a-modal v-if="url" open centered :title="name" :footer="null" @cancel="close">
    <img :src="url" :alt="name" style="max-width:100%;max-height:65vh;display:block;margin:auto" />
  </a-modal>
</template>
<style scoped>
button{background:none;border:0;color:#245ec1;white-space:normal;overflow-wrap:anywhere;cursor:pointer}
</style>
