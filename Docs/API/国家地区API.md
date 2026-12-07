<!--
文件用途：国家/地区、行政区与行政区自动编码的 REST/MCP 契约。
文件版本：1.0.1
功能目的：统一国家目录、任意层级行政区及自动编码规则的接口字段、权限和写入边界。
设计思路：以稳定内部 ID 维护父子关系，业务编码独立用于识别；服务端统一执行权限、历史发号与引用保护。
实现方法：逐项记录 REST 路由、MCP 工具、参数 schema、字段空值语义和客户地址关联。
关键约束：地址可选择任意层级；写工具须先读取、展示影响并确认；无引用清单时不报告虚构数量。
依赖与引用：Docs/规范/API文档规范.md；Docs/Skills/国家地区/SKILL.md；Docs/Skills/MCP调用指南.md；Docs/规划/模块/模块-客户档案.md
初始开发人员与时间：待追溯
当前责任人：JY
最近修改人员：Codex（智能体）
AI辅助工具：Codex（智能体）
最近修改时间：2026-12-06
修改标记：ZY-ERP-20261206-MCP与Skill静态复核、示例及层级措辞修正
最近测试时间：2026-12-06
测试人员：待确认（本轮由AI辅助完成静态核对）
测试状态：API/Skill名称覆盖、JSON示例解析和文档规则静态核对通过；运行时发现、员工权限和真实读写未验证。
-->
# 国家/地区与行政区 API / MCP 契约

> 功能键：country_region；国家目录由 sys_country_region 保存，多级行政区由 sys_administrative_region 保存。
> 国家/地区基础资料当前阶段于 2026-12-05 用户验收通过。本次新增 Skill/MCP 属于新的 AI 接入，开发服务运行时发现、员工权限过滤及真实写入仍待验证。
> 所有写操作使用当前员工身份并记录系统操作日志和业务审计；MCP 工具复用对应 REST 控制器的业务约束，不提供通用 SQL 或任意 HTTP 调用。

## 通用约定

- 国家/地区编码是稳定字符串；创建后不能修改。行政区内部关系使用十进制字符串 ID，业务行政区编码保留前导零但不作为外键。
- 统一响应：成功 {"code":200,"msg":"操作成功","data":...}；业务错误 code=500 并在 msg 描述；未登录或无权限分别为 401、403。
- MCP 参数遵守工具 schema；未使用的可选字符串应省略，不发送 JSON null。各个独立权限点不得互相推导。
- 国家目录的 options REST 端点对登录人员开放并含停用项用于历史回显；目录管理和本契约 MCP 查询要求 system:country:list。
- 国家/地区、行政区删除都由服务端检查客户、地址、订单、下级等实际引用；客户端显示的引用数不能代替服务端校验。

## 权限点

| 权限点 | 适用操作 |
|---|---|
| system:country:list | 查看国家/地区目录和行政区树 |
| system:country:add | 新增国家/地区和行政区 |
| system:country:edit | 修改名称、父级、编码及启停状态 |
| system:country:remove | 删除国家/地区和行政区 |
| system:config:list | 查看行政区自动编码规则 |
| system:config:edit | 修改行政区自动编码规则 |

查看、增加、编辑、删除、参数查看和参数修改分别校验。启停属于编辑；不配置国家目录查看权限不会因为获得新增/编辑权限而自动获得目录读取工具。

## REST 接口

### 国家/地区 /system/country-region

| 方法与路径 | 请求 / 返回 | 权限与说明 |
|---|---|---|
| GET /options | 返回 country_code、name_zh、name_en、status | 仅登录；含停用值用于历史回显，业务新选项须拒绝停用项 |
| GET /list | 同上，返回全部未软删除国家 | system:country:list |
| POST / | {country_code,name_zh,name_en} | system:country:add；创建编码固定 |
| PUT /{code} | {name_zh,name_en} | system:country:edit；只改名称 |
| PUT /{code}/status | {status:"0"} 或 {status:"1"} | system:country:edit |
| DELETE /{code} | 无请求体 | system:country:remove；存在客户、客户地址、订单目的地或下级行政区引用时拒绝；软删除，无恢复接口 |

