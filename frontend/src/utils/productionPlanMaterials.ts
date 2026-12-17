/*
 * 文件版本：1.7.0
 * 文件用途：生产计划物料明细的前端数据结构和数量汇总。
 * 功能目的：按来源追溯用料，精确显示数量并支持批量填日期。
 * 设计思路：物料计划复用 PO/交付批次键和项目已有十进制工具。
 * 实现方法：按选定来源合成批次，按 PO 剩余需求分配预计量，并将物料级工段写入其用料明细。
 * 关键约束：数量保留十进制精度，自动分配受供料来源和其他批次分配量约束。
 * 依赖与引用：./decimalDisplay.ts；Docs/功能任务/ZY-ERP-20261207-生产计划.md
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
 * 文件用途：生产计划物料明细的前端数据结构和数量汇总。
 * 文件版本：1.7.0
 * 功能目的：按来源追溯用料，精确显示数量并支持批量填日期。
 * 设计思路：物料计划复用 PO/交付批次键和项目已有十进制工具。
 * 实现方法：按选定来源合成批次，按 PO 剩余需求分配预计量，并将物料级工段写入其用料明细。
 * 关键约束：数量保留十进制精度，自动分配受供料来源和其他批次分配量约束。
 * 依赖与引用：./decimalDisplay.ts；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间：2026-12-08
 * 最近修改时间：2026-12-12
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261212-为分 PO 排期计算预计齐料日
 * 最近测试时间、测试人员及结果：见任务文档。
 */
import { sumDecimal } from './decimalDisplay.ts'

export type PlanSource = { poNumber: string; deliveryIndex?: number | null }
export type PlanningMethod = 'quantity'|'material'
export type EstimatedSupply = {key:string;customer?:string|null;purchase?:string|null}
export type CapacitySuggestion = {target:PlanSource;lineKey:string;label:string;targetQuantity:number;production:number}
export type CapacityResult = {
  lines:CapacitySuggestion[]
  shortages:{key:string;customer:string;purchase:string;mixed:string;unverified:boolean}[]
}
export type CapacityRequest = {supplies:EstimatedSupply[];strategy:'priority'|'ratio';priority:PlanSource[]}
export type MaterialSupply = 'customer' | 'purchase' | 'mixed'
export type ArrivalSupply = Exclude<MaterialSupply, 'mixed'>
export type MaterialNeed = { target: PlanSource; supply: MaterialSupply; quantity: string }
export type ArrivalUnit = {
  unitId:string; name:string; mode:'FIXED'|'VARIABLE'; inventoryFactor?:string|null; purchase:boolean; usage:boolean
}
export type BatchEntry = {unitId:string; quantity?:string|null; estimatedInventoryQuantity?:string|null}
export type MaterialBatch = {
  batchKey?: string | null
  date?: string | null
  supply?: ArrivalSupply | null
  quantity?: string | null
  allocations: {target: PlanSource;quantity?: string | null}[]
  entry?:BatchEntry|null
}
export type MaterialArrangement = { key: string; stageKey?: string | null; batches: MaterialBatch[] }
export type PlanMaterialRow = {
  key: string; material: string; spec: string; color: string; unit: string; category: string
  suggestedStage?: string; required: string; needs: MaterialNeed[]; bomVersions: string[]
}
/** id 为 BOM 单据主键，version 为实际版本；旧快照可能没有展示资料。 */
export type PlanBomReference = {id:string; version:string; styleCode:string; styleName:string}
export type PlanMaterialPreview = {
  rows: PlanMaterialRow[]
  issues: {target: PlanSource; message: string}[]
  schedules: {target: PlanSource; ready?: string; risks: string[]}[]
  materialReady?: Record<string,string>
  basis: string
  units?: Record<string,ArrivalUnit[]>
  bomReferences?: Record<string,PlanBomReference>
}
export type ArrivalMaterial = { key:string; material:string; category:string; rows:PlanMaterialRow[] }
export type ArrivalBatchLine = Omit<MaterialBatch,'batchKey'|'date'|'supply'> & { rowKey:string; automatic:boolean }
export type ArrivalBatchDraft = {
  key:string; batchKey?:string; date?:string|null; supply?:ArrivalSupply|null; lines:ArrivalBatchLine[]
}

