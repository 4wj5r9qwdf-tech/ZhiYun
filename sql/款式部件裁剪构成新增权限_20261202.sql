-- 裁剪构成首次保存与修改分别授权；新增权限由管理员分配。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764900000000000101,menu_id,'新增款式部件裁剪构成',4,'#','','N','Y','F','0','0','rd:style-cut-composition:add','#',now()
FROM sys_menu WHERE perms='rd:style-cut-composition:list' AND menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:style-cut-composition:add')
ON CONFLICT(menu_id) DO NOTHING;
