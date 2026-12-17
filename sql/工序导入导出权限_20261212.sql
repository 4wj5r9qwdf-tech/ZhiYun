-- 文件用途：为研发的工序资料登记导入和导出权限。
-- 功能目的：按角色分别授予工序导入和导出，不自动扩大既有授权。
-- 实现方法：沿用基础资料按钮权限节点，以工序资料页面为父节点，重复执行保留已有节点。
-- 依赖与测试记录：sql/生产工段与工序资料_20261212.sql；Docs/功能任务/ZY-ERP-20261207-生产计划.md。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,m.menu_id,v.name,v.position,'#','','N','Y','F','0','0',v.perm,'#',now()
FROM sys_menu m CROSS JOIN (VALUES
 (1765100000000001114,'工序导入',4,'production:operation:import'),
 (1765100000000001115,'工序导出',5,'production:operation:export')
) v(id,name,position,perm)
WHERE m.perms='production:operation:list' AND m.menu_type='C'
  AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;
