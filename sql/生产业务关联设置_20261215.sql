-- 文件版本：1.0.0
-- 文件用途：保存企业工序档案与系统业务的对应关系。
-- 功能目的：允许自定义编码和名称，避免按名称匹配松布等生产动作。
-- 设计思路：整体修订号串行化同一套设置，外键保护引用，一项业务允许多种工序。
-- 实现方法：先运行生产工段与工序资料_20261212.sql，再执行本脚本。重复运行不重置现有设置。
-- 关键约束：按发布顺序使用本脚本，检查现存数据与约束后提交事务，避免改变历史数据口径。
-- 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/ProductionBusinessLinks.java；维护责任 JY，Codex 辅助，2026-12-15。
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
-- 文件用途：保存企业工序档案与系统业务的对应关系。
-- 功能目的：允许自定义编码和名称，避免按名称匹配松布等生产动作。
-- 设计思路：整体修订号串行化同一套设置，外键保护引用，一项业务允许多种工序。
-- 实现方法：先运行生产工段与工序资料_20261212.sql，再执行本脚本。重复运行不重置现有设置。
-- 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/ProductionBusinessLinks.java；维护责任 JY，Codex 辅助，2026-12-15。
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

COMMENT ON TABLE biz_production_link_revision IS '整套生产业务动作配置的唯一修订头，保护两处配置入口的并发写入';
COMMENT ON COLUMN biz_production_link_revision.singleton IS 'true=全局唯一修订行，false=非法且不允许存储';
COMMENT ON COLUMN biz_production_link_revision.revision IS '工序与动作整套配置的修订号，写入时校验并推进';
COMMENT ON COLUMN biz_production_link_revision.updated_by IS '最后修改该记录的人员，对应 sys_user.user_id';
COMMENT ON COLUMN biz_production_link_revision.updated_at IS '该记录最近修改的时间';
COMMENT ON COLUMN biz_production_operation_link.operation_id IS '配置业务动作的工序，关联 biz_production_operation.id';
COMMENT ON COLUMN biz_production_operation_link.action_key IS '系统业务动作键：relax 松布、spread 拉布、cut 实裁、inspect_pieces 裁片检验、label_pieces 裁片打码、bundle 分包、hang 上吊挂、offload 吊挂下线、count_label 点数打码、inspect_garment 成衣检验、pack 包装，由服务端校验';
COMMENT ON COLUMN biz_production_operation_link.is_default IS 'true=该动作的默认工序，false=该动作的非默认关联';

COMMIT;
