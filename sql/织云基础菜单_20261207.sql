-- 文件用途：补齐织云人员、组织、物业、公司和功能模板菜单。
-- 文件版本：1.0.0
-- 功能目的：让从框架空库初始化的环境拥有挂载业务操作权限所需的父节点。
-- 设计与实现：沿用已有环境的固定菜单 ID，保留框架组织和岗位菜单的既有角色关联。
-- 关键约束：只登记基础菜单和操作权限，不向角色授予新功能权限。
-- 依赖与引用：postgres_ry_vue.sql、sql/主建表.sql、Docs/规范/开发环境与同步流程.md。
-- 初始开发与验证：2026-12-07，Codex（辅助）。

BEGIN;

-- 先登记模块，再登记页面和页面操作。已有菜单 ID 不覆盖，避免改写现有配置。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,menu_type,visible,status,perms,icon,create_time)
VALUES
 (1761600000000000001,0,'人员',1,'','','M','0','0','','#',now()),
 (1761800000000000001,0,'物业',3,'','','M','0','0','','#',now()),
 (1761500000000000001,1761600000000000001,'人员信息',1,'','','C','0','0','system:person:list','#',now()),
 (1761800000000000002,1761800000000000001,'建筑档案',1,'','','C','0','0','system:building:list','#',now()),
 (1761800000000000007,1761400000000000001,'公司档案',10,'','','C','0','0','system:company:list','#',now()),
 (1761900000000000001,1761400000000000001,'功能模板',30,'template','system/template/SystemTemplate','C','0','0','system:template:list','#',now())
ON CONFLICT(menu_id) DO NOTHING;

-- 仅迁移框架的旧部门节点。更新相同 ID 使已有角色授权继续引用原节点。
UPDATE sys_menu
SET parent_id=1761600000000000001, menu_name='组织架构', perms='system:org:list'
WHERE menu_id=1761400000000000103 AND perms='system:dept:list';
UPDATE sys_menu
SET perms=replace(perms,'system:dept:','system:org:')
WHERE parent_id=1761400000000000103
  AND perms IN ('system:dept:query','system:dept:add','system:dept:edit','system:dept:remove');
-- 框架原岗位节点保留权限码和 ID。仅在仍处于原父节点时调整归属。
UPDATE sys_menu
SET parent_id=1761600000000000001
WHERE menu_id=1761400000000000104 AND parent_id=1761400000000000001 AND perms='system:post:list';

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,parent.menu_id,v.name,v.order_num,'#','','F','0','0',v.perm,'#',now()
FROM (VALUES
 (1761500000000000002,'system:person:list','人员查询',1,'system:person:query'),
 (1761500000000000003,'system:person:list','人员新增',2,'system:person:add'),
 (1761500000000000004,'system:person:list','人员修改',3,'system:person:edit'),
 (1761500000000000005,'system:person:list','人员删除',4,'system:person:remove'),
 (1761500000000000006,'system:person:list','人员导出',5,'system:person:export'),
 (1761500000000000007,'system:person:list','重置密码',6,'system:person:resetPwd'),
 (1761800000000000003,'system:building:list','建筑查询',1,'system:building:query'),
 (1761800000000000004,'system:building:list','建筑新增',2,'system:building:add'),
 (1761800000000000005,'system:building:list','建筑修改',3,'system:building:edit'),
 (1761800000000000006,'system:building:list','建筑删除',4,'system:building:remove'),
 (1761800000000000008,'system:company:list','公司查询',1,'system:company:query'),
 (1761800000000000009,'system:company:list','公司新增',2,'system:company:add'),
 (1761800000000000010,'system:company:list','公司修改',3,'system:company:edit'),
 (1761800000000000011,'system:company:list','公司删除',14,'system:company:remove')
) v(id,parent_perm,name,order_num,perm)
JOIN sys_menu parent ON parent.perms=v.parent_perm AND parent.menu_type='C'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;

-- 只补既有授权可到达其新父目录所需的角色关系，保持组织和岗位原操作授权。
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT rm.role_id,m.parent_id
FROM sys_role_menu rm JOIN sys_menu m ON m.menu_id=rm.menu_id
WHERE m.menu_id IN (1761400000000000103,1761400000000000104)
  AND m.parent_id=1761600000000000001
ON CONFLICT DO NOTHING;

COMMIT;