国家新增字段：

| 字段 | 类型与约束 | 省略/空值语义 |
|---|---|---|
| country_code | string；正则 [A-Z][A-Z0-9_-]{1,11}，2至12位 | 必填；创建后不可修改 |
| name_zh | string；1至100字符 | 必填，首尾空格去除 |
| name_en | string；最多200字符 | 可选；省略或空串为空名称 |
| status | 响应 string："0" 启用、"1" 停用 | 创建默认为启用；通过状态接口修改 |

以下写入 JSON 仅展示请求结构，不可直接调用；实际国家编码与名称须由员工本轮明确提供，并在展示目标后取得确认。

国家新增和编辑示例：

~~~json
{"country_code":"<员工指定且目录中未占用的国家编码>","name_zh":"<员工指定的中文名称>","name_en":"<员工指定的英文名称>"}
~~~

~~~json
{"name_zh":"<员工指定的新中文名称>","name_en":"<从目录读取的现有英文名或员工指定的新英文名>"}
~~~

### 行政区 /system/administrative-regions

| 方法与路径 | 请求 / 返回 | 权限与说明 |
|---|---|---|
| GET /?countryCode=CN | 返回该国行政区平铺数组 | REST 登录；MCP 查询另要求 system:country:list |
| POST / | 行政区 Input 对象，成功返回新行政区 ID 字符串 | system:country:add |
| PUT /{id} | 行政区完整 Input 对象 | system:country:edit；不能更换所属国家 |
| PUT /{id}/status | {status:"0"} 或 {status:"1"} | system:country:edit |
| DELETE /{id} | 无请求体 | system:country:remove；物理删除；有下级、客户地址或订单目的地引用时拒绝 |
| GET /code-rule | 返回自动编码规则对象 | system:config:list |
| POST /code-rule | 完整自动编码规则对象 | system:config:edit |

行政区 Input 字段：

| 字段 | 类型与约束 | 省略/空值语义 |
|---|---|---|
| countryCode | string；必须指向启用的国家/地区 | 必填；编辑时必须与原国家一致 |
| parentId | string 十进制 ID 或 null | 新增根节点时省略或 null；修改时 null 表示设为一级；上级须为同一国家且启用 |
| name | string；1至100字符 | 必填；同一直属上级不区分大小写唯一 |
| code | string；最多50字符 | 新增省略、null 或空串时自动生成；自动生成关闭时必须手填。修改时传最终值，空串会清空旧编码 |

行政区响应字段：

| 字段 | JSON 类型 | 语义 |
|---|---|---|
| id | string | 行政区稳定 ID |
| countryCode | string | 所属国家/地区编码 |
| parentId | string 或 null | 直属上级；null 代表一级行政区 |
| name | string | 地区名称 |
| code | string 或 null | 人员可读业务编码 |
| status | string | "0" 启用、"1" 停用 |

父级关系以 parentId 为准；列表按名称和 ID 排列，不保证树状前序次序。调用方需自行按 ID 建索引和还原树。选择地区时可以停在任何一层，地址保存当前所选节点的 ID；新增地址不得选择停用节点。既有地址可继续显示已停用地区。

### 行政区自动编码规则

规则 JSON：

| 字段 | 类型与约束 | 语义 |
|---|---|---|
| enabled | boolean | 是否自动生成；关闭后新增必须手工提供 code |
| prefix | string，必须为 "" | 实际前缀不在规则中固定，按国家编码或直属上级行政区编码推导 |
| digits | integer，1至10 | 每级流水位数；不足左补零，超位自然扩展 |
| start | integer，1至9999999999 | 当前前缀没有历史号时使用的起始流水 |

默认 {"enabled":true,"prefix":"","digits":2,"start":1}。自动生成以国家编码为一级行政区前缀，以直属上级行政区编码为后续层级前缀；同一直属上级范围单独计数。例如 CN 下可生成 CN01，CN01 下可生成 CN0101，CN0101 下可生成 CN010101。

