<!--
修改标记：ZY-ERP-20261221-生产计划工作台，双来源工作台办理、分项预览与迁移验证
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：本地隔离验证，未部署
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：本地回归范围和结果见生产计划任务记录
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
修改标记：ZY-ERP-20261221-公共订单调整，接入任务交接和办结结果
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：Codex
测试状态：隔离回归范围见公共订单调整任务记录
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-公共订单调整，补充跨来源调整契约
最近测试时间：2026-12-19
测试人员：Codex
测试状态：静态核对，运行验证按对应任务记录
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261219-公共订单调整.md
既有记录
文件版本：1.0.0
文件用途：API/MCP 接口和运行时状态总索引
功能目的：汇总 ERP REST/MCP 接口契约入口及其运行时接入、发现和可调用状态。
设计思路：按业务域描述入口、认证、参数、数据范围、响应、错误和副作用，并将静态契约与运行时可用状态分开。
实现方法：使用请求/响应示例和逐接口说明维护契约；接口变化时同步核对 API 索引、实现和对应任务记录。
关键约束：业务决定、工程实现、测试和用户验收按对应记录追踪，不用本文代替运行证据。
依赖与引用：Docs/规范/API文档规范.md；Docs/项目记录/功能实现状态.md；Docs/AI/织云AI集成总体规划.md
初始开发人员：JY
初始开发时间：待追溯
当前责任人：JY
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
既有文件头记录（仅供追溯）
修改标记：ZY-ERP-20261221-公共调整复核，补充办理权限与批次错误语义
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：Codex
测试状态：本地接口规则静态核对，服务验证见公共订单调整任务
-->
<!--
文件用途：API/MCP 接口和运行时状态总索引
文件版本：1.0.0
功能目的：汇总 ERP REST/MCP 接口契约入口及其运行时接入、发现和可调用状态。
设计思路：按业务域描述入口、认证、参数、数据范围、响应、错误和副作用，并将静态契约与运行时可用状态分开。
实现方法：使用请求/响应示例和逐接口说明维护契约；接口变化时同步核对 API 索引、实现和对应任务记录。
依赖与引用：Docs/规范/API文档规范.md；Docs/项目记录/功能实现状态.md；Docs/AI/织云AI集成总体规划.md
初始开发人员：JY
初始开发时间：待追溯
当前责任人：JY
最近修改人员：Codex（智能体）
AI辅助工具：Codex（智能体）
既有测试记录（2026-11-24）：代码生成 API 路由和权限静态核对通过；涉及文档的 diff 与本地链接核对通过
最近修改时间：2026-12-18
修改标记：ZY-ERP-20261217-自主订单，审核与反审核契约。
修改标记：ZY-ERP-20261206-国家地区MCP与Skill静态复核；ZY-ERP-20261201-裁剪类型资料Skill及MCP接入
最近测试时间：2026-12-06
测试人员：待确认（本轮由AI辅助完成静态核对）
测试状态：国家/地区12个MCP工具与API、Skill名称及JSON示例静态核对通过；运行时发现、员工权限和真实写入待验证。其他功能状态未因此复验
-->
# API 文档（总索引）

> 版本：v1.2
> 更新日期：2026-12-06
> 说明：功能 API/MCP 契约总索引。先在此定位功能分组与接口，再进分组文档看完整契约。普通 REST 已实现不等于 MCP 已注册；每组需明确运行时状态。**分组文档一律放 `Docs/API/` 目录。**

> MCP 调用方请先阅读[智能体 Skill 索引](../Skills/README.md)及[通用 MCP 调用指南](../Skills/MCP调用指南.md)。字段表编写遵守[API 文档规范](../规范/API文档规范.md)：逐字段说明省略、`null`、空白、空数组/对象的行为、用法和示例；功能分组文档是 REST、MCP 与 Skill 共用的字段语义来源。每个功能 Skill 包含工具名和可复制的 `arguments` 示例；运行时 `tools/list` 的 `inputSchema` 决定其已公开 schema 的类型与必填项，`Map` 对象的内部字段以 API 字段表为准。

---

## 〇、通用调用方法（所有接口共用）

### 1. 认证（两步）

**第一步：登录取 token**

```bash
curl -X POST http://127.0.0.1:8080/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"clientId":"e5cd7e4891bf95d1d19206ce24a7b32e","grantType":"password","username":"<当前员工工号>","password":"<当前员工密码>"}'
```

- `clientId`：固定应用标识（非密钥，前端源码同款）
- 示例中的账号和密码为占位符；调用时使用当前员工自己的登录凭据，不要把真实口令写入文档、代码或 Git。
- 成功返回 `data.access_token`（有效期见后端配置，过期重新登录）
- 登录失败：`{"code":500,"data":null,"msg":"用户不存在/密码错误"}`

**第二步：后续每个请求带两个 header**

```
Authorization: Bearer <access_token>
clientid: e5cd7e4891bf95d1d19206ce24a7b32e
```

### 2. 统一响应结构

| 字段 | 类型 | 说明 |
|---|---|---|
| `code` | number | `200`=成功；`401`=未登录/登录过期；`403`=无权限；`500`=业务失败（msg 为具体原因） |
| `msg` | string | 提示信息（失败原因） |
| `data` | any | 成功时的数据；失败时 `null` |

### 3. 智能体调用红线（摘自《开发规范.md》）

- 每次写操作**以发起员工本人的 token 调用**（权限由后端 Sa-Token 按 token 校验，禁止用超管 token 代执行）
- orgId 等 bigint 主键在 JSON 里是**字符串**（如 `"2114531897794859009"`），**禁止转 number**（>2^53 丢精度）
- 写接口带 `@RepeatSubmit`：间隔内相同参数重复提交会被拒（`不允许重复提交，请稍候再试`），重试需换时间或确认首次是否已生效

---

## 一、功能分组清单

