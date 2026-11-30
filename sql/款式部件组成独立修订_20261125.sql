-- 文件用途：为款式部件组成增加独立并发修订记录。
-- 文件版本：1.0.0
-- 功能目的：使“款式部件组成”和“款式裁剪构成”分别维护各自的修订号。
-- 设计思路：在保留款式到部件关系的前提下，为部件清单建立独立修订头；已有共享修订号复制为初始值。
-- 实现方法：新增带中文注释的款式部件组成修订表，从现有裁剪构成修订头回填初值并授予应用角色访问权限。
-- 关键约束：只执行本增量迁移一次并记录目标环境；不修改或重写已应用的“款式部件裁片基础资料_20261125.sql”。
-- 依赖与引用：sql/主建表.sql；sql/款式部件裁片基础资料_20261125.sql；Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md
-- 初始开发人员：Codex（智能体）
-- 初始开发时间：2026-11-25
-- 当前责任人：JY
-- 最近修改人员：Codex（智能体）
-- AI辅助工具：Codex（智能体）
-- 最近修改时间：2026-11-25
-- 修改标记：ZY-ERP-20261125-款式部件裁片基础资料；部件组成修订与裁剪构成修订分离
-- 最近测试时间：2026-11-25
-- 测试人员：Codex（开发自测）
-- 测试状态：已在本地开发库应用；双修订头存在、新修订表的应用角色 SELECT 权限有效、五个字段注释齐全；无旧修订记录需回填；生产库未执行。
-- 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节
BEGIN;

CREATE TABLE IF NOT EXISTS rd_style_component_composition (
    style_id bigint PRIMARY KEY REFERENCES rd_style(style_id) ON DELETE CASCADE,
    revision bigint NOT NULL DEFAULT 0 CHECK (revision >= 0),
    update_by bigint,
    update_time timestamptz NOT NULL DEFAULT now()
);
COMMENT ON TABLE rd_style_component_composition IS '单款部件组成的独立修订头；只记录款式使用部件关系的并发修订，不含裁剪类型和裁片配置';
COMMENT ON COLUMN rd_style_component_composition.style_id IS '本部件组成所属的独立款式或套装子款ID，关联 rd_style.style_id';
COMMENT ON COLUMN rd_style_component_composition.revision IS '部件组成修订号；只随部件清单新增、移除或排序保存递增';
COMMENT ON COLUMN rd_style_component_composition.update_by IS '最后保存该款式部件组成的登录人员ID';
COMMENT ON COLUMN rd_style_component_composition.update_time IS '最后保存该款式部件组成的时间';

-- 原功能上线前两个关系页使用同一修订号。复制当前值后分离递增，避免已有编辑页面的旧修订号被错误接受。
INSERT INTO rd_style_component_composition(style_id,revision,update_by,update_time)
SELECT style_id,revision,update_by,update_time FROM rd_style_cut_structure
ON CONFLICT(style_id) DO NOTHING;

-- 将现有修订头语义收窄为裁剪配置，部件清单改读上方独立修订表。
COMMENT ON TABLE rd_style_cut_structure IS '单款裁剪构成的独立修订头；套装按每个独立子款分别维护，与部件组成使用独立修订号';
COMMENT ON COLUMN rd_style_cut_structure.revision IS '裁剪构成修订号；只随裁剪类型、分包组、裁片关系保存递增';

DO $$
DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass;
    EXECUTE format('GRANT SELECT,INSERT,UPDATE,DELETE ON rd_style_component_composition TO %I',app_role);
END $$;

COMMIT;
