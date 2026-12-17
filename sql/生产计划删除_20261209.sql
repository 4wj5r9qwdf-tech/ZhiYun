-- 文件版本：1.0.0
-- 文件用途：为生产计划单新增删除标记和单独的操作权限。
-- 功能目的：允许从业务列表删除草稿和已取消计划，保留原计划及审计记录。
-- 设计思路：删除标记独立于单据状态，未删除的记录无需回填。
-- 实现方法：按已有主键幂等添加字段和生产计划的功能权限节点。
-- 关键约束：保留原单号、确认、取消及快照。普通角色由管理员按需赋予删除权限。
-- 依赖与引用：生产计划_20261207.sql；../Docs/功能任务/ZY-ERP-20261207-生产计划.md
-- 初始开发人员：待确认
-- 初始开发时间：2026-12-09
-- 当前责任人：待确认
-- 最近修改人员：JY（Codex 辅助）
-- 最近修改时间：2026-12-17
-- 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
-- 最近测试时间：2026-12-17
-- 测试人员：待确认（Codex 辅助）
-- 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
-- 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
-- 既有文件头记录（仅供追溯）
-- 文件用途：为生产计划单新增删除标记和单独的操作权限。
-- 文件版本：1.0.0
-- 功能目的：允许从业务列表删除草稿和已取消计划，保留原计划及审计记录。
-- 设计思路：删除标记独立于单据状态，未删除的记录无需回填。
-- 实现方法：按已有主键幂等添加字段和生产计划的功能权限节点。
-- 关键约束：保留原单号、确认、取消及快照。普通角色由管理员按需赋予删除权限。
-- 依赖与引用：生产计划_20261207.sql；../Docs/功能任务/ZY-ERP-20261207-生产计划.md
-- 初始开发人员、当前责任人、最近修改人员：待确认
-- 初始开发时间、最近修改时间：2026-12-09
-- AI辅助工具：Codex
-- 修改标记：ZY-ERP-20261207-生产计划列表删除
-- 最近测试时间、测试人员及结果：见任务文档。
BEGIN;

ALTER TABLE biz_production_plan ADD COLUMN IF NOT EXISTS deleted_at timestamptz;
ALTER TABLE biz_production_plan ADD COLUMN IF NOT EXISTS deleted_by bigint;
COMMENT ON COLUMN biz_production_plan.deleted_at IS '逻辑删除时间；为空时计划仍可在业务入口读取';
COMMENT ON COLUMN biz_production_plan.deleted_by IS '执行逻辑删除的人员账号';

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
VALUES (1765100000000001006,1765100000000001001,'删除生产计划',5,'#','','N','Y','F','0','0','production:plan:delete','#',now())
ON CONFLICT (menu_id) DO NOTHING;

COMMIT;
