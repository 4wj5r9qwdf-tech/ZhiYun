-- 配置单创建及审核元信息；历史记录无法可靠追溯，保留空值。
BEGIN;
ALTER TABLE rd_style_cut_structure ADD COLUMN IF NOT EXISTS create_by bigint;
ALTER TABLE rd_style_cut_structure ADD COLUMN IF NOT EXISTS create_time timestamptz;
ALTER TABLE rd_style_cut_structure ADD COLUMN IF NOT EXISTS review_by bigint;
ALTER TABLE rd_style_cut_structure ADD COLUMN IF NOT EXISTS review_time timestamptz;
COMMENT ON COLUMN rd_style_cut_structure.create_by IS '构成单首次保存人员ID；历史未知时为空';
COMMENT ON COLUMN rd_style_cut_structure.create_time IS '构成单首次保存时间；历史未知时为空';
COMMENT ON COLUMN rd_style_cut_structure.review_by IS '构成单最终审核人员ID；未审核或历史未知时为空';
COMMENT ON COLUMN rd_style_cut_structure.review_time IS '构成单最终审核时间；未审核或历史未知时为空';
COMMIT;