| 功能分组 | 英文键 | 分组文档 | 状态 | 验收日期 |
|---|---|---|---|---|
| 国家/地区 | country_region | [国家地区API.md](国家地区API.md) | 基础功能当前阶段用户验收通过（2026-12-05）；12个 MCP 工具与 Skill 已登记，运行时发现和员工权限验证待做 | 2026-12-05 |
| 标签管理 | `tag` | [标签管理API.md](标签管理API.md) | 2026-11-20 用户验收通过；REST、权限、主建表、Skill 已接入；开发服务 `tools/list` 已发现 11 个工具，普通员工权限和读写审计待核 | 2026-11-20 |
| 计量单位 | `unit` | [计量单位API.md](计量单位API.md) | REST/MCP已实现；工具发现、单位读写及低权限拒绝已验证 | 用户验收通过（2026-11-05） |
| 分类管理 | `category` | [分类管理API.md](分类管理API.md) | 体系与节点 REST/MCP 已实现，已有发现及读写验证记录 | 2026-11-06 用户验收通过 |
| 颜色管理 | `color` | [颜色管理API.md](颜色管理API.md) | 用户验收通过（2026-11-07）；8个MCP工具发现，目录/选项/编码建议及颜色CRUD/启停真实调用通过 | 2026-11-07 |
| 物料档案 | `material` | [物料档案API.md](物料档案API.md) | 一期、二期用户验收通过；运行时发现 9/9 MCP 工具；临时档案新增、列表、修改、启停、删除均已实调；普通账号权限与 SnailAI 确认卡待核 | 2026-11-20 |
| 物料需求计划 | `material_demand_plan` | [物料需求计划API.md](物料需求计划API.md) | REST 与审批业务联动已实现；前后端构建通过、开发库迁移已应用；待用户验收；MCP/Skill 尚未接入 | — |
| 款式部件裁片 | `style_cut` | [款式部件裁片API.md](款式部件裁片API.md) | 部件、裁片资料（2026-11-27）和裁剪类型资料（2026-12-01）用户验收通过；部件/裁片/裁剪类型 MCP 与 Skill 均已登记；裁剪类型5工具静态契约通过，认证发现、目录实调及审计回读待员工会话；款式构成和角色权限页面待验收 | 2026-12-01 |
| 尺码管理 | `size` | [尺码管理API.md](尺码管理API.md) | REST/MCP 已实现；本轮补齐 9 个工具，运行时验证见测试清单 | 2026-11-04 |
| 尺码组管理 | `size_group` | [尺码组管理API.md](尺码组管理API.md) | REST/MCP 已实现；本轮补齐 8 个工具，运行时验证见测试清单 | 2026-11-04 |
| 客户档案 | `customer_master` | [客户档案API.md](客户档案API.md) | 本轮客户分类/默认类型/重置、联系人与地址详情及原主流程用户验收通过；REST/Skill/MCP 契约已更新；开发服务 `tools/list` 已发现 11 个客户工具（含分类选项），账号级权限过滤待核 | 2026-11-20 |
| 人员信息 | `person` | [人员信息API.md](人员信息API.md) | 人员档案 MCP 7/7 已在开发服务发现；列表、详情、职责选项、新增、补丁修改、软删除、恢复；敏感扩展字段拒绝；普通账号读写权限待核，模块整体待验收 | 2026-11-20 |
| 人员分类权限设置 | `person_category_scope` | [人员分类权限API.md](人员分类权限API.md) | 用户验收通过（2026-11-20）；REST、主建表、Skill 已补，开发服务 `tools/list` 已发现 2 个 MCP 工具；不同账号的授权和数据范围待核 | 2026-11-20 |
| 公司档案 | `company` | [公司档案API.md](公司档案API.md) | REST/MCP 已实现；本轮 `tools/list` 已发现；详见分组契约 | 2026-11-05 |
| 组织架构 | `org` | [组织架构API.md](组织架构API.md) | REST/MCP 已实现；本轮 `tools/list` 已发现；详见分组契约 | 2026-11-05 |
| 角色数据范围 | `role_scope` | [角色管理API.md](角色管理API.md) | 范围保存与菜单权限分离；实际测试和跨业务口径限制见任务记录 | — |
| 岗位管理 | `post` | [岗位管理API.md](岗位管理API.md) | REST/MCP 已实现；本轮 `tools/list` 已发现；详见分组契约 | 2026-11-05 |
| 建筑档案 | `building` | [建筑档案API.md](建筑档案API.md) | REST/MCP 已实现；本轮 `tools/list` 已发现；详见分组契约 | 2026-11-05 |
| 仓库管理 | `warehouse` | [仓库管理API.md](仓库管理API.md) | REST/MCP 已实现；本轮 `tools/list` 已发现；CSV 导入没有独立批量 API | 2026-11-05 |
| 仓库布局 | `warehouse_layout` | [仓库布局API.md](仓库布局API.md) | REST/MCP 已实现；本轮 `tools/list` 已发现；MCP 批量新增按行提交并返回部分成功结果 | 2026-11-05 |
| 框架原生能力接入 | `framework_native` | [框架原生能力接入API.md](框架原生能力接入API.md) | 系统管理、审批监控、代码生成完整工作流、独立控制台和 Swagger 已接入；角色权限记录已核对；MCP 不开放高权限系统维护操作 | 2026-11-24 |
| 审批中心 | `approval_center` | [审批中心API.md](审批中心API.md) | 用户验收上述页面；REST/MCP/Skill 已补齐，开发服务发现 13/13 审批工具并可读取 Skill；员工业务调用与普通账号权限边界待实调 | 2026-11-20 |
| SnailAI 员工侧入口 | snail_ai_employee | [../织云AI集成总体规划.md](../AI/织云AI集成总体规划.md) | ERP 右上角入口、员工 OpenAPI 身份、短时会话关联、MCP 权限过滤、写操作确认与本地 Skill 读取代码已完成；实时工具发现与员工验收待验证 | — |

---

## 二、接口速查（每接口一行）

### 颜色管理 color（`/system/color`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/color/list` | 查询颜色管理目录 | 只读 |
| `GET /system/color/export` | 获取导出数据，需查看及导出权限 | 只读；开发中待验证 |
| `POST /system/color/import` | 导入一条颜色，需导入及新增权限 | 写；开发中待验证 |
| `GET /system/color/options` | 查询业务颜色选项，停用项带 `selectable=false` | 只读 |
| `GET /system/color/next-code` | 获取下一颜色编码可编辑建议 | 只读 |
| `POST /system/color` | 新增颜色 | 写 |
| `PUT /system/color/{id}` | 修改颜色名称、色值、排序和备注 | 写 |
| `PUT /system/color/{id}/status` | 启用或停用颜色 | 写 |
| `DELETE /system/color/{id}` | 删除未被外键引用的颜色 | 写 |
| `POST /system/color/code-rule` | 修改颜色编码自动生成参数 | 写 |

> 权限码：`system:color:list/add/edit/remove/import/export`；导入同时要求新增权限、导出同时要求查看权限；编码规则复用 `system:config:edit`。导入/导出权限及只读详情为本次开发改动，待员工账号验证。MCP 工具：`color_list/options/next_code/create/update/set_status/delete/set_code_rule`；见[完整颜色管理契约](颜色管理API.md)。

