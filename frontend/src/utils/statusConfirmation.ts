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
    let submitting = false
    let closed = false
    function close() {
      closed = true
      if (!submitting) resolve()
    }
    Modal.confirm({
      ...options,
      async onOk() {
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
