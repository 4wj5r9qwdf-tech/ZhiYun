<!--
文件版本：1.0.0
文件用途：在功能模板中展示多维明细、汇总和图形报表。
功能目的：帮助业务人员体验筛选、组合维度、图表比较和从图形查看明细。
设计思路：明细、汇总和图表共享同一筛选结果；不同图形明确展示适用的指标和单位。
实现方法：使用固定虚构记录、公共筛选面板和图表容器，按需组合维度并实时计算示例汇总。
关键约束：示例不访问业务接口；真实报表须由服务端执行数据权限、全量筛选和汇总。
依赖与引用：frontend/src/components/StandardChart.vue；frontend/src/components/StandardFilterPanel.vue；frontend/src/utils/reportSample.ts；frontend/src/utils/reportChartOptions.ts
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
文件用途：在功能模板中展示多维明细、汇总和图形报表。
文件版本：1.0.0
功能目的：帮助业务人员体验筛选、组合维度、图表比较和从图形查看明细。
设计思路：明细、汇总和图表共享同一筛选结果；不同图形明确展示适用的指标和单位。
实现方法：使用固定虚构记录、公共筛选面板和图表容器，按需组合维度并实时计算示例汇总。
关键约束：示例不访问业务接口；真实报表须由服务端执行数据权限、全量筛选和汇总。
依赖与引用：frontend/src/components/StandardChart.vue；frontend/src/components/StandardFilterPanel.vue；frontend/src/utils/reportSample.ts；frontend/src/utils/reportChartOptions.ts
初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-功能模板键盘交互；增加图形分组下钻的键盘入口
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建、SVG 渲染与组件交互检查通过；浏览器目视待验收
-->
<script setup lang="ts">
import { computed, nextTick, reactive, ref, useId, watch } from 'vue'
import { BarChartOutlined, CloseOutlined, InfoCircleOutlined, SearchOutlined } from '@ant-design/icons-vue'
import StandardChart from '../components/StandardChart.vue'
import StandardFilterPanel from '../components/StandardFilterPanel.vue'
import StandardReportMetrics from '../components/StandardReportMetrics.vue'
import StandardEmptyState from '../components/StandardEmptyState.vue'
import { aggregateReport, createReportSample, emptyReportFilters, filterReportDetails, reportDimensions, type ReportDimension, type ReportFilters } from '../utils/reportSample'
import { buildReportChart, reportChartTypes, type ReportChartKind } from '../utils/reportChartOptions'
import { isComposingKey } from '../utils/keyboard'

