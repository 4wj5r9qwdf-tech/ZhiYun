<!--
文件版本：1.0.0
文件用途：定义工艺要求、版本发布及附件接口
功能目的：定义工艺要求、版本发布及附件接口
设计思路：按单据、历史版本、发布和附件查询描述请求与响应
实现方法：按单据、历史版本、发布和附件查询描述请求与响应
关键约束：使用款式分类范围，已发布要求以版本快照引用
依赖与引用：Docs/功能任务/ZY-ERP-20261215-款式工艺要求.md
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
# 款式工艺要求 API

基址为 `/rd/style-requirements`。所有读取及写入受款式分类范围控制。主键以字符串传输。

| 方法和路径 | 权限 | 请求与结果 |
|---|---|---|
| GET `/` | 要求查询 | 关键词、款式和状态条件，返回每张要求单的最新版本 |
| GET `/stages` | 要求查询 | 启用工段的 `id/name`，按档案排序 |
| POST `/styles/{styleId}/attachments` | 要求查询及新增或编辑 | multipart 字段 `file`，最大 10 MB 的 PNG、JPG 或 PDF。返回私有 `ossId/fileName` |
| GET `/styles/{styleId}/attachments/{ossId}` | 要求查询或方案查询 | 图片或 PDF 二进制。核对款式分类及文件归属。要求查询可读本人上传或本款已关联的附件，仅有方案查询时限本款已发布要求附件 |
| GET `/styles` | 要求查询 | 可选的启用单款或子款 |
| GET `/styles/{styleId}/boms` | 要求查询 | 可用于该款的已发布 BOM，并检查 BOM 所属款的分类范围 |
| GET `/styles/{styleId}/boms/{bomId}/materials` | 要求查询 | 本款 BOM 用料，按物料、规格和物料颜色归并，`fabricCandidate` 用于面料候选和覆盖核对，不自动生成要求 |
| POST `/` | 要求查询、新增 | `styleId`、可空 `bomId`、`document`，创建草稿 |
| PUT `/{id}/versions/{versionId}` | 要求查询、编辑 | `revision`、可空 `bomId`、`document`，修改草稿 |
| GET `/{id}/versions` | 要求查询 | 版本历史 |
| GET `/{id}/versions/{versionId}` | 要求查询 | 版本明细和修订号 |
| GET `/{id}/references?versionId=…` | 要求及方案查询 | 可选要求版本 ID。每项含方案 ID、版本 ID、节点标识、工序、引用条目及状态 |
| POST `/{id}/versions/{versionId}/publish` | 要求查询、审核发布 | `revision`，发布并锁定内容 |
| POST `/{id}/revise` | 要求查询、编辑 | 基于最新正式版建立修订草稿，已有草稿则返回该草稿 |

权限前缀为 `rd:style-requirement`，对应 `list/add/edit/review`。反查还需要 `rd:style-process:list`。

## 要求明细

`document` 含要求单名称 `name`、版本说明 `remark`、有序要求数组 `entries`。普通提示不需要 BOM。松布控制共用版本顶层的 `bomId`。新增和修改明细使用相同结构，修订号由保存和审核接口校验。

| 字段 | 业务含义 |
|---|---|
| `key` | 独立稳定键，最长 80 字符。同版本内唯一，复制另分配，移动与编辑不变 |
| `type / title` | `hint` 普通提示、`fabric` 松布控制、`first_piece` 首件确认、`sewing_inspection` 缝制巡检，名称最多 120 字 |
| `sewingInspection` | 缝制巡检必填。对象包含 `minDaily` 每日最低巡检次数（正整数），以及 `targets` 可巡检对象（`operation` 工序在制品、`garment` 成衣，至少选一项）。其他类型忽略此字段 |
| `trialQuantity` | 首件确认必填，使用正整数。按组别方式和有效细分组合定义一次试做的件数 |
| `trialGroupMode` | `per_group` 各组分别确认、`shared` 指定一组代表确认。缺失或空值默认各组分别确认。具体代表组由实际生产任务指定 |
| `trialDimensions[]` | 界面「整单」使用空数组，旧记录缺失或空值也按整单解释。细分可组合 `po`、`color`、`size`。服务端拒绝无效或重复值，按 PO、颜色、尺码顺序保存 |
| `stageId / stageName` | 可选工段，留空为通用。名称从工段档案回填 |
| `message / quality / attention` | 操作要点、质量标准、注意事项，分别最多 2000、1000、1000 字 |
| `prompt` | `view / first / always / confirm` 对应随时查看、首次提示、每次提示、必须确认。当前只保存设置 |
| `attachments[]` | 每项写入 `ossId`，服务端校验私有前缀及归属并回填 `fileName/styleId`，最多 10 个 |
| `materials[]` | 松布控制至少选一项，每项传 `key`。按 BOM 重新取物料、规格、颜色等快照。同一面料在本版不可重复归属 |
| `state / hours` | 松布控制使用 `pending / required / skip`。仅 required 保存静置小时数，正数且最大 99999、最多两位小数。发布禁止待确认、缺时长，含松布控制时核对已识别面料覆盖 |

旧 `fabrics/hints` 在读取时按原引用键转换。新提交使用 `entries`，不得混用新旧结构。旧方案发布快照保持原样。单个要求版本最多 500 条，服务端不接受来自其他款式或版本的伪造物料和附件。

方案接口见[款式工艺方案 API](款式工艺方案API.md)。刚发布的技术要求不会重算已发布方案的快照。
