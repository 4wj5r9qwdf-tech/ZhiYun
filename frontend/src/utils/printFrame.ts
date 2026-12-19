// 文件版本：1.0.1
// 文件用途：为打印对比工作台打开浏览器打印对话框。
// 功能目的：为已生成的 PDF 调用浏览器打印
// 设计思路：用同源临时 iframe 打开 Blob URL，点击打印后等待加载
// 实现方法：处理加载、失败与超时；清理 frame 时撤销旧 Blob URL
// 关键约束：浏览器弹出打印对话框与实际出纸是两个环节
// 依赖与引用：frontend/src/views/PrintTemplateComparison.vue
// 初始开发人员：待追溯
// 初始开发时间：2026-12-16
// 当前责任人：待确认
// 最近修改人员：待确认
// AI辅助工具：Codex
// 最近修改时间：2026-12-19
// 修改标记：ZY-ERP-20261219-历史代码首轮审查，通过 zhiyun-review Skill 复审修复加载超时后的迟到打印。
// 最近测试时间：2026-12-19
// 测试人员：待确认
// 测试状态：完成隔离工作树结构检查，回归和构建结果汇总见审查记录。
// 测试范围与记录位置：PDF 打印入口构建；Docs/功能任务/ZY-ERP-20261216-正式打印模板.md；Docs/项目记录/2026-12-19-历史代码首轮审查.md
export function createPdfPrinter() {
  let frame: HTMLIFrameElement | undefined
  let url: string | undefined
  let stop: (() => void) | undefined

  function releaseFrame() {
    frame?.remove()
    frame = undefined
    if (url) URL.revokeObjectURL(url)
    url = undefined
  }

  function dispose() {
    stop?.()
    releaseFrame()
  }

  function print(pdf: Blob) {
    dispose()
    const iframe = document.createElement('iframe')
    frame = iframe
    url = URL.createObjectURL(pdf)
    iframe.title = '浏览器打印稿'
    iframe.style.cssText = 'position:fixed;top:0;left:-1500px;width:800px;height:600px;border:0'
    return new Promise<void>((resolve,reject) => {
      let timer: number
      function finish(error?: Error) {
        // 加载超时、失败或离开页面后撤销监听，迟到的事件不能再触发另一次打印。
        clearTimeout(timer)
        iframe.removeEventListener('load', onLoad)
        iframe.removeEventListener('error', onError)
        stop = undefined
        if (error) {
          releaseFrame()
          reject(error)
        } else {
          resolve()
        }
      }

      function onError() {
        finish(new Error('打印稿加载失败'))
      }

      function onLoad() {
        clearTimeout(timer)
        // Chrome 的 PDF 查看器在 iframe load 后还有独立初始化阶段。
        timer = window.setTimeout(() => {
          try {
            if (!iframe.contentWindow) throw Error('无法打开浏览器打印')
            iframe.contentWindow.focus()
            iframe.contentWindow.print()
            finish()
          } catch (error) {
            finish(error instanceof Error ? error : Error('无法打开浏览器打印'))
          }
        }, 400)
      }

      stop = () => finish(new Error('打印准备已结束'))
      timer = window.setTimeout(() => finish(new Error('打印稿加载超时，可从 PDF 预览工具栏打印')), 8000)
      iframe.addEventListener('error', onError, { once: true })
      iframe.addEventListener('load', onLoad, { once: true })
      iframe.src = url!
      document.body.appendChild(iframe)
    })
  }

  return { print, dispose }
}