### 物料档案 material（`/inventory/material`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /inventory/material/list` | 按员工分类权限查询物料目录 | 只读 |
| `GET /inventory/material/export` | 按员工分类权限读取导出数据 | 只读 |
| `POST /inventory/material/import` | 校验分类范围后逐条导入物料 | 写 |
| `GET /inventory/material/category-options` | 查询当前员工可见分类及树路径节点 | 只读 |
| `GET /inventory/material/default-category` | 查询当前员工可见范围内的页面默认分类类型 | 只读 |
| `GET /inventory/material/options` | 查询授权范围内启用物料 | 只读 |
| `GET /inventory/material/spec-templates` | 查询规格模板目录及字段定义 | 只读 |
| `GET /inventory/material/next-code` | 获取可编辑物料编码建议 | 只读 |
| `POST /inventory/material` | 新增物料档案及颜色关联 | 写 |
| `PUT /inventory/material/{id}` | 修改物料档案及颜色集合 | 写 |
| `PUT /inventory/material/{id}/status` | 启用或停用物料 | 写 |
| `DELETE /inventory/material/{id}` | 删除无业务引用物料 | 写 |
| `POST /system/config/material-code-rule` | 保存物料编码规则 | 写 |

> 权限码：`inventory:material:list/add/edit/remove/import/export`；导入同时要求新增权，导出同时要求查看权。编码及默认分类参数复用 `system:config:edit`。MCP 工具：`material_list/material_category_options/material_spec_templates/material_options/material_next_code/material_create/material_update/material_set_status/material_delete`；运行时已发现 9/9 工具，分类数据范围由服务端执行。物料档案一期、二期曾通过用户验收，本轮权限改动待复验；详见[物料档案 API](物料档案API.md)。

### 组织架构 org（`/system/org` 复用；档案类型 org_category 由用户自选，仅展示标识）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/org/list` | 查组织树/组织列表（支持 `orgCategory` 过滤、平铺返回） | 只读 |
| `GET /system/org/{orgId}` | 查单个组织节点详情（含 ancestors 层级链） | 只读 |
| `POST /system/org` | 新建组织节点（orgCategory 用户自选） | 写 |
| `PUT /system/org` | 修改组织节点 | 写 |
| `DELETE /system/org/{orgId}` | 删除组织节点（5 道前置校验） | 写 |

> 权限码：`system:org:list` / `system:org:query` / `system:org:add` / `system:org:edit` / `system:org:remove`（按发起员工角色过滤，无权限返回 403）。

### 尺码管理 size（`/system/size-data/size`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/size-data/size/list` | 查询尺码档案（含类型标签） | 只读 |
| `GET /system/size-data/size/options` | 查询业务选择用尺码（含状态） | 只读 |
| `GET /system/config/configKey/system.code.size` | 查询尺码自动编码规则（固定参数键） | 只读 |
| `POST /system/size-data/size` | 新增尺码 | 写 |
| `PUT /system/size-data/size/{id}` | 修改尺码档案 | 写 |
| `PUT /system/size-data/size/{id}/status` | 启用或停用尺码 | 写 |
| `DELETE /system/size-data/size/{id}` | 删除未被尺码组引用的尺码 | 写 |
| `POST /system/size-data/size/batch-tags` | 批量替换所选尺码的类型标签；空数组清空标签 | 写 |
| `POST /system/config/size-code-rule` | 更新自动编码开关、前缀和数字位数 | 写 |

> 权限码：尺码档案 `system:size:list/add/edit/delete`；编码规则 `system:config:edit`。9 个 MCP 工具已在 `SizeMcpTools` 注册，见[完整 API 契约](尺码管理API.md)。

### 尺码组管理 size_group（`/system/size-data/size-group`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/size-data/size-group/list` | 查询尺码组、成员顺序及标签 | 只读 |
| `GET /system/size-data/size-group/options` | 查询业务选择项及历史成员 | 只读 |
| `GET /system/config/configKey/system.code.sizeGroup` | 读取固定尺码组编码规则 | 只读 |
| `POST /system/size-data/size-group` | 新增尺码组 | 写 |
| `PUT /system/size-data/size-group/{id}` | 修改档案及成员顺序 | 写 |
| `PUT /system/size-data/size-group/{id}/status` | 启用或停用尺码组 | 写 |
| `DELETE /system/size-data/size-group/{id}` | 删除尺码组 | 写 |
| `POST /system/config/size-group-code-rule` | 修改自动编码规则 | 写 |

> 权限码：`system:size-group:list/add/edit/delete`；规则修改使用 `system:config:edit`。8 个 MCP 工具已在 `SizeMcpTools` 注册，见[完整尺码组契约](尺码组管理API.md)。

### 仓库管理 warehouse（`/system/warehouse`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/warehouse/list` | 按关键字、状态、仓库类型查询仓库 | 只读 |
| `GET /system/warehouse/options` | 查询建筑和负责人选项 | 只读 |
| `GET /system/warehouse/next-code` | 查询仓库编码建议 | 只读 |
| `GET /system/warehouse/{id}` | 查询仓库详情和类型标签 | 只读 |
| `POST /system/warehouse` | 新增仓库 | 写 |
| `PUT /system/warehouse` | 修改仓库 | 写 |
| `PUT /system/warehouse/{id}/status` | 启用或停用仓库 | 写 |
| `DELETE /system/warehouse/{id}` | 逻辑删除无布局仓库 | 写 |
| `POST /system/config/warehouse-code-rule` | 设置仓库自动编码规则 | 写 |

> 权限码：`inventory:warehouse:list/query/add/edit/remove`；规则设置为 `system:config:edit`。MCP 查询与写工具均已接入代码，写调用必须先获得员工确认；见[完整仓库管理契约](仓库管理API.md)。

### 仓库布局 warehouse_layout（`/system/warehouse-location`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/warehouse-location/options` | 查询仓库及入库定位深度 | 只读 |
| `GET /system/warehouse-location/tree` | 查询库区—货架—货位层级树 | 只读 |
| `GET /system/warehouse-location/list` | 按仓库、父级、层级、关键词、状态查询 | 只读 |
| `GET /system/warehouse-location/{id}` | 查询位置详情 | 只读 |
| `GET /system/warehouse-location/next-code` | 查询位置编码建议 | 只读 |
| `POST /system/warehouse-location` | 新增位置；页面导入也逐条调用此接口 | 写 |
| `PUT /system/warehouse-location` | 修改位置属性 | 写 |
| `PUT /system/warehouse-location/{id}/status` | 启用、停用或维护位置 | 写 |
| `DELETE /system/warehouse-location/{id}` | 逻辑删除未被引用的末级位置 | 写 |
| `GET /system/config/configKey/inventory.warehouseLayout.codeRule` | 读取固定的布局编码规则 | 只读 |
| `POST /system/config/warehouse-layout-code-rule` | 设置库区/货架/货位编码规则 | 写 |

> 权限码：位置查询 `inventory:location:list/query`，维护 `inventory:location:add/edit/remove`；规则设置 `system:config:edit`。MCP 支持单条及逐行部分成功的批量新增；见[完整仓库布局契约](仓库布局API.md)。

