---
name: zhiyun-impact
description: 在织云 ERP 变更方案、反审核、撤销、重算或跨模块改动前后，追踪业务流程和数据影响。适用于“改了会影响哪里”“旧单怎么办”“哪些下游要联动”。不用于代员工办理真实单据或仅调整页面样式。
---

<!--
文件版本：1.0.0。JY，Codex 辅助，2026-12-16。ZY-ERP-20261216-开发技能
功能目的：区分联动、历史快照与业务约束。实现方法：追溯读写及状态证据。
依赖与测试记录：scripts/trace.py、Docs/项目记录/2026-12-16-智能体协作优化.md
-->
# 织云业务流程影响分析

先定义变化对象、操作人、前后状态、粒度和生效时间。按[项目索引](../../../Docs/AI/项目上下文索引.md)查当前任务及[生产流程规划](../../../Docs/规划/系统与流程/生产流程规划.md)，把确认规则、现有实现、规划和待决定问题分开。仅要求分析时不改代码或数据。

## 双向追踪

在仓库根用[证据定位器](scripts/trace.py)扫描表名、字段、路由或 JSON 键。多词取并集，每个文件仅显示首个位置。脚本需要 Python 3.9+ 和 rg。

```bash
python3 .agents/skills/zhiyun-impact/scripts/trace.py biz_customer_order /order/customer-orders --limit 15
python3 .agents/skills/zhiyun-impact/scripts/trace.py selected_demand_id output_plan_id calculationSource
```

逐项打开匹配上下文。向上找来源和校验，向下找写入、读取、派生、汇总和撤销。补查 DTO 别名、JSONB、动态 SQL、异步回调和权限受限的展示渠道。命中不等于存在业务联动，零命中也不能证明无影响。

| 业务切入点 | 项目中的定位线索 | 重点比较 |
|---|---|---|
| [客户订单](../../../Docs/功能任务/ZY-ERP-20261113-订单与跟单.md) | CustomerOrderManage、CustomerOrderController、biz_customer_order | 订单 → PO → 交付批次 → 款色码，客户、承接公司与生产组织分别核对 |
| [款式 BOM](../../../Docs/功能任务/ZY-ERP-20261111-款式BOM.md)和[物料需求](../../../Docs/功能任务/ZY-ERP-20261117-物料需求计划.md) | rd_style_bom、MaterialDemandPlanController、biz_material_demand_plan_item | 订单快照、计划独立算料、投产来源及人工调整，区分库存单位和采购单位 |
| [投产](../../../Docs/功能任务/ZY-ERP-20261207-生产计划.md) | ProductionPlanController、biz_production_plan、biz_production_work | 承接数、逐行加裁、投产量、已占用与可释放额度，检查跨单重复分配 |
| [审批](../../../Docs/功能任务/ZY-ERP-20261211-超管审批待办.md) | CustomerOrderApprovalController、FlwTaskController、ApprovalWorkbench | 业务版本、待办、实际办理人、退回与反审核分别验证，重复回调不得重复记账 |

## 形成可决策的结论

- 每条关联注明来源键、目标键、状态条件、实时读取或历史快照、代码位置。对比新增、旧草稿、审批中、已审核、已使用、取消或软删。需要时继续追至采购、库存、外协、财务、报表、打印和 MCP，标出尚无实现证据的环节。
- 例如订单重新算料先查订单版本、反审核状态、是否依赖订单快照、需求状态和人工调整。再查计算不完整是否写入及历史留存。反审核另查有效投产和需求单的阻断条件，不把两种操作合并判断。
- 用一笔合成数据演算操作前后数量、金额、库存和权限可见性，加入重复请求、并发修改和中途失败。不能确定历史是否重算、是否换主体或放宽审批时，说明不同选择的结果，不默认为全量回写。
- 先给结论和需决定事项，再列“受影响对象｜触发条件｜变化或保持不变｜证据｜验证用例”。交付具体回归范围，区分静态推断和实际跑过的结果。
