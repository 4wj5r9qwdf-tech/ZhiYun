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
