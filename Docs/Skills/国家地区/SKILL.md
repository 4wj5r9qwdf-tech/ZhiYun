---
name: zhiyun-country-region
description: 查询和维护织云 ERP 国家/地区资料、多级行政区、行政区编码及自动编码规则。用于员工明确要求查找、新增、修改、启停或删除国家/地区和行政区，或配置行政区编码规则。
---

<!--
文件用途：指导织云 ERP 智能体按当前员工权限查询和维护国家/地区、行政区树及编码规则。
文件版本：1.0.1
功能目的：让智能体依据统一 API/MCP 契约执行国家地区资料操作，并安全复核写入结果。
设计思路：先读目录与规则，再校验层级/权限，展示写入目标及影响，取得本次确认后调用工具。
实现方法：通过国家地区 MCP 工具完成目录查询、增改停删和自动编码配置；参数语义引用 API 分组契约。
关键约束：行政区可选任意已维护层级；无引用预查时不能编造数量；示例不构成员工指令。
依赖与引用：Docs/API/国家地区API.md；Docs/规范/API文档规范.md；Docs/Skills/MCP调用指南.md
初始开发人员与时间：待追溯
当前责任人：JY
最近修改人员：Codex（智能体）
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-06
修改标记：ZY-ERP-20261206-MCP与Skill静态复核、示例及层级措辞修正
最近测试时间：2026-12-06
测试人员：待确认（本轮由AI辅助完成静态核对）
测试状态：12个工具名称与API覆盖一致，示例JSON解析通过；MCP运行时发现和真实员工会话未验证。
-->

# 国家/地区 Skill

## 适用范围

管理国家/地区目录和用户自行维护的行政区树。国家/地区是顶层，行政区可以有任意多级；系统不预置省、市、县数据，也不限制最大层级。客户档案地址选择国家后，使用行政区树逐级选择；员工可停在任意层级，地址写入当前选中的行政区节点内部 ID。地区编码是便于人员识别和对接的业务编码，不作为关系主键。

国家/地区功能当前阶段于 2026-12-05 用户验收通过。本 Skill 与 MCP 工具是本轮补齐的新 AI 接入，运行时发现、员工权限过滤和真实写入仍需单独验证；不能把功能页面验收等同于 MCP 验收。

## 契约与工具

- API 契约：[国家地区API.md](../../API/国家地区API.md)
- MCP 通用调用方法：[织云 ERP MCP 调用指南](../MCP调用指南.md)
- MCP 工具：
  - 国家/地区：country_region_list、country_region_create、country_region_update、country_region_set_status、country_region_delete
  - 行政区：administrative_region_list、administrative_region_create、administrative_region_update、administrative_region_set_status、administrative_region_delete
  - 编码规则：administrative_region_code_rule_get、administrative_region_code_rule_set
- ID 一律按十进制字符串传递；行政区列表为平铺数组，使用 parentId 还原父子关系。
- 国家目录查看、新增、编辑、删除分别使用 system:country:list、system:country:add、system:country:edit、system:country:remove。启停属于编辑权限。行政区复用同一组权限。编码规则读取和修改分别使用 system:config:list、system:config:edit。
- MCP 入口和运行时工具目录都会检查当前员工权限；不得使用管理员身份代替发起员工。无权限时停止操作，不通过其他工具或接口绕过。
- 以下写入片段是字段格式模板；尖括号必须替换为员工明确指定的值或先前查询的真实值。不得把示例中的国家、地区名称、编码或参数当作用户指令直接执行。

## 推荐查询顺序

1. 调用 country_region_list，按 country_code 确认国家编码和状态。停用国家保留在目录供历史回显，但不能作为新行政区的归属。
2. 调用 administrative_region_list，参数 countryCode 使用上一步实际编码。
3. 依据 id 和 parentId 还原整棵树。parentId 为空的是一级行政区；status 为字符串 "1" 的节点及其后代不能用于新地址选择。
4. 需要新增行政区时先核对编码规则，再确认国家、上级和名称。同一上级下名称忽略大小写唯一。

~~~json
{"name":"country_region_list","arguments":{}}
~~~

~~~json
{"name":"administrative_region_list","arguments":{"countryCode":"CN"}}
~~~

示例响应（合成数据）：

~~~json
{
  "code": 200,
  "data": [
    {"id":"501","countryCode":"CN","parentId":null,"name":"河北省","code":"CN01","status":"0"},
    {"id":"502","countryCode":"CN","parentId":"501","name":"邢台市","code":"CN0101","status":"0"},
    {"id":"503","countryCode":"CN","parentId":"502","name":"巨鹿县","code":"CN010101","status":"0"}
  ]
}
~~~

## 编码规则

- 国家/地区编码由维护人员提供，创建后不可修改；例如中国使用 CN。国家编码本身不通过行政区流水生成。
- 行政区自动编码默认每级追加两位流水：一级以前缀国家编码开始，子级以前缀直属上级行政区编码开始。例如 CN 下首次新增省级地区为 CN01，该省下首次新增市级地区为 CN0101，该市下首次新增县级地区为 CN010101。层级没有固定上限。
- 序号在同一国家、同一直属上级下单独递增。更换到不同上级时使用新上级的编码前缀和该上级历史流水。
- 已经保存、修改或删除的编码都会进入历史；后续自动生成不重复使用旧编号。已有编码不会因规则调整或上级名称变化而自动重编。自动编码关闭时，新增行政区必须手动填写编码。
- 配置项 prefix 必须为空；实际前缀从国家编码或上级行政区编码推导。digits 为每级流水位数，start 为起始号；不足指定位数左侧补零，超过位数自然扩展。
- 现有节点如果缺少编码，需先补齐上级编码，才能自动生成下级编码。

