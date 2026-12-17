/*
 * 文件版本：1.2.0
 * 文件用途：计算生产计划批量加裁的逐规格数量。
 * 功能目的：按手工填写的数量或比例生成可预览的加裁整数。
 * 设计思路：每条投产明细以本单承接量为基数，独立计算和取整。
 * 实现方法：使用整数运算按经办人选择的方向取整，再由调用方汇总各行结果。
 * 关键约束：负数表示减产，每行投产量须在 0 到上限之间，参考比例不参与计算。
 * 依赖与引用：Docs/功能任务/ZY-ERP-20261207-生产计划.md；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java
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
 * 文件用途：计算生产计划批量加裁的逐规格数量。
 * 文件版本：1.2.0
 * 功能目的：按手工填写的数量或比例生成可预览的加裁整数。
 * 设计思路：每条投产明细以本单承接量为基数，独立计算和取整。
 * 实现方法：使用整数运算按经办人选择的方向取整，再由调用方汇总各行结果。
 * 关键约束：负数表示减产，每行投产量须在 0 到上限之间，参考比例不参与计算。
 * 依赖与引用：Docs/功能任务/ZY-ERP-20261207-生产计划.md；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间：2026-12-07
 * 最近修改时间：2026-12-08
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261207-生产计划加裁支持减产
 * 最近测试时间、测试人员及结果：见任务文档。
 */

export const PLAN_LINE_QUANTITY_LIMIT = 10_000_000
export type PlanExtraMode = 'quantity' | 'percent'
export type PlanExtraRounding = 'up' | 'down'

/** 按明细原顺序返回加裁整数。比例模式要求选择取整方向，各行独立计算，调用方负责合计。 */
export function calculatePlanExtras(committed: number[], mode: PlanExtraMode, input: string, rounding?: PlanExtraRounding): number[] {
  if (!committed.length || committed.some(quantity => !Number.isInteger(quantity) || quantity <= 0 || quantity > PLAN_LINE_QUANTITY_LIMIT)) {
    throw new Error('请选择承接量有效的规格')
  }
  const value = input.trim()
  if (mode === 'quantity' ? !/^-?\d+$/.test(value) : !/^-?\d+(?:\.\d{1,2})?$/.test(value)) {
    throw new Error(mode === 'quantity' ? '请输入整数' : '请输入比例，最多两位小数')
  }

  let result: bigint[]
  if (mode === 'quantity') {
    const quantity = BigInt(value)
    result = committed.map(() => quantity)
  } else {
    if (!rounding) throw new Error('请选择取整方式')
    const negative = value.startsWith('-')
    const [whole, decimal = ''] = (negative ? value.slice(1) : value).split('.')
    // 比例的绝对值保留两位小数，例如 3.75% 等于 375/10000，最后再还原符号。
    const factor = BigInt(whole!) * 100n + BigInt(decimal.padEnd(2, '0'))
    const denominator = 10_000n
    // 负数向下取整时绝对值增大，向上取整时绝对值减小。每行独立处理尾数。
    const roundMagnitudeUp = negative ? rounding === 'down' : rounding === 'up'
    const offset = roundMagnitudeUp ? denominator - 1n : 0n
    const sign = negative ? -1n : 1n
    result = committed.map(quantity => {
      const numerator = BigInt(quantity) * factor
      return sign * ((numerator + offset) / denominator)
    })
  }

  for (const [index, extra] of result.entries()) {
    const production = BigInt(committed[index]!) + extra
    if (production < 0n) throw new Error('部分规格应用后投产量小于 0，请减少扣减量或缩小应用范围')
    if (production > BigInt(PLAN_LINE_QUANTITY_LIMIT)) {
      throw new Error('部分规格应用后会超过投产数量上限，请调低加裁值或缩小应用范围')
    }
  }
  return result.map(Number)
}
