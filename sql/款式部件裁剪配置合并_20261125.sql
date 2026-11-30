-- 文件用途：将已部署的分离款式部件/裁剪配置并为一个款式部件裁剪构成。
-- 文件版本：1.0.0
-- 功能目的：保留款式部件关系数据，将两个修订号收敛到唯一配置修订号，并移除过时的独立部件组成菜单。
-- 设计思路：款式关系仍按部件、裁剪类型、组合组和裁片规范化存表；仅统一用户配置入口、权限和并发版本。
-- 实现方法：先合并修订号并递增以拒绝旧页面提交，再删除旧修订头和菜单，最后更新统一菜单名称与应用表权限。
-- 关键约束：只在开发库验证；不删除 rd_style_cut_part 及其下级业务关系；不自动给角色授予新权限；生产库须按发布流程单独迁移。
-- 依赖与引用：sql/主建表.sql；sql/款式部件裁片基础资料_20261125.sql；sql/款式部件组成独立修订_20261125.sql；Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md
-- 初始开发人员：Codex（智能体）
-- 初始开发时间：2026-11-25
-- 当前责任人：JY
-- 最近修改人员：Codex（智能体）
-- AI辅助工具：Codex（智能体）
-- 最近修改时间：2026-11-25
-- 修改标记：ZY-ERP-20261125-款式部件裁片基础资料；合并款式部件和裁剪配置菜单及修订号
-- 最近测试时间：2026-11-25
-- 测试人员：Codex（开发自测）
-- 测试状态：本地开发库迁移成功；8张目标表、68个字段中文注释、4个功能入口、应用角色表权限及单一修订头核对通过；生产库未执行。
-- 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节
BEGIN;

DO $$
BEGIN
    IF to_regclass('public.rd_style_component_composition') IS NOT NULL THEN
        -- 将两个独立版本合并为较大版本加一，使任何旧页面持有的修订号都失效。
        INSERT INTO rd_style_cut_structure(style_id,revision,update_by,update_time)
        SELECT style_id,revision+1,update_by,now()
        FROM rd_style_component_composition
        ON CONFLICT(style_id) DO UPDATE
            SET revision=GREATEST(rd_style_cut_structure.revision,EXCLUDED.revision)+1,
                update_by=EXCLUDED.update_by,
                update_time=now();

        DROP TABLE rd_style_component_composition;
    END IF;
END $$;

COMMENT ON TABLE rd_style_cut_structure IS '单款部件裁剪构成的统一修订头；套装按每个独立子款分别维护，部件及全部裁剪关系共享此修订号';
COMMENT ON COLUMN rd_style_cut_structure.style_id IS '本部件裁剪构成所属的独立款式或套装子款ID，关联 rd_style.style_id';
COMMENT ON COLUMN rd_style_cut_structure.revision IS '部件裁剪构成修订号；每次成功保存部件、裁剪类型、分包组或裁片关系时递增';
COMMENT ON COLUMN rd_style_cut_structure.update_by IS '最后保存该款式部件裁剪构成的登录人员ID';
COMMENT ON COLUMN rd_style_cut_structure.update_time IS '最后保存该款式部件裁剪构成的时间';

-- 旧入口不再使用；删除其角色关联和子权限，再删除旧列表权限。
DELETE FROM sys_role_menu
WHERE menu_id IN (SELECT menu_id FROM sys_menu WHERE perms IN ('rd:style-component:edit','rd:style-component:list'));
DELETE FROM sys_menu WHERE perms='rd:style-component:edit';
DELETE FROM sys_menu WHERE perms='rd:style-component:list';

UPDATE sys_menu
SET menu_name='款式部件裁剪构成',order_num=33,component='rd/StyleCutStructureManage',path='style-cut-compositions'
WHERE perms='rd:style-cut-composition:list';
UPDATE sys_menu SET menu_name='编辑款式部件裁剪构成'
WHERE perms='rd:style-cut-composition:edit';

DO $$
DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass;
    EXECUTE format('GRANT SELECT,INSERT,UPDATE,DELETE ON rd_component_catalog,rd_cut_type,rd_pattern_piece_catalog,rd_style_cut_structure,rd_style_cut_part,rd_style_cut_part_type,rd_style_cut_bundle,rd_style_cut_piece TO %I',app_role);
END $$;

COMMIT;
