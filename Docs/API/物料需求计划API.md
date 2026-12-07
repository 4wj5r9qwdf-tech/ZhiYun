# 物料需求计划 API

> 功能分组：物料需求计划 `material_demand_plan`
> 当前状态：需求计划普通审批已接入；本轮补充反审核审批代码和增量迁移，构建与开发库应用状态待本轮完成后更新；待用户验收。MCP 工具未注册，智能体 Skill 按验收后流程补充。
> 业务边界：承接已审核客户订单的算料快照，不创建采购单、不收发库存；需求数量始终以库存单位保存。

## 一、字段和状态

### 主单字段

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | string | 计划主键。数据库 bigint 在 JSON 中以字符串传输，前端不得转成 JS number。 |
| `planNo` | string | 唯一计划单号，系统生成。 |
| `orderId` / `sourceOrderNo` | string | 来源客户订单主键及单号快照。 |
| `orderRevision` | integer | 计划依据的订单修订号。 |
| `customerId` / `document` | string / object | 客户主键快照及订单、PO、交期、默认供料等只读单头快照。 |
| `status` | enum | `draft` 草稿、`submitted` 审批中、`approved` 已审核、`cancelled` 已取消。 |
| `calculationStatus` | enum | `pending` 待算料、`ready` 已有完整快照、`incomplete` 需核对、`outdated` 来源已过期。 |
| `calculationMessage` | string | 缺少 BOM、套装配套无法定位、用料缺失等不能提交的原因。 |
| `revision` | integer | 单据并发修订号；每次数量保存或单据流转递增。 |

### 需求明细

每行保留来源 PO、PO 交期、款号/套装规格/子款、款式颜色尺码与订单数量、BOM 版本、用料类型、物料分类/编码/名称、物料规格、物料颜色、供料方式、库存单位、原始需求量和计划需求量。套装子款必须按订单快照中的子款 ID、颜色 ID、尺码 ID 唯一定位；无法唯一定位的历史数据标记为需核对，不猜测配套关系。

`originalQuantity` 与 `plannedQuantity` 均使用 `inventoryUnitName` 库存单位。采购单位参考依据订单算料时保存的物料采购单位、换算模式和系数快照计算；固定换算显示建议数，按实际换算显示“待实际换算”，不向上取整成包装数。

## 二、接口

所有 bigint 主键在请求和响应中使用字符串。接口统一返回 `{ "code": 200, "msg": "操作成功", "data": ... }`。失败时使用项目统一错误结构并在 `msg` 中说明原因。

### 查询计划列表

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `GET /order/material-demand-plans/list` |
| 读/写类型 | 只读 |
| 参数 | `keyword` string 可选，匹配计划号/订单号/客户；`status` string 可选；`calculationStatus` string 可选；`poNumber` string 可选；`pageNum` 默认 1，`pageSize` 默认 20、最多 100。 |
| 返回 | `{rows, total}`，每行含 `id`、`planNo`、`orderId`、`sourceOrderNo`、`customerName`、`poNumbers`、`lineCount`、`materialCount`、两种状态、`calculationMessage`、制单人及时间。 |
| 权限 | `order:material-demand-plan:list`；服务端分页前排除包含不可见物料分类的整张计划，总数仅统计可见计划。通过单据链接打开无权限的计划时，详情仍明确提示。 |
| 幂等/副作用/前置/审批 | 幂等只读；无副作用；无业务前置；不触发审批。 |

`keyword`、`status`、`calculationStatus`、`poNumber` 可省略或传空值；REST 参数缺失及内部调用传入 `null`、空白文本时均按不增加筛选条件处理。

### 查询计划详情

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `GET /order/material-demand-plans/{id}` |
| 读/写类型 | 只读 |
| 参数 | 路径 `id` string，物料需求计划主键。 |
| 返回 | 主单、来源订单/PO 快照、`items` 明细、`summary` 按物料/规格/颜色/供料方式/单位汇总、`adjustments` 数量调整历史、`reversalHistory` 反审核申请记录和当前 `reverseApprovalPending` 状态。`summary[].key` 是避免维度分隔符碰撞的界面展开键，不是业务主键。 |
| 权限 | `order:material-demand-plan:list`；任一明细分类不可见则整个详情拒绝，并提示调整人员分类范围。历史明细缺分类时仅超管可见以便修复。 |
| 幂等/副作用/前置/审批 | 幂等只读；无副作用；无业务前置；不触发审批。 |

