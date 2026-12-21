-- 文件版本：1.0.0
-- 文件用途：区分订单调整任务的归并、自动核对和人工处理结果。
-- 功能目的：结束重复待办时保留历史和实际执行记录的区别。
-- 设计思路：沿用待办与结案状态，在任务行补充结案类型。
-- 实现方法：增加可空字段，历史结案无需回填。
-- 关键约束：从公共订单调整基础结构升级，可重复执行。
-- 依赖与引用：sql/公共订单调整_20261219.sql。
-- 初始开发人员：JY
-- 初始开发时间：2026-12-21
-- 当前责任人：JY
-- 最近修改人员：JY
-- 最近修改时间：2026-12-21
-- 修改标记：公共订单调整，增加可审计的任务结案类型。
-- AI辅助工具：Codex
-- 最近测试时间：待验证
-- 测试人员：JY
-- 测试状态：待复测。
-- 测试范围与记录位置：tests/integration/order-adjustment-upgrade.sh。

BEGIN;

ALTER TABLE biz_order_adjustment_task ADD COLUMN IF NOT EXISTS outcome varchar(16)
    CHECK (outcome IS NULL OR (outcome IN ('MERGED', 'AUTO_VERIFIED', 'MANUAL') AND status='DONE'));

COMMENT ON COLUMN biz_order_adjustment_task.outcome IS '结案类型：MERGED 并入后续调整，AUTO_VERIFIED 下游生效核对，MANUAL 人工记录。历史结案为空';

COMMIT;
