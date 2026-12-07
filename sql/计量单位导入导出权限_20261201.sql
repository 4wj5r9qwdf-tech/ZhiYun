-- 计量单位导入、导出独立授权；不修改已有角色权限。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,m.menu_id,v.name,v.n,'#','','N','Y','F','0','0',v.perm,'#',now()
FROM sys_menu m CROSS JOIN (VALUES
 (1764600000000000301,'计量单位导入',4,'system:unit:import'),
 (1764600000000000302,'计量单位导出',5,'system:unit:export')
) v(id,name,n,perm)
WHERE m.perms='system:unit:list' AND m.menu_type='C'
  AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;
