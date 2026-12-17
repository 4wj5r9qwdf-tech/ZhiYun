/*
 * 文件版本：1.0.0
 * 文件用途：验证公共树面板的层级转换和搜索结果。
 * 功能目的：防止搜索时丢失祖先路径、误隐藏父节点的下级或改写原始数据。
 * 设计思路：用多层数据覆盖子级、父级、大小写和空结果。
 * 实现方法：使用 Node 内置测试器调用树转换与筛选函数。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/treePanel.ts
 * 初始开发人员：JY
 * 初始开发时间：2026-12-09
 * 当前责任人：JY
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
 * 文件用途：验证公共树面板的层级转换和搜索结果。
 * 文件版本：1.0.0
 * 功能目的：防止搜索时丢失祖先路径、误隐藏父节点的下级或改写原始数据。
 * 设计思路：用多层数据覆盖子级、父级、大小写和空结果。
 * 实现方法：使用 Node 内置测试器调用树转换与筛选函数。
 * 依赖与引用：frontend/src/utils/treePanel.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-公共树面板与选择器优化
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建及组件检查通过，浏览器目视待验收
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import { normalizeTreeNodes, filterTreeNodes, flattenTreeNodes } from '../src/utils/treePanel.ts'

const source=[{orgId:1,orgName:'总部',children:[{orgId:2,orgName:'生产中心',children:[{orgId:3,orgName:'一车间'},{orgId:4,orgName:'二车间'}]},{orgId:5,orgName:'Sales'}]}]
const tree=normalizeTreeNodes(source,{key:'orgId',title:'orgName',children:'children'})

test('子节点匹配时保留祖先，且不改写原始数据',()=>{
  const result=filterTreeNodes(tree,'一车间')
  assert.deepEqual(flattenTreeNodes(result).map(node=>node.title),['总部','生产中心','一车间'])
  assert.equal(source[0].children[0].children.length,2)
  assert.equal(result[0].original,source[0])
})

test('父节点匹配时保留全部下级，英文搜索不区分大小写',()=>{
  assert.deepEqual(flattenTreeNodes(filterTreeNodes(tree,'生产中心')).map(node=>node.title),['总部','生产中心','一车间','二车间'])
  assert.deepEqual(flattenTreeNodes(filterTreeNodes(tree,'sales')).map(node=>node.title),['总部','Sales'])
})

test('没有匹配项返回空树，空搜索显示所有节点，节点键统一为字符串',()=>{
  assert.deepEqual(filterTreeNodes(tree,'不存在'),[])
  assert.deepEqual(flattenTreeNodes(filterTreeNodes(tree,'  ')).map(node=>node.key),['1','2','3','4','5'])
})
