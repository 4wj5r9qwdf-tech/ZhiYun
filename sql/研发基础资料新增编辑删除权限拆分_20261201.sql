-- 文件用途：将研发模块部件、裁剪类型和裁片目录的维护权限拆分为新增、编辑、删除。
-- 功能目的：允许角色单独控制三类基础资料的新增、编辑/启停和物理删除。
-- 设计思路：保留各目录 list 菜单节点作为父节点，在其下登记 add/remove，并将既有 edit 节点排序到中间。
-- 关键约束：只写 sys_menu 权限节点，不插入、删除或修改 sys_role_menu，不自动授予任何角色。
-- 执行要求：在代码部署前对目标数据库执行；迁移后由管理员按职责给角色分别分配新增、编辑和删除权限。
-- 回退方式：先确认没有角色引用新增权限节点，再按权限码删除 add/remove 节点并恢复 edit 节点顺序。
-- 相关代码：StyleCutStructureController.java、StyleCutCatalogManage.vue、StyleCut*McpTools.java

BEGIN;

-- 保持权限树显示顺序为新增、编辑、删除；未给已有角色增加或撤销授权。
UPDATE sys_menu SET menu_name='编辑部件资料',order_num=2 WHERE perms='rd:component:edit';
UPDATE sys_menu SET menu_name='编辑裁剪类型',order_num=2 WHERE perms='rd:cut-type:edit';
UPDATE sys_menu SET menu_name='编辑裁片资料',order_num=2 WHERE perms='rd:pattern-piece:edit';

-- 新增、删除节点挂在对应目录的 list 菜单下，沿用现有页面/路由可见性。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000043,menu_id,'新增部件资料',1,'#','','N','Y','F','0','0','rd:component:add','#',now()
FROM sys_menu WHERE perms='rd:component:list' AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:component:add');

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000044,menu_id,'删除部件资料',3,'#','','N','Y','F','0','0','rd:component:remove','#',now()
FROM sys_menu WHERE perms='rd:component:list' AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:component:remove');

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000045,menu_id,'新增裁剪类型',1,'#','','N','Y','F','0','0','rd:cut-type:add','#',now()
FROM sys_menu WHERE perms='rd:cut-type:list' AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:cut-type:add');

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000046,menu_id,'删除裁剪类型',3,'#','','N','Y','F','0','0','rd:cut-type:remove','#',now()
FROM sys_menu WHERE perms='rd:cut-type:list' AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:cut-type:remove');

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000047,menu_id,'新增裁片资料',1,'#','','N','Y','F','0','0','rd:pattern-piece:add','#',now()
FROM sys_menu WHERE perms='rd:pattern-piece:list' AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:pattern-piece:add');

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1764200000000000048,menu_id,'删除裁片资料',3,'#','','N','Y','F','0','0','rd:pattern-piece:remove','#',now()
FROM sys_menu WHERE perms='rd:pattern-piece:list' AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='rd:pattern-piece:remove');

COMMIT;
