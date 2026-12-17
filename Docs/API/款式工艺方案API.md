<!--
文件版本：1.0.0
文件用途：定义款式工艺方案及版本接口
功能目的：定义款式工艺方案及版本接口
设计思路：按选款、草稿、复制、修订和发布说明字段与返回值
实现方法：按选款、草稿、复制、修订和发布说明字段与返回值
关键约束：发布版只读，保存校验修订及工序前序关系
依赖与引用：Docs/功能任务/ZY-ERP-20261214-款式工艺方案.md
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-17
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
-->
# 款式工艺方案 API

基址为 `/rd/style-process`。所有接口复用员工认证及款式分类数据权限。成功响应使用 `R` 包装，长整型主键以字符串传输。

| 方法与路径 | 权限 | 请求 | 响应 |
|---|---|---|---|
| GET `/` | `rd:style-process:list` | 可选 `keyword`、`styleId`、`state` | 方案以及最新版本、最近发布版本摘要 |
| GET `/styles` | 列表 | 无 | 可选单款或子款 |
| GET `/options/{styleId}` | 列表 | 款式 ID | 款式、构成状态及修订、按裁剪类型区分的部件和裁片、有效工序和工段 |
| GET `/{id}/versions` | 列表 | 方案 ID | 版本编号、状态、版本来源和发布时间 |
| GET `/{id}/versions/{versionId}` | 列表 | 方案、版本 ID | 带修订令牌的版本快照 |
| GET `/copy/{versionId}` | 列表、新增 | 来源发布版本 ID，目标 `styleId` | 复制用的工艺文档 |
| POST `/` | 列表、新增 | `styleId`、可选 `sourceId`、`document` | 创建后的初版草稿 |
| PUT `/{id}/versions/{versionId}` | 列表、编辑 | `revision`、`document` | 保存后的草稿 |
| POST `/{id}/revise` | 列表、编辑 | 方案 ID | 已有草稿或基于最近发布版本建立的修订草稿 |
| POST `/{id}/versions/{versionId}/publish` | 列表、审核 | `revision` | 新的只读发布版本 |

`document` 包含 `name`、`capability`、`remark`、有序 `nodes` 和 `changes`。工序节点用 `key` 识别，`predecessors` 指向同版本中顺序更早的节点。节点包含 `operationId`、`scope`、可选 `relationId`、`cutTypeId`、`execution`、`report`、`reportTarget`、`quantityBasis`、`accounting`、`standardMinutes`、`equipment`、`instruction`、`quality`、`prices`。计价行包含 `mode`、`unit`、`quantitySource`、`rate`。后台以实时档案验证草稿和发布，更新后返回显式快照。

保存与发布检查修订令牌，过期请求不会覆盖别人保存的版本。发布校验标准工时、报工对象、工序档案、前序及部件构成的有效性。

部件节点通过 `relationId` 引用款式部件裁剪类型关系，服务端从该关系确定 `cutTypeId`。裁剪节点可传 `cutTypeId` 绑定本款类型，省略时为通用裁剪。已保存版本的 `document.areas` 保存完整范围和裁片，每条对应本款的一个部件与裁剪类型关系。`pieces` 含裁片关系 `id`、裁片 `name` 和单件 `quantity`。工序数量为零的部件仍在构成快照中。旧版本可能缺少 `areas`。

自 2026-12-15 起，选款构成和新保存的版本快照在每个 `pieces[]` 项返回裁片包标识 `bundleId`（字符串）及可空的手工包名 `bundleName`。返回顺序按构成中的包及包内裁片排序。编辑端按包标识聚合，独立分包不参与合包编号，未命名合包按部件名和合包序号展示。保存时由服务端读取构成生成这些字段。旧发布版可能缺少分包信息，不用当前构成替代。

2026-12-15 起，工序选项与新保存、审核发布的节点沿用工序档案的 `stageId/stageName`，另提供可选工序动作 `businessAction`（含 `key/name/usage`）。旧版本的 `businessRoles` 只用于历史展示。服务端按档案 ID 读取[生产业务关联设置](../功能任务/ZY-ERP-20261215-生产业务关联设置.md)，不采信客户端填写的业务含义。历史版本允许缺少字段。

## 工序引用工艺要求

- `GET /rd/style-process/requirements/{styleId}` 返回同款已发布的工艺要求版本及条目，需方案查询和款式分类权限。
- 方案 `document` 可提交 `requirementVersionId`，节点可提交 `requirementKeys[]`。版本须属同款并已发布。按要求独立键引用，一条松布控制可含多种面料，仅适用关联松布、拉布业务的工序。服务端保存 `requirementVersion` 摘要及各节点的 `requirements[]` 快照。跨款复制清除来源款引用。
- 首件确认随方案引用的要求版本生效。服务端从该版本提取 `first_piece` 条目并保存为 `document.firstPieceRequirements[]`，供整组缝制任务读取。每条快照包含试做件数、生产组确认方式和可选的 PO、颜色、尺码细分。条目键不能写入 `requirementKeys[]`。跨款复制时清除旧款首件快照，已发布的历史版本保留原快照。
- 缝制巡检从方案引用的正式要求版本提取为 `document.sewingInspectionRequirements[]`，含每日最低次数、可巡检对象、判定标准及附件。条目键禁止写入 `requirementKeys[]`，实际抽查工序由现场记录确定。跨款复制清除旧款巡检快照，历史版本保留原口径。
- `GET /rd/style-process/{id}/versions/{versionId}/operations/{nodeKey}/guidance` 读取指定正式方案的工序提示、工艺及质量补充和要求版本信息，需方案查询和款式分类权限。其中 `requirements` 为手动引用的要求快照。业务动作快照为 `relax/spread` 的节点另返回锁定要求版本的全部 `relaxationControls`，不依赖是否勾选特定提示。空数组不能推断为无需松布。员工任务、实际布卷匹配与扫码入口尚未接入。
- 要求维护与反查入口见[款式工艺要求 API](款式工艺要求API.md)。
