/*
 * 文件版本：1.0.0
 * 文件用途：为功能模板报表示例生成图表配置。
 * 功能目的：用同一筛选结果展示适合比较、趋势、构成和流程说明的多种图形。
 * 设计思路：图表只读取示例数据；流程图是静态示意，不推断实际生产流转。
 * 实现方法：复用多维汇总结果生成 ECharts 配置，统一数量单位和颜色。
 * 关键约束：图表不替代表格或业务口径；服务端分页业务应使用后端完整汇总结果。
 * 依赖与引用：frontend/src/utils/reportSample.ts；frontend/src/components/StandardChart.vue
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
 * 文件用途：为功能模板报表示例生成图表配置。
 * 文件版本：1.0.0
 * 功能目的：用同一筛选结果展示适合比较、趋势、构成和流程说明的多种图形。
 * 设计思路：图表只读取示例数据；流程图是静态示意，不推断实际生产流转。
 * 实现方法：复用多维汇总结果生成 ECharts 配置，统一数量单位和颜色。
 * 关键约束：图表不替代表格或业务口径；服务端分页业务应使用后端完整汇总结果。
 * 依赖与引用：frontend/src/utils/reportSample.ts；frontend/src/components/StandardChart.vue
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板报表示例
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建、SVG 渲染与组件交互检查通过；浏览器目视待验收
 */
import type { EChartsCoreOption } from 'echarts/core'
import { aggregateReport, type ReportDetail, type ReportDimension } from './reportSample.ts'

export type ReportChartKind = 'bar' | 'line' | 'stack' | 'pie' | 'funnel' | 'heatmap' | 'scatter' | 'radar' | 'flow'
export const reportChartTypes: { value: ReportChartKind; label: string; description: string }[] = [
  {value:'bar',label:'柱状图',description:'比较不同分组的报工数量，可点击分组查看明细。'},
  {value:'line',label:'折线图',description:'按日期观察报工和合格数量的变化。'},
  {value:'stack',label:'堆叠柱状图',description:'对比分组中的合格与不合格数量。'},
  {value:'pie',label:'环形图',description:'查看各分组在报工数量中的占比，可点击查看明细。'},
  {value:'funnel',label:'漏斗图',description:'按示例数据比较计划、报工和合格数量。'},
  {value:'heatmap',label:'热力图',description:'按日期和车间查看报工数量的分布。'},
  {value:'scatter',label:'散点图',description:'观察每条示例记录的计划数量与报工数量。'},
  {value:'radar',label:'雷达图',description:'按工序比较计划与报工数量，适合少量维度。'},
  {value:'flow',label:'流程图',description:'仅展示示例节点的连接关系，不表示实际生产流转。'},
]
const colors=['#3974ed','#32b79d','#f5ae45','#9176db','#e98478','#5aa9d6','#75b659']
const axis={axisLine:{lineStyle:{color:'#dce4ef'}},axisTick:{show:false},axisLabel:{color:'#72839a'}}

