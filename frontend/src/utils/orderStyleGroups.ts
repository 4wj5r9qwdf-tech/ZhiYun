/*
 * 文件用途：客户订单与自主订单共用的款式分组、数量矩阵和规格明细工具。
 * 文件版本：1.2.0
 * 功能目的：在订单列表和录入中统一款式生产方式及件套数量口径。
 * 设计思路与实现方法：提供只读统计、展示和矩阵过滤函数，由调用页传入订单行及规格。
 * 关键约束：单款按件、套装按套；颜色和尺码须匹配同一子款。
 * 依赖与引用：frontend/src/views/SelfOrderManage.vue；frontend/src/views/CustomerOrderManage.vue
 * 初始开发人员：JY；初始开发时间：2026-12-17；当前责任人：JY
 * 最近修改人员：待确认；AI辅助工具：Codex；最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261217-自主订单，共用列表数量汇总和生产方式格式。
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，按下单时的款式生产方式隔离件和套。
 * 最近测试时间：2026-12-19；测试人员：待确认；测试状态：待复测
 * 测试范围与记录位置：两类订单件套数量及生产方式，见 Docs/功能任务/ZY-ERP-20261217-自主订单.md
 */
// 同款档案切换生产方式后，一张订单可以保留不同的历史生产方式，各自统计并呈现明细。
export function orderStyleModeKey(styleId:string,productionMode:string | undefined) {
  return JSON.stringify([styleId,productionMode ?? ''])
}

// 有效的单款和套装数量分别累加，缺项供录入提示使用。
export function quantitySummary(lines:ReadonlyArray<{quantity?:number|string|null;productionMode?:string}>) {
  let pieces=0, sets=0, missing=0
  for (const line of lines) {
    const value=Number(line.quantity)
    if (line.quantity == null || !Number.isSafeInteger(value) || value < 1) { missing++; continue }
    if (line.productionMode==='single') pieces+=value
    else sets+=value
  }
  return {pieces,sets,missing}
}

// 订单列表保持件和套各自的单位，空汇总由单元格决定如何展示。
export function formatQuantitySummary({pieces, sets}:{pieces:number;sets:number}) {
  return [pieces ? pieces+'件' : '', sets ? sets+'套' : ''].filter(Boolean).join(' / ')
}

// 两种生产方式的套装均以套下单，展开时保留生产方式文字。
export function productionModeLabel(mode:string) {
  return mode==='single' ? '单款' : mode==='combined' ? '合并生产套装' : mode==='separate' ? '分开生产套装' : '套装'
}

// 行列按订单顺序去重，格子只来自已选规格。
export function matrixAxis(pairs:{row:string;column:string;rowLabel:string;columnLabel:string}[],axis:'row'|'column') {
  return [...new Map(pairs.map(pair=>[pair[axis],{key:pair[axis],label:axis==='row'?pair.rowLabel:pair.columnLabel}])).values()]
}

// 颜色、尺码必须同时命中同一子款，不能用上衣的颜色拼接下装的尺码。
export function matchesDimensions(items:ReadonlyArray<{colorId?:unknown;sizeId?:unknown}>,color?:string,size?:string) {
  return (!color && !size) || items.some(item=>
    (!color || String(item.colorId ?? '__none__')===color) &&
    (!size || String(item.sizeId ?? '__none__')===size))
}
