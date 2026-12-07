-- 文件用途：从角色权限树清理已被人员敏感信息读写权限替代的旧通用权限。
-- 文件版本：1.0.0
-- 功能目的：人员档案只保留敏感信息查看、敏感信息编辑两个独立权限点。
-- 设计思路：按旧权限码和已知菜单 ID 精确定位；先移除该旧节点的角色关联，再移除权限节点。
-- 实现方法：校验旧节点唯一性、编号和无子节点后，幂等删除旧节点及 sys_role_menu 关联。
-- 关键约束：不修改两个新权限或其他权限；若旧节点编号异常、重复或存在子节点则中止。
-- 依赖与引用：sys_menu、sys_role_menu；Docs/地基/权限与组织树.md；Docs/API/人员信息API.md
-- 最近修改时间：2026-12-02；AI辅助工具：Codex。
-- 验证记录：2026-12-02 本地开发库 zhizhun_erp 首次删除 1 个旧节点和 1 条旧角色关联；复跑删除 0 条，旧权限查询为 0 行，新查看/编辑权限及“管理员”授权仍存在。

BEGIN;
DO $$
DECLARE
    legacy_count integer;
BEGIN
    SELECT count(*) INTO legacy_count
    FROM sys_menu
    WHERE perms='system:user:sensitive';

    IF legacy_count > 1 THEN
        RAISE EXCEPTION '发现多个 system:user:sensitive 节点，拒绝自动清理';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM sys_menu
        WHERE perms='system:user:sensitive'
          AND menu_id <> 1762300000000000001
    ) THEN
        RAISE EXCEPTION 'system:user:sensitive 节点编号与已知旧节点不符，拒绝自动清理';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM sys_menu legacy
        JOIN sys_menu child ON child.parent_id=legacy.menu_id
        WHERE legacy.perms='system:user:sensitive'
    ) THEN
        RAISE EXCEPTION '旧敏感人事数据权限节点存在子节点，拒绝自动清理';
    END IF;
END $$;

DELETE FROM sys_role_menu role_menu
USING sys_menu legacy
WHERE role_menu.menu_id=legacy.menu_id
  AND legacy.perms='system:user:sensitive'
  AND legacy.menu_id=1762300000000000001;

DELETE FROM sys_menu
WHERE perms='system:user:sensitive'
  AND menu_id=1762300000000000001;

COMMIT;
