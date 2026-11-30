<!--
文件用途：前端依赖和 Vite/TypeScript 开发脚本清单
文件版本：1.0.0
功能目的：前端依赖和 Vite/TypeScript 开发脚本清单
设计思路：声明 Vue3、Ant Design Vue、路由、请求、文件处理等前端运行依赖及本地构建命令。
实现方法：由对应开发工具或补丁部署脚本读取该 JSON 配置；本文件本身不执行逻辑。
依赖与引用：Docs/规范/前端规范.md；frontend/pnpm-lock.yaml
初始开发人员：JY（织云项目自研内容）
初始开发时间：待追溯
当前责任人：JY（项目维护责任）
最近修改人员：JY（Codex 协助）；AI辅助工具：Codex（智能体）
最近修改时间：2026-11-26
修改标记：ZY-ERP-20261126-登录加密请求；新增 AES/RSA 前端请求加密依赖
最近测试时间：2026-11-26；测试人员：Codex（智能体）
测试状态：`pnpm build` 通过；生产构建包含新的加密依赖
测试范围与记录位置：ZY-ERP-20261126 登录权限提示修复；frontend/pnpm-lock.yaml
-->
# 配置文件说明

本说明用于记录对应 JSON 文件的目的、读取方式、依赖与变更来源。JSON 正文保持标准格式，不插入注释语法。

`frontend/package.json` 增加 `@noble/ciphers` 与 `jsencrypt`，由 `frontend/src/utils/apiCrypto.ts` 用于匹配服务端 `api-decrypt` 请求契约；前者执行兼容 Hutool AES/ECB/PKCS5Padding 的 AES 加密，后者以服务端请求解密公钥封装一次性 AES 密钥。锁定版本及完整依赖关系以 `frontend/pnpm-lock.yaml` 为准。
