-- 文件版本：1.0.0
-- 文件用途：维护套装规格启停及 SKU 候选。
-- 功能目的：允许停用套装规格并保留历史配套。
-- 设计思路：历史配套和当前有效候选分别查询。
-- 实现方法：增加启停字段并重建有效规格候选视图。
-- 关键约束：已有规格默认为启用，历史编号保持原值。
-- 依赖与引用：sql/成品SKU_20261217.sql；Docs/规范/基础资料编码与外部系统对接规范.md
-- 初始开发人员：待追溯
-- 初始开发时间：2026-12-17
-- 当前责任人：待确认
-- 最近修改人员：Codex（整合）
-- 最近修改时间：2026-12-19
-- 修改标记：ZY-ERP-20261217-自主订单，整合成品 SKU 及规格模型。
-- 最近测试时间：2026-12-19
-- 测试人员：Codex（整合）
-- 测试状态：隔离 PostgreSQL 空库初始化及存量升级重跑通过。
-- 测试范围与记录位置：隔离 PostgreSQL 空库初始化及存量迁移，见本次整合测试记录。
BEGIN;

ALTER TABLE rd_style_set_spec ADD COLUMN IF NOT EXISTS is_disabled boolean NOT NULL DEFAULT false;
COMMENT ON COLUMN rd_style_set_spec.is_disabled IS '是否停用此套装规格，停用后禁止作为新业务的候选';
COMMENT ON COLUMN rd_style_sku.status IS '旧版 SKU 状态留存，当前业务可用状态由有效规格决定';

-- 保留完整的配套视图用于历史和配套一致性检查，仅在候选视图应用启停条件。
CREATE OR REPLACE VIEW rd_style_sku_candidate AS
SELECT s.style_id, 'single:'||c.color_id||':'||z.id AS spec_key,
       c.color_name::text AS color_name,z.name::text AS size_name,'[]'::jsonb AS set_items,
       c.sort_order AS color_sort,z.sort_order AS size_sort
FROM rd_style s
JOIN rd_style_color sc ON sc.style_id=s.style_id JOIN base_color c ON c.color_id=sc.color_id
JOIN rd_style_size sz ON sz.style_id=s.style_id JOIN sys_size z ON z.id=sz.size_id
WHERE s.status='0' AND s.production_mode='single' AND c.status='0' AND z.status='0'
  AND NOT EXISTS (SELECT 1 FROM rd_style_spec_exclusion x WHERE x.style_id=s.style_id AND x.color_id=c.color_id AND x.size_id=z.id)
UNION ALL
SELECT s.style_id,'set:'||p.id,p.color_name,p.size_name,p.items,sp.sort_order,0
FROM rd_style_sku_set_pairing p JOIN rd_style s ON s.style_id=p.style_id
JOIN rd_style_set_spec sp ON sp.id=p.id
WHERE s.status='0' AND s.production_mode IN ('combined','separate') AND p.valid AND NOT sp.is_disabled;

COMMIT;
