/**
 * 款式工艺路线的顺序校验和工序拆合。列表、画布与后台保存共用同一业务约束。
 * 依赖：Docs/规划/系统与流程/生产流程规划.md 第 15.4 节。
 * 维护责任：JY，AI 辅助：Codex。修改时间：2026-12-14。
 */
import type { RequirementEntry } from './styleRequirements'

export type Price = { mode:'time'|'count'; unit:string; quantitySource:string; rate?:string|number }
// 2026-12-15，Codex：工艺版本保存时由服务端按档案 ID 识别，旧版本允许没有关联快照。
export type BusinessIdentity = { businessRoles?: {key:string;name:string}[]; businessAction?: {key:string;name:string;usage:string} }
export type ProcessNode = BusinessIdentity & {
  key:string; operationId:string; operationCode:string; operationName:string
  stageId:string; stageName:string; stageOrder:number
  scope:'cut'|'component'|'garment'; relationId?:string; componentName?:string; cutTypeId?:string; cutTypeName?:string
  execution:'manual'|'hanger'; reportTarget?:string; quantityBasis:string; standardMinutes?:string|number
  report:boolean; accounting:'person'|'team'; predecessors:string[]; prices:Price[]
  equipment:string; instruction:string; quality:string
  requirementKeys?:string[]; requirements?:RequirementEntry[]
}
export type ProcessChange = {action:string;from:string[];to:string[];detail:string}
export function processKey() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, '0')).join('')
}
export function areaLabel(node: ProcessNode) {
  if (node.scope === 'cut') return node.cutTypeName || '通用裁剪'
  if (node.scope === 'garment') return '整衣'
  return node.relationId ? [node.cutTypeName,node.componentName].filter(Boolean).join(' / ') : '待匹配部件'
}
export function sameRoute(a: ProcessNode,b: ProcessNode) {
  if (a.stageId !== b.stageId || a.scope !== b.scope) return false
  if (a.scope === 'component') return a.relationId === b.relationId
  return a.scope !== 'cut' || a.cutTypeId === b.cutTypeId
}
export function graphError(nodes: ProcessNode[]) {
  const earlier = new Set<string>()
  for (const node of nodes) {
    if (earlier.has(node.key)) return '路线中存在重复的工序节点'
    if (node.predecessors.some(key => !earlier.has(key))) {
      return `${node.operationName}的前序需要排在这道工序之前，请先调整前序关系`
    }
    earlier.add(node.key)
  }
  return ''
}
/** 新序列先继承外部前序，拆分时依次连线，已有后序改指向新序列最后一道。 */
export function transformNodes(nodes: ProcessNode[], keys: string[], created: ProcessNode[]) {
  const removed = new Set(keys)
  const chosen = nodes.filter(node => removed.has(node.key))
  const predecessors = [...new Set(chosen.flatMap(node => node.predecessors).filter(key => !removed.has(key)))]
  const newNodes = created.map((node,index) => ({...node,predecessors:index === 0 ? predecessors : [created[index-1]!.key]}))
  const lastOld = chosen.at(-1)?.key
  const newExit = newNodes.at(-1)?.key
  return nodes.flatMap(node => {
    if (removed.has(node.key)) return node.key === lastOld ? newNodes : []
    const next = [...new Set(node.predecessors.flatMap(key => removed.has(key) ? newExit ? [newExit] : [] : [key]))]
    return [{...node,predecessors:next}]
  })
}
