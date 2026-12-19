<!--
文件版本：1.0.1
文件用途：定义审批 REST 和员工 MCP 契约
功能目的：定义审批 REST 和员工 MCP 契约
设计思路：按待办、发起、已办与审批绑定记录权限、参数和副作用
实现方法：按待办、发起、已办与审批绑定记录权限、参数和副作用
关键约束：普通员工仅操作授权待办，超管例外仍受业务状态与节点规则约束
依赖与引用：Docs/功能任务/ZY-ERP-20261211-超管审批待办.md
初始开发人员：待追溯
初始开发时间：待追溯
当前责任人：待确认
最近修改人员：JY（Codex 辅助）
最近修改时间：2026-12-19
修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
既有测试时间：2026-12-17
测试人员：待确认（Codex 辅助）
测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
修改标记：ZY-ERP-20261219-审批实例与套装历史配套，通过 zhiyun-review Skill 复审发现并更新业务边界。
最近测试时间：2026-12-19
测试范围与记录位置：Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
-->
# 审批中心 API 与 MCP 契约

> 更新日期：2026-11-20<br>
> 验收范围：我的待办、我发起的、我的已办、审批对象配置，以及审批列表/进度中的关联业务单据穿透。流程定义设计、管理端监控、抄送收件箱、催审和管理员代办不在本次验收范围。

## 权限与数据范围

| 能力 | 权限码 | 服务端约束 |
|---|---|---|
| 我的待办列表、详情与来源单据 | `approval:waiting:list` | 普通员工只查当前办理人的待办；超管按框架逻辑可查看待办。详情还校验来源单据权限和数据范围 |
| 业务待办审批、退回 | `approval:waiting:list` + 对应单据审核或反审核权限 | 普通员工必须是办理人；超级管理员可直接通过或退回他人的待办，记录真实登录人，同时校验实例状态及节点操作配置。转办、委派、加减签和终止仍须分配给当前人。非关联业务流程使用 `approval:waiting:handle` |
| 我的已办列表、详情及来源单据 | `approval:finished:list` | 普通员工只能查看本人实际办理的历史任务；业务详情再次检查业务权限和分类范围 |
| 我发起的列表、进度及来源单据 | `approval:initiated:list` | 只能查询当前登录员工发起的审批；来源业务详情再次检查对应业务权限和分类范围 |
| 审批对象配置读取 | `approval:binding:list` | 仅返回已接入业务类型、现有绑定和已发布的匹配流程 |
| 审批对象配置修改 | `approval:binding:edit` | 只允许绑定与业务类型匹配的已发布流程；客户订单与物料需求计划均支持解除审核和反审核绑定 |

主键在 MCP JSON 参数中一律用十进制字符串，避免 bigint 被转成浮点数后失真。MCP 每次使用当前员工自己的会话；禁止使用超管 token 代办。

## REST 接口

### 管理端删除流程实例

以下接口仍要求 `workflow:instance:remove`，并保留原有发起人和管理员校验。

| DELETE 路径 | 目标 |
|---|---|
| `/workflow/instance/deleteByBusinessIds/{businessIds}` | 按业务 ID 查找实例 |
| `/workflow/instance/deleteByInstanceIds/{instanceIds}` | 按实例 ID 删除运行记录 |
| `/workflow/instance/deleteHisByInstanceIds/{instanceIds}` | 按实例 ID 删除历史记录 |

只要批次中有实例已关联业务审批，整批拒绝。普通审批、反审核、运行中和已结束的关联均受保护，管理员也适用。拒绝时不发送删除事件、不清理待办、抄送或历史。需要中止审批时按原单状态和权限办理撤回或终止。未关联实例沿用原规则。此限制不自动恢复此前已删除的实例。

### 我的待办与我的已办

| 方法与路径 | 说明 | 权限 |
|---|---|---|
| `GET /workflow/task/pageByTaskWait` | 当前员工待办分页；常用参数 `pageNum`、`pageSize`、`flowName` | `approval:waiting:list` |
| `GET /workflow/task/pageByTaskFinish` | 当前员工已办分页；常用参数同待办 | `approval:finished:list` |
| `GET /workflow/task/getBackTaskNode/{taskId}/{nowNodeCode}` | 查询当前任务允许退回的节点 | `approval:waiting:list` |
| `POST /workflow/task/completeTask` | 通过待办，示例：`{"taskId":123,"message":"同意","messageType":["1"]}` | `approval:waiting:list` 和对应单据审核或反审核权限（非关联业务流程使用 `approval:waiting:handle`） |
| `POST /workflow/task/backProcess` | 退回待办；`taskId`、由退回节点查询得到的 `nodeCode`、`message` 必填 | `approval:waiting:list` 和对应单据审核或反审核权限（非关联业务流程使用 `approval:waiting:handle`） |
| `GET /approval/customer-orders/tasks/{taskId}` | 待办来源单据详情、流程节点和审批记录 | `approval:waiting:list`，并检查业务权限 |
| `GET /approval/customer-orders/finished/{taskId}` | 本人已办来源单据详情和时间轴 | `approval:finished:list`，并检查业务权限 |

