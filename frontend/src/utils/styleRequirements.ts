/*
 * 文件版本：1.0.0
 * 文件用途：款式工艺要求明细、批量松布设置、旧备份转换与现场提示。
 * 功能目的：按明细键预览松布变更，保留原有面料、附件和工序引用，单条和批量共用时长校验。
 * 设计思路：要求独立编号，工段负责分组。面料仅作为松布控制的适用范围，按物料规格和颜色判重。
 * 实现方法：要求独立编号，工段负责分组。面料仅作为松布控制的适用范围，按物料规格和颜色判重。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：StyleRequirementRules、StyleRequirementManage、OperationGuidance。维护责任 JY，Codex 辅助，2026-12-15。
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
// 文件用途：款式工艺要求明细、批量松布设置、旧备份转换与现场提示。
// 功能目的：按明细键预览松布变更，保留原有面料、附件和工序引用，单条和批量共用时长校验。
// 设计与实现：要求独立编号，工段负责分组。面料仅作为松布控制的适用范围，按物料规格和颜色判重。
// 依赖：StyleRequirementRules、StyleRequirementManage、OperationGuidance。维护责任 JY，Codex 辅助，2026-12-15。
// 验证见 Docs/功能任务/ZY-ERP-20261215-款式工艺要求.md。
export type Material = {
  key:string; materialId:string; variantId:string; colorId:string; materialName:string;
  spec:string; color:string; usageType:string; fabricCandidate:boolean
}
export type FabricState = 'pending'|'required'|'skip'
type Fabric = {material:Material; state:FabricState; hours?:string|number|null; note:string}
type Hint = {key:string; title:string; message:string; quality:string}
export type Attachment = {ossId:string;fileName:string;styleId:string}
export type TrialDimension = 'po'|'color'|'size'
export type TrialGroupMode = 'per_group'|'shared'
export type SewingInspectionTarget = 'operation'|'garment'
export type SewingInspection = { minDaily?:number; targets:SewingInspectionTarget[] }
export type RequirementEntry = {
  key:string; type:'fabric'|'hint'|'first_piece'|'sewing_inspection'; title:string; stageId?:string; stageName?:string
  message:string; quality:string; attention:string; prompt:'view'|'first'|'always'|'confirm'
  attachments:Attachment[]; materials:Material[]; state?:FabricState; hours?:string|number|null; trialQuantity?:number
  trialDimensions?:TrialDimension[]
  trialGroupMode?:TrialGroupMode
  sewingInspection?:SewingInspection
}
export type RequirementDraft = {name:string;remark:string;entries:RequirementEntry[]}
export type RequirementSummary = {id:string; requirementId:string; code:string; versionNo:number; name:string}
export type RequirementVersion = RequirementSummary & {entries:RequirementEntry[]}
export const promptOptions = [
  {value:'view',label:'随时查看'},{value:'first',label:'首次操作提示'},
  {value:'always',label:'每次操作提示'},{value:'confirm',label:'必须确认'},
]
export const fabricStates = [
  {value:'pending',label:'待确认'}, {value:'required',label:'需要松布'}, {value:'skip',label:'无需松布'},
]
export const fabricLabel = (fabric:Material) => [fabric.materialName,fabric.spec,fabric.color].filter(Boolean).join(' · ')
export const requirementTypes = [
  {value:'hint',label:'普通提示'},{value:'fabric',label:'松布控制'},{value:'first_piece',label:'首件确认'},
  {value:'sewing_inspection',label:'缝制巡检'},
]
export const typeLabel = (entry:RequirementEntry)=>requirementTypes.find(item=>item.value===entry.type)?.label ?? '普通提示'
export const trialDimensionOptions: { value:TrialDimension;label:string }[] = [
  {value:'po',label:'PO'},{value:'color',label:'颜色'},{value:'size',label:'尺码'},
]
export const trialGroupModes: {value:TrialGroupMode;label:string}[] = [
  {value:'per_group',label:'各组分别确认'},{value:'shared',label:'指定一组代表确认'},
]
// 空维度表示整单，旧记录同样按此口径展示。缺少组别方式时沿用各组分别确认。
export function trialScopeLabel(entry:RequirementEntry) {
  const dimensions=trialDimensionOptions.filter(option=>entry.trialDimensions?.includes(option.value))
  const group=entry.trialGroupMode==='shared'?'指定一组代表确认':'各组分别确认'
  return dimensions.length ? `${group} · 按${dimensions.map(option=>option.label).join(' + ')}` : `整单 · ${group}`
}
export function firstPieceTrialLabel(entry:RequirementEntry) {
  const scope=entry.trialDimensions?.length ? `${trialScopeLabel(entry)} · 每个组合试做`
    : entry.trialGroupMode==='shared' ? '整单 · 代表组试做' : '整单 · 每组试做'
  return `${scope} ${entry.trialQuantity} 件`
}
export const sewingInspectionTargets: {value:SewingInspectionTarget;label:string}[] = [
  {value:'operation',label:'工序在制品'},{value:'garment',label:'成衣'},
]
export function sewingInspectionTargetLabel(entry:RequirementEntry) {
  return sewingInspectionTargets.filter(option=>entry.sewingInspection?.targets.includes(option.value))
    .map(option=>option.label).join('、')
}
export function sewingInspectionLabel(entry:RequirementEntry) {
  return `每日至少巡检 ${entry.sewingInspection?.minDaily ?? '—'} 次`
}
export function promptLabel(entry:RequirementEntry) {
  if (entry.type==='first_piece') return trialScopeLabel(entry)
  if (entry.type==='sewing_inspection') return sewingInspectionTargetLabel(entry)
  return promptOptions.find(item=>item.value===entry.prompt)?.label ?? '随时查看'
}
export const entryLabel = (entry:RequirementEntry) => entry.title
export const controlLabel = (entry:RequirementEntry) => entry.state==='required'
  ? (entry.hours ? '静置 '+entry.hours+' 小时' : '待填静置时长')
  : entry.state==='skip' ? '无需松布' : '待确认'
export const newEntry = (key:string):RequirementEntry=>({
  key,type:'hint',title:'',message:'',quality:'',attention:'',prompt:'view',attachments:[],materials:[],
})

// 旧工艺方案已发布快照保留原始 fabric / hint，呈现时转换。旧键原样保留，避免历史反查失效。
export function readEntry(row:RequirementEntry|{key:string;fabric?:Fabric;hint?:Hint}):RequirementEntry {
  if ('materials' in row) return row
  const base=newEntry(row.key)
  if (row.fabric) {
    const {material,state,hours,note}=row.fabric
    return {...base,title:fabricLabel(material)+'松布要求',type:'fabric',state,hours,message:note,materials:[material]}
  }
  return {...base,...row.hint}
}
export function readDraft(doc:RequirementDraft|{name:string;remark:string;fabrics:Fabric[];hints:Hint[]}):RequirementDraft {
  if ('entries' in doc) return {...doc,entries:doc.entries.map(readEntry)}
  return {name:doc.name,remark:doc.remark,entries:[
    ...doc.fabrics.map(fabric=>readEntry({key:fabric.material.key,fabric})),
    ...doc.hints.map(hint=>readEntry({key:hint.key,hint})),
  ]}
}

// 同款同版本对每种面料只保留一条判定，编辑时自身已勾选的材料不算冲突。
export function materialOwners(rows:RequirementEntry[],except?:string) {
  const used=new Map<string,string>()
  for (const row of rows) if (row.type==='fabric' && row.key!==except) {
    for (const item of row.materials) used.set(item.key,row.title)
  }
  return used
}

// 单行草稿允许稍后填时长。批量覆盖和审核发布都必须先给出完整的静置时长。
export function hoursProblem(hours:RequirementEntry['hours']):string {
  const h=Number(hours)
  return h>0 && h<=99999 && /^\d+(\.\d{1,2})?$/.test(String(hours))
    ? '' : '请填写大于 0、最多 99999 且最多两位小数的静置小时数'
}

export type FabricBatch = {keys:string[];state:FabricState;hours?:string|number}
// 勾选的是整条要求，包含该行的全部颜色和规格。按键生成预览，应用前不写回草稿。
export function fabricBatchPreview(entries:RequirementEntry[],batch:FabricBatch) {
  const keys=new Set(batch.keys)
  const rows=entries.filter(row=>row.type==='fabric' && keys.has(row.key))
  const hours=batch.state==='required'?batch.hours:undefined
  const problem=batch.state==='required'?hoursProblem(hours):''
  // 24 和 24.00 表示相同时长，跳过未变化的行，避免制造无效修改。
  const changes=rows.filter(row=>row.state!==batch.state ||
    (hours==null ? row.hours!=null : Number(row.hours)!==Number(hours)))
  return {rows,changes,problem,hours}
}

export function entryProblem(row:RequirementEntry,others:RequirementEntry[],publishing=false):string {
  if (!row.title.trim()) return '请填写要求名称'
  // 试做件数与后端使用相同的整数范围，可以设为一件或一批。
  if (row.type==='first_piece') {
    const quantity=row.trialQuantity
    return quantity!=null && Number.isInteger(quantity) && quantity>0 && quantity<=2147483647 ? '' : '试做件数必须为正整数'
  }
  if (row.type==='sewing_inspection') {
    // 计的是已提交的巡检次数。现场抽查件数在执行记录中另录。
    const count=row.sewingInspection?.minDaily
    if (count==null || !Number.isInteger(count) || count<=0 || count>2147483647) return '每日最低巡检次数必须为正整数'
    if (!row.sewingInspection?.targets.length) return '请选择巡检对象'
    return ''
  }
  if (row.type==='hint') return row.message.trim() || row.quality.trim() || row.attention.trim() || row.attachments.length
    ? '' : '请填写操作要点、质量标准、注意事项或添加附件'
  if (!row.materials.length) return '请选择适用面料'
  const owners=materialOwners(others,row.key)
  for (const item of row.materials) {
    if (owners.has(item.key)) return fabricLabel(item)+' 已关联「'+owners.get(item.key)+'」'
    owners.set(item.key,row.title)
  }
  if (publishing && (!row.state || row.state==='pending')) return '请明确是否需要松布'
  if (row.state==='required' && (row.hours!=null || publishing)) {
    return hoursProblem(row.hours)
  }
  return ''
}

// 操作视图按录入顺序展示，同一张单切换版本时也按条目类型判断业务适用性。
export function canUseEntry(entry:RequirementEntry,action?:string) {
  return entry.type==='hint' || entry.type==='fabric' && (action==='relax' || action==='spread')
}

export type RequirementBom = {id:string;code:string;version:number;styleCode:string}
export type RequirementStage = {id:string;name:string}
export type EntryEdit = {row:RequirementEntry;original:string;bomId?:string;continued?:boolean}