export const materialSupplyLabels: Record<MaterialSupply,string> = { customer:'客供', purchase:'自采', mixed:'客供＋自采' }
export function planSourceKey(source: PlanSource) { return JSON.stringify([source.poNumber,source.deliveryIndex??null]) }
export function planSourceLabel(source: PlanSource) {
  return source.deliveryIndex==null ? source.poNumber : `${source.poNumber} · 第 ${source.deliveryIndex+1} 批`
}
export function totalMaterialQuantity(values: (string | null | undefined)[]) { return sumDecimal(values.map(value=>value||'0')) || '0' }

/** 后端键为物料 ID、规格 ID、颜色 ID、库存单位 ID。展示分组只取物料 ID，保存仍用完整键。 */
export function arrivalMaterialGroupKey(row:PlanMaterialRow) {
  return row.key.split(':',1)[0] || row.key
}

/** 主表按物料档案汇总，颜色、规格与单位仍由原始需求行承载。 */
export function groupArrivalMaterials(rows:PlanMaterialRow[]):ArrivalMaterial[] {
  const groups=new Map<string,ArrivalMaterial>()
  for(const row of rows) {
    const key=arrivalMaterialGroupKey(row)
    const group=groups.get(key)
    if(group) group.rows.push(row)
    else groups.set(key,{key,material:row.material,category:row.category,rows:[row]})
  }
  return [...groups.values()].sort((left,right)=>left.material.localeCompare(right.material,'zh-CN',{numeric:true}))
}

/** 区分经办人已设置的工段与排期实际使用的工段。未设置的明细按 BOM 建议回退。 */
export function readMaterialStage(rows:PlanMaterialRow[],byKey:ReadonlyMap<string,MaterialArrangement>) {
  const saved=new Set(rows.map(row=>byKey.get(row.key)?.stageKey || undefined))
  const effective=new Set(rows.map(row=>byKey.get(row.key)?.stageKey || row.suggestedStage))
  return {
    savedStage:saved.size===1?[...saved][0]:undefined,
    effectiveStage:effective.size===1?[...effective][0]:undefined,
    mixed:effective.size>1,
  }
}

/** 工段选一次即覆盖整种物料，沿用每条明细原有的到料批次。 */
export function materialStageChanges(rows:PlanMaterialRow[],byKey:ReadonlyMap<string,MaterialArrangement>,
                                     stageKey:string|null):MaterialArrangement[] {
  return rows.flatMap(row=>{
    const existing=byKey.get(row.key)
    if((existing?.stageKey || null)===stageKey) return []
    return [{key:row.key,stageKey,batches:existing?.batches || []}]
  })
}

/** 重算新带出的规格和颜色继承原物料统一设置。旧单分开设置的工段按原明细回读。 */
export function carryMaterialStages(previousRows:PlanMaterialRow[],nextRows:PlanMaterialRow[],
                                    arrangements:MaterialArrangement[]):MaterialArrangement[] {
  const original=new Map(arrangements.map(row=>[row.key,row]))
  const stageByMaterial=new Map(groupArrivalMaterials(previousRows).map(material=>
    [material.key,readMaterialStage(material.rows,original).savedStage]))
  const active=new Set(nextRows.map(row=>row.key))
  // 只填写了工段的失效行可直接移除。已有日期、数量或分配的批次继续提示人工核对。
  const retained=arrangements.filter(row=>active.has(row.key) || row.batches.length)
  for(const row of nextRows) {
    const stageKey=stageByMaterial.get(arrivalMaterialGroupKey(row))
    if(stageKey && !original.has(row.key)) retained.push({key:row.key,stageKey,batches:[]})
  }
  return retained
}

/** 开发环境可能通过普通 HTTP 访问，批次键使用浏览器支持的随机字节生成。 */
export function newArrivalBatchKey() {
  return Array.from(globalThis.crypto.getRandomValues(new Uint8Array(16)),value=>value.toString(16).padStart(2,'0')).join('')
}

