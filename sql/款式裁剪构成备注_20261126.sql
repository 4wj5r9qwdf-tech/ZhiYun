-- 为款式裁剪构成配置单增加备注，历史记录保持空值。
ALTER TABLE rd_style_cut_structure ADD COLUMN IF NOT EXISTS remark varchar(500) NOT NULL DEFAULT '';
COMMENT ON COLUMN rd_style_cut_structure.remark IS '款式部件裁剪构成配置说明，最多500字';
