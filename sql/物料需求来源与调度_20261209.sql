-- 文件版本：1.0.0
-- 文件用途：在物料需求计划内保存订单和投产两种算料口径，调度台引用现行计划
-- 功能目的：在物料需求计划内保存订单和投产两种算料口径，调度台引用现行计划。
-- 设计思路：投产口径仍归属来源订单，历史 WL 原编号、用量和分配在迁移后可查。
-- 实现方法：投产口径仍归属来源订单，历史 WL 原编号、用量和分配在迁移后可查。
-- 关键约束：按各自来源确保有效单据唯一。历史试算迁入草稿，不补造审批记录。
-- 依赖与引用：生产分项订单来源_20261209.sql、物料需求计划_20261117.sql；验证见物料需求计划任务。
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
-- 功能目的：在物料需求计划内保存订单和投产两种算料口径，调度台引用现行计划。
-- 设计与实现：投产口径仍归属来源订单，历史 WL 原编号、用量和分配在迁移后可查。
-- 关键约束：按各自来源确保有效单据唯一。历史试算迁入草稿，不补造审批记录。
-- 依赖：生产分项订单来源_20261209.sql、物料需求计划_20261117.sql；验证见物料需求计划任务。
-- 初始与最近修改：2026-12-09，人员待确认，Codex 辅助。
BEGIN;

ALTER TABLE biz_material_demand_plan ADD COLUMN IF NOT EXISTS output_plan_id bigint;
ALTER TABLE biz_material_demand_plan ADD COLUMN IF NOT EXISTS legacy_work_id bigint REFERENCES biz_production_work(id);
ALTER TABLE biz_material_demand_plan_item ADD COLUMN IF NOT EXISTS delivery_index integer;
ALTER TABLE biz_production_plan ADD COLUMN IF NOT EXISTS selected_demand_id bigint;
DROP INDEX IF EXISTS uq_material_demand_plan_active_order;
CREATE UNIQUE INDEX uq_material_demand_plan_active_order ON biz_material_demand_plan(order_id)
    WHERE status<>'cancelled' AND output_plan_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_material_demand_plan_active_output ON biz_material_demand_plan(output_plan_id)
    WHERE status<>'cancelled' AND output_plan_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_material_demand_plan_legacy_work ON biz_material_demand_plan(legacy_work_id);
CREATE UNIQUE INDEX IF NOT EXISTS ux_material_demand_id_order ON biz_material_demand_plan(id,order_id);

DO $$ BEGIN
    IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='biz_material_demand_plan'::regclass AND conname='fk_demand_output_order') THEN
        ALTER TABLE biz_material_demand_plan ADD CONSTRAINT fk_demand_output_order
            FOREIGN KEY(output_plan_id,order_id) REFERENCES biz_production_plan(id,order_id);
    END IF;
    IF NOT EXISTS(SELECT 1 FROM pg_constraint WHERE conrelid='biz_production_plan'::regclass AND conname='fk_production_selected_demand_order') THEN
        ALTER TABLE biz_production_plan ADD CONSTRAINT fk_production_selected_demand_order
            FOREIGN KEY(selected_demand_id,order_id) REFERENCES biz_material_demand_plan(id,order_id);
    END IF;
END $$;

COMMENT ON COLUMN biz_material_demand_plan.output_plan_id IS '投产口径的计划来源；为空时按客户订单数量算料';
COMMENT ON COLUMN biz_material_demand_plan.legacy_work_id IS '迁移前独立投产需求单 ID，供历史链接定位';
COMMENT ON COLUMN biz_material_demand_plan_item.delivery_index IS '投产需求的订单交付批次索引，整 PO 或订单口径为空';
COMMENT ON COLUMN biz_production_plan.selected_demand_id IS '调度台采用的需求计划 ID，范围必须属于该客户订单及当前投产';

-- 迁移历史单号及已保存用量；旧投产试算仅有物料和 PO 汇总，保留原始快照供追溯。
WITH migrated AS (
    INSERT INTO biz_material_demand_plan(order_id,output_plan_id,legacy_work_id,order_revision,plan_no,status,
        calculation_status,calculation_message,source_order_no,customer_id,document,created_by,updated_by,created_at,updated_at)
    SELECT w.order_id,w.plan_id,w.id,o.revision,w.work_no,
        CASE WHEN p.status='cancelled' OR p.deleted_at IS NOT NULL THEN 'cancelled' ELSE 'draft' END,
        CASE WHEN jsonb_array_length(COALESCE(NULLIF(w.document->'materialDemand'->'rows','null'),'[]'))>0 THEN 'ready' ELSE 'pending' END,
        '',o.order_no,o.customer_id,jsonb_build_object('customerName',o.document->'customerName','date',o.document->'date',
            'companyName',o.document->'companyName','supply',o.document->'supply','legacyDemand',w.document->'materialDemand'),
        w.created_by,w.updated_by,w.created_at,w.updated_at
    FROM biz_production_work w JOIN biz_customer_order o ON o.id=w.order_id JOIN biz_production_plan p ON p.id=w.plan_id
    WHERE w.kind='demand' AND NOT EXISTS(SELECT 1 FROM biz_material_demand_plan d WHERE d.legacy_work_id=w.id)
    ON CONFLICT DO NOTHING
    RETURNING id,document
)
INSERT INTO biz_material_demand_plan_item(plan_id,line_no,po_number,delivery_index,supply_mode,
    material_id,material_code,material_name,category_id,category_name,material_variant_id,material_spec,
    material_color_id,material_color_name,inventory_unit_id,inventory_unit_name,bom_version,original_quantity,planned_quantity,sort_order)
SELECT p.id,row_number() OVER item_order,n->'target'->>'poNumber',(n->'target'->>'deliveryIndex')::integer,n->>'supply',
    split_part(r->>'key',':',1)::bigint,COALESCE(m.material_code,''),COALESCE(r->>'material',''),m.category_id,COALESCE(r->>'category',''),
    NULLIF(split_part(r->>'key',':',2),'')::bigint,COALESCE(r->>'spec',''),NULLIF(split_part(r->>'key',':',3),'')::bigint,
    COALESCE(r->>'color',''),NULLIF(split_part(r->>'key',':',4),'')::bigint,COALESCE(r->>'unit',''),
    left(COALESCE(r->'bomVersions'->>0,''),40),(n->>'quantity')::numeric,(n->>'quantity')::numeric,row_number() OVER item_order
FROM migrated p
CROSS JOIN LATERAL jsonb_array_elements(COALESCE(NULLIF(p.document->'legacyDemand'->'rows','null'),'[]')) WITH ORDINALITY AS rows(r,rn)
CROSS JOIN LATERAL jsonb_array_elements(COALESCE(NULLIF(r->'needs','null'),'[]')) WITH ORDINALITY AS needs(n,nn)
LEFT JOIN inv_material m ON m.material_id=split_part(r->>'key',':',1)::bigint
WINDOW item_order AS (PARTITION BY p.id ORDER BY rn,nn);

COMMIT;
