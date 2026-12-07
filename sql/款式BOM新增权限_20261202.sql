-- 款式 BOM 新增与编辑分开授权；新权限由管理员分配。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764800000000000101,menu_id,'新增 BOM',2,'#','','N','Y','F','0','0','rd:bom:add','#',now()
FROM sys_menu WHERE perms='rd:bom:list' AND menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:bom:add')
ON CONFLICT(menu_id) DO NOTHING;