> 2026-11-17 认证 MCP 会话曾实际发现 125 个工具，其中 123 个属于织云业务工具，另有 2 个 `ruoyi-demo` 框架示例工具。2026-11-20 人员档案 MCP 加入并重启后，认证 `tools/list` 最新共发现 158 个工具：人员档案 7/7、人员分类权限 2/2、物料档案 9/9、审批中心 13/13。普通账号业务调用和权限边界仍需单独实调；物料写工具尚无实际调用记录。REST/OpenAPI 与 MCP 并非逐接口一一映射；MCP 不提供通用 HTTP、SQL 或高权限系统维护写入能力。

### 客户档案 customer_master（`/system/customer`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/customer/category-options` | 当前人员可见分类树、默认分类类型和受限标识 | 只读 |
| `GET /system/customer/list` | 客户档案分页查询；支持分类节点和分类类型筛选 | 只读 |
| `GET /system/customer/export` | 导出当前筛选页，须具备客户查看和导出权限 | 只读；本轮改动待验证 |
| `GET /system/customer/category-counts` | 当前人员可见客户总数及标签统计 | 只读 |
| `GET /system/customer/{id}` | 当前人员可见的客户主档、联系人、地址和标签 | 只读 |
| `GET /system/customer/duplicates`、`/sales-options`、`/options` | 同名提示、业务员筛选、启用客户选项 | 只读 |
| `POST /system/customer`、`PUT /system/customer/{id}` | 新增、修改 | 写 |
| `PUT /system/customer/{id}/status`、`DELETE /system/customer/{id}` | 启停、删除未被引用档案 | 写 |

> 分类筛选、默认类型/重置、人员分类范围及联系人脱敏规则见[客户档案 API 契约](客户档案API.md)。2026-11-20 开发服务 `tools/list` 已发现 11 个客户工具，包含 `customer_category_options` 和分类筛选参数；不同员工分类范围下的实际过滤仍须账号级核验，写操作按员工权限及确认要求执行。

### 人员信息与业务职责（`/system/person`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /system/person/business-duty-options` | 查询可多选业务职责代码与名称 | 只读；`system:person:list` |
| `GET /system/person/{userId}` | 人员详情增加 `businessDuties` 字符串数组 | 只读；沿用人员数据范围 |
| `POST /system/person`、`PUT /system/person` | 新增/修改请求支持 `businessDuties` 多选数组 | 写；沿用 `system:person:add/edit`，业务审计记录职责前后值 |

一期职责代码：`SALES` 业务员、`FOLLOWER` 跟单员、`PURCHASER` 采购员、`PLANNER` 计划员、`WAREHOUSE` 仓管员、`QUALITY` 质检员。职责仅用于单据责任人候选过滤和服务端引用校验，不授予菜单/操作/数据权限。客户订单业务员、跟单员候选分别按 `SALES`、`FOLLOWER` 过滤；采购单实现时按 `PURCHASER` 过滤，采购操作权限仍单独校验。

人员档案 MCP 工具及字段隐私、补丁更新、软删除和恢复契约见[人员信息 API 与 MCP 契约](人员信息API.md)。2026-11-20 新增并在开发服务发现 7 个工具；列表/详情仅输出工作必需字段，新增/修改拒绝证件、银行卡、家庭住址、出生信息、保险及社保金额等敏感扩展字段；密码重置、彻底删除和全量导出不开放 MCP。

人员钉钉号：列表和详情返回 `dingtalk_account`；新增及修改通过 `ext.dingTalkAccount` 传入，选填，去除首尾空白，最长 128 字符，空字符串清空；未提供该字段时保留旧值。详情需要 `system:person:query` 并受人员数据范围约束，新增和修改分别需要 `system:person:add` 和 `system:person:edit`，变更纳入人员业务审计。该字段仅登记钉钉号，尚未完成钉钉企业身份校验、绑定或消息推送。

客户订单 PO 支持 `offlineDate` 默认下线日期；`GET /order/customer-orders/options` 返回 `offlineLeadDays`，由系统参数 `order.customer.offlineLeadDays` 设置，未设置时为 0 个自然日。前端按 PO 默认交期计算建议日期，允许手动修改，保存后作为订单快照。`POST /system/config/order-offline-lead-days` 接收整数 `days`（0–3650），需要系统参数编辑权限。款式规格行支持 `unitPrice` 加工单价（可空、非负、最多两位小数），服务端以精确十进制计算 `processingAmount`；空单价代表待填写，不等同零。单款单价按件，套装单价按套。订单总额按各规格金额汇总，缺失单价时标记金额未完整。

客户订单选款接口 `GET /order/customer-orders/styles/{id}` 在款式分类权限校验通过后返回有效规格及 `defaultBrand`。款式关联品牌时为 `{value, label}`，字段分别为十进制品牌 ID 字符串及名称，未关联时返回 `null`；已停用但仍关联款式的品牌照常返回。订单明细品牌由服务端在新行首次保存时读取款式关联并保存 `brandId` 和 `brandName` 快照，不接受客户端改选或清空；明细键和款式未变的已有行保留原有品牌快照，包括已有的明确留空。换款或新增规格行按保存时的款式品牌生成快照。

品牌字段接入前的订单明细，若款式当前已关联品牌，`GET /order/customer-orders/{id}` 会附加 `currentStyleBrandId` 和 `currentStyleBrandName` 供回显。明细明确留空或已有品牌快照时沿用订单原值。参考字段只在详情中返回，订单存档、列表品牌筛选和统计仍使用订单保存的品牌。

客户订单套装行在各自 PO 内以订单明细键、款式和 `setSpecId` 识别原有规格。保存、提审或草稿直接审核时，可唯一对应原行的套装规格保留服务端已有 `configuration` 子款色码及每套件数快照和原生产方式；继续检查父款、当前子款及快照子款的分类权限。历史配套缺失时提示核对，不以当前档案静默补写。新行或更换规格时重新校验当前套装档案并生成配套。数量和交付分配仍按原明细键校验，客户端不能提交配套覆盖服务器快照。

客户订单价格权限改造（开发中）：`order:customer-order:price:view` 控制价格和金额返回；`order:customer-order:price:edit` 与查看权限共同控制价格填写和修改，仍需单据编辑权限。无查看权限时订单列表、详情、写操作响应及审批详情不返回 `unitPrice` 和 `processingAmount`；无价格编辑资格时按稳定明细键保留旧价、拒绝未经授权变更以及移除已定价规格。订单关键字查询不搜索包含价格的整份 JSON；订单操作日志的详细载荷按价格查看权限控制。价格权限迁移见 `sql/客户订单价格权限_20261201.sql`，角色需由管理员分配；普通员工真实会话及接口旁路验证待完成。

