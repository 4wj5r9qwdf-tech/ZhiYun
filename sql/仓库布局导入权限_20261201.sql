-- 仓库布局导入独立授权；不自动修改任何角色。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764600000000000601,m.menu_id,'仓库布局导入',20,'#','','N','Y','F','0','0','inventory:location:import','#',now()
FROM sys_menu m WHERE m.perms='inventory:location:list' AND m.menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms='inventory:location:import')
ON CONFLICT(menu_id) DO NOTHING;