序号按完整前缀的历史最大数值继续向下递增。手工编码、修改和删除过的编码都会保留历史，不重发已用编号；更换上级后以新上级前缀对应的历史流水继续。规则变动只影响后续新增，不批量重编既有编码。上级无编码时不能自动给下级编码。

## MCP 工具与参数

MCP 新增12个工具。每个写工具入口都使用当前员工权限并调用现有 Controller；所有写工具必须在员工明确确认本次写入后调用。工具可见性按对应权限过滤，非只读工具走 AI 确认流程。当前没有引用清单/预查工具；删除前不能编造引用数量，服务端最终执行引用校验。

| 工具 | 权限 | 输入参数 |
|---|---|---|
| country_region_list | system:country:list | 无；返回完整国家目录 |
| country_region_create | system:country:add | countryCode、nameZh 必填；nameEn 可省略 |
| country_region_update | system:country:edit | countryCode、nameZh、nameEn 必填；英文名传空串表示清除 |
| country_region_set_status | system:country:edit | countryCode；status 字符串 "0" / "1" |
| country_region_delete | system:country:remove | countryCode |
| administrative_region_list | system:country:list | countryCode 必填 |
| administrative_region_create | system:country:add | countryCode、name 必填；parentId 可选字符串，空值代表根；code 可选，空值代表自动生成 |
| administrative_region_update | system:country:edit | id、countryCode、parentId、name、code 必填；根节点 parentId 传空串 |
| administrative_region_set_status | system:country:edit | id；status 字符串 "0" / "1" |
| administrative_region_delete | system:country:remove | id |
| administrative_region_code_rule_get | system:config:list | 无 |
| administrative_region_code_rule_set | system:config:edit | enabled boolean、prefix 空字符串、digits integer、start long |

查询示例可直接用于读取目录。以下写入 JSON 仅展示参数结构，不可照抄执行；实际国家编码、行政区名称和父级 ID 必须来自当前查询与员工本轮指令，写入前展示目标及影响并取得确认。

~~~json
{"name":"administrative_region_list","arguments":{"countryCode":"CN"}}
~~~

~~~json
{"name":"administrative_region_create","arguments":{"countryCode":"<country_region_list查询所得且已启用的实际国家编码>","name":"<员工本轮指定的一级行政区名称>"}}
~~~

~~~json
{"name":"administrative_region_create","arguments":{"countryCode":"<country_region_list查询所得且已启用的实际国家编码>","name":"<员工本轮指定的下级行政区名称>","parentId":"<administrative_region_list查询所得的真实上级ID>"}}
~~~

以下编码规则写入 JSON 仅展示参数结构，不可直接调用；先读取当前规则，仅使用员工本轮明确确认的完整目标值。

~~~json
{"name":"administrative_region_code_rule_set","arguments":{"enabled":true,"prefix":"","digits":2,"start":1}}
~~~

administrative_region_create 成功返回新行政区 ID；由于编码在服务端按当前历史流水生成，应在写入后重新查询行政区目录，确认最终 code、parentId 和 status。MCP 的 flat list data 字段与 REST 返回保持一致。

## 客户档案及下游地址关联

- 客户主档所在国家继续使用 country_region_code / country_region，不与具体地址行政区混为一项。
- 每条客户地址使用 country_region_code 和所选行政区节点的 administrative_region_id；允许停在任意已维护层级。详情响应另返回 administrative_region_path 供展示。该 path 是只读派生值，不能代替 ID。
- 旧 province、city、district 文本只作旧数据兼容；新建地址采用级联行政区选择，不再要求逐字段手填省、市、区。没有维护下级地区的国家可停在任意层级或不选行政区。
- 订单默认目的地、PO 和交付批次分别保存结构化国家、地区 ID 及业务快照，不从客户所在地区推断实际目的地；清除或更改时按对应订单 API 契约处理。