客户订单操作权限分别为 `order:customer-order:list`、`add`、`edit`、`submit`、`review`、`cancel`、`unapprove`，价格权限另行控制。新增权限点由管理员配置，迁移脚本为 `sql/客户订单操作权限拆分_20261202.sql`。配置普通审批流程时使用提审权限提交；未配置流程时审核人员可直接审核草稿。`action=unsubmit` 需要提审权限并清除需求快照。`POST /order/customer-orders/{id}/reverse-approval` 需要反审核权限和原因：配置反审核流程时发起审批，未配置时直接退回草稿并清除需求快照。两种方式均检查版本和未取消的物料需求计划；关联计划必须先处理。其他下游单据接入后仍须补充引用检查。

客户订单提交和审核不以 BOM 完成作为前置条件；草稿中的用料试算是临时预览。已审核订单可调用 `POST /order/customer-orders/{id}/demand/calculate`，提交当前 `revision`；已有快照时还须明确传入 `recalculate=true`。接口要求订单列表及制单权限和订单数据访问范围。关联的需求计划若仍是未调整草稿，会在同一事务内同步新的完整算料快照；计划存在人工调整、已提交或已审核状态时，重新算料会被拒绝，避免覆盖计划工作。BOM 缺失或用料不完整时返回 `saved=false` 和带缺失原因的 `plans`，不写入正式快照；全部完整时返回 `saved=true`、`plans` 和最新 `order`，事务内归档旧用料快照、保存新快照并记录业务审计。订单列表 `demandState` 区分未算料、已算料、BOM 更新、BOM 不可用和待核对。历史表增量见 `sql/订单算料快照历史_20261114.sql`。独立物料需求计划接口、字段、审批、权限和迁移状态见[物料需求计划 API 契约](物料需求计划API.md)；前后端构建与 WSL 开发库迁移已通过，待用户验收；MCP/Skill 尚未接入。

### 物料需求计划 material_demand_plan（`/order/material-demand-plans`）

| 方法 + 路径 | 说明 | 读/写 |
|---|---|---|
| `GET /order/customer-orders/list` | 按关键词、状态及可见范围分页查询，接受 `pageNum`、`pageSize`，返回 `{rows,total}` | 只读 |
| `GET /order/material-demand-plans/list` | 按计划号、来源订单、客户、PO、单据状态和算料状态分页查询，接受 `pageNum`、`pageSize`，返回 `{rows,total}` | 只读 |
| `GET /order/material-demand-plans/{id}` | 查询计划主单、来源明细、物料汇总及数量调整历史 | 只读 |
| `GET /order/material-demand-plans/eligible-orders` | 查询可补生成计划的已审核订单 | 只读 |
| `POST /order/material-demand-plans/generate/{orderId}` | 从已审核订单幂等补生成需求计划草稿 | 写 |
| `PUT /order/material-demand-plans/{id}/quantities` | 按修订号保存计划数量并记录调整原因 | 写 |
| `POST /order/material-demand-plans/{id}/transition` | 提交、撤回、直接审核/退回或取消计划 | 写 |

> 独立接口契约、参数、权限、幂等、副作用及审批前置见[物料需求计划 API 契约](物料需求计划API.md)。全部写入口使用 `@RepeatSubmit`，业务层另以来源订单幂等、修订号和状态校验防止重复生成/过期覆盖。MCP 工具未注册，不能通过智能体运行时调用。

### 公司档案 company（`/system/company`）

列表、详情、OSS 文件引用查询、新增、修改、设置默认公司、软删除接口和权限见[公司档案 API 契约](公司档案API.md)。切换默认公司会影响登录页及首页展示，智能体须在写入前展示影响并取得确认。本轮 MCP `tools/list` 已发现公司档案工具。

### 组织架构 org（`/system/org`）

组织树、详情、组织选项、业务管辖查询与全量替换、新增、修改、删除接口及数据范围约束见[组织架构 API 契约](组织架构API.md)。本轮 MCP `tools/list` 已发现组织架构工具。

### 岗位管理 post（`/system/post`）

岗位分页、详情、选项、组织树、新增、修改、启停、批量删除接口及权限见[岗位管理 API 契约](岗位管理API.md)。本轮 MCP `tools/list` 已发现岗位管理工具。

### 建筑档案 building（`/system/building`）

建筑用途选项、列表、详情及写入接口见[建筑档案 API 契约](建筑档案API.md)。2026-12-07 已以管理员会话发现并调用 `building_category_options`。

---

## 三、维护约定

1. 每个用户验收通过的功能都补充分组 API/MCP 契约文档、Skill 并更新本索引。准确标明 REST 实现和 MCP 运行时接入状态；未注册的工具不可标成可用。
2. 分组文档必须含**机器契约五字段**（幂等性/副作用/前置条件/是否需审批/权限要求），缺一不算达标。
3. 示例必须是**可直接运行的 curl/JSON**，与后端实测一致（禁止凭记忆写）。
4. 功能验收后在 `Docs/Skills/<功能名>/SKILL.md` 建立 Skill；MCP 工具接入时按《内嵌智能体规范》逐组登记。Skill 必须声明所依赖工具是否已注册，不以文档存在暗示运行时已接通。


## 客户档案（2026-11-02）

- GET /system/customer/list：分页，keyword/status/salesId/tagId；返回 rows/total。
- GET /system/customer/{id}：主档、contacts、addresses、tagIds、tagOptions（含停用名称）；只读权限联系方式脱敏。
- GET /system/customer/duplicates：name/id，同名计数仅提醒，不强制拒绝。
- GET /system/customer/sales-options：业务员及岗位、组织、小组筛选所需非敏感信息。
- GET /system/customer/options：仅启用客户，供新业务引用。
- POST /system/customer：自动编号，事务保存主档和子项。
- PUT /system/customer/{id}：编辑，不能覆盖编号。
- PUT /system/customer/{id}/status：状态0启用/1停用，不改变历史业务。
- 权限：查询list、新增add、修改与启停edit，前缀system:customer；不提供物理删除。
- 联系方式只有客户维护权限可读原值；操作日志不保存客户请求与响应正文。
- 停用标签原关联可保留且显示名称，新增关联服务端拒绝。

客户订单草稿的订单默认、PO 和交付批次均支持结构化目的地：服务端检查地区状态与归属，并保存当时国家名称、地区路径与快照标识。未变更地区保留原名称快照，旧目的地文本继续回显；空国家对象显式清除地区，PO 未指定地区时页面跟随订单。区域和国家删除时检查已保存订单快照中的引用。客户地址使用当前所选行政区节点 ID（可停在任意层级）；已停用原值可保留。客户地址和订单目的地联动已开发，员工账号和业务联动仍需验收。