/** 构建弹窗批次。历史记录没有共用批次标识，各自保留原批次和日期。 */
export function readArrivalBatches(rows:PlanMaterialRow[],arrangements:MaterialArrangement[]):ArrivalBatchDraft[] {
  const byRow=new Map(arrangements.map(row=>[row.key,row]))
  const groups=new Map<string,ArrivalBatchDraft>()
  for(const row of rows) {
    for(const [index,item] of (byRow.get(row.key)?.batches||[]).entries()) {
      const key=item.batchKey || `legacy:${row.key}:${index}`
      let group=groups.get(key)
      if(!group) {
        group={key,batchKey:item.batchKey||undefined,date:item.date,supply:item.supply,lines:[]}
        groups.set(key,group)
      }
      // 模态编辑数据独立复制，切换颜色规格或取消时不会改动已存的批次分配。
      group.lines.push({rowKey:row.key,quantity:item.quantity,entry:item.entry?{...item.entry}:undefined,
        allocations:item.allocations.map(allocation=>({...allocation,target:{...allocation.target}})),
        automatic:!item.allocations.some(allocation=>allocation.quantity!=null)})
    }
  }
  return [...groups.values()]
}

/** 导出仍按完整物料明细键保存，批次标识只把同一次预计到料的多个明细关联起来。 */
export function writeArrivalBatches(batchDrafts:ArrivalBatchDraft[]):Map<string,MaterialBatch[]> {
  const byRow=new Map<string,MaterialBatch[]>()
  for(const batch of batchDrafts) {
    for(const line of batch.lines) {
      if(!batch.date && line.quantity==null && line.entry?.quantity==null &&
        !line.allocations.some(allocation=>allocation.quantity!=null)) continue
      const detail:MaterialBatch={batchKey:batch.batchKey,date:batch.date,supply:batch.supply,quantity:line.quantity,
        entry:line.entry,allocations:line.allocations}
      const existing=byRow.get(line.rowKey)
      if(existing) existing.push(detail)
      else byRow.set(line.rowKey,[detail])
    }
  }
  return byRow
}

/** 固定单位乘积用整数运算保留小数；按实际换算的单位使用经办人填写的预计库存量。 */
export function inventoryQuantityForEntry(entry:BatchEntry,unit:ArrivalUnit):string|null {
  if(entry.quantity==null || !/^\d+(?:\.\d+)?$/.test(entry.quantity)) return null
  if(unit.mode==='VARIABLE') return entry.estimatedInventoryQuantity ?? null
  const factor=unit.inventoryFactor||''
  if(!/^\d+(?:\.\d+)?$/.test(factor)) return null
  const [quantityWhole,quantityDecimal='']=entry.quantity.split('.')
  const [factorWhole,factorDecimal='']=factor.split('.')
  const product=BigInt(quantityWhole!+quantityDecimal)*BigInt(factorWhole!+factorDecimal)
  const scale=quantityDecimal.length+factorDecimal.length
  if(!scale) return product.toString()
  const digits=product.toString().padStart(scale+1,'0')
  return digits.slice(0,-scale)+('.'+digits.slice(-scale)).replace(/\.?0+$/,'')
}

function remainingQuantity(quantity:string, used:string) {
  const result=totalMaterialQuantity([quantity,'-'+used])
  return result.startsWith('-')?'0':result
}

export type ScheduledMaterial = { name:string; stageKey?:string; readyDate?:string }

