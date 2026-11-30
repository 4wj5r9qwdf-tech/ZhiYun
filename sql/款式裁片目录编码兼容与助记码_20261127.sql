-- 文件用途：保留原目录编码，补齐可编辑助记码和数字编码序列。
-- 文件版本：1.0.0
-- 功能目的：统一三个可复用资料目录的数字编码与全名称拼音首字母字段。
-- 设计思路：保留内部主键与关系不变，保留原目录显示编码；不新增旧编码别名或映射。
-- 实现方法：不改写已有编码；按名称回填助记码并建立独立流水序列。
-- 关键约束：数字编码用 VARCHAR 保存前导零；助记码从名称每个汉字取首字母，可人工编辑且不要求唯一。
-- 依赖与引用：sql/主建表.sql；Docs/规范/基础资料编码与外部系统对接规范.md；Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md
-- 当前责任人：JY
-- 最近修改人员：Codex（智能体）
-- AI辅助工具：Codex（智能体）
-- 最近修改时间：2026-11-27
-- 修改标记：ZY-ERP-20261127-基础资料数字编码与全名称助记码
-- 最近测试时间：2026-11-27
-- 测试人员：Codex（开发自测）
-- 测试状态：临时 PostgreSQL 数据库执行及重复执行通过；原 ID/FK 关系保留；应用角色拥有三条新序列权限
-- 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261125-款式部件裁片基础资料.md 第六节；未应用到开发或生产数据库
BEGIN;

-- 锁定三个目录，保证回填期间没有并发新增或改名造成序号与助记码遗漏。
LOCK TABLE rd_component_catalog, rd_cut_type, rd_pattern_piece_catalog IN ACCESS EXCLUSIVE MODE;

-- 新列先允许空值，完成名称助记码回填后再设置 NOT NULL，避免旧行无法通过迁移。
ALTER TABLE rd_component_catalog ADD COLUMN IF NOT EXISTS component_mnemonic_code varchar(100);
ALTER TABLE rd_cut_type ADD COLUMN IF NOT EXISTS cut_type_mnemonic_code varchar(100);
ALTER TABLE rd_pattern_piece_catalog ADD COLUMN IF NOT EXISTS piece_mnemonic_code varchar(100);

-- 临时迁移函数沿用服务端 GB2312 拼音分区，逐个字符生成首字母；不省略“子”等后缀。
CREATE OR REPLACE FUNCTION rd_catalog_pinyin_initials(value text)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
AS $function$
DECLARE
    char_index integer;
    boundary_index integer;
    char_value text;
    encoded_value bytea;
    gb_code integer;
    mapped boolean;
    boundaries integer[] := ARRAY[
        45217,45253,45761,46318,46826,47010,47297,47614,48119,49062,49324,49896,
        50371,50614,50622,50906,51387,51446,52218,52698,52980,53689,54481
    ];
    initials text := 'abcdefghjklmnopqrstwxyz';
    result text := '';
BEGIN
    IF value IS NULL THEN
        RAISE EXCEPTION '名称不能为空，无法生成助记码';
    END IF;

    FOR char_index IN 1..char_length(value) LOOP
        char_value := substr(value, char_index, 1);

        -- 英文字母统一转大写，数字原样保留；空格、标点不进入助记码。
        IF char_value ~ '^[A-Za-z0-9]$' THEN
            result := result || upper(char_value);
        ELSIF ascii(char_value) BETWEEN 19968 AND 40959 THEN
            -- EUC_CN 的 GB2312 字节与服务端 Java 字符表一致；不支持的汉字中断迁移，避免漏字。
            encoded_value := convert_to(char_value, 'EUC_CN');
            IF octet_length(encoded_value) <> 2 THEN
                RAISE EXCEPTION '名称含有无法转换为拼音首字母的汉字：%', char_value;
            END IF;

            gb_code := get_byte(encoded_value, 0) * 256 + get_byte(encoded_value, 1);
            mapped := false;
            FOR boundary_index IN REVERSE array_length(boundaries, 1)..1 LOOP
                IF gb_code >= boundaries[boundary_index] THEN
                    result := result || upper(substr(initials, boundary_index, 1));
                    mapped := true;
                    EXIT;
                END IF;
            END LOOP;
            IF NOT mapped THEN
                RAISE EXCEPTION '名称含有无法转换为拼音首字母的汉字：%', char_value;
            END IF;
        ELSIF ascii(char_value) > 127 AND char_value ~ '^[[:alnum:]]$' THEN
            RAISE EXCEPTION '名称含有无法转换为拼音首字母的字符：%', char_value;
        END IF;
    END LOOP;

    IF result = '' THEN
        RAISE EXCEPTION '名称至少需要一个汉字、英文字母或数字才能生成助记码';
    END IF;
    RETURN result;
END;
$function$;

-- 保留原有编码；人员可在系统中逐条调整为数字编码。
-- 助记码只为尚未填写的资料回填；后续迁移重跑不会覆盖人员已经编辑的值。
UPDATE rd_component_catalog SET component_mnemonic_code = rd_catalog_pinyin_initials(component_name)
WHERE component_mnemonic_code IS NULL OR btrim(component_mnemonic_code) = '';
UPDATE rd_cut_type SET cut_type_mnemonic_code = rd_catalog_pinyin_initials(cut_type_name)
WHERE cut_type_mnemonic_code IS NULL OR btrim(cut_type_mnemonic_code) = '';
UPDATE rd_pattern_piece_catalog SET piece_mnemonic_code = rd_catalog_pinyin_initials(piece_name)
WHERE piece_mnemonic_code IS NULL OR btrim(piece_mnemonic_code) = '';