行政区 /system/administrative-regions 以 ID 和 parentId 保存用户维护的任意深度层级；列表为平铺记录，由 parentId 还原树。编码是最多50字符的业务字符串，同一国家内不区分大小写唯一并保留前导零。新增未传编码时按国家或直属上级编码为前缀、同一直属上级范围独立递增，默认每级两位；手工、修改和删除过的编码保留历史，自动生成不回收编号。自动编码关闭时必须手动填写；上级未编码时须先补齐。有下级的行政区不能直接调整上级或修改已有编码。客户地址关联员工所选行政区节点 ID，可停在任意层级；客户订单、PO及交付批次目的地另存结构化地区 ID 和单据快照。

## 国家/地区与行政区

- 国家/地区及行政区 REST、权限、自动编码、删除保护、MCP、Skill 和客户地址字段契约见[国家地区API.md](国家地区API.md)。
- GET /system/country-region/options 仅要求登录并包含停用项供历史显示；目录列表和行政区管理查询需 system:country:list。
- 国家/地区编码创建后固定；国家/地区删除采用软删除，且服务端检查客户主档、地址、订单目的地和下级行政区引用。
- 行政区树由用户维护；系统不预置省市县，不设层级上限。行政区自动编码默认每级两位，按国家编码或直属上级编码逐级生成，并保留已用历史。
- 客户地址的行政区字段使用行政区 ID；旧省、市、区文本字段只作兼容。客户订单、PO和交付批次的目的地与客户所在地分别保存。

- [款式档案 API](款式档案API.md)：单款、套装、规格、附件及 MCP 契约。
- [款式 BOM API](款式BOMAPI.md)：BOM 版本、用料规则、覆盖核对、试算及 MCP。
- [款式部件裁片 API](款式部件裁片API.md)：三个基础目录及一张款式部件裁剪构成配置的完整关系树契约；部件、裁片和裁剪类型资料已验收，三类基础资料均已登记 MCP/Skill；裁剪类型认证运行时发现和目录审计实调仍待员工会话，款式构成和角色权限页面仍待分别验收。
- [生产业务关联设置](../功能任务/ZY-ERP-20261215-生产业务关联设置.md) 使用 `GET /production/business-links`（`system:config:list`）和 `PUT /production/business-links`（同时要求 `system:config:edit`）。返回业务动作 `actions`、可选工序 `operations`（含所属工段及助记码）和 `settings`。PUT 整体提交 `settings`，包含整数 `revision` 及动作键到 `{ids, defaultId}` 的 `operations`。ID 用字符串，未配置用空数组和空字符串。保留全部动作键，过期须重读，无须提交工段。
- `GET /production/catalog/operation/business-options` 使用工序列表权限，返回可关联业务。工序列表返回 `businessKey/businessName/businessDefault/linkRevision`。工序新增或编辑时可传 `businessLink: {key, revision}`，需工序相应权限及参数查看、编辑权限。省略保留原关联，空键解除，编辑时用列表的 `linkRevision`，新增不用传修订号。
- [款式工艺要求 API](款式工艺要求API.md) 提供有序要求明细、多面料松布控制、普通提示、附件及工序引用反查。
- [款式工艺方案 API](款式工艺方案API.md) 提供按款式建立方案、工序路线编排、草稿修订及审核发布。

人员分类权限设置的 REST、MCP 和授权结构详见[人员分类权限 API](人员分类权限API.md)。该设置需单独授予 `system:person:categoryScope`，不能通过普通角色并集隐式获得。

### 智能体对话诊断

`GET /snail-ai/admin/traces/conversations` 和 `GET /snail-ai/admin/traces/conversations/{traceId}` 需要 `system:snailai:trace:list`。有上游对话编号时按员工、智能体和对话编号归组；未取得编号时独立显示本轮。`GET /snail-ai/admin/traces/{traceId}/images` 使用同一权限，缺少可确认图片归属的上游标识时返回空列表。这些诊断接口供 ERP 管理页面使用。

### 数字显示精度

登录后通过 `GET /system/config/configKey/system.display.decimals` 读取 JSON 字符串。保存使用 `POST /system/config/display-decimals`，需要 `system:config:edit`，示例请求为 `{"bomUsage":4,"purchasePrice":4,"costPrice":6,"percentage":2}`。四项必填，均为 0～8 的整数。数量优先读取所用单位的显示位数。显示参数供只读展示使用，单据计算及保存使用原始数值。

## 自主订单

路径基址为 `/order/self-orders`。以下接口都需要 `order:self-order:list`，普通员工只读写自己创建的单据，审核人员可跨创建人查看和审核，但不因此取得他人草稿编辑权。超级管理员可在具备相应操作权限时维护全量。

| 方法和相对路径 | 输入与响应 | 附加权限 |
|---|---|---|
| GET / | 可传 keyword、status、page、size。返回 rows、total。每行含 lines，与详情共用品牌和补码规则，数量按件、套分别汇总 | — |
| GET /options | 返回启用公司、可选款式及分类树 `categories`。款式带 `categoryId`，树节点带 `selectable` 区分可选分类和定位用的祖先；选款遵循人员分类授权及款式默认分类类型 | — |
| GET /styles/{styleId}/specifications | 返回有效规格，字段为 specKey、colorName、sizeName、skuId、skuCode。同时返回款式品牌 brandId、brandName。套装另带 configuration（子款 ID、款号、款名、颜色与尺码 ID 和名称、每套件数），用于录单时按同一子款筛选色码。保存时服务端重新核实新规格，已有行沿用原配套。未编码规格同样可录单，skuId 与 skuCode 为 null | — |
| GET /{id} | 返回单号、归属公司、目标日期、revision 及 document。明细品牌快照为 brandId、brandName，明确为空时保持空。历史缺字段行可返回只读 currentStyleBrandId、currentStyleBrandName。可匹配档案补码的未编码行另返回 `supplementedSku: { id, code }` | — |
| POST /demand/preview | 已保存订单传 id、revision。试算未保存的增改时另传 lines，每项为 styleId、specKey、quantity，新增单不传 id。按现行已审核 BOM 及服务端确认的订单规格回传逐规格试算，包括 bomId、bomCode、bomVersion、details、totals、gaps 或 issue；details 含库存单位用量及可用的 purchaseUnits。接口只读 | 使用已保存数量时需能查看该单；提交未保存规格时按订单状态核对新增或编辑权限 |
| POST / | date、targetDate 为 ISO 日期；companyId 和 lines 必填，lines 每项提交 styleId、specKey、quantity，新规格品牌由服务端读取，已有行保留原快照。已有 SKU 可随行提交 skuId、skuCode 供校验。batch、remark 可选。新增由系统发订单号，编辑传 id 和 revision。兼容旧端仅传 skuId、skuCode、quantity | 新增为 `order:self-order:add`，编辑为 `order:self-order:edit` |
| GET /approval-state | 返回 approvalConfigured、reverseApprovalConfigured，分别表示审核和反审核流程是否绑定 | 查看权限 |
| POST /{id}/transition | 传 revision、action。submit 提交审核，unsubmit 撤回，approve 审核通过，return 退回修改时填写 reason。返回最新订单 | submit、unsubmit 用 `order:self-order:submit`，approve、return 用 `order:self-order:review` |
| POST /{id}/reverse-approval | 传 revision 和非空 reason。未绑定时直接退回草稿，已绑定时创建反审核申请，返回最新订单 | `order:self-order:unapprove` |