/** 所有数量图从同一筛选结果生成；只有流程图使用独立的静态示意节点。 */
export function buildReportChart(kind: ReportChartKind, rows: ReportDetail[], dimension: ReportDimension): EChartsCoreOption {
  const groups=aggregateReport(rows,[dimension])
  const categories=groups.map(group=>group.labels[dimension])
  const common={color:colors,tooltip:{trigger:'axis' as const,axisPointer:{type:'shadow' as const}},grid:{left:54,right:24,top:44,bottom:54,outerBoundsMode:'same' as const,outerBoundsContain:'axisLabel' as const},
    xAxis:{type:'category' as const,data:categories,...axis,axisLabel:{...axis.axisLabel,interval:0,rotate:categories.length>6 ? 25 : 0}},yAxis:{type:'value' as const,name:'件',...axis,splitLine:{lineStyle:{color:'#eef2f7'}}}}
  if(kind==='bar') return {...common,series:[{name:'报工数量',type:'bar',data:groups.map(group=>group.reported),barMaxWidth:42,itemStyle:{borderRadius:[5,5,0,0]}}]}
  if(kind==='stack') return {...common,legend:{top:0,textStyle:{color:'#65758b'}},series:[{name:'合格',type:'bar',stack:'数量',data:groups.map(group=>group.qualified),barMaxWidth:42},{name:'不合格',type:'bar',stack:'数量',data:groups.map(group=>group.unqualified),barMaxWidth:42}]}
  if(kind==='line') {
    const days=aggregateReport(rows,['date'])
    return {...common,tooltip:{trigger:'axis'},legend:{top:0,textStyle:{color:'#65758b'}},xAxis:{...common.xAxis,data:days.map(group=>group.labels.date)},
      series:[{name:'报工数量',type:'line',smooth:true,data:days.map(group=>group.reported),areaStyle:{opacity:.08}},{name:'合格数量',type:'line',smooth:true,data:days.map(group=>group.qualified)}]}
  }
  if(kind==='pie') return {color:colors,tooltip:{trigger:'item'},legend:{bottom:0,type:'scroll'},series:[{name:'报工数量',type:'pie',radius:['42%','68%'],center:['50%','46%'],data:groups.map(group=>({name:group.labels[dimension],value:group.reported})),label:{formatter:'{b}: {d}%',color:'#56677e'},itemStyle:{borderColor:'#fff',borderWidth:3}}]}
  if(kind==='funnel') {
    const total=aggregateReport(rows,[])[0]
    return {color:colors,tooltip:{trigger:'item'},series:[{name:'数量',type:'funnel',left:'18%',right:'18%',top:28,bottom:22,sort:'descending',gap:4,label:{show:true,position:'inside',formatter:'{b}  {c} 件'},data:[{name:'计划数量',value:total?.planned || 0},{name:'报工数量',value:total?.reported || 0},{name:'合格数量',value:total?.qualified || 0}]}]}
  }
  if(kind==='heatmap') {
    const days=[...new Set(rows.map(row=>row.date))].sort(), workshops=[...new Set(rows.map(row=>row.workshop))].sort()
    const grouped=aggregateReport(rows,['date','workshop'])
    const values=days.flatMap((day,x)=>workshops.map((workshop,y)=>[x,y,grouped.find(group=>group.labels.date===day && group.labels.workshop===workshop)?.reported || 0]))
    return {tooltip:{position:'top'},grid:{left:64,right:24,top:24,bottom:70},xAxis:{type:'category',data:days,...axis,axisLabel:{...axis.axisLabel,rotate:days.length>6?25:0}},yAxis:{type:'category',data:workshops,...axis},visualMap:{min:0,max:Math.max(1,...values.map(value=>value[2] || 0)),calculable:true,orient:'horizontal',left:'center',bottom:0,inRange:{color:['#edf5ff','#7ca9f5','#2861c9']}},series:[{name:'报工数量',type:'heatmap',data:values,label:{show:true,color:'#29415f'},itemStyle:{borderWidth:2,borderColor:'#fff'}}]}
  }
  if(kind==='scatter') return {color:colors,tooltip:{trigger:'item'},grid:{left:60,right:30,top:28,bottom:48,outerBoundsMode:'same',outerBoundsContain:'axisLabel'},xAxis:{type:'value',name:'计划（件）',...axis,splitLine:{lineStyle:{color:'#eef2f7'}}},yAxis:{type:'value',name:'报工（件）',...axis,splitLine:{lineStyle:{color:'#eef2f7'}}},series:[{name:'示例记录',type:'scatter',symbolSize:10,data:rows.map(row=>({name:row.orderNo,value:[row.planned,row.reported]})),itemStyle:{opacity:.72}}]}
  if(kind==='radar') {
    const stages=aggregateReport(rows,['process'])
    return {color:colors,tooltip:{trigger:'item'},legend:{bottom:0},radar:{radius:'63%',indicator:stages.map(group=>({name:group.labels.process,max:Math.max(1,Math.ceil(group.planned*1.2))})),axisName:{color:'#65758b'},splitArea:{areaStyle:{color:['#fff','#f7faff']}}},series:[{type:'radar',data:[{name:'计划数量',value:stages.map(group=>group.planned)},{name:'报工数量',value:stages.map(group=>group.reported)}]}]}
  }
  return {tooltip:{show:false},series:[{type:'graph',layout:'none',roam:true,symbol:'roundRect',symbolSize:[100,40],label:{show:true,color:'#24456e'},itemStyle:{color:'#eaf2ff',borderColor:'#a9c7fa',borderWidth:1},lineStyle:{color:'#80a6e5',width:2,opacity:1},edgeSymbol:['none','arrow'],edgeSymbolSize:8,
    data:['接单','算料','投产','缝制','后整','入库'].map((name,index)=>({name,x:index*145,y:100})),links:['接单','算料','投产','缝制','后整'].map((name,index)=>({source:name,target:['算料','投产','缝制','后整','入库'][index]}))}]}
}
