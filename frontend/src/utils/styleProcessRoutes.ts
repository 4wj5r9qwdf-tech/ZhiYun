/**
 * 文件用途：为工艺编排、整款总览和工艺画布提供统一的裁剪构成分组。
 * 功能目的：区分不同裁剪类型下的同名部件，保留空部件与无法匹配的旧工序。
 * 设计思路：先按构成建立所有分组，再按唯一关系标识归入工序，不按名称判断归属。
 * 实现方法：各视图只引用原节点，分组与分包展示均不重排或改写方案。
 * 依赖与引用：styleProcessGraph.ts、款式工艺方案 API。2026-12-15，Codex 辅助。
 */
import type { ProcessNode } from './styleProcessGraph'

type Piece = { id:string; name:string; quantity:number; bundleId?:string; bundleName?:string }
export type ProcessArea = {
  id:string; cutTypeId:string; cutTypeName:string; componentId?:string; componentName:string
  selectable:boolean; cutTypeEnabled:boolean; pieces?:Piece[]
}
export type ProcessRoute = {
  key:string; title:string; area?:ProcessArea; typeId?:string; nodes:ProcessNode[]
}
export type ProcessGroup = {key:string; title:string; routes:ProcessRoute[]; count:number}

export function processRoutes(areas: ProcessArea[], nodes: ProcessNode[]) {
  const groups = new Map<string,ProcessGroup>()
  const routes = new Map<string,ProcessRoute>()
  const owners = new Map<string,ProcessGroup>()
  function add(group:ProcessGroup,route:ProcessRoute) {
    group.routes.push(route)
    routes.set(route.key,route)
    owners.set(route.key,group)
  }
  for (const area of areas) {
    const id = area.cutTypeId
    let group = groups.get(id)
    if (!group) {
      group = {key:id,title:area.cutTypeName,routes:[],count:0}
      groups.set(id,group)
      // 裁床、布卷上的操作属于整个裁剪类型，只列一次。
      add(group,{key:'cut:'+id,title:'本类裁剪',typeId:id,nodes:[]})
    }
    add(group,{key:'part:'+area.id,title:area.componentName,typeId:id,area,nodes:[]})
  }
  const shared:ProcessGroup = {key:'shared',title:'整款通用',routes:[],count:0}
  groups.set(shared.key,shared)
  add(shared,{key:'cut',title:'通用裁剪',nodes:[]})
  add(shared,{key:'garment',title:'整衣工序',nodes:[]})
  for (const node of nodes) {
    const key = node.scope === 'component' ? 'part:'+node.relationId
      : node.scope === 'cut' && node.cutTypeId ? 'cut:'+node.cutTypeId : node.scope
    // 跨款复制、构成变更或旧快照缺失时，单独展示待匹配节点，防止误作整衣工序。
    if (!routes.has(key) && !routes.has('unmatched')) {
      const group:ProcessGroup = {key:'unmatched',title:'待匹配',routes:[],count:0}
      groups.set(group.key,group)
      add(group,{key:'unmatched',title:'待匹配工序',nodes:[]})
    }
    const route = routes.get(key) ?? routes.get('unmatched')!
    route.nodes.push(node)
    owners.get(route.key)!.count++
  }
  return {groups:[...groups.values()],routes,owners}
}

/** 仅在具有完整包标识的快照中还原分包，不能拿当前构成补历史。 */
export function processBundles(area:ProcessArea) {
  if (!area.pieces?.length || area.pieces.some(piece=>!piece.bundleId)) return []
  const bundles = new Map<string,Piece[]>()
  for (const piece of area.pieces) {
    const id = piece.bundleId!
    if (!bundles.has(id)) bundles.set(id,[])
    bundles.get(id)!.push(piece)
  }
  let number = 0
  return [...bundles].map(([id,pieces])=>{
    // 与裁剪构成一致，手工命名的合包也占序号，独立分包不占。
    if (pieces.length > 1) number++
    const name = pieces.length === 1 ? '独立分包' : pieces[0]!.bundleName || `${area.componentName}裁片包${number}`
    return {id,name,pieces}
  })
}
