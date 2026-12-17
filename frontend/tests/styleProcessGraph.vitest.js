/*
 * 文件版本：1.0.0
 * 文件用途：验证工艺节点顺序和裁片分组
 * 功能目的：验证工艺节点顺序和裁片分组
 * 设计思路：构造异态路线和快照测试前序、分组及空部件
 * 实现方法：构造异态路线和快照测试前序、分组及空部件
 * 关键约束：合成数据只验证前端逻辑，正式保存校验由后端覆盖
 * 依赖与引用：frontend/src/utils/styleProcessGraph.ts。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY；AI 辅助：Codex；修改时间：2026-12-15。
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
 * 回归款式工艺草稿的前序变化、裁剪类型分组、空部件及裁片包快照。
 * 依赖：frontend/src/utils/styleProcessGraph.ts。
 * 维护责任：JY；AI 辅助：Codex；修改时间：2026-12-15。
 */
import { processBundles, processRoutes } from '../src/utils/styleProcessRoutes'
import { describe, expect, it } from 'vitest'
import { graphError, sameRoute, transformNodes } from '../src/utils/styleProcessGraph'

function operation(key, predecessors = [], relationId = 'sleeve') {
  return { key, operationName: key, predecessors, stageId: 'sewing', scope: 'component', relationId }
}

describe('款式工艺路线和前序', () => {
  it('只拆分对应节点，顺序串联并更新原后序引用', () => {
    const route = [operation('A'), operation('B', ['A']), operation('C', ['B'])]
    const result = transformNodes(route, ['B'], [operation('B1'), operation('B2')])
    expect(result.map(node => [node.key, node.predecessors])).toEqual([
      ['A', []], ['B1', ['A']], ['B2', ['B1']], ['C', ['B2']],
    ])
    expect(route[2].predecessors).toEqual(['B'])
    expect(graphError(result)).toBe('')
  })

  it('合并工序继承不同的外部前序，原后序去重', () => {
    const route = [operation('A'), operation('B'), operation('C', ['A']), operation('D', ['B', 'C']), operation('E', ['C', 'D'])]
    const result = transformNodes(route, ['C', 'D'], [operation('CD')])
    expect(result[2].predecessors).toEqual(['A', 'B'])
    expect(result[3].predecessors).toEqual(['CD'])
    expect(graphError(result)).toBe('')
  })

  it('发现合并跨过另一道依赖工序形成的逆序', () => {
    const route = [operation('A'), operation('B', ['A']), operation('C', ['B'])]
    const result = transformNodes(route, ['A', 'C'], [operation('AC')])
    expect(graphError(result)).toContain('B的前序')
  })

  it('同一裁剪工段的面布、里布和通用裁剪使用独立路线', () => {
    const fabric = {...operation('F'), scope:'cut', stageId:'cutting', cutTypeId:'fabric'}
    expect(sameRoute(fabric, {...fabric,key:'F2'})).toBe(true)
    expect(sameRoute(fabric, {...fabric,cutTypeId:'lining'})).toBe(false)
    expect(sameRoute(fabric, {...fabric,cutTypeId:undefined})).toBe(false)
  })

  it('删除时只移除对应前序，识别不同部件路线', () => {
    const route = [operation('A'), operation('B'), operation('C', ['B', 'A'], 'collar')]
    expect(transformNodes(route, ['B'], [])[1].predecessors).toEqual(['A'])
    expect(sameRoute(route[0], route[2])).toBe(false)
  })
})


describe('整款工艺分组与分包快照',()=>{
  const areas = [
    {id:'a',cutTypeId:'face',componentName:'大身'},
    {id:'b',cutTypeId:'lining',componentName:'大身'},
    {id:'c',cutTypeId:'lining',componentName:'帽子'},
  ]
  it('两种大身不混用；只绑定裁剪类型的工序独立展示，空部件仍在构成中',()=>{
    const nodes = [{...operation('裁剪'),scope:'cut',cutTypeId:'face'},operation('面肩',[],'a'),operation('里肩',['面肩'],'b')]
    const {groups,routes}=processRoutes(areas,nodes)
    expect(groups.map(g=>g.count)).toEqual([2,1,0])
    expect(routes.get('part:a').nodes).toEqual([nodes[1]])
    expect(routes.get('part:b').nodes[0]).toBe(nodes[2])
    expect(routes.get('part:c').nodes).toEqual([])
    expect(routes.get('cut:face').nodes).toEqual([nodes[0]])
    expect(nodes[2].predecessors).toEqual(['面肩'])
  })
  it('通用裁剪、整衣和跨款待匹配各自可定位，每个节点只出现一次',()=>{
    const nodes=[{...operation('铺布'),scope:'cut'},{...operation('烫'),scope:'garment'},operation('缝',[],'旧部件')]
    const {groups,routes}=processRoutes([],nodes)
    expect(groups.map(g=>g.key)).toEqual(['shared','unmatched'])
    expect([...routes.values()].flatMap(r=>r.nodes)).toEqual(nodes)
    expect(routes.get('unmatched').nodes[0]).toBe(nodes[2])
  })
  it('同名包按标识拆开，独立分包不占合包编号，旧快照不推断包名',()=>{
    const piece=(bundleId,bundleName)=>({bundleId,bundleName})
    const area={componentName:'帽子',pieces:[piece('a'),piece('b','配套'),piece('b'),piece('c'),piece('c')]}
    expect(processBundles(area).map(b=>b.name)).toEqual(['独立分包','配套','帽子裁片包2'])
    expect(processBundles({...area,pieces:[{}]})).toEqual([])
  })
})