### 查询可补生成计划的订单

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `GET /order/material-demand-plans/eligible-orders` |
| 读/写类型 | 只读 |
| 参数 | `keyword` string 可选，匹配已审核客户订单号或订单快照；最多返回 200 张未有有效计划的已审核订单。 |
| 返回 | `orderId`、`orderNo`、`customerId`、`customerName`、`revision`、`orderDate`、`poCount`。 |
| 权限 | 同时需要 `order:material-demand-plan:list` 与 `order:material-demand-plan:edit`。 |
| 幂等/副作用/前置/审批 | 幂等只读；无副作用；订单须已审核且无有效计划；不触发审批。 |

### 从已审核订单补生成草稿

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `POST /order/material-demand-plans/generate/{orderId}` |
| 读/写类型 | 写 |
| 参数 | 路径 `orderId` string；无请求体。 |
| 返回 | 新建或已存在的有效计划详情。 |
| 权限 | 同时需要 `order:material-demand-plan:list` 与 `order:material-demand-plan:edit`。 |
| 幂等性 | 按来源订单幂等；重复调用返回同一张未取消计划，不重复建单。 |
| 副作用 | 新建计划主单及从完整算料快照展开的明细，并记录业务审计；没有完整算料时生成“待算料/需核对”空明细主单。 |
| 前置条件 | 来源订单必须已审核；来源订单由数据库行锁保护，单个订单至多一张未取消计划。 |
| 是否需审批 | 创建本身不审批；配置流程时使用提审权限提交，未配置时由审核权限直接审核草稿。 |

### 保存计划数量调整

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `PUT /order/material-demand-plans/{id}/quantities` |
| 读/写类型 | 写 |
| 请求体 | `revision` integer 必填且须匹配当前版本；`items` 可省略、null 或空数组（无变更并原样返回）；非空时每项含唯一的正十进制字符串 `itemId` 和非空 `plannedQuantity` decimal。数量按该明细库存单位计，范围 `0` 至非负最大 24 位精度、最多 8 位小数。仅提交非空 `items` 时 `reason` 必填、trim 后非空且最多 500 字。 |
| 示例请求体 | `{"revision":1,"reason":"客户确认本批次损耗较低，按最新用量修正","items":[{"itemId":"2114531897794859001","plannedQuantity":120.5}]}` |
| 返回 | 保存后的计划详情及追加后的调整历史。 |
| 权限 | `order:material-demand-plan:list` + `order:material-demand-plan:edit`；服务端检查每行所属计划和分类范围。 |
| 幂等性 | 不提供幂等键；使用 `revision` 防止重复/过期覆盖。超时后先重新查询详情，不能原样盲重试。 |
| 副作用 | 更新计划需求数量和修订号；每个实际变化行追加不可变的原值/新值/原因/操作人/时间记录，并写业务审计。 |
| 前置条件 | 计划必须为 `draft` 且算料状态为 `ready`；空请求或数值未变化不写调整历史。 |
| 是否需审批 | 调整不触发审批；计划提交后审批由共享审批绑定控制。 |

### 提交、撤回、审核、退回、取消或申请反审核

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `POST /order/material-demand-plans/{id}/transition` |
| 读/写类型 | 写 |
| 请求体 | `revision` integer 必填；`action` enum 必填；`reason` string，`return`、`cancel`、`request_unapprove` 必填，最多 500 字。 |
| 动作 | `submit` 草稿提交；`unsubmit` 无当前审批实例时撤回；`approve` 无绑定普通流程时直接审核；`return` 无绑定普通流程时退回草稿；`cancel` 取消草稿；`request_unapprove` 对已审核计划执行反审核，有绑定流程时发起审批。 |
| 示例请求体 | `{"revision":3,"action":"request_unapprove","reason":"客户确认物料需求版本有误，需重新核算"}` |
| 返回 | 操作后的计划详情。 |
| 权限 | `submit/unsubmit/request_unapprove` 需要 `order:material-demand-plan:edit`；`approve/return` 需要 `order:material-demand-plan:review`；`cancel` 需要 `order:material-demand-plan:cancel`。 |
| 幂等性 | 不提供幂等键；`revision` 与状态前置检查拒绝重复流转。超时后先查询当前单据状态。 |
| 副作用 | 修改单据状态、修订号和审核信息并写业务审计；提交时若绑定有效审批流程，启动 Warm-Flow 并建立业务单据关联。 |
| 前置条件 | 提交要求完整算料快照且至少一行明细；审批中的有流程单据必须在我的待办办理；无绑定流程时按直接审核权限处理。 |
| 是否需审批 | 普通审核取决于 `material_demand_plan` 绑定；反审核绑定 `material_demand_plan_unapprove` 流程时走审批；未绑定时具有反审核权限可直接退回草稿。 |

