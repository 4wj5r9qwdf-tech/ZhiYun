/*
 * 文件版本：1.0.0
 * 文件用途：将物料计划需求分配到 PO 和来源色码。
 * 功能目的：精确换算计划准备总量，并确保分配后的来源数量合计与人工确认的目标量严格一致。
 * 设计思路：优先按当前计划量分配；当前均为零时使用 BOM 用量，完全缺少基数时拒绝猜测。
 * 实现方法：单位换算与分配均用大整数和十进制精度校验，累计分配并在末行收齐差额。
 * 关键约束：不使用浮点数；只改变调用方明确提供的来源，不混合其他物料组。
 * 依赖与引用：frontend/src/components/MaterialDemandWorkspace.vue；物料需求计划功能任务。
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
 * 文件用途：将物料计划需求分配到 PO 和来源色码。
 * 功能目的：精确换算计划准备总量，并确保分配后的来源数量合计与人工确认的目标量严格一致。
 * 设计思路：优先按当前计划量分配；当前均为零时使用 BOM 用量，完全缺少基数时拒绝猜测。
 * 实现方法：单位换算与分配均用大整数和十进制精度校验，累计分配并在末行收齐差额。
 * 关键约束：不使用浮点数；只改变调用方明确提供的来源，不混合其他物料组。
 * 依赖与引用：frontend/src/components/MaterialDemandWorkspace.vue；物料需求计划功能任务。
 * 初始开发人员、责任人：待确认；AI辅助工具：Codex；开发时间：2026-12-11；测试状态：见功能任务记录。
 */
const SCALE=100000000n
const decimal=/^\d+(?:\.\d{1,8})?$/
type Line={itemId:string;originalQuantity:unknown;plannedQuantity:unknown;unitPlaces?:number}
function units(value:unknown):bigint {
  const text=String(value ?? '').trim()
  if(!decimal.test(text)) throw new Error('计划数量必须为非负数，最多 8 位小数')
  const [whole,fraction='']=text.split('.')
  const result=BigInt(whole!)*SCALE+BigInt(fraction.padEnd(8,'0'))
  if(result>=10000000000000000n*SCALE) throw new Error('数量整数不能超过 16 位')
  return result
}
function format(value:bigint):string {
  const fraction=(value%SCALE).toString().padStart(8,'0').replace(/0+$/,'')
  return `${value/SCALE}${fraction?'.'+fraction:''}`
}
/** 按指定单位精确计算计划总量；输入和库存精度不足时明确拒绝，不自动取整。 */
export function convertManualTotal(value:unknown,factor:unknown,inputPlaces?:number,inventoryPlaces?:number):string {
  const text=String(value??'').trim(),conversion=String(factor??'').trim()
  if(!decimal.test(text) || !/^\d+(?:\.\d{1,12})?$/.test(conversion)) throw new Error('请填写有效的非负数量及固定换算系数')
  const [whole,fraction='']=text.split('.'),[factorWhole,factorFraction='']=conversion.split('.')
  const inputScale=Math.max(0,Math.min(8,Number.isInteger(inputPlaces)?Number(inputPlaces):8))
  const stockScale=Math.max(0,Math.min(8,Number.isInteger(inventoryPlaces)?Number(inventoryPlaces):8))
  if(fraction.replace(/0+$/,'').length>inputScale)throw new Error(`所选单位最多允许 ${inputScale} 位小数`)
  const factorInt=BigInt(factorWhole!+factorFraction)
  if(factorInt===0n)throw new Error('采购单位缺少有效的固定换算关系')
  const product=BigInt(whole!+fraction)*factorInt
  const scale=fraction.length+factorFraction.length
  const digits=product.toString().padStart(scale+1,'0')
  const raw=scale?`${digits.slice(0,-scale)}.${digits.slice(-scale)}`:digits
  const [resultWhole,resultFraction='']=raw.split('.')
  const exactFraction=resultFraction.replace(/0+$/,'')
  if(exactFraction.length>stockScale)throw new Error(`换算结果超过库存单位允许的 ${stockScale} 位小数`)
  const normalizedWhole=resultWhole!.replace(/^0+(?=\d)/,'')
  if(normalizedWhole.length>16)throw new Error('计划数量整数不能超过 16 位')
  return normalizedWhole+(exactFraction?'.'+exactFraction:'')
}
/** 针对单个 PO 的基础用量计算加备，数量按库存单位精度向上处理。 */
export function calculatePoPreparation(base:unknown,mode:'rate'|'fixed',input:unknown,places?:number):string {
  const quantity=units(base),value=units(input)
  const precision=Math.max(0,Math.min(8,Number.isInteger(places)?Number(places):8))
  const quantum=10n**BigInt(8-precision)
  let extra:bigint
  if(mode==='rate'){
    const denominator=100n*SCALE*quantum
    extra=((quantity*value+denominator-1n)/denominator)*quantum
  }else{
    if(value%quantum!==0n)throw new Error('固定加备量超过库存单位允许的小数位')
    extra=value
  }
  const result=quantity+extra
  if(result>=10000000000000000n*SCALE)throw new Error('计算结果整数不能超过 16 位')
  return format(result)
}
/** 按当前计划量分配目标总量；当前为零时按 BOM 用量分配。 */
export function distributeDemandTotal(lines:Line[],target:unknown):Map<string,string> {
  if(!lines.length) throw new Error('没有可分配的来源明细')
  const total=units(target)
  let weights=lines.map(line=>units(line.plannedQuantity))
  if(weights.every(value=>value===0n)) weights=lines.map(line=>units(line.originalQuantity))
  const weightSum=weights.reduce((sum,value)=>sum+value,0n)
  if(weightSum===0n && total!==0n) throw new Error('当前计划量和 BOM 用量均为零，请逐行调整')
  const places=Math.max(0,Math.min(8,Number.isInteger(lines[0]?.unitPlaces)?Number(lines[0]?.unitPlaces):8))
  // 目标量存在更细历史精度时保留所需位数；逐行向下计算，最后一行自然收齐尾差。
  let quantum=10n**BigInt(8-places)
  while(quantum>1n && total%quantum!==0n) quantum/=10n
  let cumulative=0n,allocated=0n
  return new Map(lines.map((line,index)=>{
    cumulative+=weights[index]!
    const through=weightSum===0n?0n:(total*cumulative/weightSum/quantum)*quantum
    const amount=through-allocated;allocated=through
    return [line.itemId,format(amount)]
  }))
}
