/*
 * 文件版本：1.0.0
 * 文件用途：检查输入法组字期间的回车事件判断。
 * 功能目的：防止中文候选词确认被误识别为业务查询。
 * 设计思路：分别覆盖标准组字标志、兼容键码与普通回车。
 * 实现方法：使用 Node 内置测试器验证公共事件判断函数。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：frontend/src/utils/keyboard.ts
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
 * 文件用途：检查输入法组字期间的回车事件判断。
 * 文件版本：1.0.0
 * 功能目的：防止中文候选词确认被误识别为业务查询。
 * 设计思路：分别覆盖标准组字标志、兼容键码与普通回车。
 * 实现方法：使用 Node 内置测试器验证公共事件判断函数。
 * 依赖与引用：frontend/src/utils/keyboard.ts
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板键盘交互
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建和键盘事件检查通过；浏览器实测待完成
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import { isComposingKey } from '../src/utils/keyboard.ts'

test('输入法组字确认不能当作业务回车',()=>{
  assert.equal(isComposingKey({isComposing:true,keyCode:13}),true)
  assert.equal(isComposingKey({isComposing:false,keyCode:229}),true)
  assert.equal(isComposingKey({isComposing:false,keyCode:13}),false)
})
