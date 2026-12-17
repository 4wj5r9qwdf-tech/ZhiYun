-- 文件版本：1.0.0
-- 文件用途：撤下手工工段关联，保留原有设置供追溯。
-- 功能目的：工序的实际所属工段作为唯一来源，不让已撤下的配置继续阻止工段删除。
-- 设计思路：只归档旧表并解除其外键，原工序关联、默认项、修订号及历史工艺快照均不改写。
-- 实现方法：只归档旧表并解除其外键，原工序关联、默认项、修订号及历史工艺快照均不改写。
-- 关键约束：按发布顺序使用本脚本，检查现存数据与约束后提交事务，避免改变历史数据口径。
-- 依赖与引用：生产业务关联设置_20261215.sql。维护责任 JY，Codex 辅助，2026-12-15。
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
-- 文件用途：撤下手工工段关联，保留原有设置供追溯。
-- 功能目的：工序的实际所属工段作为唯一来源，不让已撤下的配置继续阻止工段删除。
-- 设计与实现：只归档旧表并解除其外键，原工序关联、默认项、修订号及历史工艺快照均不改写。
-- 依赖与引用：生产业务关联设置_20261215.sql。维护责任 JY，Codex 辅助，2026-12-15。
-- 验证记录见生产业务关联设置功能任务。升级时先更新服务，停止使用旧版工段关联接口。
BEGIN;
DO $$
BEGIN
    IF to_regclass('biz_production_stage_link') IS NOT NULL THEN
        ALTER TABLE biz_production_stage_link RENAME TO biz_production_stage_link_archive;
        ALTER TABLE biz_production_stage_link_archive DROP CONSTRAINT IF EXISTS biz_production_stage_link_stage_id_fkey;
        COMMENT ON TABLE biz_production_stage_link_archive IS '原工段关联留档，不参与现行工序业务识别';
    END IF;
END $$;
COMMIT;
