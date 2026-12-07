# 建筑档案 API / MCP 契约

> 功能键：`building`；表：`sys_building`；作为物业资产中的建筑实体，不是组织节点。用户验收通过（2026-11-05）。
> 契约迁移：2026-11-21 已补 MCP 字段矩阵；MCP 内部以字符串接收建筑 ID，再适配旧控制器的 Number 参数；建筑状态筛选补齐 0/1/2 三种档案值。
> 2026-12-07 建筑用途关联统一分类。开发库已完成迁移，管理员已验证 REST 写入和 MCP 选项读取。

## MCP 工具

| 工具 | 权限 | 类型 |
|---|---|---|
| `building_list` | `system:building:list` | 只读筛选 |
| `building_category_options` | `system:building:list` | 返回员工可见的建筑用途节点 |
| `building_get` | `system:building:list` 或 `system:building:query` | 只读详情；排除已删除档案 |
| `building_create` | `system:building:add` | 写；展示完整建筑字段并确认 |
| `building_update` | `system:building:edit` | 写；展示变化并确认 |
| `building_delete` | `system:building:remove` | 软删除；展示身份并确认 |

## REST 接口

| 方法 + 路径 | 用途 / 参数 | 权限 | 机器契约 |
|---|---|---|---|
| `GET /system/building/list` | keyword、schemeId、categoryId、status 筛选，并返回关联车间数 | `system:building:list` | 只读幂等；无需审批 |
| `GET /system/building/category-options` | 查询当前人员可查看的建筑用途分类树节点 | `system:building:list` | 只读，供筛选和编辑选择 |
| `GET /system/building/default-category` | 读取默认类型及当前人员的可见选项 | `system:config:list` 或 `system:building:list` | 返回 `schemeId`、`configured`、`unavailable`、节点数组 `options` 和类型数组 `schemes`，类型项含 `value`、`label` |
| `POST /system/building/default-category` | 保存业务参数。请求为 `{"schemeId":"51"}`，示例 ID 须替换成 `schemes` 返回的类型 ID | `system:config:edit` | 空字符串保存为全部授权分类。值变化时记业务审计。首次弹窗传 `initialOnly: true`，已设置时返回业务码 `409` |
| `GET /system/building/{plantId}` | 建筑详情，仅返回未删除档案 | `system:building:list` 或 `system:building:query` | 只读幂等；无需审批 |
| `POST /system/building` | 新增建筑档案 | `system:building:add` | 非幂等；写建筑与审计；需员工确认 |
| `PUT /system/building` | 修改建筑档案 | `system:building:edit` | 更新档案与审计；需员工确认 |
| `DELETE /system/building/{plantId}` | 软删除建筑 | `system:building:remove` | 非幂等；有关联组织时拒绝；需员工确认 |

### 列表筛选约束

`keyword`、`schemeId`、`categoryId`、`status` 可省略。`schemeId` 按分类类型筛选，与其他筛选取交集。`categoryId` 按节点精确筛选，优先于旧参数 `buildingType`（用途名称）。`status` 仅允许字符串 `"0"`（在用）、`"1"`（闲置）或 `"2"`（维修）。其他非空状态值会返回参数错误。

### 新增/修改请求体

```json
{
  "plantId":"30001",
  "categoryId":"101",
  "plantCode":"BLD001",
  "plantName":"一号厂房",
  "floorInfo":"3层",
  "landArea":1200,
  "buildingArea":3600,
  "address":"示例路1号",
  "builtYear":2018,
  "status":"0",
  "remark":""
}
```

新增时省略 `plantId`，`plantName` 和建筑用途必填。用途在分类管理中维护。选项响应以字符串返回 `id`、`parentId`、`schemeId`，包含 `name`、`schemeName` 和 `selectable`。将可选择节点的实际 `id` 作为 `categoryId` 提交。列表和详情返回 `category_id` 字符串及当前用途名称 `building_type`。

人员分类授权控制建筑档案的选项、列表、详情和写入。新引用或改类需使用授权范围内已启用的节点，旧分类仍可随原档案保存。兼容旧请求的 `buildingType` 精确名称，在授权范围内匹配唯一节点；编辑时同名优先保留原节点。面积单位为平方米。建筑状态为 `0` 在用、`1` 闲置、`2` 维修。

默认类型在「参数设置 → 业务参数 → 建筑默认分类类型」维护，参数键为 `system.building.defaultCategoryScheme`。首次未设置时，有参数编辑权限的人可直接在建筑档案内设置。参数未设置和明确使用全部分类时均返回空 `schemeId`，用 `configured` 区分；所设类型无可用节点时返回 `unavailable: true`。应用具体类型后，网页首次打开或重置时按该类型查询，并从该类型中选择用途。原档案可保留历史分类。人员可手动切换列表筛选，切换上方标签时保留筛选。直接调用 REST 或 MCP 时，筛选和选择仍以显式字段及人员分类授权为准。

删除前置条件：建筑没有未删除的组织节点关联；被车间/部门关联时后端拒绝删除，应先由员工处理组织关系。写入返回 `{"code":200,"msg":"操作成功","data":null}`，字段错误以服务端中文 `msg` 为准。

## MCP 输入字段矩阵（契约迁移批次 1）

