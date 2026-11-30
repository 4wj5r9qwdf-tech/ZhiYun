-- 裁片编码按前缀记录历史最大序号；不改写现有裁片编码。
-- 旧版只有一个流水，将其上限保守归入升级时的当前前缀；此前已删除且无记录的其他前缀无法追溯。
CREATE TABLE IF NOT EXISTS rd_piece_code_counter (
    prefix_key varchar(10) PRIMARY KEY,
    last_number numeric(20,0) NOT NULL CHECK (last_number >= 0)
);
COMMENT ON TABLE rd_piece_code_counter IS '裁片各编码前缀历史最大流水号，删除和修改资料时不回退';
DO $$ DECLARE app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='sys_config'::regclass;
    EXECUTE format('GRANT SELECT, INSERT, UPDATE ON rd_piece_code_counter TO %I',app_role);
END $$;
INSERT INTO rd_piece_code_counter(prefix_key, last_number)
SELECT lower(coalesce((config_value::jsonb)->>'prefix', '')),
       CASE WHEN is_called THEN last_value ELSE greatest(last_value - 1, 0) END
FROM sys_config CROSS JOIN rd_pattern_piece_catalog_code_seq
WHERE config_key = 'rd.piece.codeRule'
ON CONFLICT(prefix_key) DO UPDATE
SET last_number = greatest(rd_piece_code_counter.last_number, excluded.last_number);
-- 同步当前前缀现存的手工编号，即使之后删除也保留上限。
WITH current_prefix AS (
    SELECT coalesce((config_value::jsonb)->>'prefix', '') AS prefix
    FROM sys_config WHERE config_key = 'rd.piece.codeRule'
), suffixes AS (
    SELECT lower(p.prefix) AS prefix_key, substring(c.piece_code FROM length(p.prefix) + 1) AS suffix
    FROM current_prefix p JOIN rd_pattern_piece_catalog c
      ON lower(left(c.piece_code, length(p.prefix))) = lower(p.prefix)
)
INSERT INTO rd_piece_code_counter(prefix_key, last_number)
SELECT prefix_key, max(suffix::numeric) FROM suffixes WHERE suffix ~ '^[0-9]+$' GROUP BY prefix_key
ON CONFLICT(prefix_key) DO UPDATE
SET last_number = greatest(rd_piece_code_counter.last_number, excluded.last_number);