读取规则：

~~~json
{"name":"administrative_region_code_rule_get","arguments":{}}
~~~

## 新增与修改

创建国家/地区前向员工展示编码和中英文名称，并取得本次明确确认。country_code 创建后固定；新增国家编码应先核对已有目录和组织内约定，不能猜测、重用或从显示名称临时拼接。

~~~json
{"name":"country_region_create","arguments":{"countryCode":"<未占用且符合格式的国家编码>","nameZh":"<员工指定的中文名称>","nameEn":"<员工指定的英文名称>"}}
~~~

英文名可不提供；MCP 调用时省略 `nameEn`，不要传 JSON `null`：

~~~json
{"name":"country_region_create","arguments":{"countryCode":"<未占用且符合格式的国家编码>","nameZh":"<员工指定的中文名称>"}}
~~~

修改国家/地区只能改名称，编码固定。更新是完整名称写入，英文名不变时先从目录读取并传回原值；要清除英文名时传空字符串：

~~~json
{"name":"country_region_update","arguments":{"countryCode":"<country_region_list返回的实际编码>","nameZh":"<员工指定的新中文名称>","nameEn":"<现有英文名或员工指定的新英文名>"}}
~~~

新增行政区时：

- 新增一级行政区时省略 parentId 或传空串。
- 新增下级时，parentId 必须取自 administrative_region_list 的实际 id；不得传地区名称或业务编码替代 ID。
- code 省略或传空串时由服务端生成。工具调用前先告诉员工编码组成规则，并说明实际生成结果以保存后查询为准。
- 手工编码为字符串，保留前导零，最多50字符；同一国家内不区分大小写唯一。
- 新增后保存接口返回行政区 ID；再次调用 administrative_region_list 按 ID 确认最终编码和父级关系。

~~~json
{"name":"administrative_region_create","arguments":{"countryCode":"<country_region_list返回的启用国家编码>","name":"<员工指定的一级行政区名称>"}}
~~~

~~~json
{"name":"administrative_region_create","arguments":{"countryCode":"<country_region_list返回的启用国家编码>","name":"<员工指定的下级行政区名称>","parentId":"<administrative_region_list返回的真实上级ID>"}}
~~~

修改行政区使用完整最终值。国家归属不可更换；一级行政区的 parentId 用空串表示。修改前先查询当前树，保留未要求变更的字段和现有编码。有下级时不可直接移动该节点，也不可修改已有编码；服务端会再次校验环路、同级重名和编码冲突。

~~~json
{"name":"administrative_region_update","arguments":{"id":"<行政区实际id>","countryCode":"<原所属国家编码>","parentId":"<上级实际id或一级地区时为空串>","name":"<员工指定的新名称>","code":"<当前编码或员工明确指定的新编码>"}}
~~~

## 启停与删除

- 启停前向员工展示国家/行政区名称、编码及当前和目标状态。停用仅禁止新引用，不改写客户地址和订单已有的关联或快照。启用行政区时上级必须启用；停用父级前需先停用所有启用子级。
- 删除前向员工展示名称、编码并取得本次明确确认。当前 MCP 没有引用清单/预查工具，不能声称已统计具体使用数量；应说明服务端会在删除时检查引用，国家/地区被客户主档、地址、订单或下级行政区引用时拒绝，行政区有下级、客户地址或订单目的地引用时拒绝。被拒绝后停止操作，不能尝试绕过引用检查。
- 若当前员工只有删除权限而没有目录查看权限，不得借用管理员身份或其他工具读取目录；只有员工本次提供了准确目标名称和定位键（国家/地区编码，或行政区 ID），并明确要求删除时才可继续，否则先停止并说明缺少查看权限或目标信息。
- 国家/地区删除是软删除，当前没有恢复工具；行政区删除是物理删除。两者都需把目标身份展示清楚并取得本次确认，不因当前环境是开发环境而省略确认。
- 每次写操作均由当前员工本人权限执行并生成系统操作日志及业务审计；不得把完整敏感客户信息复制到对话或说明。

国家/地区启停示例（status `0` 为启用，`1` 为停用）：

~~~json
{"name":"country_region_set_status","arguments":{"countryCode":"<country_region_list返回的实际编码>","status":"<员工明确指定的目标状态：0或1>"}}
~~~

国家/地区删除示例。先从查询结果取得目标编码和名称；告知员工工具不会预查引用清单，服务端删除时会检查客户、地址、订单和下级行政区引用：

~~~json
{"name":"country_region_delete","arguments":{"countryCode":"<country_region_list返回或员工明确提供的实际编码>"}}
~~~

~~~json
{"name":"administrative_region_set_status","arguments":{"id":"<行政区实际id>","status":"<员工本次确认的目标状态：0启用或1停用>"}}
~~~

~~~json
{"name":"administrative_region_delete","arguments":{"id":"<行政区实际id>"}}
~~~

## 修改编码参数

只有具备 system:config:edit 的员工可以改规则。执行前读取旧规则，展示包括 enabled、空 prefix、digits 和 start 在内的完整新规则，并取得本次明确确认。规则只影响后续新增，不重编既有编码，也不回收历史流水。

以下仅展示参数结构，不可直接调用：先读取当前规则，按员工本次明确确认的值组成完整目标规则，再展示差异和影响后调用。

~~~json
{"name":"administrative_region_code_rule_set","arguments":{"enabled":true,"prefix":"","digits":2,"start":1}}
~~~

若工具返回业务错误，先按 msg 查明上级编码、状态、引用或唯一性问题；不要自动重试写入。发生超时后先重新查询目录确认是否已保存。
