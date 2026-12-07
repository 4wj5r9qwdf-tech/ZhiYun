-- 文件用途：为 ERP 开发库安装框架原有的字符串时间转换。
-- 文件版本：1.0.0
-- 功能目的：保留框架历史日期过滤条件对 varchar 参数的兼容性。
-- 设计与实现：在目标开发库注册原有转换函数和隐式 cast，可重复执行。
-- 关键约束：须由 PostgreSQL 管理员在 ERP 开发库执行，应用角色保持普通权限。
-- 依赖与引用：sql/初始化ERP开发库.sql、Docs/规范/开发环境与同步流程.md。
-- 初始开发与验证：2026-12-07，Codex（辅助）。

\set ON_ERROR_STOP on
BEGIN;

-- 以框架原有格式转换查询参数，保留当地时区行为及 NULL 处理。
CREATE OR REPLACE FUNCTION public.cast_varchar_to_timestamp(varchar)
RETURNS timestamptz LANGUAGE sql STRICT AS $$
    SELECT pg_catalog.to_timestamp($1, 'yyyy-mm-dd hh24:mi:ss');
$$;

-- 已有库可能通过原框架脚本完成登记，保留已存在的 cast。
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_cast
        WHERE castsource='varchar'::regtype AND casttarget='timestamptz'::regtype
    ) THEN
        CREATE CAST (varchar AS timestamptz)
            WITH FUNCTION public.cast_varchar_to_timestamp(varchar) AS IMPLICIT;
    END IF;
END $$;

COMMIT;
