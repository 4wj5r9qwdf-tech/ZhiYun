-- 文件版本：1.0.0
-- 文件用途：保存调整任务的替代业务单据关联。
-- 功能目的：取消旧草稿后，可根据明确关联核对替代单生效结果。
-- 设计思路：原任务目标保留，每次显式绑定追加关联记录，仅允许一条当前关联。
-- 实现方法：按任务记录新旧目标、绑定人及绑定时间，换单时结束上一条关联。
-- 关键约束：业务单据来源、类型、范围与权限由绑定服务核对。
-- 依赖与引用：sql/公共订单调整任务结案_20261221.sql。
-- 初始开发人员：JY
-- 初始开发时间：2026-12-21
-- 当前责任人：JY
-- 最近修改人员：JY
-- 最近修改时间：2026-12-21
-- 修改标记：公共订单调整，落库替代单据绑定及关联历史。
-- AI辅助工具：Codex
-- 最近测试时间：待验证
-- 测试人员：JY
-- 测试状态：待复测。
-- 测试范围与记录位置：OrderAdjustmentReplacementTest。

BEGIN;

CREATE TABLE IF NOT EXISTS biz_order_adjustment_task_replacement (
    task_id bigint NOT NULL REFERENCES biz_order_adjustment_task(id),
    previous_target_id bigint NOT NULL,
    replacement_id bigint NOT NULL,
    replacement_no varchar(80) NOT NULL,
    linked_by bigint NOT NULL,
    linked_at timestamptz NOT NULL DEFAULT now(),
    superseded_at timestamptz,
    PRIMARY KEY (task_id,replacement_id),
    CHECK (replacement_id<>previous_target_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_order_adjustment_task_current_replacement
    ON biz_order_adjustment_task_replacement(task_id) WHERE superseded_at IS NULL;

CREATE INDEX IF NOT EXISTS ix_order_adjustment_task_replacement_target
    ON biz_order_adjustment_task_replacement(replacement_id) WHERE superseded_at IS NULL;

ALTER TABLE biz_order_adjustment_task_replacement ADD COLUMN IF NOT EXISTS production_scope jsonb;

-- 投产范围只由 PO、交付批次与承接规格组成，不把承接数量当成定位键。
-- 兼容早期单组快照，将范围规范化并排序后用于绑定与正式审核的同一组比较。
CREATE OR REPLACE FUNCTION zy_adjustment_production_scope(document jsonb, legacy_po text, legacy_batch integer)
RETURNS jsonb
LANGUAGE sql IMMUTABLE
AS $$
    SELECT coalesce(jsonb_agg(jsonb_build_object('po',s.po,'batch',s.batch,'line',s.line)
        ORDER BY s.po,s.batch NULLS FIRST,s.line),'[]'::jsonb)
    FROM (
        SELECT DISTINCT lower(btrim(coalesce(part->>'poNumber',legacy_po))) AS po,
            CASE WHEN jsonb_typeof(document->'groups')='array' THEN part->>'deliveryIndex'
                ELSE coalesce(part->>'deliveryIndex',legacy_batch::text) END AS batch,
            item->>'lineKey' AS line
        FROM jsonb_array_elements(CASE WHEN jsonb_typeof(document->'groups')='array'
            THEN document->'groups' ELSE jsonb_build_array(document) END) part
        CROSS JOIN LATERAL jsonb_array_elements(CASE WHEN jsonb_typeof(part->'lines')='array'
            THEN part->'lines' ELSE '[]'::jsonb END) item
        WHERE nullif(btrim(coalesce(part->>'poNumber',legacy_po)),'') IS NOT NULL
            AND nullif(item->>'lineKey','') IS NOT NULL
    ) s
$$;

COMMENT ON TABLE biz_order_adjustment_task_replacement IS '订单调整待办的显式替代单绑定及历史';
COMMENT ON COLUMN biz_order_adjustment_task_replacement.superseded_at IS '为空表示当前关联，后续替换时记录终止时间并保留原关联';
COMMENT ON COLUMN biz_order_adjustment_task_replacement.production_scope IS '绑定时确认的替代投产范围；审核生效核销时重新核对';

DO $$
DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass;
    EXECUTE format('GRANT SELECT, INSERT, UPDATE ON biz_order_adjustment_task_replacement TO %I',app_role);
END $$;

COMMIT;
