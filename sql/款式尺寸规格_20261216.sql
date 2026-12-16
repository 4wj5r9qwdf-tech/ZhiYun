-- 文件用途：为单款档案补充当前尺寸规格。
-- 设计思路：同款的测量部位和各尺码数值作为一个整体随档案保存。
-- 实现方法：为空档案使用厘米和空明细兼容旧数据，原款式表权限继续适用。
-- 依赖：rd_style、款式档案 API。维护责任 JY，Codex 辅助，2026-12-16。
BEGIN;
ALTER TABLE rd_style ADD COLUMN IF NOT EXISTS measurements jsonb NOT NULL DEFAULT '{"unit":"cm","points":[]}'::jsonb;
COMMENT ON COLUMN rd_style.measurements IS '单款当前尺寸规格，按测量部位记录量法、默认公差及各可用尺码标准值';
COMMIT;
