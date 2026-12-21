-- 文件用途：生产计划工作台与多到料计划
-- 修改标记：ZY-ERP-20261221-生产计划工作台，按订单和投产范围汇总
-- 最近修改人员：JY（Codex 辅助）
-- 最近修改时间：2026-12-21
-- 最近测试时间：2026-12-21
-- 测试人员：待确认（Codex 自动化验证）
-- 测试状态：本地隔离验证，未部署
-- 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
-- 文件版本：1.0.0
-- 功能目的：订单及投产允许分次编制到料计划。
-- 设计思路：保持每张独立单据的主键、修订与来源。
-- 实现方法：删除到料独占规则，保留原需求单的唯一约束与历史菜单授权。
-- 关键约束：不改原有业务单据或角色授权。
-- 依赖与引用：生产分项订单来源_20261209.sql
-- 初始开发人员：JY
-- 初始开发时间：2026-12-21
-- 当前责任人：JY
-- AI辅助工具：Codex
BEGIN;
-- 老版单据未保存物料名称。只在来源和依据均相符时归档已有快照，不修改原单内容、数量、修订和状态。
ALTER TABLE biz_production_work ADD COLUMN IF NOT EXISTS legacy_material_snapshot jsonb;
UPDATE biz_production_work w
   SET legacy_material_snapshot=jsonb_build_object('rows',p.document#>'{materialPlan,rows}','basis',w.document->>'materialBasis')
  FROM biz_production_plan p
 WHERE w.plan_id=p.id AND w.order_id=p.order_id AND NOT w.order_based AND w.kind='arrival'
   AND w.legacy_material_snapshot IS NULL AND NOT jsonb_exists(w.document,'materialPlan')
   AND nullif(w.document->>'materialBasis','')=p.document#>>'{materialPlan,basis}'
   AND jsonb_typeof(p.document#>'{materialPlan,rows}')='array';
DROP INDEX IF EXISTS ux_production_arrival_order;
DROP INDEX IF EXISTS ux_production_work_singleton;
CREATE UNIQUE INDEX ux_production_work_singleton ON biz_production_work(plan_id,kind)
    WHERE kind='demand' AND NOT order_based;
CREATE INDEX IF NOT EXISTS ix_production_arrival_order ON biz_production_work(order_id,plan_id,id) WHERE kind='arrival';
UPDATE sys_menu SET menu_name='生产计划工作台'
 WHERE menu_id=1765100000000001001 AND perms='production:plan:list' AND menu_name='生产计划单';
COMMIT;
