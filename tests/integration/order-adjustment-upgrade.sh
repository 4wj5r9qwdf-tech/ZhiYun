#!/usr/bin/env bash
# 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
# 最近修改人员：JY（Codex 辅助）
# 最近修改时间：2026-12-21
# 最近测试时间：2026-12-21
# 测试人员：待确认（Codex 自动化验证）
# 测试状态：本地回归范围和结果见生产计划任务记录
# 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
# 修改标记：ZY-ERP-20261221-公共订单调整，接入任务交接和办结结果
# 最近修改人员：JY（Codex 辅助）
# 最近修改时间：2026-12-21
# 最近测试时间：2026-12-21
# 测试人员：Codex
# 测试状态：隔离回归范围见公共订单调整任务记录
# 文件版本：1.0.0
# 文件用途：验证订单调整单的新库初始化、旧库升级及重复迁移。
# 功能目的：保护历史订单、审批配置和已有角色授权，并核对新调整单约束。
# 设计思路：复用已有临时 PostgreSQL 入口，分别从候选及固定旧提交初始化数据库。
# 实现方法：合成历史记录，升级两遍后逐项比较，另验证新增权限和写入约束。
# 关键约束：只连接本轮私有 PostgreSQL 实例。本脚本不接收业务库地址。
# 依赖与引用：flyway-order-upgrade.sh；sql/公共订单调整_20261219.sql。
# 初始开发人员：JY（Codex 辅助）；初始开发时间：2026-12-19。
# 当前责任人：JY；最近修改人员：JY（Codex 辅助）；最近修改时间：2026-12-19。
# 修改标记：ZY-ERP-20261219-公共订单调整。
# 修改标记：问题28/91，验证历史交期保护空表初始化、跨来源隔离与重复迁移保留快照。
# 最近测试时间：2026-12-19；测试人员：JY（Codex 辅助）；测试状态：PostgreSQL 16 隔离验证通过。
# 测试范围与记录位置：本脚本输出，及同任务交付记录。

set -euo pipefail
umask 077

repo_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
if [[ ${1:-} != --isolated ]]; then
    exec bash "$repo_dir/tests/integration/flyway-order-upgrade.sh" --run bash "$repo_dir/tests/integration/order-adjustment-upgrade.sh" --isolated "$@"
fi
shift

baseline=f93493f8e9d005786cf4436b699689632cf4b010
upgrade_db=zy_adjustment_history
migration="$repo_dir/sql/公共订单调整_20261219.sql"
export PGPASSWORD="$ZY_TEST_DB_PASSWORD" PGPASSFILE="$ZY_TEST_WORK_DIR/nonexistent-pgpass"
connection=(--host="$ZY_TEST_PG_SOCKET" --port="$ZY_TEST_PG_PORT" --username="$ZY_TEST_DB_USER" --no-password)

sql() {
    local database=$1
    shift
    "$ZY_TEST_PG_BIN/psql" "${connection[@]}" --dbname="$database" -Xq -v ON_ERROR_STOP=1 "$@"
}

# 检查隔离入口提供的实例标记和套接字，再执行任何建库或写入。
[[ $ZY_TEST_PG_SOCKET == "$ZY_TEST_WORK_DIR/socket" ]]
[[ $(sql "$ZY_TEST_DB_NAME" -Atc "SELECT current_setting('zy.flyway_trial') FROM pg_catalog.pg_settings WHERE name='port' AND inet_server_addr() IS NULL") == "$ZY_TEST_INSTANCE_NONCE" ]]

apply_file() {
    local database=$1 file=$2
    if ! sql "$database" --file="$file" >"$ZY_TEST_WORK_DIR/adjustment-sql.log" 2>&1; then
        printf '执行失败 %s\n' "$file" >&2
        tail -n 30 "$ZY_TEST_WORK_DIR/adjustment-sql.log" >&2
        return 1
    fi
}

