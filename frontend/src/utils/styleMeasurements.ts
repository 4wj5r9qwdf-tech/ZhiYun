/*
 * 文件版本：1.0.0
 * 文件用途：单款尺寸规格的数据结构与表单保存校验。
 * 功能目的：单款尺寸规格的数据结构与表单保存校验
 * 设计思路：部位共用量法、公差和示意图，按款式的可用尺码填写标准值。
 * 实现方法：以稳定部位标识和尺码标识传输明细，保存前筛出当前可用尺码。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/StyleMeasurements.java、frontend/src/components/StyleMeasurementEditor.vue。维护责任 JY，Codex 辅助，2026-12-16。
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
 * 文件用途：单款尺寸规格的数据结构与表单保存校验。
 * 设计思路：部位共用量法、公差和示意图，按款式的可用尺码填写标准值。
 * 实现方法：以稳定部位标识和尺码标识传输明细，保存前筛出当前可用尺码。
 * 依赖：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/StyleMeasurements.java、frontend/src/components/StyleMeasurementEditor.vue。维护责任 JY，Codex 辅助，2026-12-16。
 */
export type MeasurementUnit = 'cm' | 'mm' | 'in'
export type MeasurementNumber = number | null
export type MeasurementValue = {
  sizeId: string
  standard?: MeasurementNumber
  minusTolerance?: MeasurementNumber
  plusTolerance?: MeasurementNumber
}
export type MeasurementPoint = {
  id: string
  name: string
  method: string
  minusTolerance?: MeasurementNumber
  plusTolerance?: MeasurementNumber
  illustrationOssId?: string
  values: MeasurementValue[]
}
export type StyleMeasurements = { unit: MeasurementUnit; points: MeasurementPoint[] }

export const emptyStyleMeasurements = (): StyleMeasurements => ({ unit: 'cm', points: [] })

// getRandomValues 在厂内通过普通 HTTP 打开时也可用。
export function measurementKey() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), value => value.toString(16).padStart(2, '0')).join('')
}

export function measurementProblem(document: StyleMeasurements, sizeIds: readonly string[]) {
  const names = new Set<string>()
  const sizes = new Set(sizeIds)
  for (const point of document.points) {
    const name = point.name.trim()
    if (!name) return '请填写测量部位名称'
    if (names.has(name.toLowerCase())) return `测量部位「${name}」重复`
    names.add(name.toLowerCase())
    for (const value of point.values) {
      if (sizes.has(value.sizeId) && value.standard != null && value.standard <= 0) {
        return `「${name}」的标准尺寸须大于 0，未录入时可留空`
      }
    }
  }
  return ''
}

export function measurementPayload(document: StyleMeasurements, sizeIds: readonly string[], imageIds: ReadonlySet<string>): StyleMeasurements {
  const sizes = new Set(sizeIds)
  return { unit: document.unit, points: document.points.map(point => ({
    ...point,
    name: point.name.trim(),
    method: point.method.trim(),
    illustrationOssId: point.illustrationOssId && imageIds.has(point.illustrationOssId) ? point.illustrationOssId : undefined,
    // 筛掉已移除的尺码和空单元格，仍保留值为 0 的公差。
    values: point.values.filter(value => sizes.has(value.sizeId)
      && (value.standard != null || value.minusTolerance != null || value.plusTolerance != null)),
  })) }
}
