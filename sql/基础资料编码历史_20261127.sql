-- 为基础资料保留已使用编码；客户订单等单据不接入。仅追加历史，不改写已有档案。
BEGIN;
LOCK TABLE base_color, inv_material, sys_size, sys_size_group, inv_warehouse, base_category, inv_warehouse_location, rd_component_catalog, rd_cut_type, rd_pattern_piece_catalog IN SHARE ROW EXCLUSIVE MODE;
CREATE TABLE IF NOT EXISTS base_code_history (
    scope_key varchar(160) NOT NULL,
    code varchar(120) NOT NULL,
    PRIMARY KEY (scope_key, code)
);
COMMENT ON TABLE base_code_history IS '基础资料曾使用的编码，供各前缀自动流水避免回收历史序号';
-- 开发及部署可能以管理员执行迁移，授权给系统配置表所属的应用数据库角色。
DO $$ DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='sys_config'::regclass;
    EXECUTE format('GRANT SELECT, INSERT ON base_code_history TO %I',app_role);
END $$;

-- 保存新旧编码，并与自动分配请求按相同范围加锁；事务回滚时历史也回滚。
CREATE OR REPLACE FUNCTION record_base_code_history() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE before_row jsonb; after_row jsonb; before_scope text; after_scope text; before_code text; after_code text; item text;
BEGIN
    IF TG_OP <> 'INSERT' THEN before_row := to_jsonb(OLD); END IF;
    IF TG_OP <> 'DELETE' THEN after_row := to_jsonb(NEW); END IF;
    IF TG_ARGV[0] = 'category' THEN
        before_scope := 'category:' || (before_row->>'scheme_id') || ':' || coalesce(before_row->>'parent_id','root');
        after_scope := 'category:' || (after_row->>'scheme_id') || ':' || coalesce(after_row->>'parent_id','root');
    ELSIF TG_ARGV[0] = 'location' THEN
        before_scope := 'location:' || (before_row->>'warehouse_id') || ':' || coalesce(before_row->>'parent_location_id','root') || ':' || (before_row->>'location_level');
        after_scope := 'location:' || (after_row->>'warehouse_id') || ':' || coalesce(after_row->>'parent_location_id','root') || ':' || (after_row->>'location_level');
    ELSE
        IF before_row IS NOT NULL THEN before_scope := TG_ARGV[0]; END IF;
        IF after_row IS NOT NULL THEN after_scope := TG_ARGV[0]; END IF;
    END IF;
    before_code := before_row->>TG_ARGV[1]; after_code := after_row->>TG_ARGV[1];
    -- 范围变化时按固定顺序拿锁，防止双向移动相互等待。
    FOR item IN SELECT DISTINCT v FROM unnest(ARRAY[before_scope, after_scope]) v WHERE v IS NOT NULL ORDER BY v LOOP
        PERFORM pg_advisory_xact_lock(hashtextextended('base-code:' || item,0));
    END LOOP;
    IF before_scope IS NOT NULL AND before_code IS NOT NULL AND before_code <> '' THEN
        INSERT INTO base_code_history VALUES(before_scope,before_code) ON CONFLICT DO NOTHING;
    END IF;
    IF after_scope IS NOT NULL AND after_code IS NOT NULL AND after_code <> '' THEN
        INSERT INTO base_code_history VALUES(after_scope,after_code) ON CONFLICT DO NOTHING;
    END IF;
    RETURN coalesce(NEW,OLD);
END $$;