状态为 draft（草稿）、submitted（待审核）、approved（已审核）。只有草稿可编辑。未绑定审核流程时可直接审核已保存草稿。绑定后提交进入审批中心，按节点办理，不能从订单直接通过流程。workflowManaged、workflowPending 标识流程接管及待办情况。反审核审批期间保持已审核，reverseApprovalPending 和 reverseApprovalInstanceId 用于提示和查看进度。审批不生成正式物料需求。

主键和 SKU 编码用字符串传输。新明细按款式与规格校验分类权限、规格状态和重复项，保存配套及当时的 SKU，SKU 可空。已有行沿用保存时的快照。详情与保存响应只为原 SKU 为空且有权限查看的完全匹配规格返回 `supplementedSku`。套装须核对发码快照中的子款、颜色、尺码和每套件数；补码字段仅供读取，原 `skuId`、`skuCode` 保留。

## 公共订单调整 order_adjustment

页面使用登录态调用 REST，路径前缀 `/order/order-adjustments`。权限前缀 `order:order-adjustment:`，除本人任务摘要接口外，同时校验对应原订单的读取及数据范围。标识按十进制字符串传输，修订号为整数。未注册专用 MCP 工具。实测边界见[任务记录](../功能任务/ZY-ERP-20261219-公共订单调整.md)。

| 方法及相对路径 | 输入与用途 | 结果或副作用 |
| --- | --- | --- |
| GET /sources | sourceType 必填，keyword 可按原订单号检索 | 可见的已审核订单 |
| GET /source | sourceType、orderId | 当前 sourceRevision、scopes、可调日期及规格行 |
| GET /list | 可按 sourceType、orderId、batchNo、status 筛选 | 当前权限内的调整记录 |
| GET /{id} | 调整单主键 | 原单、原因、前后值、影响范围、审批和任务进度 |
| POST /preview | 一份调整输入 | 返回 changes、impacts 和 canCreate，不保存或占用原单 |
| POST /batch | requestId 为本次操作 UUID，orders 为调整输入数组 | 按原单独立创建草稿，返回 batchNo 和 results |
| PUT /{id} | 调整输入另加当前调整单 revision | 保存可编辑的草稿或退回单 |
| POST /{id}/void | revision、reason 必填 | 作废本人草稿或退回单，保留原因和历史 |
| POST /{id}/submit | revision | 提交并绑定适用审批流程 |
| POST /{id}/decision | revision、action 为 approve 或 return，退回必填 reason | 直接审核或退回。已进入审批流程时在审批中心办理 |
| POST /batch/submit | orders 数组，每项含 id、revision | 逐单提交，逐项返回结果 |
| POST /batch/decision | 同批量提交，另带 action、reason | 每张单独立校验和办理 |
| GET /unassigned | pageNum、pageSize | 可见原单范围内未指派、原负责人失效或权限不足的未办任务 |
| GET /tasks/{taskId}/candidates | keyword、pageNum、pageSize | 校验待办及原单范围，仅返回合格办理人的 userId、name、jobNo |
| POST /tasks/{taskId}/assign | ownerId、previousOwnerId，首次分配时 previousOwnerId 传 null | 复查原责任人和候选人授权，指派并发送站内提醒 |
| GET /tasks/{taskId}/handover | 与补派相同权限，允许查已办任务 | canRegister、message、现行交接 id、双方姓名及原因 |
| POST /tasks/{taskId}/handover | successorId、previousOwnerId、reason | 原下游制单人不能办理且任务未办时，登记并同时改派。仅作用于相同来源、原单和下游目标 |
| DELETE /tasks/{taskId}/handover | 查询参数 handoverId | 撤销指定登记，保留历史和已分配任务 |
| POST /tasks/{taskId}/replacement | replacementNo、expectedCurrentTargetId | 原目标取消后关联同源同范围的重编单，重新核对当前目标和访问权限 |
| GET /my-tasks | status 可为 OPEN、DONE 或省略，按 pageNum、pageSize 分页 | 仅返回本人获派的下游任务摘要，不授予原单查看权 |
| POST /my-tasks/{taskId}/resolve | mode、reason 必填，按任务主键校验本人身份 | 仅办理本人任务，返回任务摘要 |
| POST /{id}/tasks/{taskId}/resolve | mode、reason 必填 | 仅记录关联任务办理结果 |

连续调整按同一来源和下游单据归并未办任务。详情 impacts[].targetChanges 保存处理目标。taskStatus 保留 OPEN/DONE，taskOutcome 区分 MERGED（并入后续调整）、AUTO_VERIFIED（下游生效后核销）和 MANUAL（人工办结），历史数据允许为空。本人只见获派范围的规格和交期前后值。人工办结须传 mode（OFFLINE 线下已处理，NO_CHANGE 无需变更），reason 填办理依据或凭据，最长 494 字。关联需求仍待审、退回或撤回待处置，或投产草稿未确认时须先处理下游。currentTargetId 和 replacementNo 指示当前绑定。

查询需 list 权限，预览需 add 或 edit，建单需 add，修改和作废需 edit，提交需 submit，直接审核或退回需 approve，办理任务需 handle。待分配、候选人查询和指派均实时核对 list、approve、handle 及原单可见范围，候选人须账号有效且具备 list、handle。状态包括 DRAFT（草稿）、PENDING（待审核）、RETURNED（退回）、EFFECTIVE（生效）和 VOIDED（作废）。

查询分页使用 pageNum、pageSize，默认第 1 页、每页 20 条，每页最多 100 条，读取 data.rows 和 data.total。写入先检查响应 code，再逐项检查 data.results 的 error。每批 1 至 100 张。网络超时应以原请求标识和相同内容重试，修改内容后作为新操作。不能因总体请求成功就认定全部单据已生效。

调整输入示例，具体主键、修订和范围键须从来源接口取得。

```json
{
  "sourceType": "SELF_ORDER",
  "orderId": "123",
  "sourceRevision": 2,
  "reason": "调整入库目标",
  "changes": [{"scopeKey":"self","afterDate":"2027-01-15"}]
}
```