assert_registration() {
    [[ $(sql "$1" -Atc "SELECT count(*) FROM biz_order_adjustment_handover") == 0 ]]
    [[ $(sql "$1" -Atc "SELECT count(outcome) FROM biz_order_adjustment_task") == 0 ]]
    sql "$1" <<'SQL'
DO $$
BEGIN
    IF to_regclass('biz_order_adjustment') IS NULL OR to_regclass('biz_order_adjustment_task') IS NULL
        OR to_regclass('biz_order_adjustment_approval_snapshot') IS NULL OR to_regclass('biz_order_approved_schedule') IS NULL THEN
        RAISE EXCEPTION '订单调整单持久化对象不全';
    END IF;
    IF (SELECT count(*) FROM sys_menu menu
        WHERE menu.perms='order:order-adjustment:list' AND menu.path='adjustments' AND menu.status='0'
          AND EXISTS (SELECT 1 FROM sys_menu old WHERE old.perms='order:customer-order:list' AND old.parent_id=menu.parent_id)) <> 1 THEN
        RAISE EXCEPTION '订单调整单未挂载到订单目录';
    END IF;
    IF (SELECT count(*) FROM sys_menu child JOIN sys_menu parent ON parent.menu_id=child.parent_id
        WHERE parent.perms='order:order-adjustment:list' AND child.menu_type='F' AND child.status='0'
          AND child.perms IN ('order:order-adjustment:add','order:order-adjustment:edit','order:order-adjustment:submit',
                              'order:order-adjustment:approve','order:order-adjustment:handle')) <> 5 THEN
        RAISE EXCEPTION '新增独立操作权限不全或父节点错误';
    END IF;
    IF EXISTS (SELECT 1 FROM sys_role_menu rm JOIN sys_menu m ON m.menu_id=rm.menu_id WHERE m.perms LIKE 'order:order-adjustment:%') THEN
        RAISE EXCEPTION '迁移自动扩大了已有角色权限';
    END IF;
    IF (SELECT count(*) FROM sys_menu WHERE perms='production:task:execute' AND path='my-tasks'
            AND menu_type='C' AND parent_id=1765100000000001000 AND status='0')<>1
        OR EXISTS (SELECT 1 FROM sys_role_menu rm JOIN sys_menu m ON m.menu_id=rm.menu_id WHERE m.perms LIKE 'production:task:%') THEN
        RAISE EXCEPTION '生产任务的独立菜单或权限边界有误';
    END IF;
END $$;
SQL
}

apply_file "$ZY_TEST_DB_NAME" "$repo_dir/sql/初始化ERP开发库.sql"
assert_registration "$ZY_TEST_DB_NAME"
[[ $(sql "$ZY_TEST_DB_NAME" -Atc 'SELECT count(*) FROM biz_order_approved_schedule') == 0 ]]
printf '%s\n' '订单调整单空库初始化、菜单、独立操作权限已验证。'

mkdir -- "$ZY_TEST_WORK_DIR/adjustment-baseline"
git -C "$repo_dir" archive "$baseline" -- sql RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_vue.sql \
    RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_workflow.sql | tar -xf - -C "$ZY_TEST_WORK_DIR/adjustment-baseline"
"$ZY_TEST_PG_BIN/createdb" "${connection[@]}" --maintenance-db="$ZY_TEST_DB_NAME" "$upgrade_db"
apply_file "$upgrade_db" "$ZY_TEST_WORK_DIR/adjustment-baseline/sql/初始化ERP开发库.sql"

# 在历史库生成不同状态和修订号的两类订单及旧审批配置，不引用开发或生产库。
sql "$upgrade_db" <<'SQL'
INSERT INTO customer_master(customer_id,customer_code,customer_name,sales_representative_id)
SELECT -121901,'TEST-AOJ-CUSTOMER','【测试】历史客户',user_id FROM sys_user ORDER BY user_id LIMIT 1;
INSERT INTO biz_customer_order(id,order_no,customer_id,company_id,sales_id,created_by,status,document,demand,revision)
SELECT -121901,'TEST-AOJ-CO',-121901,c.company_id,u.user_id,u.user_id,'approved','{"pos":[{"quantity":7}]}','[{"usage":3}]',8
FROM (SELECT company_id FROM sys_company ORDER BY company_id LIMIT 1) c
CROSS JOIN (SELECT user_id FROM sys_user ORDER BY user_id LIMIT 1) u;
INSERT INTO biz_self_order(id,order_no,company_id,target_date,document,created_by,status,revision)
SELECT -121902,'TEST-AOJ-SO',c.company_id,'2026-12-19','{"lines":[{"quantity":9}]}',u.user_id,'submitted',6
FROM (SELECT company_id FROM sys_company ORDER BY company_id LIMIT 1) c
CROSS JOIN (SELECT user_id FROM sys_user ORDER BY user_id LIMIT 1) u;
INSERT INTO biz_production_plan(id,plan_no,order_id,order_revision,po_number,document,created_by,updated_by)
VALUES(-121905,'TEST-LEGACY-PLAN',-121901,8,'PO-1','{"legacy":true}',-121901,-121901);
INSERT INTO biz_production_task(id,order_id,order_revision,po_number,task_no,status,document,created_by)
VALUES (-121906,-121901,8,'PO-1','TEST-LEGACY-TASK','approved','{"legacy":true}',-121901);
INSERT INTO sys_approval_binding(business_type,flow_code,update_by) VALUES ('order_adjustment','adjustment_existing',-121901);
INSERT INTO sys_approval_business_instance(business_key,business_type,business_id,business_revision,flow_code,state,initiator_id)
VALUES ('legacy-release-1219','customer_order',-121901,8,'order_existing','approved',-121901);
SQL

