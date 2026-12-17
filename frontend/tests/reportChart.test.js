/*
 * 文件版本：1.0.0
 * 文件用途：检查功能模板各类图形能否使用真实图表库生成 SVG。
 * 功能目的：及时发现图形类型、配置或按需注册缺失导致的空白和报错。
 * 设计思路：在无浏览器环境对每种图表执行真实渲染，并校验图表与筛选明细的数量口径。
 * 实现方法：用 Node 测试器调用 ECharts 服务端 SVG 渲染器，不连接业务数据库。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/reportChartOptions.ts；frontend/src/utils/reportSample.ts
 * 初始开发人员：JY
 * 初始开发时间：2026-12-09
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：检查功能模板各类图形能否使用真实图表库生成 SVG。
 * 文件版本：1.0.0
 * 功能目的：及时发现图形类型、配置或按需注册缺失导致的空白和报错。
 * 设计思路：在无浏览器环境对每种图表执行真实渲染，并校验图表与筛选明细的数量口径。
 * 实现方法：用 Node 测试器调用 ECharts 服务端 SVG 渲染器，不连接业务数据库。
 * 依赖与引用：frontend/src/utils/reportChartOptions.ts；frontend/src/utils/reportSample.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板报表示例
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建、SVG 渲染与组件交互检查通过；浏览器目视待验收
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import * as echarts from 'echarts/core'
import { BarChart, FunnelChart, GraphChart, HeatmapChart, LineChart, PieChart, RadarChart, ScatterChart } from 'echarts/charts'
import { GridComponent, LegendComponent, RadarComponent, TooltipComponent, VisualMapComponent } from 'echarts/components'
import { SVGRenderer } from 'echarts/renderers'
import { buildReportChart, reportChartTypes } from '../src/utils/reportChartOptions.ts'
import { createReportSample } from '../src/utils/reportSample.ts'

echarts.use([BarChart,FunnelChart,GraphChart,HeatmapChart,LineChart,PieChart,RadarChart,ScatterChart,GridComponent,LegendComponent,RadarComponent,TooltipComponent,VisualMapComponent,SVGRenderer])

test('九种示例图形均可用真实 ECharts 渲染为 SVG',()=>{
  for(const {value,label} of reportChartTypes){
    const chart=echarts.init(null,undefined,{renderer:'svg',ssr:true,width:900,height:360})
    try {
      chart.setOption(buildReportChart(value,createReportSample(),'workshop'))
      const svg=chart.renderToSVGString()
      assert.match(svg,/<svg/ ,`${label}缺少 SVG`)
      assert.match(svg,/<(path|circle|rect|polygon|text)/,`${label}缺少图形内容`)
      assert.ok(svg.length>600,`${label}渲染结果过短`)
    } finally {chart.dispose()}
  }
})

test('柱状、堆叠与环形图按筛选范围计算同一报工数量',()=>{
  const rows=createReportSample().filter(row=>row.workshop==='一车间')
  const total=rows.reduce((sum,row)=>sum+row.reported,0)
  const bar=buildReportChart('bar',rows,'workshop')
  const stack=buildReportChart('stack',rows,'workshop')
  const pie=buildReportChart('pie',rows,'workshop')
  assert.equal(bar.series[0].data[0],total)
  assert.equal(stack.series[0].data[0]+stack.series[1].data[0],total)
  assert.equal(pie.series[0].data[0].value,total)
})
