-- 文件用途：修正部件裁剪基础功能菜单节点错误挂在根目录的问题。
-- 文件版本：1.0.0
-- 功能目的：让部件资料、裁剪类型、裁片资料和款式部件裁剪构成显示在“研发”权限目录下。
-- 设计思路：更新现有 sys_menu 节点的 parent_id；不删除节点、不重建节点，也不触碰 sys_role_menu 权限分配关系。
-- 实现方法：校验唯一研发目录和四个目标权限节点存在后，将四个页面节点的 parent_id 改为研发目录 menu_id，并复核结果。
-- 关键约束：必须在原环境按版本化迁移执行；保留所有 menu_id、perms、角色授权和按钮子节点；不得在生产库未经发布流程直接执行。
-- 依赖与引用：sql/主建表.sql；sql/款式部件裁剪配置合并_20261125.sql；Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md
-- 初始开发人员：JY
-- 初始开发时间：2026-11-26
-- 当前责任人：JY
-- 最近修改人员：JY（Codex 协助）
-- AI辅助工具：Codex（智能体）
-- 最近修改时间：2026-11-26
-- 修改标记：ZY-ERP-20261126-研发菜单层级修复；功能权限树归入研发目录
-- 最近测试时间：2026-11-26
-- 测试人员：JY（Codex 辅助执行）
-- 测试状态：本地开发库迁移成功；四个功能节点 parent_id 均核对为研发目录 menu_id；没有触碰 sys_role_menu 角色授权关联。
-- 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节

BEGIN;

DO $$
DECLARE
    rd_menu_id bigint;
    rd_menu_count integer;
    target_menu_count integer;
BEGIN
    -- 研发目录必须唯一；不明确目标时中止事务，避免把权限节点挂到错误模块。
    SELECT count(*), min(menu_id)
      INTO rd_menu_count, rd_menu_id
      FROM sys_menu
     WHERE parent_id = 0
       AND path IN ('rd', '/rd');
    IF rd_menu_count <> 1 THEN
        RAISE EXCEPTION '预期恰有一个根级研发目录，实际为 % 个；已停止菜单修复', rd_menu_count;
    END IF;

    -- 四个页面节点必须存在且唯一；功能权限树以这些稳定权限标识定位，不依赖显示名称。
    SELECT count(*)
      INTO target_menu_count
      FROM sys_menu
     WHERE perms IN (
        'rd:component:list',
        'rd:cut-type:list',
        'rd:pattern-piece:list',
        'rd:style-cut-composition:list'
     );
    IF target_menu_count <> 4 THEN
        RAISE EXCEPTION '预期恰有四个部件裁剪页面权限节点，实际为 % 个；已停止菜单修复', target_menu_count;
    END IF;

    -- 只调整菜单树层级及已确认的显示顺序。menu_id 保持不变，因此角色分配和按钮子权限继续有效。
    UPDATE sys_menu
       SET parent_id = rd_menu_id,
           order_num = CASE perms
               WHEN 'rd:component:list' THEN 30
               WHEN 'rd:cut-type:list' THEN 31
               WHEN 'rd:pattern-piece:list' THEN 32
               WHEN 'rd:style-cut-composition:list' THEN 33
               ELSE order_num
           END
     WHERE perms IN (
        'rd:component:list',
        'rd:cut-type:list',
        'rd:pattern-piece:list',
        'rd:style-cut-composition:list'
     );

    -- 更新后再次校验父子关系；任一节点未归属研发目录都会回滚整个修复。
    IF EXISTS (
        SELECT 1
          FROM sys_menu
         WHERE perms IN (
            'rd:component:list',
            'rd:cut-type:list',
            'rd:pattern-piece:list',
            'rd:style-cut-composition:list'
         )
           AND parent_id <> rd_menu_id
    ) THEN
        RAISE EXCEPTION '部件裁剪功能菜单未全部挂入研发目录；已回滚修复';
    END IF;
END $$;

COMMIT;
