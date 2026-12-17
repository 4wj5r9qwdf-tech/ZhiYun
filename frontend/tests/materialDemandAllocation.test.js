/*
 * 文件版本：1.0.0
 * 文件用途：验证物料需求 PO 分配的精度和边界。
 * 功能目的：确保目标数量等于分配结果，不因小数运算丢量或凭空猜测比例。
 * 设计思路：以虚构来源测试整数、小数、零计划、缺少基数及非法输入。
 * 实现方法：以虚构来源测试整数、小数、零计划、缺少基数及非法输入。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/materialDemandAllocation.ts。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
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
 * 文件用途：验证物料需求 PO 分配的精度和边界。
 * 功能目的：确保目标数量等于分配结果，不因小数运算丢量或凭空猜测比例。
 * 实现方法：以虚构来源测试整数、小数、零计划、缺少基数及非法输入。
 * 依赖与引用：frontend/src/utils/materialDemandAllocation.ts。
 * 初始开发人员、责任人：待确认；AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import {calculatePoPreparation,convertManualTotal,distributeDemandTotal} from '../src/utils/materialDemandAllocation.ts'
const line=(id,original,planned=original,unitPlaces=0)=>({itemId:id,originalQuantity:original,plannedQuantity:planned,unitPlaces})
test('按当前计划比例分配并收齐尾差',()=>{
  assert.deepEqual([...distributeDemandTotal([line('a','100'),line('b','50')],'165')],[['a','110'],['b','55']])
  assert.deepEqual([...distributeDemandTotal([line('a','1'),line('b','1'),line('c','1')],'4')],[['a','1'],['b','1'],['c','2']])
})
test('精确处理小数并可回退 BOM 用量',()=>{
  assert.deepEqual([...distributeDemandTotal([line('a','1','0',2),line('b','2','0',2)],'0.03')],[['a','0.01'],['b','0.02']])
  assert.deepEqual([...distributeDemandTotal([line('a','1','1',0),line('b','1','1',0)],'0.3')],[['a','0.1'],['b','0.2']])
})
test('没有可用权重或数量无效时拒绝分配',()=>{
  assert.throws(()=>distributeDemandTotal([line('a','0')],'1'),/逐行/)
  assert.throws(()=>distributeDemandTotal([line('a','1')],'-1'))
  assert.throws(()=>distributeDemandTotal([line('a','1')],'0.123456789'))
})
test('单个 PO 按其基础用量加备，固定量遵守库存单位精度',()=>{
  assert.equal(calculatePoPreparation('100','rate','10',0),'110')
  assert.equal(calculatePoPreparation('50','fixed','3',0),'53')
  assert.throws(()=>calculatePoPreparation('50','fixed','0.5',0),/小数位/)
})
test('采购单位直接输入总量并精确换算，同时校验两侧单位精度',()=>{
  assert.equal(convertManualTotal('5','100',0,3),'500')
  assert.equal(convertManualTotal('0.5','2.5',2,2),'1.25')
  assert.equal(convertManualTotal('0','100',0,3),'0')
  assert.throws(()=>convertManualTotal('0.5','100',0,3),/所选单位/)
  assert.throws(()=>convertManualTotal('0.5','2.5',2,0),/库存单位/)
  assert.throws(()=>convertManualTotal('1','0',0,3),/固定换算/)
})
