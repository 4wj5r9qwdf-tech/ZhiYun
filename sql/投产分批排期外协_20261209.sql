-- 文件版本：1.0.0
-- 文件用途：允许一张投产计划关联多张排期和外协单。
-- 功能目的：按 PO／交付批次分开排期，按厂家分开外协。
-- 设计思路：移除全类型唯一约束，到料和物料需求继续使用条件唯一索引。
-- 实现方法：移除全类型唯一约束，到料和物料需求继续使用条件唯一索引。
-- 关键约束：保留历史单号和数据，排期范围及外协额度由服务端在投产计划锁下复核。
-- 依赖与引用：生产计划分项单据_20261209.sql
-- 初始开发人员：待追溯
-- 初始开发时间：待追溯
-- 当前责任人：待确认
-- 最近修改人员：JY（Codex 辅助）
-- 最近修改时间：2026-12-17
-- 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
-- 最近测试时间：2026-12-17
-- 测试人员：待确认（Codex 辅助）
-- 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
-- 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
-- 既有文件头记录（仅供追溯）
-- 文件用途：允许一张投产计划关联多张排期和外协单。
-- 文件版本：1.0.0
-- 功能目的：按 PO／交付批次分开排期，按厂家分开外协。
-- 设计与实现：移除全类型唯一约束，到料和物料需求继续使用条件唯一索引。
-- 关键约束：保留历史单号和数据，排期范围及外协额度由服务端在投产计划锁下复核。
-- 依赖与引用：生产计划分项单据_20261209.sql
-- 初始及最近修改时间：2026-12-09；人员待确认；AI 辅助工具 Codex；验证见生产计划任务。
BEGIN;
ALTER TABLE biz_production_work DROP CONSTRAINT IF EXISTS biz_production_work_plan_id_kind_key;
CREATE UNIQUE INDEX IF NOT EXISTS ux_production_work_singleton
    ON biz_production_work(plan_id,kind) WHERE kind IN ('arrival','demand');
CREATE INDEX IF NOT EXISTS ix_production_work_plan_kind
    ON biz_production_work(plan_id,kind,id);
COMMIT;