`completeTask` 的办理人由服务器会话确定，客户端不能传 `handler` 或审批内部变量。退回目标必须先从 `getBackTaskNode` 的结果中选择；不能自行猜节点编码。节点按钮配置会限制抄送、退回、委派等操作。本期 MCP 暴露通过与退回，不开放改派、加签、终止等管理操作。

### 我发起的

| 方法与路径 | 说明 | 权限 |
|---|---|---|
| `GET /approval/customer-orders/initiated` | 查询当前员工发起的审批及状态、当前节点、处理人、上次催审时间 | `approval:initiated:list` |
| `GET /approval/customer-orders/initiated/{instanceId}` | 查询本人审批的时间轴、审批意见、抄送记录和业务单据摘要 | `approval:initiated:list` |
| `GET /approval/customer-orders/initiated/{instanceId}/document` | 穿透到本人审批关联的客户订单或物料需求计划；再次校验业务权限 | `approval:initiated:list`，并检查业务权限 |

抄送时间轴只说明已生成的抄送记录，不表示接收人已阅读。来源单据目前支持客户订单、物料需求计划及其反审核审批实例；其他业务类型返回不支持提示。

### 审批对象配置

| 方法与路径 | 说明 | 权限 |
|---|---|---|
| `GET /system/approval-bindings` | 返回业务类型、当前绑定和可选已发布流程 | `approval:binding:list` |
| `PUT /system/approval-bindings/{businessType}` | 设置流程；请求体 `{"flowCode":"order_..."}` | `approval:binding:edit` |
| `DELETE /system/approval-bindings/{businessType}` | 解除下列四种业务类型的流程绑定 | `approval:binding:edit` |

业务类型：`customer_order`、`material_demand_plan`、`customer_order_unapprove`、`material_demand_plan_unapprove`。客户订单及物料需求计划反审核均可解除绑定，未绑定时按反审核权限直接执行。设置绑定只影响之后提交的单据，既有流程实例继续使用原流程定义。可选流程必须已发布、启用且与业务类型前缀匹配。

## MCP 工具

工具在 `ApprovalCenterMcpTools` 注册；权限由 MCP 工具过滤和后端控制器共同校验。2026-11-20 审批中心接入后曾发现 151 个工具，人员档案工具加入并重启服务后最新共发现 158 个，其中审批中心工具仍为 13/13；审批工具参数 schema 已逐项检查，并通过 `read_zhiyun_skill` 实际读取审批 Skill。待办/已办等工具的实际员工业务调用和普通账号权限边界尚未实调。

| 工具名 | 用途 | 权限 |
|---|---|---|
| `approval_my_todo_list` | 当前员工待办分页 | `approval:waiting:list` |
| `approval_my_done_list` | 当前员工已办分页 | `approval:finished:list` |
| `approval_my_initiated_list` | 当前员工发起的审批 | `approval:initiated:list` |
| `approval_my_initiated_detail` | 本人发起审批的时间轴、审批意见和抄送记录 | `approval:initiated:list` |
| `approval_my_todo_document` | 待办关联来源单据 | `approval:waiting:list` 及业务权限 |
| `approval_my_done_document` | 已办关联来源单据 | `approval:finished:list` 及业务权限 |
| `approval_my_initiated_document` | 我发起的审批关联来源单据 | `approval:initiated:list` 及业务权限 |
| `approval_task_back_nodes` | 当前待办可退回节点 | `approval:waiting:list` |
| `approval_task_approve` | 通过当前待办；超管可处理他人待办 | `approval:waiting:list` 和对应单据审核或反审核权限（非关联业务流程使用 `approval:waiting:handle`） |
| `approval_task_return` | 将当前待办退回到有效节点；超管可处理他人待办 | `approval:waiting:list` 和对应单据审核或反审核权限（非关联业务流程使用 `approval:waiting:handle`） |
| `approval_binding_list` | 查询审批对象与已发布流程 | `approval:binding:list` |
| `approval_binding_set` | 设置业务流程绑定 | `approval:binding:edit` |
| `approval_binding_remove` | 解除客户订单或物料需求计划的审核或反审核绑定 | `approval:binding:edit` |

