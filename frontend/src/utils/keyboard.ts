/*
 * 文件版本：1.0.0
 * 文件用途：提供输入框键盘事件的公共判断。
 * 功能目的：防止中文输入法组字确认时误触发查询等操作。
 * 设计思路：仅识别正在组字的键盘事件；业务何时执行查询仍由调用方决定。
 * 实现方法：优先检查浏览器的 isComposing，并兼容部分输入法使用的 229 键码。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：frontend/src/views/SystemTemplate.vue；frontend/src/views/SystemTemplateShowcase.vue；frontend/src/views/SystemTemplateReports.vue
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
 * 文件用途：提供输入框键盘事件的公共判断。
 * 文件版本：1.0.0
 * 功能目的：防止中文输入法组字确认时误触发查询等操作。
 * 设计思路：仅识别正在组字的键盘事件；业务何时执行查询仍由调用方决定。
 * 实现方法：优先检查浏览器的 isComposing，并兼容部分输入法使用的 229 键码。
 * 依赖与引用：frontend/src/views/SystemTemplate.vue；frontend/src/views/SystemTemplateShowcase.vue；frontend/src/views/SystemTemplateReports.vue
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-功能模板键盘交互
 * 最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex；测试状态：构建和键盘事件检查通过；浏览器实测待完成
 */

/** 输入法仍在组字时，回车属于候选词确认，不是业务提交。 */
export function isComposingKey(event: Pick<KeyboardEvent, 'isComposing' | 'keyCode'>): boolean {
  return event.isComposing || event.keyCode === 229
}
