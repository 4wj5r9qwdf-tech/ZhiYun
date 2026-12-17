<!--
文件版本：1.0.0
文件用途：在列设置中提供可用键盘操作的列宽调整按钮。
功能目的：让不能拖动表头的用户也能缩小或增大列宽。
设计思路：组件只发出调整方向，宽度下限、用户偏好和自适应由表格管理。
实现方法：显示当前偏好宽度，使用具有明确名称的原生按钮按固定步长调整。
关键约束：显示的是期望宽度；视口不足时实际显示宽度可能临时缩小。
依赖与引用：frontend/src/components/FoundationTable.vue；frontend/src/views/SystemTemplate.vue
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
文件用途：在列设置中提供可用键盘操作的列宽调整按钮。
文件版本：1.0.0
功能目的：让不能拖动表头的用户也能缩小或增大列宽。
设计思路：组件只发出调整方向，宽度下限、用户偏好和自适应由表格管理。
实现方法：显示当前偏好宽度，使用具有明确名称的原生按钮按固定步长调整。
关键约束：显示的是期望宽度；视口不足时实际显示宽度可能临时缩小。
依赖与引用：frontend/src/components/FoundationTable.vue；frontend/src/views/SystemTemplate.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板键盘交互
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建和键盘事件检查通过；浏览器实测待完成
-->
<script setup lang="ts">
withDefaults(defineProps<{ label: string; width: number; disabled?: boolean }>(), { disabled: false })
const emit=defineEmits<{ adjust: [delta:number] }>()
</script>

<template>
  <span class="width-control" role="group" :aria-label="`${label}列宽`">
    <button type="button" :aria-label="`缩小${label}列宽`" :title="`缩小${label}列宽`" :disabled="disabled" @click="emit('adjust',-10)">−</button>
    <span class="width-value" aria-live="polite" :aria-label="`期望宽度 ${Math.round(width)} 像素`">{{ Math.round(width) }}</span>
    <button type="button" :aria-label="`增大${label}列宽`" :title="`增大${label}列宽`" :disabled="disabled" @click="emit('adjust',10)">+</button>
  </span>
</template>

<style scoped>
.width-control { display:inline-flex; align-items:center; gap:2px; flex:none; color:#65758b; font-size:11px; font-variant-numeric:tabular-nums; }
.width-control button { display:grid; place-items:center; width:22px; height:24px; padding:0; border:1px solid #e0e7f0; border-radius:4px; background:#fff; color:#52657d; cursor:pointer; font-size:15px; line-height:1; }
.width-control button:hover:not(:disabled) { color:#1e5eff; border-color:#8fb1ef; }.width-control button:disabled { color:#c6ced8; background:#f7f8fa; cursor:not-allowed; }
.width-control button:focus-visible { outline:2px solid #80a4ff; outline-offset:1px; }.width-value { min-width:29px; text-align:center; }
</style>
