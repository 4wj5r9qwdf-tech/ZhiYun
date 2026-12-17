<!--
文件版本：1.0.0
文件用途：渲染工艺要求预览，包括操作提示、质量检查、面料松布条件和整组首件要求。
功能目的：渲染工艺要求预览，包括操作提示、质量检查、面料松布条件和整组首件要求
设计思路：内容来自锁定版本或当前编辑的预览输入。共用同一展示，文字自动换行。
实现方法：内容来自锁定版本或当前编辑的预览输入。共用同一展示，文字自动换行。
关键约束：仅处理组件收到的参数及事件，业务保存和权限校验由调用方与服务端共同负责。
依赖与引用：frontend/src/utils/styleRequirements.ts。维护责任 JY，Codex 辅助，2026-12-15。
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
文件用途：渲染工艺要求预览，包括操作提示、质量检查、面料松布条件和整组首件要求。
设计与实现：内容来自锁定版本或当前编辑的预览输入。共用同一展示，文字自动换行。
依赖：frontend/src/utils/styleRequirements.ts。维护责任 JY，Codex 辅助，2026-12-15。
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
