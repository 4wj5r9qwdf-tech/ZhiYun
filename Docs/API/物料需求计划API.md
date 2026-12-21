<!--
修改标记：ZY-ERP-20261221-生产计划工作台，按订单和投产范围汇总
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-21
最近测试时间：2026-12-21
测试人员：待确认（Codex 自动化验证）
测试状态：本地隔离验证，未部署
测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
文件版本：1.0.2
文件用途：定义物料需求查询、算料、调整和审批
功能目的：定义物料需求查询、算料、调整和审批
设计思路：按主单、来源、库存单位明细及流转动作描述请求响应
实现方法：按主单、来源、库存单位明细及流转动作描述请求响应
关键约束：数量按库存单位保存，需求计划不会创建采购和库存流水
依赖与引用：Docs/功能任务/ZY-ERP-20261117-物料需求计划.md
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261219-投产算料依据，通过 zhiyun-review Skill 复审发现，补充预算修订与投产 BOM 版本边界。
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
最近测试时间：2026-12-19
测试状态：隔离复现与回归范围见 Docs/项目记录/2026-12-19-投产算料依据.md
既有测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
修改标记：ZY-ERP-20261219-审批实例与套装历史配套，通过 zhiyun-review Skill 复审发现并更新业务边界。
最近测试时间：2026-12-19
测试范围与记录位置：Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
-->
# 物料需求计划 API

> 功能分组：物料需求计划 `material_demand_plan`
> 当前状态：需求计划普通审批已接入；本轮补充反审核审批代码和增量迁移，构建与开发库应用状态待本轮完成后更新；待用户验收。MCP 工具未注册，智能体 Skill 按验收后流程补充。
> 业务边界：从已审核客户订单或本次确认投产范围编制用料计划。需求数量以库存单位保存，采购和库存执行有各自的业务单据。

## 一、字段和状态

### 主单字段

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | string | 计划主键。数据库 bigint 在 JSON 中以字符串传输，前端不得转成 JS number。 |
| `planNo` | string | 唯一计划单号，系统生成。 |
| `sourceType` / `sourceOrderId` | enum / string | 来源订单类型（`CUSTOMER_ORDER` 或 `SELF_ORDER`）与原单主键。 |
| `orderId` / `selfOrderId` | string / string | 客户和自主订单的来源主键，只有对应来源一列有值。 |
| `sourceOrderNo` | string | 原订单单号快照。 |
| `orderRevision` | integer | 计划依据的订单修订号。 |
| `customerId` / `document` | string / object | 客户主键快照及订单、PO、交期、默认供料等只读单头快照。 |
| `status` | enum | `draft` 草稿、`submitted` 审批中、`approved` 已审核、`cancelled` 已取消。 |
| `calculationStatus` | enum | `pending` 待算料、`ready` 已有完整快照、`incomplete` 需核对、`outdated` 来源已过期。 |
| `calculationMessage` | string | 缺少 BOM、套装配套无法定位、用料缺失等不能提交的原因。 |
| `revision` | integer | 单据并发修订号；每次数量保存或单据流转递增。 |

### 需求明细

每行保留来源 PO、PO 交期、款号/套装规格/子款、款式颜色尺码与订单数量、BOM 版本、用料类型、物料分类/编码/名称、物料规格、物料颜色、供料方式、库存单位、原始需求量和计划需求量。套装子款必须按订单快照中的子款 ID、颜色 ID、尺码 ID 唯一定位；无法唯一定位的历史数据标记为需核对，不猜测配套关系。

`originalQuantity` 与 `plannedQuantity` 均使用 `inventoryUnitName` 库存单位。采购单位参考按照算料快照中的固定换算系数显示，按实际换算的单位需要核对实测数量。包装取整由备货设置显式开启。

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

投产计划新增选单使用 `GET /order/material-demand-plans/output-options`，传入 `keyword`、`pageNum`、`pageSize`，返回相同列表结构。接口要求需求单查看、投产列表和新增权限，沿用整单物料分类范围。候选仅包含已审核、算料完成、与当前已审核订单修订一致或仅相差可核实的预算保存记录的订单口径需求单，并排除待反审核的需求单与订单。此接口只读。带出订单范围、试算和保存引用见[生产计划单接口](../功能任务/ZY-ERP-20261207-生产计划.md)。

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
| 参数 | `keyword` 可选，匹配订单号或订单快照。可传 `orderId` 在原权限范围内精确定位工作台来源订单。`includeExisting=true` 时包含已有订单口径需求的订单。`requireActiveOutput=true` 时仅返回有未取消、未删除投产计划的订单。最多 200 张。 |
| 返回 | `orderId`、`orderNo`、`customerId`、`customerName`、`revision`、`orderDate`、`poCount`。 |
| 权限 | 同时需要 `order:material-demand-plan:list` 与 `order:material-demand-plan:add`。启用投产筛选还需 `production:plan:list`。 |
| 幂等/副作用/前置/审批 | 幂等只读。订单须已审核且不处于反审核审批中。 |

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