/** 预计齐料只计入本 PO 或交付批次已定日期、已定供料来源的实际分配。 */
export function scheduledMaterials(preview:PlanMaterialPreview, arrangements:MaterialArrangement[], target:PlanSource):ScheduledMaterial[] {
  const targetKey=planSourceKey(target)
  const byMaterial=new Map(arrangements.map(row=>[row.key,row]))
  return preview.rows.flatMap(row=>{
    const needs=row.needs.filter(need=>planSourceKey(need.target)===targetKey)
    if(!needs.length) return []
    const arrangement=byMaterial.get(row.key)
    const required=(supply:MaterialSupply)=>totalMaterialQuantity(needs.filter(need=>need.supply===supply).map(need=>need.quantity))
    const customerNeed=required('customer'),purchaseNeed=required('purchase'),mixedNeed=required('mixed')
    const batches=(arrangement?.batches||[]).filter(batch=>batch.date && batch.supply && batch.quantity!=null)
      .sort((left,right)=>left.date!.localeCompare(right.date!))
    let customer='0',purchase='0',readyDate:string|undefined
    for(const batch of batches) {
      const amount=totalMaterialQuantity(batch.allocations
        .filter(item=>planSourceKey(item.target)===targetKey).map(item=>item.quantity))
      if(amount==='0') continue
      if(batch.supply==='customer') customer=totalMaterialQuantity([customer,amount])
      else purchase=totalMaterialQuantity([purchase,amount])
      // 与服务端一致，先满足纯客供与纯自采，再由两种来源的剩余分配覆盖混合用料。
      if(remainingQuantity(customerNeed,customer)!=='0' || remainingQuantity(purchaseNeed,purchase)!=='0') continue
      const mixedCovered=totalMaterialQuantity([remainingQuantity(customer,customerNeed),remainingQuantity(purchase,purchaseNeed)])
      if(remainingQuantity(mixedNeed,mixedCovered)==='0') {
        readyDate=batch.date!
        break
      }
    }
    return [{name:[row.material,row.spec,row.color].filter(Boolean).join(' · '),
      stageKey:arrangement?.stageKey ?? row.suggestedStage,readyDate}]
  })
}

/** 按原需求顺序给本批所选 PO 分配。其他批次的占用先扣除，余量留在本批。 */
export function allocateMaterialBatch(needs:MaterialNeed[],batch:MaterialBatch,reserved:MaterialBatch[]):MaterialBatch['allocations'] {
  const source=batch.supply
  if(!source || batch.quantity==null) return batch.allocations.map(({target})=>({target}))

  const selected=new Set(batch.allocations.map(item=>planSourceKey(item.target)))
  const byTarget=new Map<string,MaterialNeed[]>()
  for(const need of needs) {
    const key=planSourceKey(need.target)
    if(!selected.has(key)) continue
    const lines=byTarget.get(key)
    if(lines) lines.push(need)
    else byTarget.set(key,[need])
  }
  let available=remainingQuantity(batch.quantity,'0')
  return [...byTarget.entries()].map(([key,lines])=>{
    const required=(supply:MaterialSupply)=>totalMaterialQuantity(lines.filter(line=>line.supply===supply).map(line=>line.quantity))
    const assigned=(supply:ArrivalSupply|null)=>totalMaterialQuantity(reserved
      .filter(other=>(other.supply??null)===supply)
      .flatMap(other=>other.allocations.filter(item=>planSourceKey(item.target)===key).map(item=>item.quantity)))
    const customerUsed=assigned('customer'),purchaseUsed=assigned('purchase')
    const customerNeed=required('customer'),purchaseNeed=required('purchase')
    // 先保留纯客供和纯自采的额度，两种来源超过各自额度的部分才占用混合需求。
    // 其他批次尚未确定来源的分配先保留在混合额度里，避免新批再次占用同一需求。
    const mixedUsed=totalMaterialQuantity([
      remainingQuantity(customerUsed,customerNeed),remainingQuantity(purchaseUsed,purchaseNeed),assigned(null),
    ])
    const ownRemaining=source==='customer'
      ?remainingQuantity(customerNeed,customerUsed)
      :remainingQuantity(purchaseNeed,purchaseUsed)
    const demand=totalMaterialQuantity([ownRemaining,remainingQuantity(required('mixed'),mixedUsed)])
    const quantity=totalMaterialQuantity([available,'-'+demand]).startsWith('-')?available:demand
    available=remainingQuantity(available,quantity)
    return {target:lines[0]!.target,quantity}
  })
}

/** 按供料要求拆分默认批次，共用的到料日期只填一次，数量仍分到每个 PO。 */
export function materialBatchesForDate(needs: MaterialNeed[], date: string): MaterialBatch[] {
  const bySupply = new Map<MaterialSupply,MaterialNeed[]>()
  for (const need of needs) {
    const existing=bySupply.get(need.supply)
    if(existing) existing.push(need)
    else bySupply.set(need.supply,[need])
  }
  return [...bySupply].map(([supply, lines])=>({
    date,
    supply:supply==='mixed'?undefined:supply,
    quantity:totalMaterialQuantity(lines.map(line=>line.quantity)),
    allocations:lines.map(line=>({target:line.target,quantity:line.quantity})),
  }))
}
