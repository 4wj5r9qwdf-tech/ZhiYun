/*
 * 文件版本：1.0.0
 * 文件用途：校验物料需求数量的普通和完整精度显示。
 * 功能目的：保证完整精度保留小数位，普通模式按单位精度简洁显示。
 * 设计思路：用十进制文本覆盖整数、细小数值和超出浮点整数精度的数量。
 * 实现方法：调用只读格式化函数，直接比较两个开关状态的显示文本。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/decimalDisplay.ts；Docs/功能任务/ZY-ERP-20261117-物料需求计划.md
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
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
 * 文件用途：校验物料需求数量的普通和完整精度显示。
 * 功能目的：保证完整精度保留小数位，普通模式按单位精度简洁显示。
 * 设计思路：用十进制文本覆盖整数、细小数值和超出浮点整数精度的数量。
 * 实现方法：调用只读格式化函数，直接比较两个开关状态的显示文本。
 * 依赖与引用：frontend/src/utils/decimalDisplay.ts；Docs/功能任务/ZY-ERP-20261117-物料需求计划.md
 * 当前责任人：JY；AI辅助工具：Codex；最近修改时间：2026-12-11
 */
import assert from 'node:assert/strict'
import test from 'node:test'
import { displayQuantityPrecision } from '../src/utils/decimalDisplay.ts'

test('勾选完整精度才补足单位小数位', () => {
  assert.equal(displayQuantityPrecision('2884', 3, false), '2884')
  assert.equal(displayQuantityPrecision('2884', 3, true), '2884.000')
  assert.equal(displayQuantityPrecision('12.100', 3, false), '12.1')
  assert.equal(displayQuantityPrecision('12.1', 3, true), '12.100')
})

test('完整精度保留原数量更多的小数位和大数尾数', () => {
  assert.equal(displayQuantityPrecision('12.3456', 3, false), '12.346')
  assert.equal(displayQuantityPrecision('12.3456', 3, true), '12.3456')
  assert.equal(displayQuantityPrecision('0.0004', 3, false), '< 0.001')
  assert.equal(displayQuantityPrecision('0.0004', 3, true), '0.0004')
  assert.equal(displayQuantityPrecision('9007199254740993.01234567', 3, true), '9007199254740993.01234567')
  assert.equal(displayQuantityPrecision('12.3456', undefined, false), '12.3456')
})