### MCP 参数示例

查询待办第一页：

```json
{
  "name": "approval_my_todo_list",
  "arguments": { "pageNum": 1, "pageSize": 20 }
}
```

打开列表中任务对应的业务单据（把真实任务 ID 按字符串复制）：

```json
{
  "name": "approval_my_todo_document",
  "arguments": { "taskId": "123456789012345678" }
}
```

查询我发起的审批进度和来源单据：

```json
{
  "name": "approval_my_initiated_detail",
  "arguments": { "instanceId": "123456789012345678" }
}
```

```json
{
  "name": "approval_my_initiated_document",
  "arguments": { "instanceId": "123456789012345678" }
}
```

按有效节点退回：先调用 `approval_task_back_nodes`，让员工选择其返回的 `nodeCode`，然后展示单据类型/编号、当前节点、目标节点和退回意见，取得本次明确确认后调用：

```json
{
  "name": "approval_task_return",
  "arguments": {
    "taskId": "123456789012345678",
    "nodeCode": "user_selected_node_code",
    "opinion": "请补充交期依据后重新提交"
  }
}
```

配置流程时先查询并从 `flows` 结果复制 `flowCode`，向员工展示旧绑定、新绑定及生效范围，取得确认后再调用：

```json
{
  "name": "approval_binding_set",
  "arguments": {
    "businessType": "customer_order",
    "flowCode": "order_example"
  }
}
```

`approval_task_approve`、`approval_task_return`、`approval_binding_set` 和 `approval_binding_remove` 都是写操作。智能体必须先读取所需详情、展示明确变更并取得员工对本次动作的确认；不得将一次确认复用到其他单据或配置。`approval_my_initiated_list` 当前返回本人全部匹配记录，未分页；若调用数据量较大，应分批按业务流程改造后再使用，不得将未提供的分页参数塞进工具调用。

## 状态边界

- 用户已验收上述页面及页面内单据穿透；此项不代表客户订单/需求计划完整业务审批联动验收。
- 本次已补 REST 穿透接口、MCP 工具代码与 Skill，后端 Maven 打包通过；开发服务的 `tools/list` 发现和 Skill 读取已验证，实际员工业务调用及普通账号权限边界尚未验证，分别记录、不互相代替。
- 当前员工权限不足返回 403；不得改用超管身份继续。审批详情即使从合法待办进入，也必须拥有对应业务单据查看权限和分类数据范围。

退回节点查询沿用任务详情的数据范围。`currentNodeCode`（REST 路径参数 `nowNodeCode`）必须与服务端当前节点一致。节点已变化时，请刷新待办后重新查询。

## MCP 输入字段矩阵（契约迁移批次 1）

以下为已注册工具的顶层输入字段；未列出的工具无参数。MCP `inputSchema` 只接受表中 JSON 类型。省略可选字符串用于不筛选/使用默认；不传 `null`、空白替代 ID、数组或对象。

