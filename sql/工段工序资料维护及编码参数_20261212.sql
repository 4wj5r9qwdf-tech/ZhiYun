-- 文件版本：1.0.0
-- 文件用途：补齐工段和工序资料的删除权限、编码参数及历史流水。
-- 功能目的：独立配置两类资料的编码，保留已发号记录并按角色授权删除。
-- 设计思路：复用基础资料编码历史触发器，登记业务参数和按钮节点。
-- 实现方法：复用基础资料编码历史触发器，登记业务参数和按钮节点。
-- 关键约束：按发布顺序使用本脚本，检查现存数据与约束后提交事务，避免改变历史数据口径。
-- 依赖与引用：sql/基础资料编码历史_20261127.sql；sql/生产工段与工序资料_20261212.sql。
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
-- 文件用途：补齐工段和工序资料的删除权限、编码参数及历史流水。
-- 功能目的：独立配置两类资料的编码，保留已发号记录并按角色授权删除。
-- 设计及实现：复用基础资料编码历史触发器，登记业务参数和按钮节点。
-- 依赖：sql/基础资料编码历史_20261127.sql；sql/生产工段与工序资料_20261212.sql。
-- 修改及测试记录：见 Docs/功能任务/ZY-ERP-20261207-生产计划.md。
BEGIN;

-- 旧版本直接使用资料主键作为流水。以现存档案和旧序列高水位初始化，同一编码保留前导零。
INSERT INTO base_code_history(scope_key,code)
SELECT 'production-stage',code FROM biz_production_stage
UNION ALL SELECT 'production-operation',code FROM biz_production_operation
UNION ALL SELECT 'production-stage',lpad(last_value::text,greatest(4,length(last_value::text)),'0')
FROM biz_production_stage_id_seq WHERE is_called
    AND NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key='production.stage.codeRule')
UNION ALL SELECT 'production-operation',lpad(last_value::text,greatest(4,length(last_value::text)),'0')
FROM biz_production_operation_id_seq WHERE is_called
    AND NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key='production.operation.codeRule')
ON CONFLICT DO NOTHING;

DROP TRIGGER IF EXISTS base_code_history_production_stage ON biz_production_stage;
CREATE TRIGGER base_code_history_production_stage BEFORE INSERT OR DELETE OR UPDATE OF code ON biz_production_stage
    FOR EACH ROW EXECUTE FUNCTION record_base_code_history('production-stage','code');
DROP TRIGGER IF EXISTS base_code_history_production_operation ON biz_production_operation;
CREATE TRIGGER base_code_history_production_operation BEFORE INSERT OR DELETE OR UPDATE OF code ON biz_production_operation
    FOR EACH ROW EXECUTE FUNCTION record_base_code_history('production-operation','code');

-- 使用项目现有参数表分配方式。表锁只在迁移事务内持有，避免同时登记其他参数造成主键冲突。
LOCK TABLE sys_config IN SHARE ROW EXCLUSIVE MODE;
WITH missing AS (
    SELECT config_name, config_key
    FROM (VALUES ('工段自动编码规则','production.stage.codeRule'),('工序自动编码规则','production.operation.codeRule')) v(config_name,config_key)
    WHERE NOT EXISTS (SELECT 1 FROM sys_config c WHERE c.config_key=v.config_key)
)
INSERT INTO sys_config(config_id,config_name,config_key,config_value,config_type,create_time,remark)
SELECT COALESCE((SELECT max(config_id) FROM sys_config),0)+row_number() OVER (ORDER BY config_key),
       config_name,config_key,'{"enabled":true,"prefix":"","digits":4,"start":1}','Y',now(),'自动生成开关、编码前缀、序号位数和起始号'
FROM missing;

-- 新权限随其页面呈现在研发权限树。已有编辑授权不会自动成为删除授权。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
VALUES (1765100000000001103,1765100000000001100,'删除工段',3,'#','','N','Y','F','0','0','production:stage:remove','#',now()),
       (1765100000000001113,1765100000000001110,'删除工序',3,'#','','N','Y','F','0','0','production:operation:remove','#',now())
ON CONFLICT DO NOTHING;

DO $$ DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass;
    EXECUTE format('GRANT DELETE ON biz_production_stage, biz_production_operation TO %I', app_role);
END $$;

COMMIT;
