/*
 * 文件版本：1.0.0
 * 文件用途：开发期间单据编辑位置的临时交接。
 * 功能目的：避免更新代码时把缓存中的后台单据当成新打开的前台页面。
 * 设计思路：仅在一次前端更新内按账号和功能定位原编辑器，绝不复制单据内容。
 * 实现方法：用 Vite 的更新事件确定交接范围。正式构建无热更新上下文，不改变正常恢复路径。
 * 关键约束：客户端保留现有请求和数据权限边界，界面显隐不代替服务端授权。
 * 依赖与引用：frontend/src/composables/useDocumentBackup.ts、Vite 开发客户端。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
// 文件用途：开发期间单据编辑位置的临时交接。
// 文件版本：1.0.0
// 功能目的：避免更新代码时把缓存中的后台单据当成新打开的前台页面。
// 设计思路：仅在一次前端更新内按账号和功能定位原编辑器，绝不复制单据内容。
// 实现方法：用 Vite 的更新事件确定交接范围。正式构建无热更新上下文，不改变正常恢复路径。
// 依赖与引用：frontend/src/composables/useDocumentBackup.ts、Vite 开发客户端。
// 初始开发及最近修改：Codex，2026-12-15。当前责任人：JY。
// 测试：2026-12-15，Codex，见 Docs/功能任务/ZY-ERP-20261215-单据异常恢复.md。

// 一轮开发热更新中，Vue 可能卸载正在编辑的组件并立刻重建它。仅在当前页面内交接定位信息，
// 不把热更新标记写入浏览器存储，正常刷新、关闭后再登录和其他标签页不会读到该标记。
export type HotPage = { active: boolean; url: string; key?: string; time?: number }
const hot = import.meta.hot
if (hot?.data) {
  // 使用 Vite 的模块数据，公共备份函数自身被替换时，新旧组件也能在同一轮更新中交接。
  hot.on('vite:beforeUpdate', () => { hot.data.pages = new Map<string, HotPage>() })
  hot.on('vite:afterUpdate', () => { delete hot.data.pages })
}
export function hotPages(): Map<string, HotPage> | undefined { return hot?.data?.pages }
