-- 文件版本：1.0.0
-- 文件用途：允许自主投产使用已有生产分项表。
-- 功能目的：到料、排期、外协可引用自主投产及真实来源订单。
-- 设计思路：保留原客户组合外键，增加与之互斥的自主订单组合外键。
-- 实现方法：独立事务新增列、组合外键、来源约束和查询索引。
-- 关键约束：自主分项必须引用本订单的投产，不允许订单级独立到料。
-- 依赖与引用：sql/统一投产来源_20261221.sql；sql/生产计划工作台_20261221.sql
-- 初始开发人员：JY
-- 初始开发时间：2026-12-21
-- 当前责任人：JY
-- 最近修改人员：JY（Codex 辅助）
-- 最近修改时间：2026-12-21
-- 修改标记：ZY-ERP-20261221-自主投产分项
-- 最近测试时间：待验证
-- 测试人员：待确认（Codex 自动化验证）
-- AI辅助工具：Codex
-- 测试状态：待隔离库验证。
-- 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
BEGIN;
ALTER TABLE biz_production_work
    ADD COLUMN IF NOT EXISTS self_order_id bigint REFERENCES biz_self_order(id),
    ALTER COLUMN order_id DROP NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS ux_production_plan_id_self_order ON biz_production_plan(id,self_order_id);
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='biz_production_work'::regclass
        AND conname='fk_production_work_plan_self_order') THEN
        ALTER TABLE biz_production_work ADD CONSTRAINT fk_production_work_plan_self_order
            FOREIGN KEY (plan_id,self_order_id) REFERENCES biz_production_plan(id,self_order_id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='biz_production_work'::regclass
        AND conname='ck_production_work_one_order') THEN
        ALTER TABLE biz_production_work ADD CONSTRAINT ck_production_work_one_order
            CHECK (num_nonnulls(order_id,self_order_id)=1 AND
                (self_order_id IS NULL OR (plan_id IS NOT NULL AND NOT order_based
                    AND kind IN ('arrival','schedule','outsourcing'))));
    END IF;
END $$;
CREATE INDEX IF NOT EXISTS ix_production_work_self_order ON biz_production_work(self_order_id,plan_id,id)
    WHERE self_order_id IS NOT NULL;
COMMENT ON COLUMN biz_production_work.self_order_id IS '自主订单来源；始终与所属投产计划的自主订单外键一致';
COMMIT;