-- 字段按规范收窄为数字字符串；先完成值更新，再增加数据库格式约束。
ALTER TABLE rd_component_catalog ALTER COLUMN component_code TYPE varchar(20);
ALTER TABLE rd_cut_type ALTER COLUMN cut_type_code TYPE varchar(20);
ALTER TABLE rd_pattern_piece_catalog ALTER COLUMN piece_code TYPE varchar(20);
ALTER TABLE rd_component_catalog ALTER COLUMN component_mnemonic_code SET NOT NULL;
ALTER TABLE rd_cut_type ALTER COLUMN cut_type_mnemonic_code SET NOT NULL;
ALTER TABLE rd_pattern_piece_catalog ALTER COLUMN piece_mnemonic_code SET NOT NULL;

-- 每类资料使用独立且不回退的流水序列，下一新编码从现有最大值继续。
CREATE SEQUENCE IF NOT EXISTS rd_component_catalog_code_seq AS bigint;
CREATE SEQUENCE IF NOT EXISTS rd_cut_type_code_seq AS bigint;
CREATE SEQUENCE IF NOT EXISTS rd_pattern_piece_catalog_code_seq AS bigint;
ALTER SEQUENCE rd_component_catalog_code_seq OWNED BY rd_component_catalog.component_code;
ALTER SEQUENCE rd_cut_type_code_seq OWNED BY rd_cut_type.cut_type_code;
ALTER SEQUENCE rd_pattern_piece_catalog_code_seq OWNED BY rd_pattern_piece_catalog.piece_code;
SELECT setval('rd_component_catalog_code_seq', GREATEST(COALESCE((SELECT MAX(component_code::bigint) FROM rd_component_catalog WHERE component_code ~ '^[0-9]{4,18}$'), 0) + 1, 1), false);
SELECT setval('rd_cut_type_code_seq', GREATEST(COALESCE((SELECT MAX(cut_type_code::bigint) FROM rd_cut_type WHERE cut_type_code ~ '^[0-9]{4,18}$'), 0) + 1, 1), false);
SELECT setval('rd_pattern_piece_catalog_code_seq', GREATEST(COALESCE((SELECT MAX(piece_code::bigint) FROM rd_pattern_piece_catalog WHERE piece_code ~ '^[0-9]{4,18}$'), 0) + 1, 1), false);

-- 数字编码唯一，助记码允许重复；助记码索引用于目录关键词查询。
CREATE INDEX IF NOT EXISTS idx_rd_component_catalog_mnemonic ON rd_component_catalog(lower(component_mnemonic_code));
CREATE INDEX IF NOT EXISTS idx_rd_cut_type_mnemonic ON rd_cut_type(lower(cut_type_mnemonic_code));
CREATE INDEX IF NOT EXISTS idx_rd_pattern_piece_mnemonic ON rd_pattern_piece_catalog(lower(piece_mnemonic_code));
COMMENT ON COLUMN rd_component_catalog.component_code IS '部件数字编码，按部件资料独立序列从0001开始生成；以字符串保存前导零，可手动修改';
COMMENT ON COLUMN rd_component_catalog.component_mnemonic_code IS '部件助记码，按名称每个汉字的拼音首字母顺序生成，可人工编辑且允许重复';
COMMENT ON COLUMN rd_cut_type.cut_type_code IS '裁剪类型数字编码，按裁剪类型资料独立序列从0001开始生成；以字符串保存前导零，可手动修改';
COMMENT ON COLUMN rd_cut_type.cut_type_mnemonic_code IS '裁剪类型助记码，按名称每个汉字的拼音首字母顺序生成，可人工编辑且允许重复';
COMMENT ON COLUMN rd_pattern_piece_catalog.piece_code IS '裁片数字编码，按裁片资料独立序列从0001开始生成；以字符串保存前导零，可手动修改；不是菲票包码';
COMMENT ON COLUMN rd_pattern_piece_catalog.piece_mnemonic_code IS '裁片助记码，按名称每个汉字的拼音首字母顺序生成，可人工编辑且允许重复';
COMMENT ON INDEX idx_rd_component_catalog_mnemonic IS '按部件助记码检索';
COMMENT ON INDEX idx_rd_cut_type_mnemonic IS '按裁剪类型助记码检索';
COMMENT ON INDEX idx_rd_pattern_piece_mnemonic IS '按裁片助记码检索';

-- 应用数据库角色通过 sys_tag 表所有者识别；授予其调用数字编码序列的权限，确保新增目录可正常发号。
DO $grants$
DECLARE
    app_role text;
BEGIN
    SELECT pg_get_userbyid(relowner) INTO STRICT app_role FROM pg_class WHERE oid='public.sys_tag'::regclass;
    EXECUTE format('GRANT USAGE,SELECT ON SEQUENCE rd_component_catalog_code_seq,rd_cut_type_code_seq,rd_pattern_piece_catalog_code_seq TO %I', app_role);
END;
$grants$;

-- 回填结束后移除临时转换函数；运行时编码由服务端按同一规则生成。
DROP FUNCTION rd_catalog_pinyin_initials(text);

COMMIT;
