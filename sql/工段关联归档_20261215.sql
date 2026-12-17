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