defineProps<{open:boolean}>()
const emit=defineEmits<{ 'update:open':[value:boolean] }>()
const records=createReportSample()
const draft=reactive<ReportFilters>(emptyReportFilters())
const applied=ref<ReportFilters>(emptyReportFilters())
const expanded=ref(false)
const activeTab=ref('detail')
const dimensions=ref<ReportDimension[]>(['workshop','process'])
const chartDimension=ref<ReportDimension>('workshop')
const chartKind=ref<ReportChartKind>('bar')
const drill=ref<{key:ReportDimension;value:string} | null>(null)
const selectedChartGroup=ref('')
const detailHeading=ref<HTMLElement>()
const chartGroupId=useId()
const reportPresets=[
  {key:'details',title:'报工明细',description:'逐条查看单号、款式与数量'},
  {key:'workshop',title:'车间工序汇总',description:'对比不同车间和工序'},
  {key:'customer',title:'客户款式汇总',description:'按客户与款式组合查看'},
  {key:'trend',title:'每日数量趋势',description:'比较每天报工与合格数量'},
  {key:'quality',title:'质量结构分析',description:'按车间对比合格与不合格'},
  {key:'flow',title:'流程图示意',description:'展示示例流程节点'},
] as const
// 快捷入口的高亮由当前标签、维度和图形推导；手动更改展示后不会保留过时状态。
const selectedPreset=computed(()=>{
  if(activeTab.value==='detail')return 'details'
  if(activeTab.value==='summary'){
    if(dimensions.value.join(',')==='workshop,process')return 'workshop'
    if(dimensions.value.join(',')==='customer,style')return 'customer'
    return null
  }
  if(activeTab.value==='chart'){
    if(chartKind.value==='line')return 'trend'
    if(chartKind.value==='stack' && chartDimension.value==='workshop')return 'quality'
    if(chartKind.value==='flow')return 'flow'
  }
  return null
})
const dimensionName=(key:ReportDimension)=>reportDimensions.find(item=>item.value===key)?.label || key
// 日期控件以 undefined 表示未选，演示筛选模型统一使用 null。
const dateSelection=computed<[string,string] | undefined>({get:()=>draft.dates ?? undefined,set:value=>{draft.dates=value ?? null}})
const isGroupDimension=(key:unknown):key is ReportDimension=>typeof key==='string' && dimensions.value.includes(key as ReportDimension)
const groupLabel=(row:Record<string,any>,key:unknown)=>isGroupDimension(key) ? row.labels[key] : ''
const dimensionOptions=computed(()=>reportDimensions.map(item=>({...item,disabled:dimensions.value.length>=3 && !dimensions.value.includes(item.value)})))
const filterOptions=(key:Exclude<ReportDimension,'date'>)=>[...new Set(records.map(row=>row[key]))].sort().map(value=>({label:value,value}))
const customerOptions=filterOptions('customer'), styleOptions=filterOptions('style'), workshopOptions=filterOptions('workshop'), processOptions=filterOptions('process')
const baseRows=computed(()=>filterReportDetails(records,applied.value))
const scopedRows=computed(()=>drill.value ? baseRows.value.filter(row=>row[drill.value!.key]===drill.value!.value) : baseRows.value)
// 图表和可键盘操作的分组选择使用同一范围和维度；范围变化时清除旧选择。
const chartGroupOptions=computed(()=>aggregateReport(scopedRows.value,[chartDimension.value]).map(group=>group.labels[chartDimension.value]).filter((value):value is string=>Boolean(value)))
watch([chartDimension,chartKind,scopedRows],()=>{selectedChartGroup.value=''})
const totals=computed(()=>aggregateReport(scopedRows.value,[])[0])
const groups=computed(()=>aggregateReport(scopedRows.value,dimensions.value))
const chartOption=computed(()=>buildReportChart(chartKind.value,scopedRows.value,chartDimension.value))
const currentChart=computed(()=>reportChartTypes.find(type=>type.value===chartKind.value)!)
// 雷达图需要足够的维度形成可比较的图形，筛选后不足时说明原因。
const radarInsufficient=computed(()=>chartKind.value==='radar' && scopedRows.value.length>0 && new Set(scopedRows.value.map(row=>row.process)).size<3)
const filters=computed(()=>{
  const result:{key:string;label:string;value:string}[]=[]
  if(applied.value.keyword)result.push({key:'keyword',label:'关键词',value:applied.value.keyword})
  if(applied.value.dates)result.push({key:'dates',label:'日期',value:applied.value.dates.join(' 至 ')})
  for(const key of ['customer','style','workshop','process'] as const) if(applied.value[key])result.push({key,label:dimensionName(key),value:applied.value[key]!})
  return result
})

