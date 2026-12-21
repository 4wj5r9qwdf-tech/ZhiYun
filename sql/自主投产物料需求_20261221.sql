-- 文件版本：1.0.0
-- 文件用途：允许物料需求计划引用自主订单的已确认投产范围。
-- 功能目的：隔离客户与自主来源，并确保一个投产范围只有一张有效需求计划。
-- 设计思路：保留原客户外键，增加自主复合外键并沿用投产需求唯一索引。
-- 实现方法：以独立事务增加来源字段、检查约束及复合外键。
-- 关键约束：自主需求必须有投产来源；旧客户需求保留原有来源规则。
-- 依赖与引用：物料需求来源与调度_20261209.sql；统一投产来源_20261221.sql
-- 初始开发人员：JY
-- 初始开发时间：2026-12-21
-- 当前责任人：JY
-- 最近修改人员：JY
-- AI辅助工具：Codex
-- 最近修改时间：2026-12-21
-- 修改标记：ZY-ERP-20261221-自主投产物料需求
-- 最近测试时间：2026-12-21
-- 测试人员：待确认（Codex 自动化验证）
-- 测试状态：隔离迁移结果见本次交付记录。
-- 测试范围与记录位置：tests/integration/order-adjustment-upgrade.sh

BEGIN;
ALTER TABLE biz_material_demand_plan
    ADD COLUMN IF NOT EXISTS self_order_id bigint REFERENCES biz_self_order(id),
    ALTER COLUMN order_id DROP NOT NULL;
-- 自主规格键包含款式、色码（或套装规格）及可选子款，超过原客户 UUID 的字符上限。
ALTER TABLE biz_material_demand_plan_item ALTER COLUMN source_line_key TYPE varchar(128);
COMMENT ON COLUMN biz_material_demand_plan_item.source_line_key IS '来源规格行键；客户为订单行键，自主与投产快照的规格行键一致';
CREATE UNIQUE INDEX IF NOT EXISTS ux_production_plan_id_self_order ON biz_production_plan(id,self_order_id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_material_demand_id_self_order ON biz_material_demand_plan(id,self_order_id);
CREATE INDEX IF NOT EXISTS ix_material_demand_self_order ON biz_material_demand_plan(self_order_id)
    WHERE self_order_id IS NOT NULL AND deleted_at IS NULL;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='biz_material_demand_plan'::regclass
        AND conname='ck_material_demand_one_order') THEN
        ALTER TABLE biz_material_demand_plan ADD CONSTRAINT ck_material_demand_one_order
            CHECK (num_nonnulls(order_id,self_order_id)=1 AND
                (self_order_id IS NULL OR (output_plan_id IS NOT NULL AND customer_id IS NULL AND legacy_work_id IS NULL)));
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='biz_material_demand_plan'::regclass
        AND conname='fk_demand_output_self_order') THEN
        ALTER TABLE biz_material_demand_plan ADD CONSTRAINT fk_demand_output_self_order
            FOREIGN KEY(output_plan_id,self_order_id) REFERENCES biz_production_plan(id,self_order_id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='biz_production_plan'::regclass
        AND conname='fk_production_selected_demand_self_order') THEN
        ALTER TABLE biz_production_plan ADD CONSTRAINT fk_production_selected_demand_self_order
            FOREIGN KEY(selected_demand_id,self_order_id) REFERENCES biz_material_demand_plan(id,self_order_id);
    END IF;
END $$;
COMMENT ON COLUMN biz_material_demand_plan.self_order_id IS '投产口径需求的自主订单来源，与客户订单外键互斥';
COMMENT ON COLUMN biz_material_demand_plan.order_id IS '客户订单来源，自主订单投产需求时为空';
COMMENT ON COLUMN biz_material_demand_plan.output_plan_id IS '投产口径的计划来源；仅客户订单口径允许为空';
COMMIT;
