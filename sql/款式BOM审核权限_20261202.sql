-- 款式 BOM 审核权限独立授权，历史状态编码保持兼容。
UPDATE sys_menu SET menu_name='编辑 BOM' WHERE perms='rd:bom:edit' AND menu_type='F';
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764800000000000102,menu_id,'审核 BOM',3,'#','','N','Y','F','0','0','rd:bom:review','#',now()
FROM sys_menu WHERE perms='rd:bom:list' AND menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:bom:review')
ON CONFLICT(menu_id) DO NOTHING;
