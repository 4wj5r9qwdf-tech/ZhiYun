/*
 * 文件版本：1.0.0
 * 文件用途：按需装载功能模板使用的 hiprint 打印引擎。
 * 功能目的：在不让打印客户端自动连接的前提下，为 Vue 页面加载可视化打印设计能力。
 * 设计思路：先装载 jQuery 并绑定浏览器全局，再延迟导入依赖全局 jQuery 的 hiprint UMD 工具库。
 * 实现方法：缓存模块导入 Promise，首次载入后关闭插件自动连接；所有打印仍由用户主动触发浏览器打印。
 * 关键约束：本工具不发起静默打印、不连接 localhost 打印客户端、不传输模板或单据数据。
 * 依赖与引用：frontend/package.json；frontend/src/views/SystemTemplatePrinting.vue；Docs/功能任务/ZY-ERP-20261216-打印模块接入.md
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-16
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，补齐文件头。ZY-ERP-20261216-打印模块接入
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
 * 测试范围与记录位置：hiprint 懒加载与生产构建；Docs/功能任务/ZY-ERP-20261216-打印模块接入.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
import jquery from 'jquery'

// hiprint 的发行包使用外部 jQuery，全局绑定须在第一次调用设计器前完成。
let hiprintModule: Promise<typeof import('vue-plugin-hiprint')> | undefined

/**
 * 返回共享打印引擎；导入 Promise 复用可避免同一页面重复执行包初始化。
 */
export function loadHiprint() {
  window.$ = jquery
  window.jQuery = jquery

  hiprintModule ??= import('vue-plugin-hiprint').then((module) => {
    // ERP 不开放插件自带的本地静默打印客户端连接，确保用户只能通过浏览器打印对话框操作。
    module.hiPrintPlugin.disAutoConnect()
    return module
  })

  return hiprintModule
}
