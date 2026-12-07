---
name: zhiyun-building-record
description: 查询和维护织云 ERP 建筑档案，包括用途、编码、楼层、面积、地址和状态。
---

# 建筑档案 Skill

字段类型、空值和完整更新规则以[建筑档案 API 的 MCP 字段矩阵](../../API/建筑档案API.md#MCP-输入字段矩阵契约迁移批次-1)为准；本 Skill 只负责调用编排。

## 适用范围

查询和维护建筑用途、编码、名称、楼层、占地/建筑面积、地址及状态。原建筑档案已于 2026-11-05 验收通过。建筑用途接入分类管理后的页面待验收。

## 契约与工具

- API 契约：[建筑档案API.md](../../API/建筑档案API.md)
- MCP 工具：`building_category_options`、`building_list`、`building_get`、`building_create`、`building_update`、`building_delete`。
- 2026-12-07 以开发管理员身份已发现上述工具，并实际调用分类选项和列表。普通角色及写入仍按当前会话权限和确认流程核验。
- 通用 MCP 参数和调用外层示例见[织云 ERP MCP 调用指南](../MCP调用指南.md)。

## 查询调用示例

先用 `building_category_options` 读取本人可见的分类，按 `schemeId` 和 `schemeName` 区分不同类型。列表可用关键词、状态或实际分类节点 ID 筛选。写入建筑用途使用选项里的节点 `id`。网页的默认分类类型由管理员在参数设置中维护，工具以实际传入的筛选和人员分类授权为准。

```jsonl
{"name":"building_category_options","arguments":{}}
{"name":"building_list","arguments":{"keyword":"厂房","status":"0"}}
```

## 写入参数示例

```jsonl
{"name":"building_create","arguments":{"body":{"categoryId":"101","plantCode":"BLD001","plantName":"一号厂房","floorInfo":"3层","landArea":1200,"buildingArea":3600,"address":"示例路1号","builtYear":2018,"status":"0","remark":"建筑示例"}}}
{"name":"building_update","arguments":{"body":{"plantId":"30001","categoryId":"101","plantCode":"BLD001","plantName":"一号厂房","floorInfo":"3层","landArea":1200,"buildingArea":3600,"address":"示例路1号","builtYear":2018,"status":"2","remark":"维修"}}}
{"name":"building_delete","arguments":{"plantId":"30001"}}
```

用途 ID 以十进制字符串传入，示例值须替换成选项返回的真实 ID。新增和改类仅使用 `selectable=true` 的节点，停用的原分类可保留。`building_update` 先读现值并提交所有字段，空值按 API 矩阵处理。建筑状态为 `0` 在用、`1` 闲置、`2` 维修；涉及删除时先检查组织关联并展示影响。

## 操作规则

- 写入前展示建筑编码、名称、用途、面积、地址与状态变化并取得本次确认。
- 删除前确认没有组织节点等关联；有关联或后端拒绝时停止，不得自动迁移组织关系。
- 建筑是物理楼宇档案；仓库是建筑内部区域，两者不得互相替代。
- 写操作超时后先查询核实，不盲目重试。