capture_history() {
    sql "$upgrade_db" -At <<'SQL'
SELECT to_jsonb(t) - 'self_order_id' FROM biz_production_plan t WHERE id=-121905;
SELECT id,order_id,order_revision,po_number,task_no,status,document,created_by
FROM biz_production_task WHERE id=-121906;
SELECT to_jsonb(t) FROM biz_customer_order t WHERE id=-121901;
SELECT to_jsonb(t) FROM biz_self_order t WHERE id=-121902;
SELECT to_jsonb(t) FROM sys_approval_binding t ORDER BY business_type;
SELECT to_jsonb(t) FROM sys_approval_business_instance t WHERE business_key='legacy-release-1219';
SELECT to_jsonb(t) FROM sys_role_menu t ORDER BY role_id,menu_id;
SQL
}
capture_history > "$ZY_TEST_WORK_DIR/adjustment-old.before"
[[ $(wc -l < "$ZY_TEST_WORK_DIR/adjustment-old.before") -ge 4 ]]
apply_file "$upgrade_db" "$migration"
apply_file "$upgrade_db" "$repo_dir/sql/订单调整任务人员交接_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/公共订单调整任务结案_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/公共订单调整替代单_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/统一投产来源_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/生产计划工作台_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/自主投产分项来源_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/自主投产物料需求_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/生产任务执行_20261221.sql"
assert_registration "$upgrade_db"
# 一个来源允许两张独立到料单，订单直建和按投产直建都需保持。
sql "$upgrade_db" <<'SQL'
INSERT INTO biz_production_work(work_no,order_id,plan_id,kind,order_based,document,created_by,updated_by)
SELECT 'DL-TEST-'||n,-121901,CASE WHEN n>2 THEN -121905 END,'arrival',n<=2,'{}',-121901,-121901
FROM generate_series(1,4) AS n;
SQL

# 在实际迁移结构上验证同 PO 拆分，以及客户和自主订单不能交叉引用排期。
sql "$upgrade_db" <<'SQL'
INSERT INTO biz_production_plan(id,plan_no,self_order_id,order_revision,document,created_by,updated_by)
VALUES (-121926,'TEST-TASK-SELF-PLAN',-121902,6,'{"groups":[{"scopeKey":"self"}]}',-121901,-121901);
INSERT INTO biz_production_work(id,work_no,order_id,self_order_id,plan_id,kind,order_based,document,created_by,updated_by)
VALUES (-121927,'PQ-TASK-CUSTOMER',-121901,NULL,-121905,'schedule',false,'{}',-121901,-121901),
       (-121928,'PQ-TASK-SELF',NULL,-121902,-121926,'schedule',false,'{}',-121901,-121901);
INSERT INTO biz_production_task(id,order_id,self_order_id,order_revision,po_number,task_no,status,document,created_by,
    plan_id,schedule_id,stage_key,line_key,workshop_id,group_id,quantity)
VALUES (-121929,-121901,NULL,8,'PO-1','RW-TASK-C1','issued','{}',-121901,-121905,-121927,'cut','style-1',1,2,450),
       (-121930,-121901,NULL,8,'PO-1','RW-TASK-C2','issued','{}',-121901,-121905,-121927,'cut','style-1',1,3,150),
       (-121931,NULL,-121902,6,NULL,'RW-TASK-S1','issued','{}',-121901,-121926,-121928,'cut','style-1',1,2,5);