// 查询只应用当前输入；新查询清除图表下钻，避免两次选择的范围意外叠加。
function runSearch(){applied.value={...draft,keyword:draft.keyword.trim(),dates:draft.dates ? [...draft.dates] as [string,string] : null};drill.value=null}
// 输入法确认候选词时不运行查询，避免提前清除当前下钻范围。
function searchOnEnter(event:KeyboardEvent){if(!isComposingKey(event))runSearch()}
function resetSearch(){Object.assign(draft,emptyReportFilters());runSearch()}
function removeFilter(key:string){
  const next={...applied.value}
  if(key==='keyword'){next.keyword='';draft.keyword=''}
  else if(key==='dates'){next.dates=null;draft.dates=null}
  else if(key==='customer' || key==='style' || key==='workshop' || key==='process'){next[key]=undefined;draft[key]=undefined}
  applied.value=next;drill.value=null
}
async function chartSelect(event:{name:string}){
  if(!['bar','stack','pie'].includes(chartKind.value) || !event.name)return
  if(!aggregateReport(scopedRows.value,[chartDimension.value]).some(group=>group.labels[chartDimension.value]===event.name))return
  drill.value={key:chartDimension.value,value:event.name};activeTab.value='detail'
  // 切换标签后把键盘焦点送到结果标题，方便继续查看明细或清除范围。
  await nextTick();detailHeading.value?.focus({preventScroll:true})
}
// 示例快捷入口只调整展示视角，不更改已查询条件和图表下钻范围。
function choosePreset(key:typeof reportPresets[number]['key']){
  if(key==='details'){activeTab.value='detail';return}
  if(key==='workshop' || key==='customer'){
    dimensions.value=key==='workshop' ? ['workshop','process'] : ['customer','style']
    activeTab.value='summary';return
  }
  chartKind.value=key==='trend' ? 'line' : key==='quality' ? 'stack' : 'flow'
  if(key==='quality')chartDimension.value='workshop'
  activeTab.value='chart'
}
const numberText=(value:number | undefined)=>Number(value || 0).toLocaleString('zh-CN')
const rateText=(value:number | null | undefined)=>value == null ? '—' : `${value.toFixed(2)}%`
const metrics=computed(()=>[
  {label:'记录数',value:numberText(scopedRows.value.length),unit:'条'},
  {label:'报工数量',value:numberText(totals.value?.reported),unit:'件'},
  {label:'合格数量',value:numberText(totals.value?.qualified),unit:'件'},
  {label:'合格率',value:rateText(totals.value?.rate),hint:'合格数量 ÷ 报工数量'},
])
const detailColumns=[
  {title:'日期',dataIndex:'date',key:'date',width:115,sorter:(a:any,b:any)=>a.date.localeCompare(b.date)},
  {title:'示例单号',dataIndex:'orderNo',key:'orderNo',width:130}, {title:'客户',dataIndex:'customer',key:'customer',width:130},
  {title:'款式',dataIndex:'style',key:'style',width:125}, {title:'车间',dataIndex:'workshop',key:'workshop',width:105}, {title:'工序',dataIndex:'process',key:'process',width:100},
  {title:'计划（件）',dataIndex:'planned',key:'planned',width:110,sorter:(a:any,b:any)=>a.planned-b.planned},
  {title:'报工（件）',dataIndex:'reported',key:'reported',width:110,sorter:(a:any,b:any)=>a.reported-b.reported},
  {title:'合格（件）',dataIndex:'qualified',key:'qualified',width:110}, {title:'不合格（件）',dataIndex:'unqualified',key:'unqualified',width:120},
]
const summaryColumns=computed(()=>[
  ...(dimensions.value.length ? dimensions.value.map(key=>({title:dimensionName(key),key,width:140})) : [{title:'汇总范围',key:'all',width:140}]),
  {title:'记录数',key:'count',dataIndex:'count',width:100,sorter:(a:any,b:any)=>a.count-b.count},
  {title:'计划（件）',key:'planned',dataIndex:'planned',width:120,sorter:(a:any,b:any)=>a.planned-b.planned},
  {title:'报工（件）',key:'reported',dataIndex:'reported',width:120,sorter:(a:any,b:any)=>a.reported-b.reported},
  {title:'合格（件）',key:'qualified',dataIndex:'qualified',width:120,sorter:(a:any,b:any)=>a.qualified-b.qualified},
  {title:'不合格（件）',key:'unqualified',dataIndex:'unqualified',width:125}, {title:'合格率',key:'rate',dataIndex:'rate',width:110,sorter:(a:any,b:any)=>(a.rate ?? -1)-(b.rate ?? -1)},
])
</script>

