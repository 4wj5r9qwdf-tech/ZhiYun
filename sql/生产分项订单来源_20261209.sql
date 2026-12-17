-- 文件版本：1.0.0
-- 文件用途：把客户订单登记为生产分项的直接来源，并支持先按订单建到料计划。
-- 功能目的：允许暂不关联投产计划，保留旧单所用的投产量口径。
-- 设计思路：回填订单外键。关联投产时用组合外键约束其归属订单。订单级到料单按订单唯一。
-- 实现方法：回填订单外键。关联投产时用组合外键约束其归属订单。订单级到料单按订单唯一。
-- 关键约束：关联投产不自动把订单用量切成投产量，也不复制已填到料数量。
-- 依赖与引用：投产分批排期外协_20261209.sql；生产计划任务文档
-- 初始开发人员：待追溯
-- 初始开发时间：待追溯
-- 当前责任人：待确认
-- 最近修改人员：JY（Codex 辅助）
-- 最近修改时间：2026-12-17
-- 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
-- 最近测试时间：2026-12-17
-- 测试人员：待确认（Codex 辅助）
-- 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
-- 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
-- 既有文件头记录（仅供追溯）
-- 文件用途：把客户订单登记为生产分项的直接来源，并支持先按订单建到料计划。
-- 文件版本：1.0.0
-- 功能目的：允许暂不关联投产计划，保留旧单所用的投产量口径。
-- 设计及实现：回填订单外键。关联投产时用组合外键约束其归属订单。订单级到料单按订单唯一。
-- 关键约束：关联投产不自动把订单用量切成投产量，也不复制已填到料数量。
-- 依赖与引用：投产分批排期外协_20261209.sql；生产计划任务文档
-- 初始及最近修改时间：2026-12-09；人员待确认；AI 辅助工具 Codex；验证见任务记录。
BEGIN;
ALTER TABLE biz_production_work ADD COLUMN IF NOT EXISTS order_id bigint REFERENCES biz_customer_order(id);
ALTER TABLE biz_production_work ADD COLUMN IF NOT EXISTS order_based boolean NOT NULL DEFAULT false;
UPDATE biz_production_work w SET order_id=p.order_id FROM biz_production_plan p WHERE p.id=w.plan_id AND w.order_id IS NULL;
ALTER TABLE biz_production_work ALTER COLUMN order_id SET NOT NULL;
ALTER TABLE biz_production_work ALTER COLUMN plan_id DROP NOT NULL;
COMMENT ON COLUMN biz_production_work.order_id IS '直接关联客户订单 biz_customer_order.id';
COMMENT ON COLUMN biz_production_work.plan_id IS '可选关联投产计划 biz_production_plan.id；保留订单级和投产级口径';
COMMENT ON COLUMN biz_production_work.order_based IS '真为按订单 PO 数量计算的到料单，即使后来关联投产仍保留原口径';
CREATE UNIQUE INDEX IF NOT EXISTS ux_production_plan_id_order ON biz_production_plan(id,order_id);
DO $$ BEGIN
    IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='biz_production_work'::regclass AND conname='fk_production_work_plan_order') THEN
        ALTER TABLE biz_production_work ADD CONSTRAINT fk_production_work_plan_order
            FOREIGN KEY(plan_id,order_id) REFERENCES biz_production_plan(id,order_id);
    END IF;
    IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='biz_production_work'::regclass AND conname='ck_production_work_basis') THEN
        ALTER TABLE biz_production_work ADD CONSTRAINT ck_production_work_basis
            CHECK ((order_based AND kind='arrival') OR (NOT order_based AND plan_id IS NOT NULL));
    END IF;
END $$;
DROP INDEX IF EXISTS ux_production_work_singleton;
CREATE UNIQUE INDEX ux_production_work_singleton ON biz_production_work(plan_id,kind)
    WHERE kind IN ('arrival','demand') AND NOT order_based;
CREATE UNIQUE INDEX IF NOT EXISTS ux_production_arrival_order ON biz_production_work(order_id) WHERE order_based AND kind='arrival';
COMMIT;
