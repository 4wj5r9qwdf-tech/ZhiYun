-- 部件支持可配置前缀与自动编码，不重编已有记录。
BEGIN;
ALTER TABLE rd_component_catalog DROP CONSTRAINT IF EXISTS ck_rd_component_catalog_code_numeric;
ALTER TABLE rd_component_catalog DROP CONSTRAINT IF EXISTS ck_rd_component_catalog_code_format;
ALTER TABLE rd_component_catalog ADD CONSTRAINT ck_rd_component_catalog_code_format CHECK (component_code ~ '^[A-Za-z0-9_.-]{1,20}$') NOT VALID;
INSERT INTO sys_config(config_id,config_name,config_key,config_value,config_type,create_time,remark)
SELECT COALESCE((SELECT MAX(config_id) FROM sys_config),0)+1,'部件自动编码规则','rd.component.codeRule','{"enabled":true,"prefix":"","digits":4,"start":1}','Y',now(),'部件自动编码开关、前缀、数字位数与起始号'
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key='rd.component.codeRule');
COMMIT;