### 读取订单现行需求单及独立算料

| 方法与路径 | 契约 |
|---|---|
| `GET /order/material-demand-plans/by-order/{orderId}` | 按客户订单 ID 读取现行需求单。没有现行单据时响应数据为空。使用计划查看权限及原物料分类范围。 |
| `POST /order/material-demand-plans/{id}/calculate?revision={revision}` | 以需求单 ID 和当前修订提交，响应为完整详情。需要查看及编辑权限。按已审核订单、有效 BOM 及订单数量重新计算，服务端复核新结果的分类范围。 |

重算与需求明细替换在同一事务。只允许未人工调整的草稿重算。缺少有效 BOM 或用料明细时保留原计划。订单上的预算算料由客户订单功能单独保存。

独立算料的订单需求保留原订单修订和人工调整。首次保存预算时也记录替换前的空预算。投产选单、带出、试算、保存和审核按同一规则核对来源。仅当同一订单从来源修订到当前修订之间每一步都有预算保存历史时，才允许跨修订使用。历史首次保存缺少记录时仍需核对，不补写旧记录。需求自身的修订校验保持不变。

### 套装配套依据

历史订单按下单时保存的子款、颜色、尺码和每套件数匹配用料规则。档案后续改配不改变旧单。各子款的核算件数为对应范围的套数乘以原每套件数，整套共用料只按套数计算。缺少可靠配套依据时提示核对，禁止用当前档案猜填。套装配套与 BOM 版本分别核对，投产版本选用规则如下。

### 投产来源与调度台引用

| 方法与路径 | 契约 |
|---|---|
| `POST /order/material-demand-plans/generate/{orderId}/from-output/{outputPlanId}` | 按同一已审核订单及投产计划幂等打开或建立现行需求。需要需求新增及投产查看权限。按投产来源算料仍用统一的 `/{id}/calculate`。 |
| `GET /order/material-demand-plans/by-legacy-work/{workId}` | 按迁移前分项编号读取原需求单。继续校验物料分类权限。 |
| `GET /order/material-demand-plans/for-production/{productionId}` | 返回适用本订单或本次投产、已审核且算料完成并未处于反审核审批的可见需求，以及已选需求和调度修订号。历史已选但当前不满足条件的单据仍返回以便查看、解除，`reverseApprovalPending` 标记待反审核。 |
| `PUT /order/material-demand-plans/for-production/{productionId}/selection` | 接收 `productionRevision` 和可空的十进制字符串 `demandId`。检查生产编辑和需求查看权限、范围、审核及算料状态，并拒绝反审核审批中的需求；空值解除关联。 |

投产来源的试算和正式算料按投产用料快照中各款式的已发布 BOM 主键展开。后续发布新版不替换已有依据。仅调整排期或外协时，到料日期和风险可待核对，需求仍使用与原投产快照匹配的 BOM。投产量变化后须重新核对已有用料。投产从未保存用料依据时沿用最新已发布版本。旧快照已失效、缺少所需版本或同款版本冲突时，需在生产计划重新核对并保存用料。

列表和详情的 `outputPlanId` 为空时按订单，非空时按投产计划。投产口径明细使用 `deliveryIndex` 标明批次，历史 `orderQuantity` 字段展示本行算料数量。调度引用只读取已存需求，订单与投产的重叠用量不自动合计。

### 按自主订单确认投产量编制物料需求

| 方法与路径 | 契约 |
|---|---|
| `GET /order/material-demand-plans/self-output/{outputPlanId}/preview` | 从本次投产规格、确认投产量和适用的已审核 BOM 试算。返回 `items`、`summary` 与 `calculationBasis`，或可处理的 `calculationMessage`。已有有效需求时返回 `existingPlanId` 等定位信息。 |
| `POST /order/material-demand-plans/self-output/{outputPlanId}/preview/backup` | 接收 `backups` 和预览依据，返回应用加备后的试算；无业务写入。 |
| `POST /order/material-demand-plans/self-output/{outputPlanId}/prepared` | 接收试算依据以及可选的数量调整、加备、备注和单位设置。锁定来源订单，核对现行需求和试算后保存一张正式需求草稿。可选 `existingPlanId`、`existingRevision` 用于继续处理已有空草稿。 |

