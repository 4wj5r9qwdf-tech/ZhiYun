-- 行政区业务编码：由用户按需要维护，保留前导零；不改变内部 ID 或既有地址关联。
BEGIN;
ALTER TABLE sys_administrative_region ADD COLUMN IF NOT EXISTS region_code varchar(50);
CREATE UNIQUE INDEX IF NOT EXISTS uq_administrative_region_code
    ON sys_administrative_region(country_code, lower(region_code)) WHERE region_code IS NOT NULL;
COMMENT ON COLUMN sys_administrative_region.region_code IS '用户维护的行政区编码，可空；同一国家范围内唯一';
COMMIT;
