/*
 * 文件版本：1.0.0
 * 文件用途：从生产计划色码快照构建规格筛选和承接量批量校验。
 * 功能目的：让同色、同尺码和同一色码组合可以安全地单独设置投产明细。
 * 设计思路：筛选只改变可见范围；承接上限按订单规格及交付批次分别核对。
 * 实现方法：复用保存时的来源主键，套装按子款配套匹配，批量承接先计算全部候选再写草稿。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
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
 * 文件用途：从生产计划色码快照构建规格筛选和承接量批量校验。
 * 文件版本：1.0.0
 * 功能目的：让同色、同尺码和同一色码组合可以安全地单独设置投产明细。
 * 设计思路：筛选只改变可见范围；承接上限按订单规格及交付批次分别核对。
 * 实现方法：复用保存时的来源主键，套装按子款配套匹配，批量承接先计算全部候选再写草稿。
 * 依赖与引用：frontend/src/views/ProductionPlanManage.vue；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间、最近修改时间：2026-12-08
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261208-生产计划按颜色尺码设定
 * 最近测试时间、测试人员及结果：见任务文档。
 */
import { PLAN_LINE_QUANTITY_LIMIT } from './productionPlanExtra.ts'

type Dimension = 'color' | 'size'
type Specification = { colorId?:string; colorName?:string; sizeId?:string; sizeName?:string }
export type PlanSpecification = Specification & {
  setSpecColorName?:string; setSpecSizeName?:string; children?:Specification[]
}
export type SpecificationFilters = Partial<Record<Dimension,string>>

function candidates(line:PlanSpecification):Specification[] {
  // 套装保持整套明细，同一行的筛选条件落在一个子款配套上。旧快照缺配套时使用原显示名称。
  return line.children?.length ? line.children : [{
    colorId:line.colorId,colorName:line.colorName || line.setSpecColorName,
    sizeId:line.sizeId,sizeName:line.sizeName || line.setSpecSizeName,
  }]
}
function specOption(value:Specification, dimension:Dimension) {
  const id=value[`${dimension}Id`]
  const name=value[`${dimension}Name`]
  return {
    value:id ? `id:${id}` : name ? `name:${name}` : 'unset',
    label:name || (id ? `规格 ${id}` : dimension==='color'?'无颜色':'无尺码'),
  }
}
export function specificationOptions(lines:PlanSpecification[],dimension:Dimension) {
  const options=new Map<string,string>()
  for(const line of lines) {
    for(const item of candidates(line)) {
      const {value,label}=specOption(item,dimension)
      options.set(value,label)
    }
  }
  return [...options].map(([value,label])=>({value,label}))
}
export function matchesSpecification(line:PlanSpecification, filters:SpecificationFilters) {
  if(!filters.color && !filters.size) return true
  return candidates(line).some(item=>
    (!filters.color || specOption(item,'color').value===filters.color) &&
    (!filters.size || specOption(item,'size').value===filters.size))
}

type CommitmentLine = { lineKey:string; committed?:number; extra?:number; available?:number; orderAvailable?:number }
type CommitmentGroup = { poNumber:string; lines:CommitmentLine[] }

/** 零承接释放本行份额，并清除同一行已有加裁。其他规格的原加裁继续参与投产边界校验。 */
export function calculatePlanCommitment(input:string, targets:CommitmentLine[], groups:CommitmentGroup[]) {
  const quantity=Number(input)
  if(!/^\d+$/.test(input) || !Number.isSafeInteger(quantity) || quantity>PLAN_LINE_QUANTITY_LIMIT) {
    throw new Error('本单承接须填写 0 至 1000 万之间的整数')
  }
  if(!targets.length) throw new Error('请选择要设定的规格')
  const selected=new Set(targets)
  const totals=new Map<string,number>()
  const limits=new Map<string,number>()
  for(const group of groups) {
    for(const line of group.lines) {
      const key=JSON.stringify([group.poNumber,line.lineKey])
      const replace=selected.has(line)
      const next=replace?quantity:line.committed||0
      if(replace) {
        // 可承接量已扣其他计划占用；本单多个交付批次还要合计核对订单规格上限。
        if(next>(line.available??0)) throw new Error('部分规格超过本交付批次可承接数量')
        const production=next===0?0:next+(line.extra||0)
        if(production<0 || production>PLAN_LINE_QUANTITY_LIMIT) {
          throw new Error('部分规格与原加裁量合计后，投产数量超出 0 至 1000 万')
        }
        if(line.orderAvailable!=null) limits.set(key,Math.min(line.orderAvailable,limits.get(key)??Infinity))
      }
      totals.set(key,(totals.get(key)||0)+next)
    }
  }
  for(const [key,limit] of limits) {
    if((totals.get(key)||0)>limit) throw new Error('同一 PO 各交付批次承接合计超过订单规格可承接数量')
  }
  return quantity
}
