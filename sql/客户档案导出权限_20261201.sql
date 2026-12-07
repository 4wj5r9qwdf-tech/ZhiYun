-- 客户档案导出独立授权，不自动授予现有角色。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764600000000000701,m.menu_id,'客户档案导出',20,'#','','N','Y','F','0','0','system:customer:export','#',now()
FROM sys_menu m WHERE m.perms='system:customer:list' AND m.menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms='system:customer:export')
ON CONFLICT(menu_id) DO NOTHING;
