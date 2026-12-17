<!--
文件版本：1.0.0
文件用途：拖动列宽时同步展示参考线和实际像素宽度
功能目的：拖动列宽时同步展示参考线和实际像素宽度。
设计思路：用同一个浮层覆盖固定列和滚动区，避免提示被表格滚动容器裁剪。
实现方法：按传入的几何位置绘制，浮层忽略鼠标事件，拖动结束由调用方移除。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/composables/useColumnResizeGuide.ts；Docs/规范/前端规范.md。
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
功能目的：拖动列宽时同步展示参考线和实际像素宽度。
设计思路：用同一个浮层覆盖固定列和滚动区，避免提示被表格滚动容器裁剪。
实现方法：按传入的几何位置绘制，浮层忽略鼠标事件，拖动结束由调用方移除。
依赖与引用：frontend/src/composables/useColumnResizeGuide.ts；Docs/规范/前端规范.md。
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
