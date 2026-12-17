/*
 * 文件版本：1.0.0
 * 文件用途：验证报表示例的筛选与多维汇总口径。
 * 功能目的：防止明细、图形和汇总使用不同数据范围或错误平均比例。
 * 设计思路：构造可核对的小数据集并覆盖组合维度、空结果和日期边界。
 * 实现方法：使用 Node 内置测试器检查交集筛选、分组和加权合格率。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/reportSample.ts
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
 * 文件用途：验证报表示例的筛选与多维汇总口径。
 * 文件版本：1.0.0
 * 功能目的：防止明细、图形和汇总使用不同数据范围或错误平均比例。
 * 设计思路：构造可核对的小数据集并覆盖组合维度、空结果和日期边界。
 * 实现方法：使用 Node 内置测试器检查交集筛选、分组和加权合格率。
 * 依赖与引用：frontend/src/utils/reportSample.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板报表示例
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建、SVG 渲染与组件交互检查通过；浏览器目视待验收
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import { aggregateReport, createReportSample, emptyReportFilters, filterReportDetails } from '../src/utils/reportSample.ts'

test('多条件取交集并包含日期边界',()=>{
  const rows=createReportSample()
  const filters={...emptyReportFilters(),dates:['2026-11-02','2026-11-04'],workshop:'一车间',process:'裁剪'}
  const result=filterReportDetails(rows,filters)
  assert.ok(result.length>0)
  assert.ok(result.every(row=>row.date>='2026-11-02' && row.date<='2026-11-04' && row.workshop==='一车间' && row.process==='裁剪'))
})

test('多个维度分别分组，数量合计与明细一致',()=>{
  const rows=createReportSample()
  const groups=aggregateReport(rows,['workshop','process'])
  assert.ok(groups.length>3)
  assert.equal(groups.reduce((sum,row)=>sum+row.reported,0),rows.reduce((sum,row)=>sum+row.reported,0))
  assert.equal(groups.reduce((sum,row)=>sum+row.count,0),rows.length)
})

test('合格率按合计数量计算，空数据和零分母不产生伪结果',()=>{
  const base=createReportSample()[0]
  const rows=[{...base,reported:10,qualified:5,unqualified:5},{...base,id:'b',reported:90,qualified:90,unqualified:0}]
  assert.equal(aggregateReport(rows,[])[0].rate,95)
  assert.equal(aggregateReport([{...base,reported:0,qualified:0,unqualified:0}],[])[0].rate,null)
  assert.deepEqual(aggregateReport([],['customer']),[])
})
