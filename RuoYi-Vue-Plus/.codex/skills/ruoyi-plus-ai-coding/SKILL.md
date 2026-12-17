---
name: ruoyi-plus-ai-coding
description: 开发或审查织云 RuoYi-Vue-Plus 模块、CRUD 生成模板、Java 接口、MyBatis-Plus 查询、数据权限及配套 Vue 页面时使用。员工查询或办理业务、纯业务规划不触发。
---

<!--
文件版本：1.0.1
功能目的：按织云现有工程约定开发 RuoYi 功能
设计思路与实现方法：按任务读取参考资料，对照真实调用和测试验证
依赖与引用：AGENTS.md、Docs/规范、references 目录
当前责任人：JY
初始编制人员与时间：待追溯
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-16
修改标记：ZY-ERP-20261216-智能体协作优化
最近测试时间：2026-12-16
测试人员与状态：Codex 辅助核对，业务未验收本次调整
测试范围与记录位置：Docs/项目记录/2026-12-16-智能体协作优化.md
-->

# RuoYi 模块开发

从织云根目录定位文件。先确认要改变的行为和需要保留的行为，查找同模块实现、调用方及测试。业务决定和织云规范优先，框架示例仅用于补齐实现细节。

## 按任务选读

- 后端读 [Java 与持久化](references/backend.md)。从 RuoYi-Vue-Plus 下的实际模块追踪 Controller、Service、Mapper、BO、VO、实体及 SQL，按影响范围修改。
- 织云页面先读根目录的 Docs/规范/前端规范.md 和 frontend/src 下的同类页面，沿用 Vue 3、Ant Design Vue 和现有请求封装。仅修改生成模板时读 [上游前端模板](references/frontend.md)。
- 新增标准 CRUD 时核对 RuoYi-Vue-Plus/ruoyi-modules/ruoyi-gen/src/main/resources/fm 和同模块示例。复杂业务按现有服务扩展，避免生成文件覆盖手写逻辑。需要分型示例时读 [案例](references/examples.md)。

## 实施与复核

1. 先核对请求字段、响应结构、空值和分页约定。标准模块沿用 BaseMapperPlus、PageQuery、PageResult、R 和 MapstructUtils，核对翻译与 JSON 处理后的实际返回值。
2. 写操作检查 Sa-Token 权限、数据范围、状态、审计、防重复提交、事务及缓存失效。涉及加密时核对两端配置。公共模块变更先查调用方和兼容性。
3. 遵循目标目录 .editorconfig 和织云开发规范第四节。每段业务逻辑及关键语句就近解释条件和影响。纯注释任务保持行为和无关格式不变。
4. 运行受影响模块测试与构建。查询覆盖过滤、分页和无权访问，写入验证保存、回读、异常与副作用。联动页面检查真实字段回填和失败提示。按根目录 AGENTS.md 说明证据和未测项。