三个入口均要求需求列表和新增权限、投产查看权限、原自主订单可见范围及整单物料分类范围。备货试算及保存还要需求编辑权限。需求单沿用现有审核和反审核流程。草稿投产仅提示先审核，正式算料依据来自确认规格和数量。单款及分别生产的子款按本次实际件数算料，整套生产按套数和确认投产中保存的下单配套算料。成品 SKU 缺失不影响算料。自主投产没有客户 PO 和交付批次，调度仅能引用该投产范围的已审核需求。

### 保存计划数量调整

`PUT /order/material-demand-plans/{id}/draft` 在同一事务保存已有草稿的数量和需求单备注。请求体包含 `revision`、`items`、`reason`、`remark`；`remark` 必须是字符串（可为空字符串，最多 500 字），`items` 有内容时要求人工填写 `reason`，仅修改备注时无需原因。接口复用数量与分类权限校验，并以修订号控制并发。备注记录在 `document.demandRemark`，记录修改审计；重新按来源算料和订单预算同步均保留此备注，包括已明确清空的空串。旧 `/quantities` 接口维持原契约。

主表手工填写的是物料组计划准备**总量**，不是额外加备量。客户端以当前来源快照中的固定换算系数精确换算为库存单位，按现有来源数量比例生成 `items`；输入单位和换算说明写入 `reason`。接口接收的仍是各来源行的库存单位计划量，服务端逐行校验数值、所属关系、权限和修订号，不将该请求解释为采购单或实际收货。

`prepared` 和 `draft` 可选接收 `manualTotalUnits`，以物料组键映射到人员选定的采购单位 ID 字符串，随单据保存在 `document.manualTotalUnits`，重新打开草稿时恢复。服务端按当前物料组快照校验共同有效的固定换算单位，与数量、备注在同一事务提交；未传时兼容旧客户端。该字段记录单位选择，并不改变接口接收的来源行库存单位数量。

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

投产计划取消或删除前，须先取消同一投产作为来源的物料需求。需求草稿可直接取消，审批中先撤回，已审核先反审核至草稿再取消。没有关联需求或仅有关联已取消需求时可继续；订单口径需求不受此约束。投产来源已取消或删除的历史需求仍可查看与清理，重新算料、提交、直接审核和审批通过回调均须校验来源有效。

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `POST /order/material-demand-plans/{id}/transition` |
| 读/写类型 | 写 |
| 请求体 | `revision` integer 必填；`action` enum 必填；`reason` string，`return`、`cancel`、`request_unapprove` 必填，最多 500 字。 |
| 动作 | `submit` 草稿提交；`unsubmit` 无当前审批实例时撤回；`approve` 无绑定普通流程时直接审核；`return` 无绑定普通流程时退回草稿；`cancel` 取消草稿；`request_unapprove` 对已审核计划执行反审核，有绑定流程时发起审批。 |
| 示例请求体 | `{"revision":3,"action":"request_unapprove","reason":"客户确认物料需求版本有误，需重新核算"}` |
| 返回 | 操作后的计划详情。 |
| 权限 | `submit/unsubmit` 需要 `order:material-demand-plan:submit`；`request_unapprove` 需要 `order:material-demand-plan:unapprove`；`approve/return` 需要 `order:material-demand-plan:review`；`cancel` 需要 `order:material-demand-plan:cancel`。 |
| 幂等性 | 不提供幂等键；`revision` 与状态前置检查拒绝重复流转。超时后先查询当前单据状态。 |
| 副作用 | 修改单据状态、修订号和审核信息并写业务审计；提交时若绑定有效审批流程，启动 Warm-Flow 并建立业务单据关联。 |
| 前置条件 | 提交要求完整算料快照且至少一行明细；审批中的有流程单据必须在我的待办办理；无绑定流程时按直接审核权限处理。 |
| 是否需审批 | 普通审核取决于 `material_demand_plan` 绑定；反审核绑定 `material_demand_plan_unapprove` 流程时走审批；未绑定时具有反审核权限可直接退回草稿。 |

