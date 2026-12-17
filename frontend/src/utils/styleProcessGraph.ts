/*
 * 文件版本：1.0.0
 * 文件用途：维护款式工艺节点顺序和关联
 * 功能目的：维护款式工艺节点顺序和关联
 * 设计思路：通过稳定键处理前序关系、工序分组与拆合
 * 实现方法：通过稳定键处理前序关系、工序分组与拆合
 * 关键约束：前序只指向更早节点，正式保存仍由服务端校验
 * 依赖与引用：Docs/规划/系统与流程/生产流程规划.md 第 15.4 节。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY，AI 辅助：Codex。修改时间：2026-12-14。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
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
/** 拆合只允许同工段同范围，部件和裁剪还需匹配实际关系或裁剪类型。 */
export function sameRoute(a: ProcessNode,b: ProcessNode) {
  if (a.stageId !== b.stageId || a.scope !== b.scope) return false
  if (a.scope === 'component') return a.relationId === b.relationId
  return a.scope !== 'cut' || a.cutTypeId === b.cutTypeId
}
/** 依次登记已出现节点。重复键或指向未出现节点的前序都会破坏可执行顺序。 */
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
  // 原路线之外的前序才能传给新节点。旧节点之间的连线随拆合重建。
  const removed = new Set(keys)
  const chosen = nodes.filter(node => removed.has(node.key))
  const predecessors = [...new Set(chosen.flatMap(node => node.predecessors).filter(key => !removed.has(key)))]
  const newNodes = created.map((node,index) => ({...node,predecessors:index === 0 ? predecessors : [created[index-1]!.key]}))
  const lastOld = chosen.at(-1)?.key
  const newExit = newNodes.at(-1)?.key
  // 保留未选节点的原相对顺序。旧后序指向新出口；无新出口时清除已移除的依赖。
  return nodes.flatMap(node => {
    if (removed.has(node.key)) return node.key === lastOld ? newNodes : []
    const next = [...new Set(node.predecessors.flatMap(key => removed.has(key) ? newExit ? [newExit] : [] : [key]))]
    return [{...node,predecessors:next}]
  })
}
