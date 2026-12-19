-- 文件版本：1.0.0
-- 文件用途：配置成品 SKU 自动编号和套装流水。
-- 功能目的：支持组合编码和款式内套装编号。
-- 设计思路：统一编码长度并保留已登记编号。
-- 实现方法：在同一事务中重挂触发器，创建套装流水及规则参数。
-- 关键约束：升级默认保留六位流水，已有编码原样登记。
-- 依赖与引用：sql/成品SKU编码维护_20261217.sql；Docs/规范/基础资料编码与外部系统对接规范.md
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

-- PostgreSQL 禁止修改操作触发器所引用字段的类型，重挂触发器与扩容在同一事务中完成。
DROP TRIGGER IF EXISTS rd_style_sku_reserve_code ON rd_style_sku;
ALTER TABLE rd_style_sku ALTER COLUMN code TYPE varchar(160);
ALTER TABLE rd_style_sku_code_registry ALTER COLUMN code TYPE varchar(160);
CREATE TRIGGER rd_style_sku_reserve_code AFTER INSERT OR UPDATE OF code ON rd_style_sku
FOR EACH ROW EXECUTE FUNCTION rd_style_sku_reserve_code();

INSERT INTO sys_config(config_id,config_name,config_key,config_value,config_type,remark)
SELECT 1765905000000016125,'成品 SKU 自动编码','rd.style.sku.codeMode','sequence','Y','sequence 为六位流水，styleSpec 为款式规格编码'
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key='rd.style.sku.codeMode');

CREATE TABLE IF NOT EXISTS rd_style_set_sku_serial (
    style_id bigint PRIMARY KEY REFERENCES rd_style(style_id) ON DELETE CASCADE,
    serial bigint NOT NULL CHECK (serial > 0)
);
COMMENT ON TABLE rd_style_set_sku_serial IS '按套装款式主键记录配套发码流水，改款号不重置序号';

CREATE OR REPLACE FUNCTION rd_style_set_sku_next_code(p_style_id bigint,p_style_code text) RETURNS text
LANGUAGE plpgsql AS $$
DECLARE
    serial_text text;
    candidate text;
BEGIN
    LOOP
        INSERT INTO rd_style_set_sku_serial(style_id,serial) VALUES (p_style_id,1)
        ON CONFLICT (style_id) DO UPDATE SET serial=rd_style_set_sku_serial.serial+1
        RETURNING serial::text INTO serial_text;
        candidate := p_style_code || '-' || lpad(serial_text,greatest(3,length(serial_text)),'0');
        EXIT WHEN NOT EXISTS (SELECT 1 FROM rd_style_sku_code_registry WHERE lower(code)=lower(candidate));
    END LOOP;
    RETURN candidate;
END;
$$;

DO $$
DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass;
    EXECUTE format('GRANT SELECT,INSERT,UPDATE ON rd_style_set_sku_serial TO %I',app_role);
END $$;
COMMIT;
