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
