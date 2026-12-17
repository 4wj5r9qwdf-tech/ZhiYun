/*
 * 文件版本：1.0.0
 * 文件用途：验证表格自适应列宽及本地排序的边界。
 * 功能目的：防止视口变化覆盖手动偏好、隐藏列和下限造成错误宽度。
 * 设计思路：使用真实布局输入检查宽度预算、原值不变及自然排序结果。
 * 实现方法：使用 Node 内置测试器覆盖视口扩大、缩小、溢出、固定列和排序。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/tableColumnLayout.ts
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
 * 文件用途：验证表格自适应列宽及本地排序的边界。
 * 文件版本：1.0.0
 * 功能目的：防止视口变化覆盖手动偏好、隐藏列和下限造成错误宽度。
 * 设计思路：使用真实布局输入检查宽度预算、原值不变及自然排序结果。
 * 实现方法：使用 Node 内置测试器覆盖视口扩大、缩小、溢出、固定列和排序。
 * 依赖与引用：frontend/src/utils/tableColumnLayout.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板表格完善
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建与相关检查通过，浏览器目视待验收
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import { compareTableValues, estimateTableColumnWidth, fitTableColumns } from '../src/utils/tableColumnLayout.ts'

test('自动列宽按定义优先宽度分配余量，操作列不被拉宽', () => {
  const columns = [{ key: 'code', min: 90, preferred: 120, grow: true }, { key: 'name', min: 100, preferred: 180, grow: true }, { key: 'action', min: 90, preferred: 120 }]
  assert.deepEqual(fitTableColumns(columns, 500, true), { code: 160, name: 220, action: 120 })
  assert.deepEqual(columns.map(item => item.preferred), [120, 180, 120])
})

test('手动宽度只在溢出时临时压缩，空间恢复后还原', () => {
  const columns = [{ key: 'a', min: 90, preferred: 240 }, { key: 'b', min: 100, preferred: 220 }, { key: 'action', min: 100, preferred: 160 }]
  const narrow = fitTableColumns(columns, 400, false)
  assert.equal(Object.values(narrow).reduce((sum, width) => sum + width, 0), 400)
  assert.ok(narrow.a >= 90 && narrow.b >= 100 && narrow.action >= 100)
  assert.deepEqual(fitTableColumns(columns, 800, false), { a: 240, b: 220, action: 160 })
})

test('可用空间不足时保持最小宽度并允许横向滚动', () => {
  assert.deepEqual(fitTableColumns([{ key: 'a', min: 100, preferred: 150 }, { key: 'b', min: 90, preferred: 120 }], 80, true), { a: 100, b: 90 })
  assert.deepEqual(fitTableColumns([], 300, true), {})
})

test('明细列空间不足时保留物料和操作按钮所需宽度，扩大视口恢复首选宽度', () => {
  const columns = [
    {key:'material',min:200,preferred:240,grow:true},
    {key:'category',min:135,preferred:150,grow:true},
    {key:'action',min:168,preferred:168},
  ]
  assert.deepEqual(fitTableColumns(columns,400,true),{material:200,category:135,action:168})
  assert.deepEqual(fitTableColumns(columns,558,true),{material:240,category:150,action:168})
})

test('隐藏列不参与分配，宽度向上取整且仅在定义允许时增加', () => {
  const visible = [{key:'code',min:90,preferred:100,grow:true},{key:'action',min:80,preferred:80}]
  assert.deepEqual(fitTableColumns(visible, 241.8, true), {code:161,action:80})
  assert.deepEqual(fitTableColumns(visible, 241.8, false), {code:100,action:80})
})

test('文本按自然顺序、数字按数值比较，不把空数字当作零', () => {
  assert.ok(compareTableValues('编号2', '编号10') < 0)
  assert.ok(compareTableValues('3', '12', true) < 0)
  assert.ok(compareTableValues('', 0, true) > 0)
})

test('自动列宽参考内容并限制长文本，不处理复杂对象', () => {
  const short = estimateTableColumnWidth('名称', ['短名称'], 100)
  const longer = estimateTableColumnWidth('名称', ['这是一条较长的中文内容'], 100)
  assert.ok(longer > short)
  assert.equal(estimateTableColumnWidth('名称', ['很'.repeat(100)], 100), 280)
  assert.equal(estimateTableColumnWidth('名称', [{ name: '不直接展示' }], 100), 100)
  assert.equal(estimateTableColumnWidth('名称', ['很'.repeat(100)], 320), 320)
})

test('明确手调的列不参与压缩或扩宽，其他列让出空间', () => {
  const columns = [
    { key: 'name', min: 90, preferred: 240, grow: true, keepPreferred: true },
    { key: 'code', min: 90, preferred: 150, grow: true },
    { key: 'action', min: 100, preferred: 120, keepPreferred: true },
  ]
  assert.deepEqual(fitTableColumns(columns, 415, false), { name: 240, code: 90, action: 120 })
  assert.deepEqual(fitTableColumns(columns, 482, false), { name: 240, code: 122, action: 120 })
  assert.deepEqual(fitTableColumns(columns, 600, true), { name: 240, code: 240, action: 120 })
})
