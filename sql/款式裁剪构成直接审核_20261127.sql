-- 构成审核权限独立配置；既有角色不会自动获得审核权限。
BEGIN;
INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000041,'审核款式部件裁剪构成',menu_id,2,'#','','N','Y','F','0','0','rd:style-cut-composition:review','#',now()
FROM sys_menu WHERE perms='rd:style-cut-composition:list' AND NOT EXISTS(SELECT 1 FROM sys_menu WHERE perms='rd:style-cut-composition:review');
COMMENT ON COLUMN rd_style_cut_structure.document_status IS '构成单状态：draft 草稿、approved 已审核；审批流程尚未接入';
COMMIT;