DO $$
BEGIN
    BEGIN
        UPDATE biz_production_task SET schedule_id=-121928 WHERE id=-121929;
        RAISE EXCEPTION '客户任务引用了自主计划排期';
    EXCEPTION WHEN foreign_key_violation THEN NULL;
    END;
    BEGIN
        UPDATE biz_production_task SET reported_quantity=451 WHERE id=-121929;
        RAISE EXCEPTION '越界报工未拦截';
    EXCEPTION WHEN check_violation THEN NULL;
    END;
END $$;
INSERT INTO biz_production_task_event(task_id,task_revision,action,quantity,actor_id)
VALUES (-121929,1,'issue',450,-121901);
SQL

# 升级不推断历史单据何时审核过，以免把旧草稿值当作已审核值。
[[ $(sql "$upgrade_db" -Atc 'SELECT count(*) FROM biz_order_approved_schedule') == 0 ]]

# 两类来源允许相同内部主键；同一来源只允许一笔待审核调整和一个下游对象任务。
sql "$upgrade_db" <<'SQL'
INSERT INTO biz_order_adjustment(id,adjustment_no,batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
    source_revision,status,reason,changes,impacts,created_by,updated_by)
VALUES (-121903,'TEST-AOJ-1','TEST-BATCH','5634f3b9-de2a-4be3-b5f8-3077a653f9e2','fixture','CUSTOMER_ORDER',-121901,'TEST-AOJ-CO',8,'PENDING','【测试】确认减量','[{"afterQuantity":5}]','[]',-121901,-121901),
       (-121904,'TEST-AOJ-2','TEST-BATCH','5634f3b9-de2a-4be3-b5f8-3077a653f9e2','fixture','SELF_ORDER',-121901,'TEST-AOJ-SYNTHETIC',6,'PENDING','【测试】类型独立','[]','[]',-121901,-121901);
DO $$
BEGIN
    BEGIN
        INSERT INTO biz_order_adjustment(adjustment_no,batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
            source_revision,status,reason,changes,impacts,created_by,updated_by)
        SELECT 'TEST-AOJ-DUPLICATE',batch_no,'f6e4fd28-b9c5-4b83-831d-295bff6810ef',request_fingerprint,source_type,order_id,order_no,
            source_revision,status,reason,changes,impacts,created_by,updated_by FROM biz_order_adjustment WHERE id=-121903;
        RAISE EXCEPTION '同一来源出现两笔待审核调整';
    EXCEPTION WHEN unique_violation THEN
        NULL;
    END;
    BEGIN
        INSERT INTO biz_order_adjustment(adjustment_no,batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
            source_revision,status,reason,changes,impacts,created_by,updated_by)
        SELECT 'TEST-AOJ-REQUEST-DUPLICATE',batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
            source_revision,'DRAFT',reason,changes,impacts,created_by,updated_by FROM biz_order_adjustment WHERE id=-121903;
        RAISE EXCEPTION '原请求重试重复创建同一来源调整单';
    EXCEPTION WHEN unique_violation THEN
        NULL;
    END;
END $$;
INSERT INTO biz_order_adjustment_task(adjustment_id,target_type,target_id,resolution)
VALUES (-121903,'PRODUCTION_PLAN',-121905,'【测试】下游处理记录');
DO $$
BEGIN
    BEGIN
        INSERT INTO biz_order_adjustment_task(adjustment_id,target_type,target_id)
        VALUES (-121903,'PRODUCTION_PLAN',-121905);
        RAISE EXCEPTION '同一调整的同一对象出现重复任务';
    EXCEPTION WHEN unique_violation THEN
        NULL;
    END;
END $$;
UPDATE biz_order_adjustment SET status='VOIDED',review_reason='【测试】作废原因',reviewed_by=-121902,reviewed_at=now()
WHERE id=-121904;

-- 合成审核快照保留每次原单修订。相同内部主键在独立来源下不冲突。
INSERT INTO biz_order_approved_schedule(source_type,order_id,order_revision,schedule,created_by)
VALUES ('CUSTOMER_ORDER',-121901,5,'{"pos":[{"number":"PO-1","due":"2026-12-21","deliveries":[{"date":"2026-12-22","destination":"TEST-A","destinationRegion":"TEST-B"}]}]}',-121901),
       ('CUSTOMER_ORDER',-121901,8,'{"pos":[{"number":"PO-1","due":"2026-12-23","deliveries":[{"date":"2026-12-24","destination":"TEST-A","destinationRegion":"TEST-B"}]}]}',-121901),
       ('SELF_ORDER',-121901,8,'{"targetDate":"2026-12-25"}',-121902);
