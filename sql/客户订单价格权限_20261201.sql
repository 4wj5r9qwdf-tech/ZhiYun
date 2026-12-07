-- 客户订单价格查看及编辑分开授权；仅登记权限，不自动授予现有角色。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,m.menu_id,v.name,v.n,'#','','N','Y','F','0','0',v.perm,'#',now()
FROM sys_menu m CROSS JOIN (VALUES
 (1764600000000000101,'查看客户订单价格金额',10,'order:customer-order:price:view'),
 (1764600000000000102,'编辑客户订单价格',11,'order:customer-order:price:edit')
) v(id,name,n,perm)
WHERE m.perms='order:customer-order:list' AND m.menu_type='C'
  AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;