<template>
  <a-modal :open="open" title="报表示例" :width="'min(1280px, 96vw)'" :footer="null" :body-style="{padding:0}" :mask-closable="false" @cancel="emit('update:open',false)">
    <div class="report-showcase">
      <div class="report-intro"><div><span class="report-kicker"><BarChartOutlined /> 功能模板 · 报表</span><h2>从明细到汇总，再到图形</h2><p>选择查询范围和分析维度，表格与数量图表使用同一批演示数据。</p></div><div class="report-demo-label"><InfoCircleOutlined /> 虚构数据，仅供体验</div></div>
      <section class="report-presets" aria-label="常用报表示例"><div class="preset-heading"><strong>常用报表示例</strong><span>切换视角时保留当前筛选和下钻范围</span></div><div class="preset-list"><button v-for="preset in reportPresets" :key="preset.key" type="button" :class="{ 'is-active': selectedPreset===preset.key }" :aria-pressed="selectedPreset===preset.key" @click="choosePreset(preset.key)"><strong>{{ preset.title }}</strong><small>{{ preset.description }}</small></button></div></section>
      <StandardFilterPanel v-model:expanded="expanded" :filters="filters" @search="runSearch" @reset="resetSearch" @remove="removeFilter">
        <label class="report-filter"><span>关键词</span><a-input v-model:value="draft.keyword" allow-clear placeholder="搜索单号、客户或款式" @press-enter="searchOnEnter"><template #prefix><SearchOutlined /></template></a-input></label>
        <label class="report-filter"><span>日期</span><a-range-picker v-model:value="dateSelection" value-format="YYYY-MM-DD" :placeholder="['开始日期','结束日期']" /></label>
        <template #advanced>
          <label class="report-filter"><span>客户</span><a-select v-model:value="draft.customer" allow-clear :options="customerOptions" placeholder="全部客户" /></label>
          <label class="report-filter"><span>款式</span><a-select v-model:value="draft.style" allow-clear :options="styleOptions" placeholder="全部款式" /></label>
          <label class="report-filter"><span>车间</span><a-select v-model:value="draft.workshop" allow-clear :options="workshopOptions" placeholder="全部车间" /></label>
          <label class="report-filter"><span>工序</span><a-select v-model:value="draft.process" allow-clear :options="processOptions" placeholder="全部工序" /></label>
        </template>
      </StandardFilterPanel>
      <div v-if="drill" class="report-drill">当前查看：{{ dimensionName(drill.key) }} · {{ drill.value }} <button type="button" aria-label="清除图表下钻范围" @click="drill=null"><CloseOutlined /> 清除</button></div>
      <StandardReportMetrics :items="metrics" />
      <a-tabs v-model:active-key="activeTab" class="report-tabs">
        <a-tab-pane key="detail" tab="明细查询"><div class="report-section-head"><div><h3 ref="detailHeading" tabindex="-1">明细记录</h3><p>一行一条示例记录；上方数量为筛选范围内的全部结果。</p></div><span>共 {{ scopedRows.length }} 条</span></div>
          <a-table :columns="detailColumns" :data-source="scopedRows" row-key="id" size="small" :scroll="{x:1100}" :pagination="{pageSize:8,showSizeChanger:false,showTotal:(n:number)=>`共 ${n} 条`}" />
        </a-tab-pane>
        <a-tab-pane key="summary" tab="多维汇总"><div class="report-section-head"><div><h3>组合维度汇总</h3><p>最多组合三个维度；清空维度时查看整个筛选范围的合计。</p></div><label class="dimension-picker"><span>汇总维度</span><a-select v-model:value="dimensions" mode="multiple" :options="dimensionOptions" placeholder="全部合计" :max-tag-count="3" /></label></div>
          <a-table :columns="summaryColumns" :data-source="groups" row-key="key" size="small" :scroll="{x:900}" :pagination="{pageSize:8,showSizeChanger:false,showTotal:(n:number)=>`共 ${n} 组`}">
            <template #bodyCell="{column,record}"><template v-if="column.key==='all'">全部</template><template v-else-if="isGroupDimension(column.key)">{{ groupLabel(record,column.key) }}</template><template v-else-if="column.key==='rate'">{{ rateText(record.rate) }}</template></template>
          </a-table><p class="report-footnote">合格率 = 合格数量 ÷ 报工数量；先汇总数量，再计算比例。</p>
        </a-tab-pane>
        <a-tab-pane key="chart" tab="图形报表"><div class="report-section-head"><div><h3>图形展示</h3><p>选择图形查看同一范围；明细和汇总仍可随时核对。</p></div><label v-if="['bar','stack','pie'].includes(chartKind)" class="dimension-picker"><span>比较维度</span><a-select v-model:value="chartDimension" :options="reportDimensions" /></label></div>
          <div class="chart-types" role="group" aria-label="选择图形类型"><button v-for="item in reportChartTypes" :key="item.value" type="button" :class="{active:chartKind===item.value}" :aria-pressed="chartKind===item.value" @click="chartKind=item.value">{{ item.label }}</button></div>
          <div class="chart-card"><div class="chart-card-heading"><div><strong>{{ currentChart.label }}</strong><p>{{ currentChart.description }}</p></div><span>{{ chartKind==='flow' ? '流程示意' : '单位：件' }}</span></div>
            <StandardEmptyState v-if="radarInsufficient" class="chart-unavailable" title="雷达图至少需要三个工序" description="请调整筛选范围，或选择其他图形查看。" />
            <StandardChart v-else :option="chartOption" :empty="!scopedRows.length && chartKind!=='flow'" :label="`${currentChart.label}，${currentChart.description}`" @select="chartSelect" />
            <div v-if="['bar','stack','pie'].includes(chartKind)" class="chart-drill-control"><label :for="chartGroupId">选择分组查看明细</label><select :id="chartGroupId" v-model="selectedChartGroup" aria-label="选择图形分组" :disabled="!chartGroupOptions.length"><option disabled value="">请选择分组</option><option v-for="group in chartGroupOptions" :key="group" :value="group">{{ group }}</option></select><a-button size="small" :disabled="!selectedChartGroup" @click="chartSelect({name:selectedChartGroup})">查看明细</a-button></div>
          </div>
        </a-tab-pane>
      </a-tabs>
    </div>
  </a-modal>
</template>

