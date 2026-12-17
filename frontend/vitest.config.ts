/*
 * 文件版本：1.0.0
 * 文件用途：配置前端业务表单组件交互测试。
 * 功能目的：让本地和团队环境可重复运行键盘交互回归。
 * 设计思路：使用与生产相同的 Vue 和 Ant 按需解析，隔离真实网络与数据库。
 * 实现方法：Vitest 使用 Happy DOM 执行 tests/*.vitest.js。
 * 关键约束：DOM 模拟不能代替真实浏览器和服务端验收。
 * 依赖与引用：frontend/tests/businessKeyboard.vitest.js；frontend/package.json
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
 * 文件用途：配置前端业务表单组件交互测试。
 * 文件版本：1.0.0
 * 功能目的：让本地和团队环境可重复运行键盘交互回归。
 * 设计思路：使用与生产相同的 Vue 和 Ant 按需解析，隔离真实网络与数据库。
 * 实现方法：Vitest 使用 Happy DOM 执行 tests/*.vitest.js。
 * 关键约束：DOM 模拟不能代替真实浏览器和服务端验收。
 * 依赖与引用：frontend/tests/businessKeyboard.vitest.js；frontend/package.json
 * 初始开发人员：JY；初始开发时间：2026-12-09；当前责任人：JY
 * 最近修改人员：JY；AI辅助工具：Codex；最近修改时间：2026-12-09
 * 修改标记：ZY-ERP-20261209-业务新增表单键盘录入
 * 最近测试时间：2026-12-09；测试人员：JY；AI辅助工具：Codex；测试状态：组件测试通过
 */
import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'
import Components from 'unplugin-vue-components/vite'
import { AntDesignVueResolver } from 'unplugin-vue-components/resolvers'

export default defineConfig({
  plugins: [vue(), Components({ dts: false, resolvers: [AntDesignVueResolver({ cjs: true, importStyle: false })] })],
  test: { environment: 'happy-dom', include: ['tests/*.vitest.js'], testTimeout: 15000 },
})
