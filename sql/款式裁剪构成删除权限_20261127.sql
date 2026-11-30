-- 构成单删除使用独立按钮权限；不自动向已有角色授予删除权限。
BEGIN;
INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000042,'删除款式部件裁剪构成',menu_id,3,'#','','N','Y','F','0','0','rd:style-cut-composition:remove','#',now()
FROM sys_menu WHERE perms='rd:style-cut-composition:list' AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:style-cut-composition:remove');
COMMIT;
