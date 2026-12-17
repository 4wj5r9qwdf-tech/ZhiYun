<!--
文件版本：1.0.0
文件用途：在已接入回车连续录入的表单内展示快捷操作与帮助入口。
功能目的：让用户在填写时直接发现如何跳转和保存。
设计思路：保留简短常显提示，并提供可聚焦的完整说明入口。
实现方法：显示回车和 Ctrl+Enter 的用途，点击或键盘激活弹出说明。
关键约束：仅放在已接入对应键盘处理和原有保存校验的表单中。
依赖与引用：frontend/src/components/StandardKeyboardGuide.vue；frontend/src/utils/formKeyboard.ts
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
文件用途：在已接入回车连续录入的表单内展示快捷操作与帮助入口。
文件版本：1.0.0
功能目的：让用户在填写时直接发现如何跳转和保存。
设计思路：保留简短常显提示，并提供可聚焦的完整说明入口。
实现方法：显示回车和 Ctrl+Enter 的用途，点击或键盘激活弹出说明。
关键约束：仅放在已接入对应键盘处理和原有保存校验的表单中。
依赖与引用：frontend/src/components/StandardKeyboardGuide.vue；frontend/src/utils/formKeyboard.ts
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-新增表单键盘录入
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建及键盘事件检查通过；浏览器实测待完成
-->
<script setup lang="ts">
import StandardKeyboardGuide from './StandardKeyboardGuide.vue'
withDefaults(defineProps<{ action?: string }>(), { action:'保存' })
</script>

<template>
  <div class="form-keyboard-hint"><span>回车下一项 · Ctrl + Enter {{ action }}</span><a-popover title="键盘操作" trigger="click" placement="bottomLeft"><template #content><StandardKeyboardGuide /></template><button type="button">查看说明</button></a-popover></div>
</template>

<style scoped>
.form-keyboard-hint { display:flex; align-items:center; justify-content:space-between; flex-wrap:wrap; gap:6px 12px; margin-bottom:12px; padding:8px 11px; border:1px solid #e2ebf8; border-radius:7px; background:#f7faff; color:#5d7593; font-size:12px; }.form-keyboard-hint button { border:0; padding:0; background:transparent; color:#326cc1; cursor:pointer; }.form-keyboard-hint button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
</style>