<style scoped>
.report-showcase { max-height:min(80vh,850px); overflow:auto; padding:0 24px 24px; }
.report-intro { display:flex; justify-content:space-between; align-items:center; gap:16px; margin-bottom:16px; padding:20px 22px; border:1px solid #e1ebff; border-radius:11px; background:linear-gradient(115deg,#f6f9ff,#edf4ff); }.report-kicker { color:#4778ca; font-size:12px; font-weight:600; }.report-intro h2 { margin:7px 0 5px; color:#203451; font-size:19px; }.report-intro p { margin:0; color:#78899e; font-size:12px; }.report-demo-label { flex:none; padding:6px 10px; border-radius:7px; background:#fff; color:#6480a6; font-size:12px; }
.report-presets { margin:0 0 14px; }.preset-heading { display:flex; align-items:center; justify-content:space-between; gap:8px; margin-bottom:8px; }.preset-heading strong { color:#344660; font-size:13px; }.preset-heading span { color:#7b8ca1; font-size:12px; }.preset-list { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:8px; }.preset-list button { min-width:0; padding:9px 12px; border:1px solid #e5ebf4; border-radius:8px; background:#fff; text-align:left; cursor:pointer; }.preset-list button:hover { border-color:#a9c5f8; background:#f8fbff; }.preset-list button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }.preset-list strong,.preset-list small { display:block; }.preset-list strong { color:#365278; font-size:13px; }.preset-list small { margin-top:3px; overflow:hidden; color:#8292a6; font-size:12px; text-overflow:ellipsis; white-space:nowrap; }
.preset-list button.is-active { border-color:#86aff5; background:#edf4ff; box-shadow:inset 3px 0 #3974ed; }.preset-list button.is-active strong { color:#245ec1; }.preset-list button.is-active small { color:#607fae; }
.report-filter { display:inline-flex; align-items:center; gap:7px; color:#526279; white-space:nowrap; }.report-filter :deep(.ant-input-affix-wrapper) { width:190px; }.report-filter :deep(.ant-select) { width:135px; }.report-filter :deep(.ant-picker) { width:245px; }.report-filter :deep(.anticon-search) { color:#9aa8b8; }
.report-drill { display:flex; align-items:center; gap:10px; margin-top:10px; color:#315fa9; font-size:12px; }.report-drill button { padding:3px 7px; border:0; border-radius:5px; background:#edf4ff; color:#315fa9; cursor:pointer; }
.report-tabs :deep(.ant-tabs-nav) { margin:8px 0 18px; }.report-section-head { display:flex; align-items:flex-start; justify-content:space-between; gap:12px; margin-bottom:14px; }.report-section-head h3 { margin:0; color:#263a55; font-size:15px; }.report-section-head p { margin:5px 0 0; color:#8998aa; font-size:12px; }.report-section-head > span { color:#8a99ac; font-size:12px; }.dimension-picker { display:flex; align-items:center; gap:8px; color:#65758b; font-size:12px; white-space:nowrap; }.dimension-picker :deep(.ant-select) { min-width:160px; max-width:360px; }.report-footnote { margin:12px 0 0; color:#8998aa; font-size:12px; }
.chart-types { display:flex; flex-wrap:wrap; gap:7px; margin-bottom:14px; }.chart-types button { padding:6px 10px; border:1px solid #e3e9f2; border-radius:6px; background:#fff; color:#62748b; font-size:12px; cursor:pointer; }.chart-types button.active { border-color:#b9d0ff; background:#edf4ff; color:#245ec1; font-weight:600; }.chart-types button:focus-visible,.report-drill button:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }.chart-card { padding:16px; border:1px solid #e8edf5; border-radius:10px; background:#fff; }.chart-card-heading { display:flex; justify-content:space-between; gap:12px; }.chart-card-heading strong { color:#30435d; }.chart-card-heading p { margin:4px 0 0; color:#91a0b1; font-size:12px; }.chart-card-heading > span { flex:none; color:#a0adbb; font-size:12px; }
.chart-unavailable { min-height:340px; }
.chart-drill-control { display:flex; align-items:center; gap:8px; flex-wrap:wrap; padding-top:12px; border-top:1px solid #eef2f7; color:#65758b; font-size:12px; }.chart-drill-control select { min-width:140px; height:32px; padding:0 8px; border:1px solid #d9d9d9; border-radius:6px; background:#fff; color:#344660; font:inherit; }.chart-drill-control select:focus-visible,.report-section-head h3:focus-visible { outline:2px solid #80a4ff; outline-offset:2px; }
@media(max-width:760px) { .report-showcase { padding:0 14px 18px; }.report-intro { align-items:flex-start; flex-direction:column; }.preset-heading { align-items:flex-start; flex-direction:column; }.preset-list { grid-template-columns:repeat(2,minmax(0,1fr)); }.report-section-head { flex-wrap:wrap; }.dimension-picker :deep(.ant-select) { max-width:240px; } }
</style>
