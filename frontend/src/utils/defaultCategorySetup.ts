/*
 * 文件用途：维护默认分类首次设置的会话标记与参数刷新通知。
 * 文件版本：1.0.0
 * 功能目的：当前登录会话可按功能暂缓引导，保存后通知已打开的参数设置页。
 * 设计思路：暂缓存入会话存储，服务端仍是实际参数的唯一来源。
 * 实现方法：登录切换清理暂缓标记，保存通知由参数页面独立回读。
 * 关键约束：暂缓不写服务器，也不跨登录会话。
 * 依赖与引用：Docs/地基/分类引用与人员分类权限.md
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-12-07
 * 当前责任人：项目维护人员
 * 最近修改人员：Codex（智能体）
 * 最近修改时间：2026-12-07
 * 修改标记：ZY-ERP-20261207-档案首次配置分类类型
 * 测试范围与记录位置：Docs/项目记录/测试与验收清单.md
 */
import { ref } from 'vue'

const deferredKey = 'zy.defaultCategorySetup.deferred'

export type CategorySetupFeature = 'building' | 'customer' | 'style' | 'material'

// 只通知已挂载的设置页回读，具体参数值统一由现有保存接口维护。
export const defaultCategorySetupRevision = ref(0)

function deferredFeatures(): CategorySetupFeature[] {
  return JSON.parse(sessionStorage.getItem(deferredKey) || '[]')
}

export function isCategorySetupDeferred(feature: CategorySetupFeature) {
  return deferredFeatures().includes(feature)
}

export function deferCategorySetup(feature: CategorySetupFeature) {
  sessionStorage.setItem(deferredKey, JSON.stringify([...new Set([...deferredFeatures(), feature])]))
}

export function clearDeferredCategorySetups() {
  sessionStorage.removeItem(deferredKey)
}
