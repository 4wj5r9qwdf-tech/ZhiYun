-- 为已有和新建构成配置提供稳定单号及草稿状态；序列不会因删除或事务回滚重用。
BEGIN;
CREATE SEQUENCE IF NOT EXISTS rd_style_cut_document_seq;
ALTER TABLE rd_style_cut_structure ADD COLUMN IF NOT EXISTS document_code varchar(40);
ALTER TABLE rd_style_cut_structure ADD COLUMN IF NOT EXISTS document_status varchar(20) NOT NULL DEFAULT 'draft';
UPDATE rd_style_cut_structure SET document_code='CC' || to_char(CURRENT_DATE,'YYYYMMDD') || '-' || lpad(nextval('rd_style_cut_document_seq')::text,8,'0') WHERE document_code IS NULL;
ALTER TABLE rd_style_cut_structure ALTER COLUMN document_code SET DEFAULT ('CC' || to_char(CURRENT_DATE,'YYYYMMDD') || '-' || lpad(nextval('rd_style_cut_document_seq')::text,8,'0'));
ALTER TABLE rd_style_cut_structure ALTER COLUMN document_code SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_rd_style_cut_document_code ON rd_style_cut_structure(document_code);
COMMENT ON SEQUENCE rd_style_cut_document_seq IS '款式部件裁剪构成单号序列，删除或回滚后不复用';
COMMENT ON COLUMN rd_style_cut_structure.document_code IS '款式部件裁剪构成单号，首次保存生成且保持不变';
COMMENT ON COLUMN rd_style_cut_structure.document_status IS '构成单状态，当前仅实现 draft 草稿，审核功能待实现';
COMMENT ON INDEX uq_rd_style_cut_document_code IS '构成单号唯一索引';
DO $$ DECLARE app_role text; BEGIN SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass; EXECUTE format('GRANT USAGE,SELECT ON SEQUENCE rd_style_cut_document_seq TO %I',app_role); END $$;
COMMIT;