反审核审批通过后，计划从 `approved` 回到可编辑 `draft`，清除原审核人/审核时间并递增修订号；明细、数量调整历史和反审核申请记录保留。退回或终止时计划保持已审核。若后续需要撤销计划，仍需在草稿状态执行“取消计划”。反审核流程可以解除绑定，已发起的实例继续办理。

### 删除已取消的物料需求计划

| 项目 | 契约 |
|---|---|
| 方法 + 路径 | `DELETE /order/material-demand-plans/{id}?revision={revision}` |
| 权限 | `order:material-demand-plan:list` 与 `order:material-demand-plan:delete`，并通过整单物料分类权限校验。 |
| 前置条件 | 仅可删除 `cancelled` 状态且修订号一致的需求单。未取消、未删除的投产计划只要仍通过编制依据或调度选择引用该需求，就拒绝删除。仅清除调度选择不能解除编制引用。 |
| 返回 | 成功返回业务码 `200`，无单据数据。重复删除、状态或修订不符时返回业务错误。 |
| 副作用 | 增加单据修订，记录删除人、时间及操作日志。主单、需求明细及历史关联保留；业务列表、详情与调度选单隐藏该记录。 |

### 选用来源时预览用料

`GET /order/material-demand-plans/source-preview/{orderId}` 接收可选 `outputPlanId`。需要物料需求计划列表和新增权限，投产来源还要求投产计划列表权限。展示原单明细或按同一算料规则返回 `items` 和 `summary`，且校验整单物料分类权限。`calculated` 区分本次试算与原单明细，试算成功返回 `calculationBasis` 和本次明细 `lineNo`。已有需求单时附 `existingPlanId`、`existingPlanNo`、`existingRevision` 和 `existingStatus`。缺 BOM、投产未确认等业务提示通过 `calculationMessage` 返回。接口不生成单号或保存明细。

客户订单来源按订单范围，投产来源按本次有效投产范围检查已审核 BOM。缺少时 `calculationMessage` 包含对应 PO、订单快照中的款式和建立、审核 BOM 的提示，且不返回已完成算料；多色码相同缺项会合并。历史款式名称缺失时回退为款式 ID。前端提供款式 BOM 入口和重新读取，缺 BOM 的新来源不生成空草稿；已存在的待算料草稿仍可打开。补齐 BOM 后重新读取或重算，保存时仍重新校验来源与 BOM。

### 设置额外备货量

`PUT /order/material-demand-plans/{id}/backup` 要求当前 `revision`、`groupKeys`（`summary.key` 数组）、`mode`（`rate`、`fixed` 或 `purchase`）、`value`（非负百分比、库存单位加备量或采购单位加备量）和 `reason`。按 BOM 用量覆盖所选整组的备货量，逐行写入调整历史并返回需求计划。要求列表及编辑权限、完整物料分类访问范围及已算料的草稿状态。

`purchase` 为单组手动加备：`value` 是额外加备的采购单位数量，而非计划总数量。使用 `purchaseUnitsByGroup` 选定该组可用的固定换算采购单位（仅有一个时可省略），服务端校验采购单位及库存单位精度，按固定系数精确折回库存单位，不自动对总需求取整。显式开启 `roundToPurchaseUnit` 时，另按原有规则取整。多物料应分别设置，禁止将一个采购单位数量隐式套用到多组。`backupSetting` 增加 `purchaseUnitId`、`purchaseUnitName`、`purchaseFactor`，保存当时输入单位及换算关系。

