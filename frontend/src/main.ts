/*
 * 文件版本：1.1.0
 * 文件用途：支撑织云 ERP 前端的main启动、路由、布局或样式。
 * 功能目的：支撑织云 ERP 前端的main启动、路由、布局或样式。
 * 设计思路：集中管理全局基础行为；业务页面遵循统一模板，权限由服务端复核。
 * 实现方法：由 Vite/Vue 入口加载并向业务页面提供公共依赖或行为。
 * 关键约束：不得与实际 API、权限和页面布局契约冲突。
 * 依赖与引用：Docs/规范/前端规范.md；frontend/src/App.vue；frontend/src/router/index.ts
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
// 文件用途：支撑织云 ERP 前端的main启动、路由、布局或样式。
// 文件版本：1.1.0
// 功能目的：支撑织云 ERP 前端的main启动、路由、布局或样式。
// 设计思路：集中管理全局基础行为；业务页面遵循统一模板，权限由服务端复核。
// 实现方法：由 Vite/Vue 入口加载并向业务页面提供公共依赖或行为。
// 关键约束：不得与实际 API、权限和页面布局契约冲突。
// 依赖与引用：Docs/规范/前端规范.md；frontend/src/App.vue；frontend/src/router/index.ts
// 初始开发人员：JY（织云项目自研内容）
// 初始开发时间：待追溯（不以补录时间代替原始开发时间）
// 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
// 最近修改人员：JY
// AI辅助工具：Codex（智能体）
// 最近修改时间：2026-12-09
// 修改标记：ZY-ERP-20261207-注册日期控件中文语言包；ZY-ERP-20261209-业务新增表单键盘录入
// 最近测试时间、测试人员及结果：2026-12-09，JY（Codex 辅助）；构建及模拟接口测试通过，浏览器待验证。见 ../../Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md
import { createApp } from 'vue'
import { createPinia } from 'pinia'
import router from './router'
import App from './App.vue'
import './style.css'
import { installTableHover } from './utils/tableHover'
import { businessFormKeyboard } from './utils/businessFormKeyboard'
import zhCN from 'ant-design-vue/es/locale/zh_CN'
import { changeConfirmLocale } from 'ant-design-vue/es/modal/locale'
// 全局 ConfigProvider 提供日期控件文案，日历的月份、星期和周起始日还需要 Day.js 对应语言包。
import 'dayjs/locale/zh-cn'

// 静态 Modal.confirm 使用独立语言设置，需与全局中文配置保持一致。
changeConfirmLocale(zhCN.Modal)

const app = createApp(App)
// 业务新增表单显式声明保存入口和当前权限后才启用，不拦截全站按键。
app.directive('business-form-keyboard', businessFormKeyboard)
app.use(createPinia())
app.use(router)
app.mount('#app')
installTableHover(document.body)