DO $$
BEGIN
    BEGIN
        INSERT INTO biz_order_approved_schedule(source_type,order_id,order_revision,schedule,created_by)
        VALUES ('CUSTOMER_ORDER',-121901,8,'{"pos":[]}',-121902);
        RAISE EXCEPTION '反审核重试重复写入同一来源修订的交期快照';
    EXCEPTION WHEN unique_violation THEN
        NULL;
    END;
    BEGIN
        INSERT INTO biz_order_approved_schedule(source_type,order_id,order_revision,schedule,created_by)
        VALUES ('SELF_ORDER',-121901,9,'[]',-121902);
        RAISE EXCEPTION '交期快照接受了无效的非对象值';
    EXCEPTION WHEN check_violation THEN
        NULL;
    END;
END $$;
SQL

schedule_snapshot='SELECT to_jsonb(s) FROM biz_order_approved_schedule s ORDER BY source_type,order_id,order_revision'
sql "$upgrade_db" -Atc "$schedule_snapshot" > "$ZY_TEST_WORK_DIR/adjustment-schedule.before"
apply_file "$upgrade_db" "$migration"
apply_file "$upgrade_db" "$repo_dir/sql/订单调整任务人员交接_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/公共订单调整任务结案_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/公共订单调整替代单_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/统一投产来源_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/生产计划工作台_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/自主投产分项来源_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/自主投产物料需求_20261221.sql"
apply_file "$upgrade_db" "$repo_dir/sql/生产任务执行_20261221.sql"
assert_registration "$upgrade_db"
capture_history > "$ZY_TEST_WORK_DIR/adjustment-old.after"
cmp "$ZY_TEST_WORK_DIR/adjustment-old.before" "$ZY_TEST_WORK_DIR/adjustment-old.after"
sql "$upgrade_db" -Atc "$schedule_snapshot" > "$ZY_TEST_WORK_DIR/adjustment-schedule.after"
cmp "$ZY_TEST_WORK_DIR/adjustment-schedule.before" "$ZY_TEST_WORK_DIR/adjustment-schedule.after"
[[ $(sql "$upgrade_db" -Atc "SELECT schedule#>>'{pos,0,due}' FROM biz_order_approved_schedule WHERE source_type='CUSTOMER_ORDER' AND order_id=-121901 ORDER BY order_revision DESC LIMIT 1") == '2026-12-23' ]]
[[ $(sql "$upgrade_db" -Atc "SELECT schedule->>'targetDate' FROM biz_order_approved_schedule WHERE source_type='SELF_ORDER' AND order_id=-121901 ORDER BY order_revision DESC LIMIT 1") == '2026-12-25' ]]
[[ $(sql "$upgrade_db" -Atc "SELECT count(*) FROM biz_order_adjustment WHERE batch_no='TEST-BATCH'") == 2 ]]
[[ $(sql "$upgrade_db" -Atc "SELECT status || ':' || review_reason FROM biz_order_adjustment WHERE id=-121904") == 'VOIDED:【测试】作废原因' ]]
[[ $(sql "$upgrade_db" -Atc "SELECT resolution FROM biz_order_adjustment_task WHERE adjustment_id=-121903") == '【测试】下游处理记录' ]]
printf '%s\n' '历史客户/自主订单、审批关联、绑定和角色授权保持；重复迁移保留两类调整及处理任务。'
[[ $(sql "$upgrade_db" -Atc "SELECT count(*) FROM biz_production_task WHERE id BETWEEN -121931 AND -121929") == 3 ]]
[[ $(sql "$upgrade_db" -Atc "SELECT quantity FROM biz_production_task_event WHERE task_id=-121929") == 450 ]]
printf '%s\n' '生产任务在历史升级后支持同 PO 拆分与自主投产；重复迁移保留任务和执行事实。'
printf '%s\n' '历史订单未回填交期；同号不同来源和历史修订的交期快照独立，重复迁移后原值保留。'

# 可在候选新库继续跑审批契约测试；外层 PostgreSQL 入口负责统一清理。
if [[ $# -gt 0 ]]; then
    "$@"
fi
