-- 客户订单操作权限独立配置；新增权限由管理员授权。
UPDATE sys_menu SET menu_name='订单编辑' WHERE perms='order:customer-order:edit' AND menu_type='F';
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,m.menu_id,v.name,v.n,'#','','N','Y','F','0','0',v.perm,'#',now()
FROM sys_menu m CROSS JOIN (VALUES
 (1764700000000000101,'订单新增',4,'order:customer-order:add'),
 (1764700000000000102,'订单提审',5,'order:customer-order:submit'),
 (1764700000000000103,'订单反审核',6,'order:customer-order:unapprove')
) v(id,name,n,perm)
WHERE m.perms='order:customer-order:list' AND m.menu_type='C'
 AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;
