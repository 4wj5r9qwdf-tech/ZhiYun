<!--
文件用途：前端依赖和 Vite/TypeScript 开发脚本清单
文件版本：1.4.0
功能目的：前端依赖和 Vite/TypeScript 开发脚本清单
设计思路：声明 Vue3、Ant Design Vue、ECharts、打印与字体依赖，以及构建和 DOM 测试工具。
实现方法：由对应开发工具或补丁部署脚本读取该 JSON 配置；本文件本身不执行逻辑。
关键约束：锁文件与安装覆盖一起维护；打印引擎按业务入口装载，字体许可随产物发布。
依赖与引用：Docs/规范/前端规范.md；frontend/pnpm-lock.yaml
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯
当前责任人：JY（项目维护责任）
最近修改人员：待确认；AI辅助工具：Codex（智能体）
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261216-打印模块接入、ZY-ERP-20261216-正式打印模板；ZY-ERP-20261219-历史代码首轮审查复核依赖及许可
最近测试时间：2026-12-19；测试人员：待确认
测试状态：隔离工作树锁定安装及生产依赖审计通过，构建产物包含与依赖一致的字体及 OFL 许可
测试范围与记录位置：Docs/项目记录/2026-12-19-历史代码首轮审查.md；frontend/pnpm-lock.yaml
-->
# 配置文件说明

本说明用于记录对应 JSON 文件的目的、读取方式、依赖与变更来源。JSON 正文保持标准格式，不插入注释语法。

`frontend/package.json` 增加 `@noble/ciphers` 与 `jsencrypt`，由 `frontend/src/utils/apiCrypto.ts` 用于匹配服务端 `api-decrypt` 请求契约；前者执行兼容 Hutool AES/ECB/PKCS5Padding 的 AES 加密，后者以服务端请求解密公钥封装一次性 AES 密钥。锁定版本及完整依赖关系以 `frontend/pnpm-lock.yaml` 为准。

新增 `echarts` 用于公共图表容器和功能模板报表；图形及渲染器按需注册，报表示例通过异步入口加载。业务数据和统计口径由调用方提供。

新增开发依赖 `happy-dom`，由 `frontend/tests/formKeyboard.test.js` 模拟 DOM 和键盘事件；不进入业务运行依赖，真实浏览器验收仍需另行进行。

新增开发依赖 `vitest` 和 `@vue/test-utils`，由 `frontend/tests/businessKeyboard.vitest.js` 挂载业务页面并以模拟接口检查键盘录入和保存字段；`pnpm test` 同时运行 Node 及组件测试。`pnpm-workspace.yaml` 显式禁止测试依赖中的 `core-js` 安装脚本，不影响生产运行依赖。

新增 `vue-plugin-hiprint@0.0.62` 作为 Vue 3 可视化打印引擎，`jquery@3.7.1` 由打印模块显式设为直接依赖，`@types/jquery@3.5.32` 补充其 TypeScript 声明。`pnpm-workspace.yaml` 将上游间接依赖 jsPDF、DOMPurify 和现有 axios 间接依赖 follow-redirects 固定到已修复版本；`pnpm audit --prod` 无已知漏洞。打印引擎在打开功能模板示例或正式模板设计时按需加载。正式模板通过打印模板接口保存版式。

打印选型对比新增 `@pdfme/ui`、`@pdfme/common`、`@pdfme/schemas` 与 `@pdfme/generator` 6.2.8。模板设计入口按引擎拆包，PDF 生成器在预览和打印时加载。`@embedpdf/fonts-sc@1.0.0` 提供内网可用的思源黑体常规字形，许可随前端部署，见 `public/licenses/Noto-Sans-Hans-OFL.txt`。

新增同版本的 `@pdfme/pdf-lib@6.2.8` 直接引用，按需读取本地 PDF 底稿的页数和纸张尺寸。该包与 pdfme 已有间接依赖使用同一版本。
