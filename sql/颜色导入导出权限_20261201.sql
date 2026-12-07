-- 颜色导入、导出单独授权；已有角色不自动获得新增权限。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,m.menu_id,v.name,v.n,'#','','N','Y','F','0','0',v.perm,'#',now()
FROM sys_menu m CROSS JOIN (VALUES
 (1764600000000000201,'颜色导入',4,'system:color:import'),
 (1764600000000000202,'颜色导出',5,'system:color:export')
) v(id,name,n,perm)
WHERE m.perms='system:color:list' AND m.menu_type='C'
  AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;