`building_create.body` 与 `building_update.body` 在 inputSchema 中为自由 object，适配器会按白名单、字段类型和完整更新要求校验；`plantId` 在进入旧控制器前由正十进制字符串转换为 Long。下面的 `arguments` 是 MCP 结构。

| 字段路径 | JSON 类型 / 示例 | 必填与省略结果 | `null` / 空白 / 空集合结果 | 用途、来源、约束与副作用 |
|---|---|---|---|---|
| `building_list.keyword` | string；`"一号厂房"` | 可选；省略不筛选 | null/空白不筛选 | 模糊匹配编码、名称、地址 |
| `building_list.buildingType` | string；`"厂房"` | 可选；省略查全部用途 | null/空白不筛选 | 旧名称筛选，建议新调用传 categoryId |
| `building_list.categoryId` | string；`"101"` | 可选 | null/空白不筛选 | 用途分类节点 ID，从 `building_category_options` 获取 |
| `building_list.status` | string；`"2"` | 可选；省略查全部状态 | null/空白不筛选；仅 `"0"`/`"1"`/`"2"` 有效，数字类型拒绝 | 0在用、1闲置、2维修；状态过滤在后端执行 |
| `building_get.plantId`、`building_delete.plantId` | string 正十进制 ID；`"30001"` | 必填；从 `building_list` 复制 | null/空白/数字/非正 ID 拒绝 | 所有 ID 保留字符串，删除为软删除且有组织关联时拒绝 |
| `building_create.body` | object；示例见下文 | 必须含 `plantName` 和用途；其他业务字段可省略 | null/空对象拒绝；未知键与 `plantId` 拒绝 | 新增建筑且无幂等键；超时先查询核实，不盲目重复创建 |
| `building_update.plantId` | string 正十进制 ID；`"30001"` | 必填 | null/空白/JSON 数字/非法 ID 拒绝 | 从建筑查询复制；MCP 适配器转换为当前 REST 控制器要求的数值 ID |
| `building_update.body` | object；包含 `plantId` 与其余10个字段 | 包含全部业务字段，用途二选一（新 `categoryId` 或兼容 `buildingType`），先读取现值并回填 | null/空对象/缺键/未知键拒绝 | 完整替换建筑档案；省略字段会拒绝，避免控制器用 null 覆盖现值 |
| `body.categoryId` | string；`"101"` | 推荐；新建或改类应传实际节点 ID | 空值不作为有效新用途 | 用途分类，优先于 `buildingType` |
| `body.buildingType` | string；`"厂房"` | 旧调用兼容字段 | 不默认指定厂房 | 按同一分类体系内精确名称查找 |
| `body.plantCode` | string；`"BLD001"` | 可选；更新须显式提交 | null/空白清除；当前无唯一性校验 | 建筑业务编码 |
| `body.plantName` | string；`"一号厂房"` | 必填；省略/null/空白拒绝 | trim 检查非空；适配器保留原字符串 | 建筑名称 |
| `body.floorInfo` | string；`"3层"` | 新增可省略；更新必传 | null/空白清除 | 总楼层/楼层说明；仓库楼层选项依赖此值 |
| `body.landArea` | number；`1200` | 新增可省略；更新必传 | null 表示未维护/清空；字符串拒绝 | 占地面积，平方米；数据库 `numeric(12,2)` |
| `body.buildingArea` | number；`3600` | 新增可省略；更新必传 | null 表示未维护/清空；字符串拒绝 | 建筑面积，平方米；数据库 `numeric(12,2)` |
| `body.address` | string；`"示例路1号"` | 新增可省略；更新必传 | null/空白清除 | 地址文本 |
| `body.builtYear` | integer或null；`2018` | 新增可省略；更新必传 | null 清空；小数/字符串拒绝 | 建成年份，作为整数保存 |
| `body.status` | string；`"0"` | 新增可省略并按控制器默认0；更新必填 | null拒绝；仅字符串 `"0"`、`"1"`、`"2"` | 0在用、1闲置、2维修；闲置/维修记录不作为仓库建筑选项 |
| `body.remark` | string；`"主厂房"` | 新增可省略；更新必传 | null/空白清除 | 补充备注 |

写权限分别是 `system:building:add/edit/remove`；列表/详情需对应 `system:building:list/query`。建筑创建和更新均记录业务审计，更新前应展示全部字段差异；删除有组织关联时服务端拒绝，不自动调整组织。

### MCP `arguments` 示例

```jsonl
{"name":"building_category_options","arguments":{}}
{"name":"building_list","arguments":{"categoryId":"101","status":"2"}}
{"name":"building_create","arguments":{"body":{"categoryId":"101","plantCode":"BLD001","plantName":"一号厂房","floorInfo":"3层","landArea":1200,"buildingArea":3600,"address":"示例路1号","builtYear":2018,"status":"0","remark":"建筑示例"}}}
{"name":"building_update","arguments":{"body":{"plantId":"30001","categoryId":"101","plantCode":"BLD001","plantName":"一号厂房","floorInfo":"3层","landArea":1200,"buildingArea":3600,"address":"示例路1号","builtYear":2018,"status":"2","remark":"维修"}}}
{"name":"building_delete","arguments":{"plantId":"30001"}}
```

用途分类 ID 用 `building_category_options` 返回的真实节点 ID，建筑 ID 从 `building_list` 或详情取得。更新示例中的 null 字段表示明确清空；调用前必须先读当前值并向员工展示完整变化。
