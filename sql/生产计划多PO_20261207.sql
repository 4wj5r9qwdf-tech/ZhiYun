-- 文件版本：1.0.0
-- 文件用途：让一个生产计划保存多个来源 PO，并补齐取消留痕。
-- 功能目的：支持单据级计划与 PO、交付批次明细各自追溯。
-- 设计思路：原单 PO 列保留兼容，新单在 document.groups 保存来源和有效排期。
-- 实现方法：放宽原 PO 列非空约束并补充结构约束和取消审计字段。
-- 关键约束：历史计划和编号不改写；无原 PO 值时必须有来源明细。
-- 依赖与引用：sql/生产计划_20261207.sql；Docs/功能任务/ZY-ERP-20261207-生产计划.md
-- 初始开发人员：待确认
-- 初始开发时间：2026-12-07
-- 当前责任人：待确认
-- 最近修改人员：JY（Codex 辅助）
-- 最近修改时间：2026-12-17
-- 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
-- 最近测试时间：2026-12-17
-- 测试人员：待确认（Codex 辅助）
-- 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
-- 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
-- 既有文件头记录（仅供追溯）
-- 文件用途：让一个生产计划保存多个来源 PO，并补齐取消留痕。
-- 文件版本：1.0.0
-- 功能目的：支持单据级计划与 PO、交付批次明细各自追溯。
-- 设计思路：原单 PO 列保留兼容，新单在 document.groups 保存来源和有效排期。
-- 实现方法：放宽原 PO 列非空约束并补充结构约束和取消审计字段。
-- 关键约束：历史计划和编号不改写；无原 PO 值时必须有来源明细。
-- 依赖与引用：sql/生产计划_20261207.sql；Docs/功能任务/ZY-ERP-20261207-生产计划.md
-- 初始开发人员、当前责任人、最近修改人员：待确认
-- 初始开发时间、最近修改时间：2026-12-07
-- AI辅助工具：Codex
-- 修改标记：ZY-ERP-20261207-生产计划单内多 PO
-- 最近测试时间、测试人员及结果：见任务文档。
BEGIN;
ALTER TABLE biz_production_plan ALTER COLUMN po_number DROP NOT NULL;
ALTER TABLE biz_production_plan ADD COLUMN IF NOT EXISTS cancelled_by bigint;
ALTER TABLE biz_production_plan ADD COLUMN IF NOT EXISTS cancelled_at timestamptz;
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
        WHERE conrelid='biz_production_plan'::regclass AND conname='ck_production_plan_sources') THEN
        ALTER TABLE biz_production_plan ADD CONSTRAINT ck_production_plan_sources
            CHECK (po_number IS NOT NULL OR CASE WHEN jsonb_typeof(document->'groups')='array'
                THEN jsonb_array_length(document->'groups')>0 ELSE false END);
    END IF;
END $$;
COMMENT ON COLUMN biz_production_plan.po_number IS '旧版单 PO 计划的来源 PO 号，新版在单据快照的来源明细中记录';
COMMENT ON COLUMN biz_production_plan.delivery_index IS '旧版单 PO 计划在原 PO 中的交付批次位置，从零起；新版随来源明细记录';
COMMENT ON COLUMN biz_production_plan.document IS '计划快照；新版 groups 保存 PO、交付批次、有效排期与色码投产明细';
COMMENT ON COLUMN biz_production_plan.cancelled_by IS '取消生产计划的人员账号';
COMMENT ON COLUMN biz_production_plan.cancelled_at IS '取消生产计划的时间';
COMMIT;
