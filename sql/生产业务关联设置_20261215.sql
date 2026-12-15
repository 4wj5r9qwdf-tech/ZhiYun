-- 文件用途：保存企业工序档案与系统业务的对应关系。
-- 功能目的：允许自定义编码和名称，避免按名称匹配松布等生产动作。
-- 设计思路：整体修订号串行化同一套设置，外键保护引用，一项业务允许多种工序。
-- 实现方法：先运行生产工段与工序资料_20261212.sql，再执行本脚本。重复运行不重置现有设置。
-- 依赖与引用：ProductionBusinessLinks.java；维护责任 JY，Codex 辅助，2026-12-15。
-- 验证记录：Docs/功能任务/ZY-ERP-20261215-生产业务关联设置.md
BEGIN;
CREATE TABLE IF NOT EXISTS biz_production_link_revision (
    singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),
    revision integer NOT NULL DEFAULT 1,
    updated_by bigint,
    updated_at timestamptz NOT NULL DEFAULT now()
);
-- 只初始化修订号。各企业工段和工序的含义由有权限的人员明确指定。
INSERT INTO biz_production_link_revision(singleton) VALUES(true) ON CONFLICT DO NOTHING;

CREATE TABLE IF NOT EXISTS biz_production_operation_link (
    operation_id bigint PRIMARY KEY REFERENCES biz_production_operation(id),
    action_key varchar(32) NOT NULL,
    is_default boolean NOT NULL
);
-- 一个动作最多一个默认工序，至少一个的校验由事务内的整套保存完成。
CREATE UNIQUE INDEX IF NOT EXISTS ux_production_default_operation
    ON biz_production_operation_link(action_key) WHERE is_default;
COMMENT ON TABLE biz_production_operation_link IS '企业工序对应的系统业务动作，仅用于识别，不决定是否必做或计薪';
-- 与工艺方案相同，迁移账号建表后仅给应用表所有者授予运行所需的表权限，不改变员工角色。
DO $$ DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='sys_tag'::regclass;
    EXECUTE format('GRANT SELECT, UPDATE ON biz_production_link_revision TO %I',app_role);
    EXECUTE format('GRANT SELECT, INSERT, DELETE ON biz_production_operation_link TO %I',app_role);
END $$;
COMMIT;
