-- 物料需求计划补生成、提审、反审核独立授权，新增权限由管理员分配。
UPDATE sys_menu SET menu_name='计划编辑' WHERE perms='order:material-demand-plan:edit' AND menu_type='F';
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,m.menu_id,v.name,v.n,'#','','N','Y','F','0','0',v.perm,'#',now()
FROM sys_menu m CROSS JOIN (VALUES
 (1765000000000000101,'新增计划',4,'order:material-demand-plan:add'),
 (1765000000000000102,'计划提审',5,'order:material-demand-plan:submit'),
 (1765000000000000103,'计划反审核',6,'order:material-demand-plan:unapprove')
) v(id,name,n,perm)
WHERE m.perms='order:material-demand-plan:list' AND m.menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu x WHERE x.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;