反审核审批通过后，计划从 `approved` 回到可编辑 `draft`，清除原审核人/审核时间并递增修订号；明细、数量调整历史和反审核申请记录保留。退回或终止时计划保持已审核。若后续需要撤销计划，仍需在草稿状态执行“取消计划”。反审核流程可以解除绑定，已发起的实例继续办理。

## 三、订单与审批联动

- 客户订单审核通过时，同一事务幂等生成物料需求计划草稿；没有已保存算料快照仍生成“待算料”主单。
- 已审核订单调用 `POST /order/customer-orders/{id}/demand/calculate` 保存完整算料快照后，同一事务同步未调整的计划草稿；有人工调整或已提交/审核的计划不会被静默覆盖。
- 审批中心 `businessType` 使用 `material_demand_plan`。待办、已办、抄送、我发起的详情和铃铛通知继续使用共享审批服务；业务详情必须同时校验对应计划权限与物料分类范围。
- 反审核使用独立 `businessType=material_demand_plan_unapprove` 和独立流程绑定。发起后来源计划仍为已审核；审批人可在详情中查看申请原因，审批通过后才返回草稿。审批记录与普通审核实例分开保留。
- 当前没有物料需求计划 MCP 工具；本 REST 文档不表示智能体已可发现或调用该功能。用户验收后再补 Skill/MCP 收尾。

## 四、增量 SQL

当前开发迁移为 `sql/物料需求计划_20261117.sql`，含计划主单兼容列、需求明细、调整历史、中文表/字段注释及菜单/操作权限种子。已同步到 `sql/主建表.sql`，增量脚本保留供已有环境升级。

计划需求量以库存单位填写，必须为零或正数，整数最多 16 位、小数最多 8 位。末尾补零不影响校验。超出范围时整次调整失败，不保存任何行或调整历史。

明细同时返回十进制字符串 `usageRaw`、`originalRaw`、`plannedRaw` 和库存单位显示位数 `unitPlaces`。编辑使用原值。历史采购快照缺少显示位数时直接展示已有参考值。

## 五、写接口请求字段矩阵（契约迁移批次 1）

本矩阵针对三个 REST 写接口。路径中的 bigint ID 均按十进制字符串使用；不得由智能体转成 JSON 数字。服务端身份、权限、物料分类范围、版本和状态前置条件仍以对应接口实现为准。本功能目前没有 MCP 工具，以下 REST 字段契约不代表工具已在运行时注册或可由智能体直接调用；MCP/Skill 在业务验收后另行接入。

### 从已审核订单补生成草稿

| 字段路径 | JSON 类型/格式/示例值 | 必填条件与省略结果 | null / 空白 / 空集合结果 | 用途、来源、默认、校验与副作用 |
|---|---|---|---|---|
| POST /order/material-demand-plans/generate/{orderId} 路径 orderId | 十进制字符串；"2114531897794859001" | 必填；省略路由不匹配 | 不适用请求体；空白或非十进制路径 ID 拒绝 | 从已审核客户订单查询结果复制；必须为正 bigint。按订单幂等创建/返回草稿，要求订单已审核并有计划新增权限 |
| 请求体 | 无 | 不接受必需请求体 | 不适用 | 接口无 @RequestBody 参数；不传请求体。此动作不能人工提供计划字段或明细，计划由订单算料快照生成 |

调用示例：

~~~http
POST /order/material-demand-plans/generate/2114531897794859001
~~~

### 保存计划数量调整

