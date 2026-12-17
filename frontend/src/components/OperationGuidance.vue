<!--
文件用途：渲染工艺要求预览，包括操作提示、质量检查、面料松布条件和整组首件要求。
设计与实现：内容来自锁定版本或当前编辑的预览输入。共用同一展示，文字自动换行。
依赖：styleRequirements.ts。维护责任 JY，Codex 辅助，2026-12-15。
验证见 Docs/功能任务/ZY-ERP-20261215-款式工艺要求.md。
-->
<script setup lang="ts">
import RequirementFiles from './RequirementFiles.vue'
import { controlLabel, fabricLabel, firstPieceTrialLabel, readEntry, sewingInspectionLabel, sewingInspectionTargetLabel, type RequirementEntry } from '../utils/styleRequirements'
defineProps<{entries:RequirementEntry[]; instruction?:string; quality?:string}>()
</script>

<template>
  <section v-if="entries.length || instruction || quality" class="guidance" aria-label="本工序操作提示">
    <h4>本工序操作提示</h4>
    <div v-for="entry in entries.map(readEntry)" :key="entry.key" class="guidance-entry">
      <strong>{{ entry.title }}</strong>
      <template v-if="entry.type==='fabric'">
        <p><b>{{ controlLabel(entry) }}</b>　{{ entry.materials.map(fabricLabel).join('、') }}</p>
        <p v-if="entry.state==='required'">从该卷松布作业全部完成并确认时开始计算静置时间。</p>
      </template>
      <p v-if="entry.type==='first_piece'"><b>{{ firstPieceTrialLabel(entry) }}</b></p>
      <p v-if="entry.type==='sewing_inspection'"><b>{{ sewingInspectionLabel(entry) }}</b> · {{ sewingInspectionTargetLabel(entry) }}</p>
      <p v-if="entry.message">{{ entry.message }}</p>
      <p v-if="entry.quality"><b>质量标准</b>　{{ entry.quality }}</p>
      <p v-if="entry.attention"><b>注意事项</b>　{{ entry.attention }}</p>
      <RequirementFiles :files="entry.attachments" />
    </div>
    <p v-if="instruction"><b>工序补充说明</b>　{{ instruction }}</p>
    <p v-if="quality"><b>工序质量要求</b>　{{ quality }}</p>
  </section>
</template>

<style scoped>
.guidance{padding:12px 14px;background:#f4f7fd;border:1px solid #dce7fb;border-radius:8px;color:#283e60;overflow-wrap:anywhere}
.guidance h4{font-size:14px;margin:0 0 8px}.guidance-entry{padding:8px 0;border-top:1px solid #dce7fb}
.guidance p{margin:4px 0;white-space:pre-wrap}.guidance p b{font-weight:600}
</style>
