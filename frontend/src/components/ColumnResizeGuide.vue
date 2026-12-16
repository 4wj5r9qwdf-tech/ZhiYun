<!--
功能目的：拖动列宽时同步展示参考线和实际像素宽度。
设计思路：用同一个浮层覆盖固定列和滚动区，避免提示被表格滚动容器裁剪。
实现方法：按传入的几何位置绘制，浮层忽略鼠标事件，拖动结束由调用方移除。
依赖与引用：useColumnResizeGuide.ts；Docs/规范/前端规范.md。
-->
<script setup lang="ts">
import type { ColumnResizeGuideState } from '../composables/useColumnResizeGuide'
defineProps<{ guide?: ColumnResizeGuideState }>()
</script>

<template>
  <Teleport to="body">
    <div v-if="guide" class="column-resize-guide" aria-hidden="true"
      :style="{ '--guide-x': `${guide.x}px`, '--guide-top': `${guide.top}px`, '--guide-height': `${guide.height}px`, '--guide-label-left': `${guide.labelLeft}px` }">
      <span class="guide-line" />
      <span class="guide-width">{{ guide.width }} px</span>
    </div>
  </Teleport>
</template>

<style scoped>
.column-resize-guide { position:fixed; inset:0; z-index:1100; pointer-events:none; }
.guide-line { position:absolute; left:var(--guide-x); top:var(--guide-top); height:var(--guide-height); width:1px; background:#1e5eff; }
.guide-width { position:absolute; left:var(--guide-label-left); top:calc(var(--guide-top) + 5px); padding:3px 7px; border-radius:4px; background:#1d4ed8; color:white; font-size:12px; font-variant-numeric:tabular-nums; white-space:nowrap; }
</style>
