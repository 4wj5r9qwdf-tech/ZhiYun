-- 裁片编码规则：保留已有编码和序列，仅放宽裁片字段约束并新增参数。
BEGIN;
ALTER TABLE rd_pattern_piece_catalog DROP CONSTRAINT IF EXISTS ck_rd_pattern_piece_code_numeric;
ALTER TABLE rd_pattern_piece_catalog DROP CONSTRAINT IF EXISTS ck_rd_pattern_piece_code_format;
ALTER TABLE rd_pattern_piece_catalog ADD CONSTRAINT ck_rd_pattern_piece_code_format CHECK (piece_code ~ '^[A-Za-z0-9_.-]{1,20}$') NOT VALID;
INSERT INTO sys_config(config_id,config_name,config_key,config_value,config_type,create_time,remark)
SELECT COALESCE((SELECT MAX(config_id) FROM sys_config),0)+1,'裁片自动编码规则','rd.piece.codeRule','{"enabled":true,"prefix":"","digits":4,"start":1}','Y',now(),'裁片自动编码开关、前缀、数字位数与起始号'
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key='rd.piece.codeRule');
COMMIT;