sourceType 取 CUSTOMER_ORDER 或 SELF_ORDER。reason 必填，调整客户承诺交期还须提供 customerConfirmation，文本最长 500 字。changes 为 1 至 500 项，每项以 scopeKey 定位范围。有分批的 PO 也有默认交期范围，此时只在具体批次范围调量。改期传 afterDate（YYYY-MM-DD），调量传 lineKey 和整数 afterQuantity（调整后的目标量）。每个字段在同一请求内只写一次。原单版本过期须读取最新范围并重新确认，调整单版本过期须刷新详情。已生效记录不能重复冲减原单。

批量创建、提审和审核按原单独立事务返回。某一项写入异常时保留其错误，继续处理后续项。调用方应先刷新核对该项实际状态，避免重复发起。直接审核须同时满足实时调整权限及原单访问范围。流程办理在进引擎前复核账号、待办、调整查看和审批权限。已办结任务以相同说明重试不新增办结审计，不同说明拒绝覆盖。

列表和详情的 canMaintain 指示当前人员是否具备制单人身份，操作仍须核对权限和单据状态。workflowManaged 表示当前实例由审批流程办理。本人任务返回 taskId、adjustmentNo、targetType、targetId、targetNo、message、taskStatus、resolution、createdAt、resolvedAt、taskOutcome 和 targetChanges，不返回原订单正文、客户确认内容或其他任务的调整项。办理本人任务需 list 和 handle 权限，状态为 OPEN 或 DONE。待分配清单及人工指派还需 approve 权限和来源单据访问范围。已办结任务不可转派。原订单详情的 approvedScheduleLocked 标识反审核后应保护的交期，批次已有 batchKey 须原样传回。

### 统一投产来源（第二批，本地验证）

- 款式新增、编辑及查询增加布尔字段 `setOnly`，仅单款有效。默认允许独立下单，更新省略时保留旧值。开启后两个订单入口均不允许新增该独立规格，原单原规格和套装组成保留。
- `GET /production/plans/order-options` 及 `GET /production/plans/order-options/{orderId}` 接收 `sourceType`，缺省为 `CUSTOMER_ORDER`，自主订单传 `SELF_ORDER`。返回按 `sourceType + sourceOrderId` 区分来源，旧 `orderId` 仅表示客户订单。自主选单须有自主订单查询权限，按原单可见范围过滤。
- `POST /production/plans/from-self-order/{orderId}/output` 复用投产请求。仅传一个组，`scopeKey=self`，PO、交付批次索引及需求单依据留空。使用候选返回的 `lineKey`、实际承接量 `committed` 及加放 `extra`，分开生产按子款件数提交。生产批次文本不作主键。
- `GET /production/plans?outputView=true` 查投产，`GET/PUT /production/plans/{id}/output` 查看、修改投产，`POST /production/plans/{id}/output/confirm` 审核，取消、删除沿用原操作及权限。订单改期后的草稿须复核保存，原审核快照不重写。自主来源按投产核算正式物料需求，到料、排期和外协复用下节分项接口。

### 生产计划工作台

- 列表 focus 可选 pending、demand、arrival、schedule、late、review、risk，按权限过滤后分页。详情 arrivalCoverage 表示预计分配。订单需求 budgetCoverage 按 PO、交付批次列出已审核正式需求覆盖的承接量与剩余订单量，不含加裁。
- 两种来源统一从 GET /production/plans/work/{work}/from-output/{id} 读取投产基础，以 POST 同路径新增 arrival、schedule、outsourcing。回读与保存使用分项 workId。到料预览在新增路径追加 /preview，修改时传 workId。排期 POST /production/plans/work/schedule/from-output/{id}/preview 或 /production/plans/work/schedule/{workId}/preview，提交 WorkSave，返回 groups 的前后日期、风险与外协影响，不落库。

- `GET /production/workbench` 按订单分页，支持 keyword、sourceType、poNumber、page、size。返回 rows、total。来源为 CUSTOMER_ORDER 或 SELF_ORDER。未投产的已审核订单也可从这里承接。
- `GET /production/workbench/{sourceType}/{orderId}` 可按 planId、poNumber 限定查看范围。返回 order、plans、demands、arrivals、schedules、outsourcing、arrivalBatches、arrivalUnplanned、risks。越范围的投产编号不允许混用。到料依据已变的单据保留原始批次供复核，当前汇总排除这些历史安排。实收未接入时为空。
- 两接口只读，沿用 production:plan:list。自主来源追加订单可见范围，物料需求追加原单列表权限和分类限制。汇总不包含订单价格，不新增工作台审核权限。
- 到料沿用 `/production/plans/work/arrival`。按订单从 `/from-customer-order/{orderId}` 新建，按投产从 `/from-output/{id}` 新建，均为 POST。新建不复用同来源已有单号。GET `/{workId}` 按单回读，PUT `/{workId}` 修改投产到料，PUT `/{workId}/order-arrival` 修改订单到料。修改核对单据修订，按投产保存还须核对主计划修订及用料依据。订单预览可带 workId 校验当前单。

### 工段任务与实收分配（2026-12-21）

根路径 `/production/tasks`。ID 按字符串处理，数量以任务件数或对应物料库存单位传递。工作台沿用原订单与投产权限，物料预算明细另取 `GET /order/material-demand-plans/{id}`。工作台投产分组补充规格行，排期与外协保留交期上下文，禁止透出订单单价。

| 方法及相对路径 | 用途 |
| --- | --- |
| GET 根路径、GET /{id} | 按 planId 查任务、查看任务详情，列表需任务查看或物料权限，详情按计划或班组范围校验 |
| GET /mine、GET /groups | 当前班组任务（planId 可省略）和可选班组。执行权限仅允许本组办理及指定接收。 |
| GET /options/{planId}、POST 根路径 | 返回可派范围，提交 scheduleId、poNumber、deliveryIndex、stageKey、lineKey、workshopId、groupId、quantity、processVersionId |
| POST /{id}/{action} | 传 revision，按动作附 quantity、qualifiedQuantity、groupId 或 reason。cancel 归下达岗，issue-material、return-material 归库管，start、report、complete、transfer、receive 归执行岗。 |
| GET /materials/{planId} | 查询可管仓库、实收批次与物料分配 |
| POST /materials/receipts、/materials/allocations | 实收传 planId、warehouseId、receiptNo、batchNo、materialKey、supply、receivedQuantity、qualifiedQuantity、remark。分配传 planId、receiptId、poNumber、deliveryIndex、stageKey、lineKey、quantity。 |
| POST /materials/allocations/{id}/release、/materials/receipts/{id}/void | 传 reason，释放余额或冲销无占用批次。 |

权限前缀 `production:task:`，分别为 list、issue、execute、material。任务选项可由下达或物料岗读取。执行岗从 `/production/my-tasks` 进入，无需取得整个计划工作台权限。提交冲突须重读后再办理。
