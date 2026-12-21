-- 文件版本：1.0.0
-- 文件用途：统一投产订单来源与子款独立下单设置。
-- 功能目的：客户单与自主单即使主键相同也能准确区分承接量。
-- 设计思路：保留客户单外键，增设互斥的自主单外键，不改写历史快照。
-- 实现方法：独立事务添加外键、检查和有效计划索引。
-- 关键约束：保留已审核、取消及删除历史。每张投产单必须恰有一个订单来源。
-- 依赖与引用：sql/生产计划_20261207.sql；sql/自主订单_20261217.sql
-- 初始开发人员：JY
-- 初始开发时间：2026-12-21
-- 当前责任人：JY
-- 最近修改人员：JY
-- AI辅助工具：Codex
-- 最近修改时间：2026-12-21
-- 修改标记：ZY-ERP-20261221-统一投产
-- 最近测试时间：2026-12-21
-- 测试人员：待确认（Codex 自动化验证）
-- 测试状态：按任务记录核对隔离库回归，未发布。
-- 测试范围与记录位置：tests/integration/order-adjustment-upgrade.sh

BEGIN;
ALTER TABLE biz_production_plan
    ADD COLUMN IF NOT EXISTS self_order_id bigint REFERENCES biz_self_order(id),
    ALTER COLUMN order_id DROP NOT NULL;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='biz_production_plan'::regclass
        AND conname='ck_production_one_order') THEN
        ALTER TABLE biz_production_plan ADD CONSTRAINT ck_production_one_order
            CHECK (num_nonnulls(order_id,self_order_id)=1 AND
                (self_order_id IS NULL OR (po_number IS NULL AND delivery_index IS NULL)));
    END IF;
END $$;
CREATE INDEX IF NOT EXISTS ix_production_self_active ON biz_production_plan(self_order_id)
    WHERE self_order_id IS NOT NULL AND status<>'cancelled' AND deleted_at IS NULL;
COMMENT ON COLUMN biz_production_plan.self_order_id IS '自主订单来源，与客户订单外键互斥';
COMMENT ON COLUMN biz_production_plan.order_id IS '原客户订单来源，仅自主订单投产时为空';

-- 子款作为套装组成时不受该设置限制。旧款默认允许独立下单。
ALTER TABLE rd_style ADD COLUMN IF NOT EXISTS set_only boolean NOT NULL DEFAULT false
    CHECK (NOT set_only OR production_mode='single');
COMMENT ON COLUMN rd_style.set_only IS '单款仅限套装使用，禁止作为独立款式新增订单规格';
COMMIT;
