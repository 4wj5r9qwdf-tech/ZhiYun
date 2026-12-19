-- 文件版本：1.0.0
-- 文件用途：更新自主订单审核状态、反审核业务类型及操作权限。
-- 功能目的：复用现有业务审批关联及反审核申请。
-- 设计思路：存量订单从草稿开始，保留历史申请。
-- 实现方法：在事务内补状态字段、扩展反审核约束并配置三项操作权限。
-- 关键约束：现有审批绑定和角色授权沿用现状，新增权限由管理员分配。
-- 依赖与引用：sql/自主订单_20261217.sql；sql/业务单据反审核审批_20261119.sql；Docs/功能任务/ZY-ERP-20261217-自主订单.md
-- 初始开发人员：待追溯
-- 初始开发时间：2026-12-18
-- 当前责任人：待确认
-- 最近修改人员：Codex（整合）
-- 最近修改时间：2026-12-19
-- 修改标记：ZY-ERP-20261217-自主订单，整合自主订单规格与审批。
-- 最近测试时间：2026-12-19
-- 测试人员：Codex（整合）
-- 测试状态：隔离 PostgreSQL 空库初始化及存量升级重跑通过。
-- 测试范围与记录位置：隔离 PostgreSQL 空库初始化及存量迁移，见本次整合测试记录。
BEGIN;

-- 已有自主订单都从草稿接续；旧应用省略字段写入时也得到草稿状态。
ALTER TABLE biz_self_order ADD COLUMN IF NOT EXISTS status varchar(16) NOT NULL DEFAULT 'draft'
    CONSTRAINT biz_self_order_status_check CHECK (status IN ('draft','submitted','approved'));
COMMENT ON TABLE biz_self_order IS '自主生产订单，保存计划数量、下单快照及审核状态';
COMMENT ON COLUMN biz_self_order.status IS '单据状态：draft 草稿、submitted 待审核、approved 已审核';
COMMENT ON COLUMN biz_self_order.revision IS '订单修订号，从 1 开始，保存及状态变更时递增，拦截旧页面覆盖';

-- 复用独立申请记录及唯一待办约束，原有客户订单和物料需求的申请依然有效。
ALTER TABLE biz_document_reversal_request
    DROP CONSTRAINT IF EXISTS biz_document_reversal_request_business_type_check,
    ADD CONSTRAINT biz_document_reversal_request_business_type_check
        CHECK (business_type IN ('customer_order_unapprove','material_demand_plan_unapprove','self_order_unapprove'));
COMMENT ON COLUMN biz_document_reversal_request.business_type IS '反审核业务类型：customer_order_unapprove 客户订单反审核、material_demand_plan_unapprove 物料需求计划反审核、self_order_unapprove 自主订单反审核';
COMMENT ON COLUMN sys_approval_business_instance.business_type IS '业务对象注册编码，包含客户订单、物料需求计划、自主订单及各自的反审核业务；流程节点、意见与待办由 Warm-Flow 保存';
COMMENT ON COLUMN sys_approval_binding.business_type IS '业务对象注册编码，包含客户订单、物料需求计划、自主订单及各自的反审核业务；普通审核和反审核分别绑定流程';

-- 沿用客户订单三个独立操作权限，新权限由管理员授权。
INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT permission.id, parent.menu_id, permission.label, permission.position, '#', '', 'N', 'Y', 'F', '0', '0', permission.code, '#', now()
FROM sys_menu parent CROSS JOIN (VALUES
    (1765905000000016143::bigint,'自主订单提审',3,'order:self-order:submit'),
    (1765905000000016144::bigint,'自主订单审核',4,'order:self-order:review'),
    (1765905000000016145::bigint,'自主订单反审核',5,'order:self-order:unapprove')
) AS permission(id,label,position,code)
WHERE parent.perms='order:self-order:list' AND parent.menu_type='C'
  AND NOT EXISTS (SELECT 1 FROM sys_menu existing WHERE existing.perms=permission.code)
ON CONFLICT(menu_id) DO NOTHING;

COMMIT;
