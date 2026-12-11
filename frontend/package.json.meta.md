<!--
文件用途：前端依赖和 Vite/TypeScript 开发脚本清单
文件版本：1.2.0
功能目的：前端依赖和 Vite/TypeScript 开发脚本清单
设计思路：声明 Vue3、Ant Design Vue、ECharts 等运行依赖及构建和 DOM 测试所需开发依赖。
实现方法：由对应开发工具或补丁部署脚本读取该 JSON 配置；本文件本身不执行逻辑。
依赖与引用：Docs/规范/前端规范.md；frontend/pnpm-lock.yaml
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯
当前责任人：JY（项目维护责任）
最近修改人员：JY（Codex 协助）；AI辅助工具：Codex（智能体）
最近修改时间：2026-12-09
修改标记：ZY-ERP-20261209-新增表单键盘录入；新增 Happy DOM 开发测试依赖；业务表单组件测试
最近测试时间：2026-12-09；测试责任人：JY；AI辅助执行：Codex
测试状态：`pnpm build`、Node 测试和模拟接口组件测试通过；真实浏览器待验证
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261209-功能模板样式扩展.md；Docs/功能任务/ZY-ERP-20261209-业务新增表单键盘录入.md；frontend/pnpm-lock.yaml
-->
# 配置文件说明

本说明用于记录对应 JSON 文件的目的、读取方式、依赖与变更来源。JSON 正文保持标准格式，不插入注释语法。

`frontend/package.json` 增加 `@noble/ciphers` 与 `jsencrypt`，由 `frontend/src/utils/apiCrypto.ts` 用于匹配服务端 `api-decrypt` 请求契约；前者执行兼容 Hutool AES/ECB/PKCS5Padding 的 AES 加密，后者以服务端请求解密公钥封装一次性 AES 密钥。锁定版本及完整依赖关系以 `frontend/pnpm-lock.yaml` 为准。

新增 `echarts` 用于公共图表容器和功能模板报表；图形及渲染器按需注册，报表示例通过异步入口加载。业务数据和统计口径由调用方提供。

新增开发依赖 `happy-dom`，由 `frontend/tests/formKeyboard.test.js` 模拟 DOM 和键盘事件；不进入业务运行依赖，真实浏览器验收仍需另行进行。

新增开发依赖 `vitest` 和 `@vue/test-utils`，由 `frontend/tests/businessKeyboard.vitest.js` 挂载业务页面并以模拟接口检查键盘录入和保存字段；`pnpm test` 同时运行 Node 及组件测试。`pnpm-workspace.yaml` 显式禁止测试依赖中的 `core-js` 安装脚本，不影响生产运行依赖。
