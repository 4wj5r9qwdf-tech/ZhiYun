-- 文件用途：补齐人员目录导入导出及敏感个人信息的独立权限节点。
-- 文件版本：1.0.0
-- 功能目的：使人员查看、导入、导出及敏感信息查看/编辑能够分别分配给角色。
-- 设计思路：所有权限节点挂在人员信息功能下；迁移只登记权限，不自动授予任何现有角色。
-- 实现方法：校验人员信息父节点和固定菜单 ID 后，以权限码幂等插入四个按钮节点。
-- 关键约束：敏感查看和敏感编辑为两个独立权限；导入还须新增权，导出还须查看权。
-- 依赖与引用：system:person:list 菜单；Docs/地基/权限与组织树.md；Docs/API/人员信息API.md
-- 最近修改时间：2026-12-01；AI辅助工具：Codex。
-- 验证记录：2026-12-01 在本地开发库 zhizhun_erp 执行并复跑；新增三个节点，重复执行 INSERT 0 0；未新增任何角色授权。
BEGIN;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM sys_menu WHERE perms='system:person:list' AND menu_type='C') THEN
        RAISE EXCEPTION '未找到人员信息功能节点，无法登记人员权限';
    END IF;
    IF EXISTS (
        SELECT 1 FROM sys_menu m JOIN (VALUES
            (1769900000000000091::bigint,'system:person:import'),
            (1769900000000000092::bigint,'system:person:export'),
            (1769900000000000093::bigint,'system:person:sensitiveView'),
            (1769900000000000094::bigint,'system:person:sensitiveEdit')
        ) v(id,perm) ON m.menu_id=v.id
        WHERE m.perms IS DISTINCT FROM v.perm
    ) THEN
        RAISE EXCEPTION '人员权限菜单编号已被其他权限占用';
    END IF;
END $$;

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT v.id,parent.menu_id,v.name,v.sort_no,'#','','N','Y','F','0','0',v.perm,'#',now()
FROM sys_menu parent CROSS JOIN (VALUES
    (1769900000000000091::bigint,'人员导入',91,'system:person:import'),
    (1769900000000000092::bigint,'人员导出',92,'system:person:export'),
    (1769900000000000093::bigint,'敏感信息查看',93,'system:person:sensitiveView'),
    (1769900000000000094::bigint,'敏感信息编辑',94,'system:person:sensitiveEdit')
) v(id,name,sort_no,perm)
WHERE parent.perms='system:person:list' AND parent.menu_type='C'
  AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=v.perm)
ON CONFLICT(menu_id) DO NOTHING;
COMMIT;