| 取整字段 | 格式与规则 |
|---|---|
| `roundToPurchaseUnit` | 可选布尔值。省略或为 `false` 时仅计算额外备货。为 `true` 时，将每组「BOM 用量＋备货量」除以固定换算系数，向上取为整包装数，再乘回系数计入计划需用量 |
| `roundingGroupKeys` | 勾选取整时生效，指定本批中参与取整的物料汇总组键。其他组按普通备货。空数组表示本批均按普通备货，省略时兼容显式启用整批取整的旧请求 |
| `purchaseUnitsByGroup` | 物料汇总组键到采购单位 ID 的对象映射，单位 ID 用十进制字符串。整组只有一个可用单位时可省略，有多个时须选定 |
| `summary[].roundingUnits` | 整组有效的固定换算采购单位。候选包含 `unitId`、`unitName`、精确的字符串 `inventoryFactor` 和 `unitPlaces`（历史缺失时为空） |
| `summary[].backupRate` | 按比例设置时保存的百分比字符串，例如 `"3"` 表示 3%。旧单未记录比例及固定加备时省略 |
| `summary[].backupSetting` | 最近一次整组加备设置的快照：`mode` 为 `rate`、`fixed` 或 `purchase`，`value` 为十进制字符串，`rounded` 表示是否选择采购单位取整，`resultQuantity` 为当次设置后的库存单位总量；取整时含 `unitId`、`unitName`，按采购单位加备时另含该单位及系数。旧单可能无此字段；后续手动调整不改变此快照，需比较当前计划总量和 `resultQuantity` 判断数量是否已调整 |
| `summary[].backupSetting.baseQuantity`、`preparationQuantity`、`roundingIncrement` | 新设置保存的基础用量、包装取整前加备量、包装取整增加量，均为库存单位十进制字符串。三者之和为当次 `resultQuantity`；后续手工改量的差额由当前计划量减当次结果求得。老单可能没有这些字段，无法从现存快照可靠区分时前端显示未记录，不推测占比 |
| `summary[].backupRounding` | 当前整组量仍与取整结果相符时返回，包含单位、整包装数 `purchaseQuantity`、折回库存单位的 `roundedQuantity` 和增加量 `increment` |

取整按物料规格、颜色、供料方式及库存单位的原有汇总口径执行，取整后的全部备货量按 BOM 用量分摊到各来源行。只有取整范围内的组校验共同固定换算、采购单位和折回库存单位精度，校验失败时整次设置回滚。已有手工值变更导致整组总量与包装结果不符时，历史取整快照随单保留，汇总表按现行计划需用量显示。

`PUT /order/material-demand-plans/{id}/backup/batch` 接收同一个 `revision` 和非空的 `backups` 数组，设置字段沿用单组接口，各条设置必须使用同一调整原因。用于一次提交多组不同的加备比例或同一批加备设置。仍按草稿状态、编辑权限和整单分类范围校验，数量与比例以一个修订号原子提交。各组手工改量可改变实际加备量，比例字段继续展示最后设定值。

### 新增预编制与首次保存

`POST /order/material-demand-plans/source-preview/{orderId}/backup` 接收可选查询参数 `outputPlanId`，请求体包含 `backups` 数组和本次试算的 `calculationBasis`。每条备货设置沿用 `PUT` 接口的业务字段。接口只返回应用备货调整后的试算结果。

首次编制的备货设置 `reason` 可为空，直接调整预览明细时的 `reason` 也可为空；保存时系统分别以“首次编制：设置加备”和“首次编制：调整需求数量”作为审计说明，不把系统文案当成人工填写的原因。已有草稿的备货接口和数量调整接口继续要求原因。

`POST /order/material-demand-plans/generate/{orderId}/prepared` 接收可选 `outputPlanId`。来源若已有待算料的空白需求草稿，需一并传回查询参数 `existingPlanId` 和 `existingRevision`。在同一事务中建立或复用空白草稿、核对算料依据、写入正式明细、应用整组备货，再用手工值覆盖指定行并保存调整历史。来源、计划版本或算料结果发生变化时拒绝并回滚，客户端应重新选用来源并核对调整。已有算料明细的单据继续走正式草稿的数量调整接口。两条预编制写入相关接口均要求列表、新增及编辑权限，投产来源还要求投产计划列表权限。原 `/with-backup` 路径继续兼容仅批量备货的请求。

无算料预览时，原 `POST /generate/{orderId}` 和 `POST /generate/{orderId}/from-output/{outputPlanId}` 可选接收 `{"remark":"需求备注"}`；非空备注需编辑权限，且锁定来源后已有需求计划时拒绝覆盖。未传或为空时维持原幂等生成行为。

| 请求字段 | 格式与规则 |
|---|---|
| `calculationBasis` | 字符串，从试算响应原样传回。直接保存算料或逐行改量必填 |
| `backups` | 可选整组备货设置。空数组或省略时跳过 |
| `items` | 可选手工改量数组。空数组或省略时跳过 |
| `items[].lineNo` | 本次试算的正整数行号，整单保留唯一。首次保存经算料依据校验后映射到正式明细主键 |
| `items[].plannedQuantity` | 库存单位非负数量。建议传十进制字符串，整数最多 16 位，小数最多 8 位 |
| `reason` | 首次编制可选，最多 500 字；为空时以系统首次编制说明记入调整历史 |
| `remark` | 可选需求单备注，最多 500 字；空字符串清空。独立于来源客户订单备注，作为 `document.demandRemark` 回读；不传时兼容原调用并保持原值 |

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
