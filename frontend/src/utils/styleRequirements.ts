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
export type RequirementEntry = {
  key:string; type:'fabric'|'hint'; title:string; stageId?:string; stageName?:string
  message:string; quality:string; attention:string; prompt:'view'|'first'|'always'|'confirm'
  attachments:Attachment[]; materials:Material[]; state?:FabricState; hours?:string|number|null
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
export const typeLabel = (entry:RequirementEntry)=>entry.type==='fabric'?'松布控制':'普通提示'
export const promptLabel = (entry:RequirementEntry)=>promptOptions.find(item=>item.value===entry.prompt)?.label ?? '随时查看'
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
  return entry.type==='hint' || action==='relax' || action==='spread'
}

export type RequirementBom = {id:string;code:string;version:number;styleCode:string}
export type RequirementStage = {id:string;name:string}
export type EntryEdit = {row:RequirementEntry;original:string;bomId?:string;continued?:boolean}
