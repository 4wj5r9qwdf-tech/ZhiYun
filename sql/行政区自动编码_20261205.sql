-- 行政区自动编码按全目录、完整前缀递增；记录手动、修改及删除前的编码，避免回收。
BEGIN;
LOCK TABLE sys_administrative_region IN SHARE ROW EXCLUSIVE MODE;
INSERT INTO sys_config(config_id,config_name,config_key,config_value,config_type,create_time,remark)
SELECT COALESCE((SELECT MAX(config_id) FROM sys_config),0)+1,'行政区自动编码规则','system.administrativeRegion.codeRule','{"enabled":true,"prefix":"","digits":2,"start":1}','Y',now(),'行政区自动编码开关、前缀、每级序号位数和起始号'
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key='system.administrativeRegion.codeRule');
INSERT INTO base_code_history(scope_key,code)
SELECT 'administrative-region',region_code FROM sys_administrative_region WHERE region_code IS NOT NULL AND region_code<>'' ON CONFLICT DO NOTHING;
DROP TRIGGER IF EXISTS base_code_history_administrative_region ON sys_administrative_region;
CREATE TRIGGER base_code_history_administrative_region BEFORE INSERT OR UPDATE OR DELETE ON sys_administrative_region
FOR EACH ROW EXECUTE FUNCTION record_base_code_history('administrative-region','region_code');
COMMIT;
