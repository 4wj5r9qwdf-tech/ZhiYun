-- 文件用途：调整工段资料和工序资料在角色授权树中的归属。
-- 文件版本：1.0.0
-- 功能目的：在研发模块维护工段、工序，以及款式工艺引用的相关基础资料。
-- 设计思路：仅移动两项页面节点，保留菜单 ID、权限编码、按钮节点和既有角色授权。
-- 实现方法：验证研发目录及目标节点，在同一事务内设置父节点与显示顺序。
-- 依赖与引用：sql/生产工段与工序资料_20261212.sql；Docs/功能任务/ZY-ERP-20261207-生产计划.md
-- AI 辅助工具：Codex
-- 最近修改时间：2026-12-12
-- 修改标记：ZY-ERP-20261212-工段与工序资料归入研发
-- 最近测试时间、测试人员及结果：见关联任务单的开发验证。

BEGIN;

DO $$
DECLARE
    rd_menu_id bigint;
    rd_menu_count integer;
    catalog_menu_count integer;
BEGIN
    -- 按根目录路径定位研发，防止菜单改名或同名子目录导致错误归属。
    SELECT min(menu_id), count(*)
      INTO rd_menu_id, rd_menu_count
      FROM sys_menu
     WHERE parent_id = 0 AND path IN ('rd', '/rd');
    IF rd_menu_count <> 1 THEN
        RAISE EXCEPTION '预期存在一个研发目录，实际为 % 个', rd_menu_count;
    END IF;

    -- 核对两个既有的页面节点，避免迁移在档案尚未初始化的环境中部分生效。
    SELECT count(*)
      INTO catalog_menu_count
      FROM sys_menu
     WHERE (menu_id, perms) IN (
         (1765100000000001100, 'production:stage:list'),
         (1765100000000001110, 'production:operation:list')
     );
    IF catalog_menu_count <> 2 THEN
        RAISE EXCEPTION '预期存在工段和工序两个页面节点，实际为 % 个', catalog_menu_count;
    END IF;

    -- 两个页面排在研发现有部件及裁剪资料之后。按钮和角色均按菜单 ID 关联。
    UPDATE sys_menu
       SET parent_id = rd_menu_id,
           order_num = CASE menu_id WHEN 1765100000000001100 THEN 34 ELSE 35 END
     WHERE menu_id IN (1765100000000001100, 1765100000000001110);
END $$;

COMMIT;
