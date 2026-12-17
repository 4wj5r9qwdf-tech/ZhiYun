/*
 * 文件版本：1.0.0
 * 文件用途：把启停确认窗口封装成可等待操作
 * 功能目的：把启停确认窗口封装成可等待操作
 * 设计思路：跟踪确认、关闭和提交，用 Promise 协调执行与重试
 * 实现方法：跟踪确认、关闭和提交，用 Promise 协调执行与重试
 * 关键约束：同一窗口只发送一个请求，关闭后待在途请求结算
 * 依赖与引用：frontend/src/components/StandardStatusAction.vue
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：待确认
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 */
/**
 * 将启停确认窗口转换成可等待的操作。业务失败允许在同一个确认窗口重试。
 * 取消或外部关闭窗口后解除原操作控件的等待状态。
 */
import Modal, { type ModalFuncProps } from 'ant-design-vue/es/modal'

type StatusConfirmation = Omit<ModalFuncProps, 'onOk' | 'onCancel' | 'afterClose'> & {
  onOk: () => void | Promise<void>
}

export function confirmStatusChange(options: StatusConfirmation): Promise<void> {
  return new Promise(resolve => {
    // 原开关需等待窗口取消或保存结束。窗口先关闭时，仍等待正在提交的请求。
    let submitting = false
    let closed = false
    function close() {
      closed = true
      if (!submitting) resolve()
    }
    Modal.confirm({
      ...options,
      async onOk() {
        // 重复确认共用当前提交，业务失败交给确认窗口提示并允许重试。
        if (submitting) return
        submitting = true
        try {
          await options.onOk()
          resolve()
        } finally {
          submitting = false
          // 确认后即使弹窗被关闭，请求结束前仍锁定原开关，避免同一行再次提交。
          if (closed) resolve()
        }
      },
      onCancel: close,
      afterClose: close,
    })
  })
}
