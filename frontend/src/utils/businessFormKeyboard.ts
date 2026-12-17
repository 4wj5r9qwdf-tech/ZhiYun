/*
 * 文件版本：1.0.0
 * 文件用途：将连续录入按需接入既有业务表单。
 * 功能目的：复用字段跳转和键盘指引，同时调用业务原有的保存入口。
 * 设计思路：调用方明确提供当前新增状态、权限和保存动作，不接管业务校验。
 * 实现方法：指令在当前表单捕获按键，并在异步动作结束前阻止键盘重复提交。
 * 关键约束：模式或权限改变后不得执行排队动作；审批等操作不可隐式触发。
 * 依赖与引用：frontend/src/utils/formKeyboard.ts；Docs/规范/前端规范.md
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
 * 文件用途：将连续录入按需接入既有业务表单。
 * 文件版本：1.0.0
 * 功能目的：复用字段跳转和键盘指引，同时调用业务原有的保存入口。
 * 设计思路：调用方明确提供当前新增状态、权限和保存动作，不接管业务校验。
 * 实现方法：指令在当前表单捕获按键，并在异步动作结束前阻止键盘重复提交。
 * 关键约束：模式或权限改变后不得执行排队动作；审批等操作不可隐式触发。
 * 依赖与引用：frontend/src/utils/formKeyboard.ts；Docs/规范/前端规范.md
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-业务新增表单键盘录入
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：构建及模拟接口键盘测试通过；浏览器待验证
 */
import type { Directive } from 'vue'
import { handleFormEntryKey } from './formKeyboard.ts'

export type BusinessFormEntryOptions = {
  enabled: boolean
  submit: () => unknown
  /** 分页表单的末项可先进入下一页；快捷保存仍调用 submit。 */
  onEnd?: () => unknown
}

type EntryState = { options: BusinessFormEntryOptions; active: boolean; pending: boolean; listener: (event: KeyboardEvent) => void }
const entries = new WeakMap<HTMLElement, EntryState>()

/** 重新核对当前模式，并锁住一次异步保存或翻页，避免重复回车。 */
function invoke(state: EntryState, end: boolean) {
  if (!state.active || !state.options.enabled || state.pending) return
  const action = end ? state.options.onEnd || state.options.submit : state.options.submit
  state.pending = true
  try {
    Promise.resolve(action()).then(
      () => { state.pending = false },
      error => { state.pending = false; console.error('表单键盘操作失败', error) },
    )
  } catch (error) {
    state.pending = false
    throw error
  }
}

/** 只在显式绑定的容器内处理，卸载时移除监听，避免影响查询和其他弹窗。 */
export const businessFormKeyboard: Directive<HTMLElement, BusinessFormEntryOptions> = {
  mounted(element, binding) {
    const state: EntryState = {
      options: binding.value,
      active: true,
      pending: false,
      listener: event => handleFormEntryKey(event, () => invoke(state, false), state.options.enabled, () => invoke(state, true)),
    }
    entries.set(element, state)
    element.addEventListener('keydown', state.listener, true)
  },
  updated(element, binding) {
    const state = entries.get(element)
    if (state) state.options = binding.value
  },
  beforeUnmount(element) {
    const state = entries.get(element)
    if (state) { state.active = false; element.removeEventListener('keydown', state.listener, true) }
    entries.delete(element)
  },
}
