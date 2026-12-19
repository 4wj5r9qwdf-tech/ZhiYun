/*
 * 文件版本：1.0.0
 * 文件用途：补充 vue-plugin-hiprint UMD 发行包缺少的 TypeScript 声明。
 * 功能目的：让延迟装载的打印模块保持构建期类型检查。
 * 设计思路：只描述本项目实际使用的公开入口；打印引擎内部模型由上游 JSON 契约管理。
 * 实现方法：声明初始化器、模板构造器、导出 JSON 与浏览器打印方法的最小接口。
 * 关键约束：不声明或调用静默打印、设备 MAC 获取等当前 ERP 未启用能力。
 * 依赖与引用：frontend/src/utils/hiprint.ts；frontend/src/views/SystemTemplatePrinting.vue；Docs/功能任务/ZY-ERP-20261216-打印模块接入.md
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
 * 测试范围与记录位置：hiprint UMD 契约与生产构建；Docs/功能任务/ZY-ERP-20261216-打印模块接入.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
 */
declare module 'vue-plugin-hiprint' {
  export const hiprint: {
    init: (options?: { providers?: unknown[] }) => void
    PrintElementTypeManager: { buildByHtml: (elements: JQuery) => void }
    PrintTemplate: new (options: Record<string, unknown>) => {
      design: (container: string, options?: Record<string, unknown>) => void
      getJson: () => Record<string, unknown>
      getHtml: (data: Record<string, unknown>) => JQuery
      print: (data: Record<string, unknown>, options?: Record<string, unknown>) => void
    }
  }
  export function defaultElementTypeProvider(): unknown
  export const hiPrintPlugin: { disAutoConnect: () => void }
}

interface Window {
  $: JQueryStatic
  jQuery: JQueryStatic
}
