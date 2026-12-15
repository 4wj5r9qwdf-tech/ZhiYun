-- 功能目的：为已取消的物料需求计划增加独立删除权限和留痕字段。
-- 设计与实现：保留单号、明细和历史关联，仅记录删除时间及操作者。
-- 关键约束：只有已取消记录可标记删除；权限由管理员分配，不自动授予普通角色。
-- 依赖：物料需求计划_20261117.sql；验证见物料需求计划任务文档。
-- 初始与最近修改：2026-12-11，Codex 辅助。
BEGIN;

ALTER TABLE biz_material_demand_plan ADD COLUMN IF NOT EXISTS deleted_at timestamptz;
ALTER TABLE biz_material_demand_plan ADD COLUMN IF NOT EXISTS deleted_by bigint;

DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='biz_material_demand_plan'::regclass
                    AND conname='ck_material_demand_plan_delete_cancelled') THEN
        ALTER TABLE biz_material_demand_plan ADD CONSTRAINT ck_material_demand_plan_delete_cancelled
            CHECK (deleted_at IS NULL OR status='cancelled');
    END IF;
END $$;

COMMENT ON COLUMN biz_material_demand_plan.deleted_at IS '逻辑删除时间；为空表示可从业务入口查看，删除后保留快照及审计';
COMMENT ON COLUMN biz_material_demand_plan.deleted_by IS '执行逻辑删除的员工账号，关联 sys_user.user_id';

INSERT INTO sys_menu(menu_id,parent_id,menu_name,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_time)
SELECT 1765000000000000104,m.menu_id,'删除计划',7,'#','','N','Y','F','0','0','order:material-demand-plan:delete','#',now()
FROM sys_menu m
WHERE m.perms='order:material-demand-plan:list' AND m.menu_type='C'
  AND NOT EXISTS (SELECT 1 FROM sys_menu x WHERE x.perms='order:material-demand-plan:delete')
ON CONFLICT(menu_id) DO NOTHING;

COMMIT;
