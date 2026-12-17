<!--
文件版本：1.0.0
文件用途：提供列表页展开式筛选和已应用条件展示。
功能目的：让常用条件保持可见，较多条件按需展开，并能逐项移除已应用条件。
设计思路：条件输入和查询语义由业务页面控制；组件只呈现插槽及调用方提供的已应用条件。
实现方法：通过事件请求查询、重置、展开和移除条件，避免把尚未查询的输入误认为结果范围。
关键约束：服务端分页时，业务须把筛选条件传给接口及合计；组件不自行过滤数据。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue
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
文件用途：提供列表页展开式筛选和已应用条件展示。
文件版本：1.0.0
功能目的：让常用条件保持可见，较多条件按需展开，并能逐项移除已应用条件。
设计思路：条件输入和查询语义由业务页面控制；组件只呈现插槽及调用方提供的已应用条件。
实现方法：通过事件请求查询、重置、展开和移除条件，避免把尚未查询的输入误认为结果范围。
关键约束：服务端分页时，业务须把筛选条件传给接口及合计；组件不自行过滤数据。
依赖与引用：Docs/规范/前端规范.md；frontend/src/views/SystemTemplateShowcase.vue
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板样式扩展
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与组件交互检查通过，浏览器目视待验收；测试范围见功能任务记录
-->
<script setup lang="ts">
import { DownOutlined, UpOutlined, CloseOutlined } from '@ant-design/icons-vue'

withDefaults(defineProps<{
  expanded?: boolean
  filters?: { key: string; label: string; value: string }[]
  loading?: boolean
}>(), { expanded: false, filters: () => [], loading: false })
const emit = defineEmits<{ 'update:expanded': [value: boolean]; search: []; reset: []; remove: [key: string] }>()
</script>

<template>
  <div class="filter-panel">
    <div class="filter-main"><div class="filter-fields"><slot /></div>
      <div class="filter-actions">
        <a-button type="primary" :loading="loading" @click="emit('search')">查询</a-button>
        <a-button :disabled="loading" @click="emit('reset')">重置</a-button>
        <a-button v-if="$slots.advanced" type="link" :aria-expanded="expanded" @click="emit('update:expanded', !expanded)">
          {{ expanded ? '收起筛选' : '更多筛选' }} <UpOutlined v-if="expanded" /><DownOutlined v-else />
        </a-button>
      </div>
    </div>
    <div v-if="expanded && $slots.advanced" class="filter-advanced"><slot name="advanced" /></div>
    <div v-if="filters.length" class="filter-applied" aria-label="已应用筛选条件">
      <span>已筛选</span>
      <button v-for="filter in filters" :key="filter.key" type="button" :aria-label="`移除${filter.label}筛选：${filter.value}`" @click="emit('remove', filter.key)">
        {{ filter.label }}：{{ filter.value }} <CloseOutlined aria-hidden="true" />
      </button>
    </div>
  </div>
</template>

<style scoped>
.filter-panel { padding:16px; border:1px solid #e8edf5; border-radius:10px; background:#fff; }
.filter-main { display:flex; align-items:flex-start; justify-content:space-between; gap:12px; flex-wrap:wrap; }
.filter-fields,.filter-advanced { display:flex; align-items:center; flex:1; gap:10px 16px; flex-wrap:wrap; min-width:0; }
.filter-actions { display:flex; align-items:center; gap:8px; flex-wrap:wrap; }
.filter-advanced { margin-top:14px; padding-top:14px; border-top:1px dashed #e6ebf3; }
.filter-applied { display:flex; align-items:center; gap:8px; flex-wrap:wrap; margin-top:14px; color:#8492a6; font-size:12px; }
.filter-applied button { display:inline-flex; align-items:center; gap:4px; border:1px solid #d9e6ff; border-radius:5px; padding:3px 8px; background:#f4f8ff; color:#315fa9; cursor:pointer; }
.filter-applied button:hover,.filter-applied button:focus-visible { border-color:#1e5eff; }
</style>
