/*
 * 文件版本：1.0.0
 * 文件用途：验证生产计划色码筛选及批量承接的范围。
 * 功能目的：防止组合筛选误中套装或批量承接超过订单与交付批次额度。
 * 设计思路：使用不同子款配套和同一订单规格的两个批次覆盖真实边界。
 * 实现方法：直接调用筛选和预览工具，核对结果及原草稿未被修改。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/productionPlanSpecs.ts
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-08
 * 当前责任人：待确认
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
 * 文件用途：验证生产计划色码筛选及批量承接的范围。
 * 文件版本：1.0.0
 * 功能目的：防止组合筛选误中套装或批量承接超过订单与交付批次额度。
 * 设计思路：使用不同子款配套和同一订单规格的两个批次覆盖真实边界。
 * 实现方法：直接调用筛选和预览工具，核对结果及原草稿未被修改。
 * 依赖与引用：frontend/src/utils/productionPlanSpecs.ts
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间、最近修改时间：2026-12-08
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261208-生产计划按颜色尺码设定
 * 最近测试时间、测试人员及结果：见任务文档。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import { calculatePlanCommitment, matchesSpecification, specificationOptions } from '../src/utils/productionPlanSpecs.ts'

test('按同一个套装子款配套匹配颜色和尺码，兼容历史显示名称', () => {
  const blackM={colorId:'11',colorName:'黑色',sizeId:'22',sizeName:'M'}
  const whiteL={colorId:'12',colorName:'白色',sizeId:'23',sizeName:'L'}
  const set={children:[blackM,whiteL]}
  const legacy={setSpecColorName:'藏蓝',setSpecSizeName:'XL'}
  assert.ok(matchesSpecification(set,{color:'id:11'}))
  assert.ok(matchesSpecification(set,{size:'id:23'}))
  assert.ok(!matchesSpecification(set,{color:'id:11',size:'id:23'}))
  assert.ok(matchesSpecification(set,{color:'id:11',size:'id:22'}))
  assert.ok(matchesSpecification(legacy,{color:'name:藏蓝',size:'name:XL'}))
  assert.deepEqual(specificationOptions([blackM,set,legacy],'color'),[
    {value:'id:11',label:'黑色'},{value:'id:12',label:'白色'},{value:'name:藏蓝',label:'藏蓝'},
  ])
})

test('批量承接同时核对本批上限和同一 PO 多个批次的共享承接余量', () => {
  const first={lineKey:'black-M',available:80,orderAvailable:100,committed:50}
  const second={lineKey:'black-M',available:80,orderAvailable:100,committed:40}
  const groups=[{poNumber:'P01',lines:[first]},{poNumber:'P01',lines:[second]}]
  assert.throws(()=>calculatePlanCommitment('81',[first],groups),/交付批次可承接/)
  assert.throws(()=>calculatePlanCommitment('70',[first],groups),/各交付批次承接合计/)
  assert.throws(()=>calculatePlanCommitment('55',[first,second],groups),/各交付批次承接合计/)
  assert.equal(calculatePlanCommitment('50',[first,second],groups),50)
  assert.equal(second.committed,40)
})

test('零承接允许释放，正数必须与该规格原加裁共同满足投产上限', () => {
  const line={lineKey:'white-L',available:100,orderAvailable:100,committed:40,extra:-25}
  const groups=[{poNumber:'P02',lines:[line]}]
  assert.equal(calculatePlanCommitment('0',[line],groups),0)
  assert.throws(()=>calculatePlanCommitment('20',[line],groups),/原加裁量合计/)
  assert.throws(()=>calculatePlanCommitment('30.5',[line],groups),/整数/)
  assert.deepEqual([line.committed,line.extra],[40,-25])
})