-- 先登记现有资料，包含逻辑删除记录；不存在的历史记录无法恢复。
INSERT INTO base_code_history SELECT 'color', color_code FROM base_color WHERE color_code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'material', material_code FROM inv_material WHERE material_code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'size', code FROM sys_size WHERE code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'size-group', code FROM sys_size_group WHERE code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'warehouse', warehouse_code FROM inv_warehouse WHERE warehouse_code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'category:' || scheme_id || ':' || coalesce(parent_id::text,'root'), category_code FROM base_category WHERE category_code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'location:' || warehouse_id || ':' || coalesce(parent_location_id::text,'root') || ':' || location_level, location_code FROM inv_warehouse_location WHERE location_code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'part', component_code FROM rd_component_catalog WHERE component_code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'cut-type', cut_type_code FROM rd_cut_type WHERE cut_type_code <> '' ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'piece', piece_code FROM rd_pattern_piece_catalog WHERE piece_code <> '' ON CONFLICT DO NOTHING;
-- 旧序列的上限也要保留，涵盖此前已经删除的自动编码。
INSERT INTO base_code_history SELECT 'part', repeat('0',greatest(0,4-length(last_value::text))) || last_value FROM rd_component_catalog_code_seq WHERE is_called ON CONFLICT DO NOTHING;
INSERT INTO base_code_history SELECT 'cut-type', repeat('0',greatest(0,4-length(last_value::text))) || last_value FROM rd_cut_type_code_seq WHERE is_called ON CONFLICT DO NOTHING;

DROP TRIGGER IF EXISTS base_code_history_color ON base_color;
CREATE TRIGGER base_code_history_color BEFORE INSERT OR UPDATE OR DELETE ON base_color FOR EACH ROW EXECUTE FUNCTION record_base_code_history('color','color_code');
DROP TRIGGER IF EXISTS base_code_history_material ON inv_material;
CREATE TRIGGER base_code_history_material BEFORE INSERT OR UPDATE OR DELETE ON inv_material FOR EACH ROW EXECUTE FUNCTION record_base_code_history('material','material_code');
DROP TRIGGER IF EXISTS base_code_history_size ON sys_size;
CREATE TRIGGER base_code_history_size BEFORE INSERT OR UPDATE OR DELETE ON sys_size FOR EACH ROW EXECUTE FUNCTION record_base_code_history('size','code');
DROP TRIGGER IF EXISTS base_code_history_size_group ON sys_size_group;
CREATE TRIGGER base_code_history_size_group BEFORE INSERT OR UPDATE OR DELETE ON sys_size_group FOR EACH ROW EXECUTE FUNCTION record_base_code_history('size-group','code');
DROP TRIGGER IF EXISTS base_code_history_warehouse ON inv_warehouse;
CREATE TRIGGER base_code_history_warehouse BEFORE INSERT OR UPDATE OR DELETE ON inv_warehouse FOR EACH ROW EXECUTE FUNCTION record_base_code_history('warehouse','warehouse_code');
DROP TRIGGER IF EXISTS base_code_history_category ON base_category;
CREATE TRIGGER base_code_history_category BEFORE INSERT OR UPDATE OR DELETE ON base_category FOR EACH ROW EXECUTE FUNCTION record_base_code_history('category','category_code');
DROP TRIGGER IF EXISTS base_code_history_location ON inv_warehouse_location;
CREATE TRIGGER base_code_history_location BEFORE INSERT OR UPDATE OR DELETE ON inv_warehouse_location FOR EACH ROW EXECUTE FUNCTION record_base_code_history('location','location_code');
DROP TRIGGER IF EXISTS base_code_history_part ON rd_component_catalog;
CREATE TRIGGER base_code_history_part BEFORE INSERT OR UPDATE OR DELETE ON rd_component_catalog FOR EACH ROW EXECUTE FUNCTION record_base_code_history('part','component_code');
DROP TRIGGER IF EXISTS base_code_history_cut_type ON rd_cut_type;
CREATE TRIGGER base_code_history_cut_type BEFORE INSERT OR UPDATE OR DELETE ON rd_cut_type FOR EACH ROW EXECUTE FUNCTION record_base_code_history('cut-type','cut_type_code');
DROP TRIGGER IF EXISTS base_code_history_piece ON rd_pattern_piece_catalog;
CREATE TRIGGER base_code_history_piece BEFORE INSERT OR UPDATE OR DELETE ON rd_pattern_piece_catalog FOR EACH ROW EXECUTE FUNCTION record_base_code_history('piece','piece_code');
COMMIT;
