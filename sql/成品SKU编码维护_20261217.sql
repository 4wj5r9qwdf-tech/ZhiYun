-- 文件版本：1.0.0
-- 文件用途：预留当前及曾用 SKU 编码。
-- 功能目的：按原 SKU 查找历史编号并避免重用。
-- 设计思路：同一编码只归一个 SKU，唯一索引忽略大小写。
-- 实现方法：回填已发码记录，通过触发器登记手工及自动编码。
-- 关键约束：旧编号仅可由原 SKU 恢复，自动流水跳过已占号码。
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

CREATE TABLE IF NOT EXISTS rd_style_sku_code_registry (
    code varchar(20) NOT NULL,
    sku_id bigint NOT NULL REFERENCES rd_style_sku(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_rd_style_sku_registry_code_ci ON rd_style_sku_code_registry (lower(code));
CREATE INDEX IF NOT EXISTS idx_rd_style_sku_registry_id ON rd_style_sku_code_registry (sku_id);

INSERT INTO rd_style_sku_code_registry(code,sku_id)
SELECT s.code,s.id FROM rd_style_sku s
WHERE NOT EXISTS (SELECT 1 FROM rd_style_sku_code_registry r WHERE lower(r.code)=lower(s.code) AND r.sku_id=s.id);

CREATE OR REPLACE FUNCTION rd_style_sku_reserve_code() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO rd_style_sku_code_registry(code,sku_id) VALUES (NEW.code,NEW.id)
    ON CONFLICT (lower(code)) DO NOTHING;
    IF NOT EXISTS (SELECT 1 FROM rd_style_sku_code_registry WHERE lower(code)=lower(NEW.code) AND sku_id=NEW.id) THEN
        RAISE unique_violation USING MESSAGE='成品 SKU 编码已被其他规格使用';
    END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS rd_style_sku_reserve_code ON rd_style_sku;
CREATE TRIGGER rd_style_sku_reserve_code AFTER INSERT OR UPDATE OF code ON rd_style_sku
FOR EACH ROW EXECUTE FUNCTION rd_style_sku_reserve_code();

CREATE OR REPLACE FUNCTION rd_style_sku_next_code() RETURNS text
LANGUAGE plpgsql AS $$
DECLARE
    serial_text text;
    candidate text;
BEGIN
    LOOP
        serial_text := nextval('rd_style_sku_code_seq')::text;
        candidate := lpad(serial_text,greatest(6,length(serial_text)),'0');
        EXIT WHEN NOT EXISTS (SELECT 1 FROM rd_style_sku_code_registry WHERE lower(code)=candidate);
    END LOOP;
    RETURN candidate;
END;
$$;

COMMENT ON TABLE rd_style_sku_code_registry IS '成品 SKU 现用及曾用编码登记，同一编码忽略大小写只能属于同一 SKU';

DO $$
DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass;
    EXECUTE format('GRANT SELECT,INSERT ON rd_style_sku_code_registry TO %I',app_role);
END $$;
COMMIT;
