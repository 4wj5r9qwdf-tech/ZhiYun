<!--
文件版本：1.0.0
文件用途：为报表提供按需加载、可自适应容器大小的公共图表容器。
功能目的：统一图表加载、空数据、尺寸变化和图表点击反馈。
设计思路：调用方提供图表配置与可访问说明；组件不读取或推断业务数据。
实现方法：按需注册 ECharts 图形，使用 SVG 渲染并在容器变化时更新尺寸，卸载时释放实例。
关键约束：调用方提供完整、经权限控制的数据及文字或表格替代；图形交互不能替代权限校验。
依赖与引用：frontend/src/views/SystemTemplateReports.vue；frontend/package.json；Docs/规范/前端规范.md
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
文件用途：为报表提供按需加载、可自适应容器大小的公共图表容器。
文件版本：1.0.0
功能目的：统一图表加载、空数据、尺寸变化和图表点击反馈。
设计思路：调用方提供图表配置与可访问说明；组件不读取或推断业务数据。
实现方法：按需注册 ECharts 图形，使用 SVG 渲染并在容器变化时更新尺寸，卸载时释放实例。
关键约束：调用方提供完整、经权限控制的数据及文字或表格替代；图形交互不能替代权限校验。
依赖与引用：frontend/src/views/SystemTemplateReports.vue；frontend/package.json；Docs/规范/前端规范.md
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板报表示例
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建、SVG 渲染与组件交互检查通过；浏览器目视待验收
-->
<script setup lang="ts">
import { nextTick, onActivated, onBeforeUnmount, onDeactivated, onMounted, ref, shallowRef, watch } from 'vue'
import * as echarts from 'echarts/core'
import type { EChartsCoreOption, EChartsType } from 'echarts/core'
import { BarChart, FunnelChart, GraphChart, HeatmapChart, LineChart, PieChart, RadarChart, ScatterChart } from 'echarts/charts'
import { GridComponent, LegendComponent, RadarComponent, TooltipComponent, VisualMapComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import StandardEmptyState from './StandardEmptyState.vue'

echarts.use([BarChart, FunnelChart, GraphChart, HeatmapChart, LineChart, PieChart, RadarChart, ScatterChart, GridComponent, LegendComponent, RadarComponent, TooltipComponent, VisualMapComponent, SVGRenderer])
const props=withDefaults(defineProps<{ option: EChartsCoreOption; label: string; height?: string; empty?: boolean; loading?: boolean }>(), {height:'340px',empty:false,loading:false})
const emit=defineEmits<{ select: [value: { name:string; seriesName:string; dataIndex:number }] }>()
const root=ref<HTMLElement>()
const canvas=ref<HTMLElement>()
const chart=shallowRef<EChartsType>()
let observer:ResizeObserver | undefined

// 隐藏或尚未具备尺寸时不初始化；打开弹窗和容器变大后由观察器补画。
async function renderChart() {
  await nextTick()
  if(props.empty || props.loading || !canvas.value || !canvas.value.clientWidth || !canvas.value.clientHeight) return
  if(!chart.value) {
    chart.value=echarts.init(canvas.value,undefined,{renderer:'svg'})
    chart.value.on('click',(event:any)=>emit('select',{name:String(event.name || ''),seriesName:String(event.seriesName || ''),dataIndex:Number(event.dataIndex ?? -1)}))
  }
  chart.value.setOption(props.option,{notMerge:true,lazyUpdate:false})
  chart.value.resize()
}
function disposeChart() { chart.value?.dispose(); chart.value=undefined }
watch(()=>props.option,()=>{void renderChart()},{deep:true})
watch(()=>[props.empty,props.loading],()=>{disposeChart();void renderChart()})
onMounted(()=>{if(root.value && typeof ResizeObserver!=='undefined'){observer=new ResizeObserver(()=>{void renderChart()});observer.observe(root.value)}void renderChart()})
onActivated(()=>{void renderChart()})
onDeactivated(disposeChart)
onBeforeUnmount(()=>{observer?.disconnect();disposeChart()})
</script>

<template>
  <div ref="root" class="standard-chart" :style="{height}">
    <div v-if="loading" class="chart-message"><a-spin tip="图表加载中" /></div>
    <StandardEmptyState v-else-if="empty" title="暂无可展示的数据" description="可以调整筛选条件后重新查询。" />
    <div v-else ref="canvas" class="chart-canvas" role="img" :aria-label="label" />
  </div>
</template>

<style scoped>
.standard-chart { width:100%; min-width:0; min-height:180px; }.chart-canvas { width:100%; height:100%; }.chart-message { display:grid; place-items:center; height:100%; }.standard-chart :deep(.empty-state) { height:100%; }
</style>
