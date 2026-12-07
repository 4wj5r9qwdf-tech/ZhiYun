-- 国家地区软删除保留稳定编码；删除权限由管理员分配。
BEGIN;
ALTER TABLE sys_country_region ADD COLUMN IF NOT EXISTS del_flag char(1) NOT NULL DEFAULT '0';
COMMENT ON COLUMN sys_country_region.del_flag IS '删除标记：0正常、1删除；删除前检查业务引用';
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1765100000000000101,menu_id,'删除国家地区及行政区',123,'#','','N','Y','F','0','0','system:country:remove','#',now()
FROM sys_menu WHERE perms='system:country:list' AND menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='system:country:remove')
ON CONFLICT(menu_id) DO NOTHING;
COMMIT;
