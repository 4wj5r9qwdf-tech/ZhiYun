-- 文件用途：新人从空 PostgreSQL 数据库初始化 ERP。
-- 文件版本：1.0.1
-- 功能目的：以固定顺序执行框架表、审批表、组织字段迁移和项目主建表。
-- 设计与实现：使用 psql 相对路径载入脚本，遇错立即中止。
-- 关键约束：仅用于空开发库。历史业务库按已应用迁移版本升级。
-- 依赖与引用：sql/主建表.sql、Docs/规范/开发环境与同步流程.md。
-- 初始开发人员：待确认（Codex 辅助）
-- 初始开发时间：2026-12-07
-- 当前责任人：待确认
-- 最近修改人员：Codex（整合）
-- 最近修改时间：2026-12-19
-- 修改标记：ZY-ERP-20261219-公共订单调整，核对独立入口与操作权限节点。
-- 修改标记：ZY-ERP-20261217-自主订单，检查空库初始化的自主订单和打印模板权限节点。
-- 最近测试时间：2026-12-19
-- 测试人员：Codex（整合）
-- 测试状态：隔离 PostgreSQL 空库初始化执行通过。
-- 测试范围与记录位置：空库初始化及菜单完整性，见本次整合测试记录。

\set ON_ERROR_STOP on
SET search_path TO public;

-- 框架初始化包含预置记录且分多段提交。拒绝向已有对象的库重复执行。
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
        WHERE n.nspname='public' AND c.relkind IN ('r','p','v','m','f','S')
    ) THEN
        RAISE EXCEPTION 'ERP 初始化需要空开发库，目标 % 的 public 已存在表、视图或序列', current_database();
    END IF;
END $$;

\ir ../RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_vue.sql
\ir ../RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_workflow.sql
\ir 迁移_dept改org_20261027.sql
\ir 主建表.sql

-- 父节点缺失会使 INSERT ... SELECT 静默跳过。关键菜单缺失或停用时立即报错。
DO $$
DECLARE missing_perms text;
BEGIN
    SELECT string_agg(required.perm, ', ' ORDER BY required.perm) INTO missing_perms
    FROM unnest(ARRAY[
        'system:person:list','system:person:sensitiveView','system:person:sensitiveEdit',
        'system:person:categoryScope','system:building:list','system:org:list',
        'system:company:list','system:role:list','system:country:remove','inventory:location:import',
        'order:customer-order:price:view','order:customer-order:price:edit',
        'rd:bom:review','system:print-template:list','system:print-template:add',
        'system:print-template:edit','system:print-template:remove',
        'order:self-order:list','order:self-order:add','order:self-order:edit',
        'order:self-order:submit','order:self-order:review','order:self-order:unapprove',
        'order:order-adjustment:list','order:order-adjustment:add','order:order-adjustment:edit',
        'order:order-adjustment:submit','order:order-adjustment:approve','order:order-adjustment:handle'
    ]) AS required(perm)
    WHERE NOT EXISTS (SELECT 1 FROM sys_menu m WHERE m.perms=required.perm AND m.status='0');
    IF missing_perms IS NOT NULL THEN
        RAISE EXCEPTION 'ERP 初始化缺少已启用的权限节点 %', missing_perms;
    END IF;
    IF EXISTS (
        SELECT 1 FROM sys_menu m WHERE m.parent_id<>0 AND m.status='0'
          AND NOT EXISTS (SELECT 1 FROM sys_menu p WHERE p.menu_id=m.parent_id)
    ) THEN
        RAISE EXCEPTION 'ERP 初始化存在缺少父菜单的启用节点';
    END IF;
END $$;