| 工具.字段 | JSON 类型 / 格式 / 示例 | 必填与省略结果 | `null` / 空白 / 空集合结果 | 用途、来源、校验与副作用 |
|---|---|---|---|---|
| `approval_my_todo_list.flowName`、`approval_my_done_list.flowName` | string；`"采购审批"` | 可选；省略不按流程名筛选 | `null` 不属于 schema；`""`/纯空格归一为不筛选；数组/对象不适用 | 名称关键字；服务端 trim；分别受本人待办/已办权限范围过滤 |
| `approval_my_todo_list.pageNum`、`approval_my_done_list.pageNum` | integer；`1` | 可选；省略为 1 | `null` 不属于 schema；空白不适用；数组/对象不适用 | 从 1 开始；小于 1 或非整数拒绝，不执行分页查询 |
| `approval_my_todo_list.pageSize`、`approval_my_done_list.pageSize` | integer；`20` | 可选；省略为 20 | `null` 不属于 schema；空白不适用；数组/对象不适用 | 允许 1–100；越界拒绝，避免无界历史读取 |
| `approval_my_initiated_detail.instanceId`、`approval_my_initiated_document.instanceId` | string 正十进制 ID；`"123456789012345678"` | 必填；省略或非正十进制值拒绝 | `null`/空白拒绝；数组/对象不适用 | 必须从本人 `approval_my_initiated_list` 结果原样复制；服务端再校验发起人及来源业务权限/范围 |
| `approval_my_todo_document.taskId`、`approval_my_done_document.taskId` | string 正十进制 ID；`"123456789012345678"` | 必填；省略拒绝 | `null`/空白拒绝；数组/对象不适用 | 分别从本人待办/已办列表复制；待办详情须仍有效并有来源业务查看权限 |
| `approval_task_back_nodes.taskId` | string 正十进制 ID；`"123456789012345678"` | 必填；省略拒绝 | `null`/空白拒绝；数组/对象不适用 | 从最新待办复制；只读查询当前可退回节点 |
| `approval_task_back_nodes.currentNodeCode` | string；`"review_manager"` | 必填；省略拒绝 | `null`/空白拒绝；数组/对象不适用 | 必须复制同一最新待办的 `nodeCode`；节点变化后先刷新待办。过期编码不得复用 |
| `approval_task_approve.taskId`、`approval_task_return.taskId` | string 正十进制 ID；`"123456789012345678"` | 必填；省略拒绝 | `null`/空白拒绝；数组/对象不适用 | 只处理当前登录员工有资格办理的有效待办；非幂等，网络超时后先读回任务状态 |
| `approval_task_approve.opinion` | string；`"数量和交期已核对"` | 可选；省略不填写意见 | JSON `null` 不属于 schema；空串/纯空格经 trim 后按无意见处理；数组/对象不适用 | 最长 2000 字符；提交前向员工展示意见文本，不能把确认复用于其他待办 |
| `approval_task_return.nodeCode` | string；`"review_manager"` | 必填；省略拒绝 | `null`/空白拒绝；数组/对象不适用 | 必须来自本任务最新 `approval_task_back_nodes` 返回值并由员工选择；不能自造或跨任务复用 |
| `approval_task_return.opinion` | string；`"请补充交期依据"` | 必填；省略、空串或纯空格拒绝 | `null`/空白拒绝；数组/对象不适用 | trim 后须非空，最长 2000 字符；连同当前节点和目标节点在调用前展示确认 |
| `approval_binding_set.businessType` | string 枚举；`"customer_order"` | 必填；省略或其他值拒绝 | `null`/空白拒绝；数组/对象不适用 | 仅 `customer_order`、`material_demand_plan`、`customer_order_unapprove`、`material_demand_plan_unapprove`；必须与已发布流程类型匹配 |
| `approval_binding_set.flowCode` | string；`"order_example"` | 必填；省略、空白或超过 40 字符拒绝 | `null`/空白拒绝；数组/对象不适用 | 从同业务类型 `approval_binding_list.flows[].flowCode` 原样复制；必须已发布、启用且未删除。设置只影响之后提交的单据 |
| `approval_binding_remove.businessType` | string 枚举；`"customer_order"` | 必填；与设置绑定使用相同的四种业务类型 | `null`/空白/其他枚举拒绝；数组/对象不适用 | 先从 `approval_binding_list` 核对当前绑定。解除只影响之后提交的单据 |

所有 `ID` 均为 JSON 字符串；不要将 bigint 转成数字或科学计数法。工具示例必须使用实际查询返回的 ID/节点/流程编码，表内值只示范格式。审批写工具不提供幂等键，连接中断后先重新查询任务或绑定状态，再决定是否重试；重复审批可能因任务已流转而被拒。

### 最小可复制写入示例

示例中的任务 ID、`nodeCode`、`flowCode` 均须由本次只读查询替换，不能照抄格式值。

```json
{"name":"approval_task_approve","arguments":{"taskId":"123456789012345678","opinion":"数量和交期已核对，同意。"}}
```

```json
{"name":"approval_task_return","arguments":{"taskId":"123456789012345678","nodeCode":"review_manager","opinion":"请补充交期依据后重新提交"}}
```

```json
{"name":"approval_binding_remove","arguments":{"businessType":"customer_order"}}
```


2026-12-02：客户订单及物料需求计划的待办办理按关联单据类型分别检查审核或反审核权限；通过、退回、终止和转办等操作均要求本人为待办办理人。权限不足时不可办理，查看单据及价格仍受各自权限约束。此改动待员工角色与 MCP 运行时验证。

2026-12-11：JY 确认超级管理员可直接通过或退回未分配给自己的审批待办，历史须记录实际登录的超管；普通员工的办理人校验及业务权限保持不变。终止、转办、委派和加减签的分配校验不因此放宽；权限和实例状态、节点规则仍需校验。