| 字段路径 | JSON 类型/格式/示例值 | 必填条件与省略结果 | null / 空白 / 空集合结果 | 用途、来源、默认、校验与副作用 |
|---|---|---|---|---|
| PUT /order/material-demand-plans/{id}/quantities 路径 id | 十进制字符串；"2114531897794859002" | 必填；省略路由不匹配 | 空白或非十进制路径 ID 拒绝 | 从当前计划详情复制；正 bigint，必须在当前权限及分类范围内可访问 |
| 请求体 | object；见下列字段 | 必填 | null 请求体拒绝；{} 因缺 revision 拒绝 | 使用当前详情中的 revision；仅草稿且算料状态 ready 时可调整 |
| revision | integer；1 | 必填；省略或 null 拒绝 | 空白、字符串、浮点、数组/对象不适用 | 从详情复制当前并发修订号；必须与服务器当前值相同，否则先刷新详情；成功保存实际变化时递增 |
| items | object 数组；[{"itemId":"2114531897794859003","plannedQuantity":120.5}] | 可省略或提供；省略/null/[] 表示无变更并返回详情 | null 与 [] 均为无变更；非数组拒绝 | 非空时逐行按最终数量调整；列表中 itemId 不能重复，任何一行非法则整次失败 |
| items[].itemId | 十进制字符串；"2114531897794859003" | items 非空时必填 | null、空白、JSON 数字、正负号或非十进制文本拒绝 | 从同一计划详情对应明细的 itemId 原样复制；必须为正 bigint，且属于该计划 |
| items[].plannedQuantity | decimal；120.5 | items 非空时必填 | null 拒绝；不能为负数 | 表示该明细最终计划需求量，单位为该行 inventoryUnitName 库存单位；数据库 numeric(24,8)，整数最多 16 位、小数最多 8 位，末尾补零不计有效小数位，0 合法 |
| reason | string；"客户确认本批次损耗较低，按最新用量修正" | items 非空时必填；items 省略/null/[] 时不校验 | null、空白在 items 非空时拒绝；服务端 trim；超过 500 字拒绝 | 所有行共用的本次业务调整原因；即使数量最终与当前值相同，非空 items 仍要求原因，但不会写调整历史或递增版本 |

带实际调整行的示例：

~~~json
{"revision":1,"reason":"客户确认本批次损耗较低，按最新用量修正","items":[{"itemId":"2114531897794859003","plannedQuantity":120.5}]}
~~~

空数组示例表示无变更，不记录调整历史：

~~~json
{"revision":1,"items":[]}
~~~

### 计划状态流转

| 字段路径 | JSON 类型/格式/示例值 | 必填条件与省略结果 | null / 空白 / 空集合结果 | 用途、来源、默认、校验与副作用 |
|---|---|---|---|---|
| POST /order/material-demand-plans/{id}/transition 路径 id | 十进制字符串；"2114531897794859002" | 必填；省略路由不匹配 | 空白或非十进制路径 ID 拒绝 | 从当前计划详情复制；正 bigint，当前员工须有计划数据范围 |
| 请求体 | object；见下列字段 | 必填 | null 请求体拒绝；{} 因缺 revision/action 拒绝 | 一次只提交一个动作；同一 revision 重放会由版本/状态校验拒绝 |
| revision | integer；3 | 必填；省略或 null 拒绝 | 空白、字符串、浮点、数组/对象不适用 | 从最新计划详情复制；必须匹配当前版本；操作前重新读取状态和版本 |
| action | string；"submit" | 必填；省略、null、空白或未列值拒绝 | 不接受空字符串或 null | 只能为 submit、unsubmit、approve、return、cancel、request_unapprove；权限、状态前置和审批依赖见上方动作表 |
| reason | string 或 null；"客户确认订单已取消" | return、cancel、request_unapprove 必填；其他动作可省略 | 必需时 null、空白或纯空格拒绝；可选动作传 null/空白视为无原因；trim 后最多 500 字 | return 的原因写入审核意见，cancel 写入取消原因，request_unapprove 写入反审核申请；approve 的可选文本写入审核意见；submit/unsubmit 的 reason 当前不持久化 |

提交审批示例：

~~~json
{"revision":3,"action":"submit"}
~~~

申请反审核示例：

~~~json
{"revision":4,"action":"request_unapprove","reason":"客户确认物料需求版本有误，需重新核算"}
~~~


2026-12-02 权限拆分：`order:material-demand-plan:list/add/edit/submit/review/cancel/unapprove` 分别控制查看、手动补生成、调整、提审与撤回、审核、取消和反审核；订单审核自动派生不额外要求计划新增权限。详情返回 `approvalConfigured` 和 `reverseApprovalConfigured`。权限迁移需管理员分配；实际角色和审批流程验证待完成。后续采购等下游接入后须补充反审核及取消的引用检查。
