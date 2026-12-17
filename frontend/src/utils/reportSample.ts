/*
 * 文件版本：1.0.0
 * 文件用途：提供功能模板报表演示数据、筛选和多维汇总。
 * 功能目的：让明细、汇总和图形示例基于同一结果集，展示可复用的数据口径。
 * 设计思路：示例数据与真实 ERP 数据隔离；先应用筛选，再按所选维度分组。
 * 实现方法：生成固定的虚构记录，按字段过滤并累加数量；合格率由合计数量计算。
 * 关键约束：示例不代表生产业务口径；真实报表必须由服务端按权限和完整数据集计算。
 * 依赖与引用：frontend/src/views/SystemTemplateReports.vue；frontend/tests/reportSample.test.js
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
 * 文件用途：提供功能模板报表演示数据、筛选和多维汇总。
 * 文件版本：1.0.0
 * 功能目的：让明细、汇总和图形示例基于同一结果集，展示可复用的数据口径。
 * 设计思路：示例数据与真实 ERP 数据隔离；先应用筛选，再按所选维度分组。
 * 实现方法：生成固定的虚构记录，按字段过滤并累加数量；合格率由合计数量计算。
 * 关键约束：示例不代表生产业务口径；真实报表必须由服务端按权限和完整数据集计算。
 * 依赖与引用：frontend/src/views/SystemTemplateReports.vue；frontend/tests/reportSample.test.js
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板报表示例
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建、SVG 渲染与组件交互检查通过；浏览器目视待验收
 */
export type ReportDimension = 'date' | 'customer' | 'style' | 'workshop' | 'process'
export type ReportDetail = { id: string; date: string; orderNo: string; customer: string; style: string; workshop: string; process: string; planned: number; reported: number; qualified: number; unqualified: number }
export type ReportFilters = { keyword: string; dates: [string, string] | null; customer?: string; style?: string; workshop?: string; process?: string }
export type ReportGroup = { key: string; labels: Record<string, string>; count: number; planned: number; reported: number; qualified: number; unqualified: number; rate: number | null }

export const reportDimensions: { value: ReportDimension; label: string }[] = [
  {value:'date',label:'日期'}, {value:'customer',label:'客户'}, {value:'style',label:'款式'}, {value:'workshop',label:'车间'}, {value:'process',label:'工序'},
]
export const emptyReportFilters = (): ReportFilters => ({keyword:'',dates:null,customer:undefined,style:undefined,workshop:undefined,process:undefined})

/** 固定虚构记录用于比较图表；各行计划量、报工量及合格量保持可解释的数量关系。 */
export function createReportSample(): ReportDetail[] {
  const customers=['示例客户甲','示例客户乙','示例客户丙']
  const styles=['款式 A01','款式 B02','款式 C03']
  const workshops=['一车间','二车间','三车间']
  const processes=['裁剪','缝制','后整','质检']
  return Array.from({length:72},(_,i)=>{
    const planned=100+(i%7)*12
    const reported=planned-(i%4)*6
    const unqualified=i%6
    return {id:`demo-${i+1}`,date:`2026-11-${String(Math.floor(i/6)+1).padStart(2,'0')}`,orderNo:`DEMO-${String(1001+i).padStart(4,'0')}`,
      customer:customers[Math.floor(i/2)%customers.length]!,style:styles[Math.floor(i/3)%styles.length]!,workshop:workshops[i%workshops.length]!,process:processes[Math.floor(i/3)%processes.length]!,
      planned,reported,qualified:reported-unqualified,unqualified}
  })
}

/** 所有筛选取交集；空值不限制对应字段，日期边界包含首尾。 */
export function filterReportDetails(rows: ReportDetail[], filters: ReportFilters): ReportDetail[] {
  const keyword=filters.keyword.trim().toLocaleLowerCase()
  return rows.filter(row =>
    (!keyword || [row.orderNo,row.customer,row.style].some(value=>value.toLocaleLowerCase().includes(keyword))) &&
    (!filters.dates || (row.date>=filters.dates[0] && row.date<=filters.dates[1])) &&
    (!filters.customer || row.customer===filters.customer) && (!filters.style || row.style===filters.style) &&
    (!filters.workshop || row.workshop===filters.workshop) && (!filters.process || row.process===filters.process))
}

/** 基于完整筛选结果分组；合格率用汇总合格量除以汇总报工量，不平均各行百分比。 */
export function aggregateReport(rows: ReportDetail[], dimensions: ReportDimension[]): ReportGroup[] {
  const keys=[...new Set(dimensions)]
  const groups=new Map<string, ReportGroup>()
  for(const row of rows) {
    const key=JSON.stringify(keys.map(dimension=>row[dimension]))
    let group=groups.get(key)
    if(!group) { group={key,labels:Object.fromEntries(keys.map(dimension=>[dimension,row[dimension]])),count:0,planned:0,reported:0,qualified:0,unqualified:0,rate:null};groups.set(key,group) }
    group.count++;group.planned+=row.planned;group.reported+=row.reported;group.qualified+=row.qualified;group.unqualified+=row.unqualified
  }
  return [...groups.values()].map(group=>({...group,rate:group.reported ? group.qualified/group.reported*100 : null}))
    .sort((a,b)=>keys.map(key=>a.labels[key]||'').join('\u0000').localeCompare(keys.map(key=>b.labels[key]||'').join('\u0000'),'zh-CN',{numeric:true}))
}
