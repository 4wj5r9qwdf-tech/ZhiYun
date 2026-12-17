/*
 * 文件版本：1.1.0
 * 文件用途：回归验证生产计划批量加放。
 * 功能目的：确保按比例计算时每行独立取整，并保持固定数量和投产上限约束。
 * 设计思路：使用 Node 内置测试器直接调用生产计算逻辑。
 * 实现方法：覆盖正负比例和固定数量、混合余数、零值和投产上下限。
 * 关键约束：断言逐行数量及整单合计，防止恢复按总量分配尾数。
 * 依赖与引用：../src/utils/productionPlanExtra.ts；../../Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-07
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
 * 文件用途：回归验证生产计划批量加放。
 * 文件版本：1.1.0
 * 功能目的：确保按比例计算时每行独立取整，并保持固定数量和投产上限约束。
 * 设计思路：使用 Node 内置测试器直接调用生产计算逻辑。
 * 实现方法：覆盖正负比例和固定数量、混合余数、零值和投产上下限。
 * 关键约束：断言逐行数量及整单合计，防止恢复按总量分配尾数。
 * 依赖与引用：../src/utils/productionPlanExtra.ts；../../Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间：2026-12-07
 * 最近修改时间：2026-12-08
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261207-生产计划加放支持减产
 * 最近测试时间、测试人员及结果：见任务文档。
 */
import assert from 'node:assert/strict'
import test from 'node:test'
import { calculatePlanExtras, PLAN_LINE_QUANTITY_LIMIT } from '../src/utils/productionPlanExtra.ts'

test('七个各承接十件的规格分别取整后才合计投产量', () => {
  const committed = Array(7).fill(10)
  const upward = calculatePlanExtras(committed, 'percent', '3', 'up')
  const downward = calculatePlanExtras(committed, 'percent', '3', 'down')

  assert.deepEqual(upward, Array(7).fill(1))
  assert.deepEqual(downward, Array(7).fill(0))
  assert.equal(upward.reduce((total, quantity) => total + quantity, 70), 77)
  assert.equal(downward.reduce((total, quantity) => total + quantity, 70), 70)
})

test('混合规格的两位小数比例按各行精确取整', () => {
  const committed = [101, 200, 400, 8]
  assert.deepEqual(calculatePlanExtras(committed, 'percent', '3.75', 'up'), [4, 8, 15, 1])
  assert.deepEqual(calculatePlanExtras(committed, 'percent', '3.75', 'down'), [3, 7, 15, 0])
  assert.deepEqual(calculatePlanExtras([...committed].reverse(), 'percent', '3.75', 'up'), [1, 15, 8, 4])
})

test('固定数量无需取整，比例须选方向，两种方向均可应用零比例', () => {
  assert.deepEqual(calculatePlanExtras([10, 100], 'quantity', '2'), [2, 2])
  assert.deepEqual(calculatePlanExtras([10, 100], 'percent', '0', 'up'), [0, 0])
  assert.deepEqual(calculatePlanExtras([10, 100], 'percent', '0', 'down'), [0, 0])
  assert.throws(() => calculatePlanExtras([10, 100], 'percent', '3'), /请选择取整方式/)
  assert.throws(() => calculatePlanExtras([10, 100], 'percent', '3.751', 'up'), /最多两位小数/)
})

test('允许投产量恰好达到上限并拒绝取整后超限', () => {
  assert.deepEqual(calculatePlanExtras([PLAN_LINE_QUANTITY_LIMIT], 'percent', '0', 'up'), [0])
  assert.deepEqual(calculatePlanExtras([9_900_991], 'percent', '1', 'down'), [99_009])
  assert.throws(() => calculatePlanExtras([9_900_991], 'percent', '1', 'up'), /超过投产数量上限/)
  assert.throws(() => calculatePlanExtras([PLAN_LINE_QUANTITY_LIMIT], 'percent', '0.01', 'up'), /超过投产数量上限/)
  assert.throws(() => calculatePlanExtras([PLAN_LINE_QUANTITY_LIMIT], 'percent', '0.01', 'down'), /超过投产数量上限/)
  assert.throws(() => calculatePlanExtras([0], 'percent', '3', 'up'), /承接量有效/)
})

test('负比例逐规格取整并保留小数部分的负号', () => {
  const committed = [10, 100, 101, 200, 400]
  assert.deepEqual(calculatePlanExtras(committed, 'percent', '-3.75', 'up'), [0, -3, -3, -7, -15])
  assert.deepEqual(calculatePlanExtras(committed, 'percent', '-3.75', 'down'), [-1, -4, -4, -8, -15])
  assert.deepEqual(calculatePlanExtras([100, 1], 'percent', '-0.5', 'down'), [-1, -1])
})

test('负固定量逐规格扣减，允许减至零，拒绝任一规格减成负数', () => {
  assert.deepEqual(calculatePlanExtras([5, 10], 'quantity', '-5'), [-5, -5])
  assert.throws(() => calculatePlanExtras([5, 10], 'quantity', '-6'), /投产量小于 0/)
  assert.deepEqual(calculatePlanExtras([5, 10], 'percent', '-100', 'down'), [-5, -10])
  assert.throws(() => calculatePlanExtras([5, 10], 'percent', '-100.01', 'down'), /投产量小于 0/)
})
