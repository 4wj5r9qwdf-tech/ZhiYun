<!--
文件版本：1.0.0
文件用途：在品牌列表显示可点击放大的标志
功能目的：在品牌列表显示可点击放大的标志。
设计思路：按已渲染的记录读取私有图片，图片缺失或不可读取时保持单元格可用。
实现方法：复用公共图片预览，切换或离开当前行时取消请求并释放临时图片地址。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：Ant Design Vue Image、品牌标志读取接口。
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
功能目的：在品牌列表显示可点击放大的标志。
设计思路：按已渲染的记录读取私有图片，图片缺失或不可读取时保持单元格可用。
实现方法：复用公共图片预览，切换或离开当前行时取消请求并释放临时图片地址。
依赖：Ant Design Vue Image、品牌标志读取接口。
-->
<script setup lang="ts">
import { ref, watch } from 'vue'
import api from '../api'

const props = defineProps<{ brandId: string; logoId: string; name: string }>()
const imageUrl = ref('')
const unavailable = ref(false)

watch(() => [props.brandId, props.logoId], async ([brandId], _, onCleanup) => {
  const request = new AbortController()
  imageUrl.value = ''
  unavailable.value = false
  onCleanup(() => {
    request.abort()
    if (imageUrl.value) URL.revokeObjectURL(imageUrl.value)
  })
  try {
    const image = await api.get('/order/brands/' + brandId + '/logo', {
      responseType: 'blob', signal: request.signal,
    }) as unknown as Blob
    if (!request.signal.aborted) imageUrl.value = URL.createObjectURL(image)
  } catch {
    if (!request.signal.aborted) unavailable.value = true
  }
}, { immediate: true })
</script>

<template>
  <a-image v-if="imageUrl" :src="imageUrl" :width="36" :height="36" class="brand-logo-preview" :alt="name + '标志'" />
  <span v-else-if="unavailable" title="标志暂时无法读取">—</span>
  <a-spin v-else size="small" />
</template>

<style scoped>
.brand-logo-preview { object-fit: contain; }
</style>
