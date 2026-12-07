-- 文件用途：建筑档案接入统一分类管理。
-- 文件版本：1.0.0
-- 功能目的：维护独立的建筑用途类型，保留已有建筑的实际用途和内部编号。
-- 设计与实现：以稳定类型 ID 绑定用途，按同名根节点回填旧建筑，装入分类外键。
-- 关键约束：保留历史用途文本及仓库、组织的建筑 ID 关联。已有分类的建筑不重新归类。
-- 执行身份：空库随主建表执行。升级存量库时使用同时拥有建筑表和分类表授权的迁移账号。
-- 依赖与引用：sql/主建表.sql；Docs/API/建筑档案API.md。
-- 最近修改时间：2026-12-07；Codex（辅助）。

BEGIN;
-- 与分类类型保存共享事务锁。迁移期间避免发号及类别维护并发。
SELECT pg_advisory_xact_lock(20261105,2);
LOCK TABLE base_category_scheme, base_category, sys_building IN SHARE ROW EXCLUSIVE MODE;

-- 类型编码按环境已有数字编码向后取号。系统通过固定类型主键定位，允许管理员改名。
WITH next_code AS (
    SELECT (coalesce(max(scheme_code::numeric),0)+1)::text AS code
    FROM base_category_scheme WHERE scheme_code ~ '^[0-9]+$'
)
INSERT INTO base_category_scheme(scheme_id,scheme_code,scheme_name,remark)
SELECT 1765100000000000300,lpad(code,greatest(2,length(code)),'0'),'建筑用途','用于建筑档案的用途分类'
FROM next_code
WHERE NOT EXISTS (SELECT 1 FROM base_category_scheme WHERE scheme_id=1765100000000000300);

ALTER TABLE sys_building ADD COLUMN IF NOT EXISTS category_id bigint;
ALTER TABLE sys_building ALTER COLUMN building_type DROP DEFAULT;
-- 旧接口保留用途文本，长度与分类名称一致。
ALTER TABLE sys_building ALTER COLUMN building_type TYPE varchar(80);

-- 首装预置三种用途；另将已有非空历史用途归入同名分类。
CREATE TEMP TABLE building_usage_seed ON COMMIT DROP AS
SELECT DISTINCT ON (lower(name)) name,sort_order FROM (
    SELECT btrim(building_type) AS name,100 AS sort_order
    FROM sys_building WHERE category_id IS NULL AND nullif(btrim(building_type),'') IS NOT NULL
    UNION ALL
    SELECT name,sort_order FROM (VALUES ('厂房',10),('行政楼',20),('宿舍楼',30)) preset(name,sort_order)
    WHERE NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid='sys_building'::regclass AND conname='fk_building_category'
    )
) names ORDER BY lower(name),sort_order,name;

-- 使用分类体系编码和未用的顺序号生成根节点编码，避开当前节点和历史号段。
WITH used_codes AS (
    SELECT category_code AS code FROM base_category WHERE scheme_id=1765100000000000300
    UNION
    SELECT code FROM base_code_history WHERE scope_key='category:1765100000000000300:root'
), suffix AS (
    SELECT coalesce(max(substring(code FROM length(s.scheme_code)+1)::numeric),0) AS max_no
    FROM used_codes CROSS JOIN base_category_scheme s
    WHERE s.scheme_id=1765100000000000300 AND starts_with(code,s.scheme_code)
      AND substring(code FROM length(s.scheme_code)+1) ~ '^[0-9]+$'
), missing AS (
    SELECT seed.*, (suffix.max_no+row_number() OVER (ORDER BY sort_order,name))::text AS sequence_no
    FROM building_usage_seed seed CROSS JOIN suffix
    WHERE NOT EXISTS (
        SELECT 1 FROM base_category c WHERE c.scheme_id=1765100000000000300
          AND c.parent_id IS NULL AND c.del_flag='0' AND lower(c.category_name)=lower(seed.name)
    )
)
INSERT INTO base_category(scheme_id,category_code,category_name,sort_order)
SELECT s.scheme_id,s.scheme_code||lpad(m.sequence_no,greatest(2,length(m.sequence_no)),'0'),m.name,m.sort_order
FROM missing m JOIN base_category_scheme s ON s.scheme_id=1765100000000000300;

UPDATE sys_building b SET category_id=c.category_id
FROM base_category c
WHERE b.category_id IS NULL AND c.scheme_id=1765100000000000300 AND c.parent_id IS NULL
  AND c.del_flag='0' AND lower(c.category_name)=lower(btrim(b.building_type));

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conrelid='sys_building'::regclass AND conname='fk_building_category'
    ) THEN
        ALTER TABLE sys_building ADD CONSTRAINT fk_building_category
            FOREIGN KEY (category_id) REFERENCES base_category(category_id) ON DELETE RESTRICT;
    END IF;
END $$;
CREATE INDEX IF NOT EXISTS idx_building_category ON sys_building(category_id);
COMMENT ON COLUMN sys_building.category_id IS '建筑用途分类节点 ID，历史未填写时可空';
COMMENT ON COLUMN sys_building.building_type IS '建筑用途历史名称，兼容旧接口；当前显示取建筑用途分类名称';
COMMIT;
