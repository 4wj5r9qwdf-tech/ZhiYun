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
# 文件用途：织云 PostgreSQL 新库、历史订单库和 Flyway Community 隔离验证。
# 功能目的：以实际 SQL 核对新建、接管升级、重复执行和恢复，提供多分支验证的临时实例。
# 设计思路：沿用订单升级回归的历史基线，PostgreSQL 每次在私有目录启动。
# 实现方法：管理员使用私有 Unix 套接字，Flyway 使用随机端口及随机角色的回环连接。
# 关键约束：只写本轮临时实例及临时目录，须由普通系统账号运行，退出后停止实例并清理。
# 依赖与引用：同目录 sku-order-upgrade.sh、../../sql/初始化ERP开发库.sql、../../Docs/规范/开发规范.md。
# 复跑方法：使用 Python 3 和 PostgreSQL 16，从仓库根目录执行 FLYWAY_BIN=/绝对路径/flyway bash tests/integration/flyway-order-upgrade.sh。
# 初始开发人员：JY
# 初始开发时间：2026-12-19
# 当前责任人：JY
# 最近修改人员：JY
# AI辅助工具：Codex
# 最近修改时间：2026-12-19
# 修改标记：ZY-ERP-20261219-开发联调测试服务器，试验 Flyway Community 与 SQL 回归。
# 修改标记：ZY-ERP-20261219-公共订单调整，跟随当前初始化同步升级比较的增量顺序。
# 最近测试时间：2026-12-19
# 测试人员：JY
# 测试状态：Codex 执行。Flyway OSS 11.8.2 和 PostgreSQL 16.16 隔离新库、旧库八份增量、重跑、事务回滚和备份恢复通过。
# 测试范围与记录位置：本脚本输出及 ../../Docs/规划/系统与流程/开发联调测试服务器.md。

set -euo pipefail
umask 077

repo_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
postgres_bin=${PG16_BIN:-/usr/lib/postgresql/16/bin}
baseline=e42fe82f00f1b5ba10575fb197aa46be558563da
db_admin=zy_flyway_admin
scenario_db=zy_flyway_scenario

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

if [[ $# -gt 0 && ( $1 != --run || $# -lt 2 ) ]]; then
    fail "用法：${0##*/} [--run 命令 参数...]"
fi
[[ $EUID != 0 ]] || fail '请使用普通系统账号运行此回归。'

# 用空环境运行 PostgreSQL 工具，避免连接到调用者配置的数据库或读取其凭据。
run_pg() {
    local program=$1
    shift
    env -i PATH=/usr/bin:/bin LC_ALL=C.UTF-8 PGPASSFILE="$work_dir/no-password-file" "$postgres_bin/$program" "$@"
}

client() {
    local program=$1
    shift
    run_pg "$program" --host="$socket_dir" --port="$db_port" --username="$db_admin" --no-password "$@"
}

sql() {
    local database=$1
    shift
    client psql --dbname="$database" -Xq -v ON_ERROR_STOP=1 "$@"
}

# 除校验数据库、角色和端口外，回环连接还要读到本轮写入服务器配置的随机标记。
verify_target() {
    local database=$1
    local identity
    identity=$(env -i PATH=/usr/bin:/bin LC_ALL=C.UTF-8 PGPASSWORD="$db_password" \
        PGPASSFILE="$work_dir/no-password-file" PGSSLMODE=disable PGCONNECT_TIMEOUT=5 \
        "$postgres_bin/psql" --host=127.0.0.1 --port="$db_port" --username="$db_user" \
        --dbname="$database" --no-password -XAtq -v ON_ERROR_STOP=1 \
        -c "SELECT concat_ws('|', current_database(), current_user, inet_server_addr(), inet_server_port(), current_setting('zy.flyway_trial', true))") \
        || fail '无法连接本轮临时 PostgreSQL 的回环端口。'
    [[ $identity == "$database|$db_user|127.0.0.1|$db_port|$instance_nonce" ]] \
        || fail '回环连接目标与本轮临时 PostgreSQL 身份不一致。'
}

work_dir=$(mktemp -d /tmp/zy-flyway-order-upgrade.XXXXXXXX)
data_dir="$work_dir/data"
socket_dir="$work_dir/socket"

cleanup() {
    local result=$?
    if [[ -f "$data_dir/postmaster.pid" ]] && ! run_pg pg_ctl -D "$data_dir" -m fast -w stop >/dev/null; then
        fail "临时 PostgreSQL 未能停止，现场保留在 $work_dir"
    fi
    rm -rf -- "$work_dir" || fail "未能清理回归目录 $work_dir"
    exit "$result"
}
trap cleanup EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM

if ! postgres_version=$(run_pg postgres --version) || [[ $postgres_version != 'postgres (PostgreSQL) 16.'* ]]; then
    fail '此回归需要 PostgreSQL 16。可将 PG16_BIN 指向其程序目录。'
fi

# 独立随机角色、密码和实例标记使另一个本地实例即使抢占端口也无法通过连接校验。
instance_values=$(python3 - <<'PY'
import secrets
import socket

with socket.socket() as listener:
    listener.bind(("127.0.0.1", 0))
    port = listener.getsockname()[1]
print(port, f"zy_flyway_{secrets.token_hex(8)}", secrets.token_hex(24), secrets.token_hex(16))
PY
)
read -r db_port db_user db_password instance_nonce <<< "$instance_values"
mkdir -- "$socket_dir" "$work_dir/home"
run_pg initdb -D "$data_dir" -E UTF8 --no-locale -U "$db_admin" --auth-host=reject --auth-local=trust >/dev/null

# Flyway JDBC 使用固定的 IPv4 回环地址。只有本轮迁移角色能通过 SCRAM TCP 认证。
cat >> "$data_dir/postgresql.conf" <<CONF
listen_addresses = '127.0.0.1'
port = $db_port
unix_socket_directories = '$socket_dir'
unix_socket_permissions = 0700
password_encryption = 'scram-sha-256'
zy.flyway_trial = '$instance_nonce'
CONF
printf 'local all %s trust\nlocal all %s scram-sha-256\nhost all %s 127.0.0.1/32 scram-sha-256\n' \
    "$db_admin" "$db_user" "$db_user" > "$data_dir/pg_hba.conf"
if ! run_pg pg_ctl -D "$data_dir" -l "$work_dir/server.log" -w start >/dev/null; then
    tail -n 20 "$work_dir/server.log" >&2
    fail '临时 PostgreSQL 启动失败。'
fi
[[ $(sql postgres -Atc "SELECT current_setting('data_directory') = '$data_dir'
    AND current_setting('listen_addresses') = '127.0.0.1' AND inet_server_addr() IS NULL") == t ]] \
    || fail '私有套接字连接目标与本轮临时 PostgreSQL 身份不一致。'

# 仅 --run 的分支验证需要创建自有数据库，主回归角色只拥有明确创建的数据库。
role_attributes=NOSUPERUSER
if [[ $# -gt 0 ]]; then
    role_attributes='NOSUPERUSER CREATEDB'
fi
sql postgres <<SQL
CREATE ROLE $db_user LOGIN $role_attributes PASSWORD '$db_password';
SQL

create_database() {
    client createdb --maintenance-db=postgres --owner="$db_user" "$1"
    verify_target "$1"
}

jdbc_url() {
    printf 'jdbc:postgresql://127.0.0.1:%s/%s?sslmode=disable&connectTimeout=5' "$db_port" "$1"
}

# --run 只把本轮连接信息交给可信测试入口，保留其退出状态及统一清理。
if [[ $# -gt 0 ]]; then
    shift
    create_database "$scenario_db"
    env -i PATH="$PATH" HOME="$work_dir/home" LC_ALL=C.UTF-8 FLYWAY_BIN="${FLYWAY_BIN:-}" \
        ZY_TEST_JDBC_URL="$(jdbc_url "$scenario_db")" ZY_TEST_DB_USER="$db_user" \
        ZY_TEST_DB_PASSWORD="$db_password" ZY_TEST_PG_SOCKET="$socket_dir" ZY_TEST_PG_PORT="$db_port" \
        ZY_TEST_DB_NAME="$scenario_db" ZY_TEST_PG_BIN="$postgres_bin" ZY_TEST_WORK_DIR="$work_dir" \
        ZY_TEST_INSTANCE_NONCE="$instance_nonce" "$@"
    exit 0
fi

new_db=zy_flyway_new
upgrade_db=zy_flyway_upgrade
restore_db=zy_flyway_restore
comparison_db=zy_flyway_schema_reference
baseline_version=1
# 以当前主建表引用顺序为准，使历史升级结束后的结构与当前初始化一致。
migrations=(
    '打印模板_20261216.sql'
    '成品SKU_20261217.sql'
    '成品SKU编码维护_20261217.sql'
    '成品SKU自动编码规则_20261217.sql'
    '套装规格启停_20261217.sql'
    '自主订单_20261217.sql'
    '自主订单审批_20261218.sql'
    '公共订单调整_20261219.sql'
    '订单调整任务人员交接_20261221.sql'
    '公共订单调整任务结案_20261221.sql'
    '公共订单调整替代单_20261221.sql'
    '统一投产来源_20261221.sql'
    '生产计划工作台_20261221.sql'
    '自主投产分项来源_20261221.sql'
    '自主投产物料需求_20261221.sql'
    '生产任务执行_20261221.sql'
)
latest_version=$((baseline_version + ${#migrations[@]}))
flyway_bin=$(command -v -- "${FLYWAY_BIN:-flyway}") || fail '请用 FLYWAY_BIN 指定 Flyway Community CLI。'
flyway_bin=$(realpath -- "$flyway_bin")
[[ -x $flyway_bin ]] || fail 'Flyway CLI 不可执行。'

# 安装路径为可信 CLI，避免读当前用户的 HOME 与工作目录配置，显式关闭联网更新检查。
flyway_cli() (
    cd -- "$work_dir"
    env -i PATH="$PATH" HOME="$work_dir/home" LC_ALL=C.UTF-8 \
        JAVA_ARGS="-Duser.home=$work_dir/home" FLYWAY_PASSWORD="$db_password" \
        "$flyway_bin" -skipCheckForUpdate -configFiles="$work_dir/flyway.conf" "$@"
)

# 所有 JDBC 操作都先核对目标，并明确指定实例、角色、迁移位置和校验策略。
flyway_db() {
    local database=$1
    shift
    verify_target "$database"
    flyway_cli -url="$(jdbc_url "$database")" -user="$db_user" -locations="filesystem:$work_dir/migrations" \
        -schemas=public -defaultSchema=public -createSchemas=false -table=flyway_schema_history \
        -baselineOnMigrate=false -validateOnMigrate=true -validateMigrationNaming=true -failOnMissingLocations=true \
        -outOfOrder=false -placeholderReplacement=false -cleanDisabled=true "$@"
}

# 初始化、备份和恢复均使用库所有者，匹配新旧两个数据库的对象与权限归属。
owner_client() {
    local program=$1
    shift
    env -i PATH=/usr/bin:/bin LC_ALL=C.UTF-8 PGPASSWORD="$db_password" PGPASSFILE="$work_dir/no-password-file" \
        "$postgres_bin/$program" --host="$socket_dir" --port="$db_port" --username="$db_user" --no-password "$@"
}

owner_sql() {
    local database=$1
    shift
    owner_client psql --dbname="$database" -Xq -v ON_ERROR_STOP=1 "$@"
}

initialize_database() {
    local database=$1
    local file=$2
    if ! owner_sql "$database" --file="$file" >"$work_dir/initialize.log" 2>&1; then
        tail -n 30 "$work_dir/initialize.log" >&2
        fail "数据库初始化失败：$database ($file)"
    fi
}

schema_snapshot() {
    # 按 pg_dump 的整库语义保留预置 public 权限，另建库时也使用相同的 PostgreSQL 默认权限。
    # 仅排除 Flyway 自身元数据和 pg_dump 随机生成的 \restrict 值，保留 DDL、归属及权限差异。
    owner_client pg_dump --schema-only --exclude-table=public.flyway_schema_history "$1" \
        | sed '/^\\restrict /d; /^\\unrestrict /d'
}

assert_same() {
    if ! cmp -s -- "$1" "$2"; then
        diff -u -- "$1" "$2" > "$work_dir/differences.log" || true
        head -n 80 "$work_dir/differences.log" >&2
        fail "$3"
    fi
}

mkdir -- "$work_dir/baseline" "$work_dir/migrations"
: > "$work_dir/flyway.conf"
flyway_version=$(flyway_cli -v) || fail '无法读取 Flyway CLI 版本。'
edition_pattern='Flyway (OSS|Community) Edition [0-9]+\.[0-9]+\.[0-9]+'
[[ $flyway_version =~ $edition_pattern ]] || fail '请使用 Flyway Community CLI。'
printf '%s\n' "$BASH_REMATCH"

# 仅复制上述源脚本。去掉独立的外层事务行，由 Flyway 统一提交 SQL 和迁移记录。
# 固定脚本以独占行的 BEGIN; 和 COMMIT; 包裹 SQL。出现 psql 指令或该形态之外的外层内容即停止。
for index in "${!migrations[@]}"; do
    migration=${migrations[index]}
    version=$((index + baseline_version + 1))
    if ! awk '
        /^[[:space:]]*\\/ { exit 1 }
        toupper($0) ~ /^[[:space:]]*BEGIN;[[:space:]]*$/ {
            if (begins || commits) exit 1
            begins++
            next
        }
        toupper($0) ~ /^[[:space:]]*COMMIT;[[:space:]]*$/ {
            if (begins != 1 || commits) exit 1
            commits++
            next
        }
        (!begins || commits) && $0 !~ /^[[:space:]]*(--.*)?$/ { exit 1 }
        { print }
        END { if (begins != 1 || commits != 1) exit 1 }
    ' "$repo_dir/sql/$migration" >"$work_dir/migrations/V${version}__${migration}"; then
        fail "迁移不符合本次事务转换规则：$migration"
    fi
done

# 历史初始化必须读取同一提交的所有引用，包括两个框架 SQL。
git -C "$repo_dir" archive "$baseline" -- sql \
    RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_vue.sql \
    RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_workflow.sql | tar -xf - -C "$work_dir/baseline"

create_database "$new_db"
initialize_database "$new_db" "$repo_dir/sql/初始化ERP开发库.sql"
# 最新初始化包含 psql 专用的 \set 和 \ir。真实初始化成功后再显式登记当前版本，避免重放已初始化增量。
flyway_db "$new_db" -baselineVersion="$latest_version" -baselineDescription=ERP_current_psql_bootstrap baseline
flyway_db "$new_db" migrate
flyway_db "$new_db" validate
[[ $(owner_sql "$new_db" -Atc "SELECT string_agg(version || ':' || type || ':' || success, ',' ORDER BY installed_rank)
    FROM flyway_schema_history") == "$latest_version:BASELINE:true" ]] \
    || fail '当前初始化库的 Flyway 历史应只有最新基线。'
schema_snapshot "$new_db" > "$work_dir/new.schema"
printf '当前 ERP 空库初始化、Flyway 登记及校验通过。\n'

create_database "$upgrade_db"
initialize_database "$upgrade_db" "$work_dir/baseline/sql/初始化ERP开发库.sql"
# 用真正的旧版订单表和依赖档案生成一张历史订单，覆盖升版后业务快照保留。
owner_sql "$upgrade_db" <<'SQL'
WITH new_customer AS (
    INSERT INTO customer_master (customer_name, sales_representative_id)
    VALUES ('Flyway 合成测试客户', (SELECT min(user_id) FROM sys_user))
    RETURNING customer_id, sales_representative_id
)
INSERT INTO biz_customer_order (order_no, customer_id, company_id, sales_id, created_by, status, document, demand, revision)
SELECT 'ZY-FLYWAY-HISTORY-001', customer_id, (SELECT min(company_id) FROM sys_company),
       sales_representative_id, sales_representative_id, 'approved',
       '{"testFixture":true,"po":"PO-FLYWAY-001","qty":18}', '[{"testFixture":true,"qty":35}]', 3
FROM new_customer;
SQL
menu_snapshot="COPY (SELECT to_jsonb(menu) - 'create_time' - 'update_time' FROM sys_menu menu ORDER BY menu_id) TO STDOUT"
order_snapshot="COPY (SELECT to_jsonb(ord), to_jsonb(cust) FROM biz_customer_order ord
    JOIN customer_master cust ON cust.customer_id = ord.customer_id WHERE ord.order_no = 'ZY-FLYWAY-HISTORY-001') TO STDOUT"
constraint_snapshot="COPY (SELECT rel.relname, con.conname, con.contype, con.convalidated, con.condeferrable, con.condeferred
    FROM pg_constraint con JOIN pg_class rel ON rel.oid = con.conrelid
    WHERE con.connamespace = 'public'::regnamespace ORDER BY rel.relname, con.conname) TO STDOUT"
owner_sql "$upgrade_db" -c "$menu_snapshot" > "$work_dir/before.menu"
# 仅允许原计划菜单按固定主键和权限更名。原始快照仍用于验收还原，其他字段逐一比较。
owner_sql "$upgrade_db" -c "COPY (SELECT CASE WHEN menu_id=1765100000000001001 AND perms='production:plan:list' AND menu_name='生产计划单'
    THEN jsonb_set(to_jsonb(menu),'{menu_name}',to_jsonb('生产计划工作台'::text)) ELSE to_jsonb(menu) END - 'create_time' - 'update_time'
    FROM sys_menu menu ORDER BY menu_id) TO STDOUT" > "$work_dir/expected.menu"
owner_sql "$upgrade_db" -c "$order_snapshot" > "$work_dir/before.order"
owner_sql "$upgrade_db" -c "$constraint_snapshot" > "$work_dir/before.constraints"
[[ -s $work_dir/before.menu && -s $work_dir/before.order ]] || fail '旧基线的菜单或合成订单缺失。'
schema_snapshot "$upgrade_db" > "$work_dir/before.schema"
owner_client pg_dump --format=custom --file="$work_dir/before.dump" "$upgrade_db"

flyway_db "$upgrade_db" -baselineVersion="$baseline_version" -baselineDescription=ERP_before_SKU_order baseline
flyway_db "$upgrade_db" migrate
flyway_db "$upgrade_db" validate

# 逐版本核对迁移历史，确保每份增量已实际执行且均有可供 validate 校验的校验值。
[[ $(owner_sql "$upgrade_db" -Atc "SELECT array_agg(version::int ORDER BY installed_rank) = ARRAY(SELECT generate_series($baseline_version, $latest_version))
    AND bool_and(success AND CASE WHEN installed_rank = 1 THEN type = 'BASELINE' AND checksum IS NULL
        ELSE type = 'SQL' AND checksum IS NOT NULL END) FROM flyway_schema_history") == t ]] \
    || fail '旧库迁移历史缺失、顺序错误或校验值未登记。'

schema_snapshot "$upgrade_db" > "$work_dir/upgrade.schema"
assert_same "$work_dir/new.schema" "$work_dir/upgrade.schema" '空库与历史升级后的结构不同。'
owner_sql "$new_db" -c "$menu_snapshot" > "$work_dir/new.menu"
owner_sql "$upgrade_db" -c "$menu_snapshot" > "$work_dir/upgrade.menu"
assert_same "$work_dir/new.menu" "$work_dir/upgrade.menu" '空库与历史升级后的菜单内容不同。'
# 存量菜单也应保持，避免新库和老库恰好运行同一错误增量却呈现一致结果。
LC_ALL=C sort "$work_dir/expected.menu" > "$work_dir/before.sorted-menu"
LC_ALL=C sort "$work_dir/upgrade.menu" > "$work_dir/upgrade.sorted-menu"
LC_ALL=C comm -23 "$work_dir/before.sorted-menu" "$work_dir/upgrade.sorted-menu" > "$work_dir/missing.menu"
[[ ! -s $work_dir/missing.menu ]] || fail '迁移修改或丢失了历史菜单。'
owner_sql "$upgrade_db" -c "$order_snapshot" > "$work_dir/upgrade.order"
assert_same "$work_dir/before.order" "$work_dir/upgrade.order" '升级修改或丢失了历史订单及客户快照。'

# 与新库结果相等之外，直接校验关键业务对象、启用权限、编码方式和草稿状态。
owner_sql "$upgrade_db" <<'SQL'
DO $$
BEGIN
    IF to_regclass('public.sys_business_print_template') IS NULL OR to_regclass('public.rd_style_sku') IS NULL
        OR to_regclass('public.rd_style_sku_code_registry') IS NULL OR to_regclass('public.rd_style_set_sku_serial') IS NULL
        OR to_regclass('public.rd_style_sku_candidate') IS NULL OR to_regclass('public.biz_self_order') IS NULL THEN
        RAISE EXCEPTION '升级后缺少打印模板、SKU 或自主订单对象';
    END IF;
    IF EXISTS (
        SELECT required.permission FROM unnest(ARRAY[
            'system:print-template:list', 'order:self-order:list', 'order:self-order:submit',
            'order:self-order:review', 'order:self-order:unapprove'
        ]) AS required(permission)
        LEFT JOIN sys_menu menu ON menu.perms = required.permission AND menu.status = '0'
        GROUP BY required.permission HAVING count(menu.menu_id) <> 1
    ) THEN
        RAISE EXCEPTION '打印模板或自主订单权限缺失或重复';
    END IF;
    IF NOT EXISTS (SELECT FROM sys_config WHERE config_key = 'rd.style.sku.codeMode' AND config_value = 'sequence') THEN
        RAISE EXCEPTION 'SKU 默认编码方式不正确';
    END IF;
END $$;
-- 使用实际 INSERT 验证旧公司可新建自主订单，默认值由数据库提供。测试新增随事务回滚。
BEGIN;
DO $$
DECLARE new_status text;
BEGIN
    INSERT INTO biz_self_order (order_no, company_id, target_date, document, created_by)
    SELECT 'ZY-FLYWAY-NEW-001', company_id, DATE '2026-12-31', '{"testFixture":true}', created_by
    FROM biz_customer_order WHERE order_no = 'ZY-FLYWAY-HISTORY-001'
    RETURNING status INTO STRICT new_status;
    IF new_status IS DISTINCT FROM 'draft' THEN
        RAISE EXCEPTION '自主订单默认状态不正确：%', new_status;
    END IF;
END $$;
ROLLBACK;
SQL
printf '旧库接管并实际执行 %s 份增量，结构和菜单与当前空库初始化结果一致，历史订单完整。\n' "${#migrations[@]}"

history_snapshot='COPY (SELECT * FROM flyway_schema_history ORDER BY installed_rank) TO STDOUT'
owner_sql "$upgrade_db" -c "$history_snapshot" > "$work_dir/before-repeat.history"
flyway_db "$upgrade_db" migrate
owner_sql "$upgrade_db" -c "$history_snapshot" > "$work_dir/after-repeat.history"
assert_same "$work_dir/before-repeat.history" "$work_dir/after-repeat.history" '重复 migrate 产生了历史变更。'
schema_snapshot "$upgrade_db" > "$work_dir/after-repeat.schema"
owner_sql "$upgrade_db" -c "$menu_snapshot" > "$work_dir/after-repeat.menu"
owner_sql "$upgrade_db" -c "$order_snapshot" > "$work_dir/after-repeat.order"
assert_same "$work_dir/upgrade.schema" "$work_dir/after-repeat.schema" '重复 migrate 改变了库结构。'
assert_same "$work_dir/upgrade.menu" "$work_dir/after-repeat.menu" '重复 migrate 改变了菜单。'
assert_same "$work_dir/upgrade.order" "$work_dir/after-repeat.order" '重复 migrate 改变了历史订单。'

# 植入仅用于本轮的失败迁移，核对 Flyway 回滚故障前的 DDL 与 DML，且未写入失败版本。
failure_migration="$work_dir/migrations/V$((latest_version + 1))__trial_rollback.sql"
cat > "$failure_migration" <<'SQL'
ALTER TABLE biz_self_order ADD COLUMN flyway_trial_should_rollback boolean;
UPDATE biz_customer_order SET revision = 999 WHERE order_no = 'ZY-FLYWAY-HISTORY-001';
SELECT 1 / 0;
SQL
if flyway_db "$upgrade_db" migrate > "$work_dir/failed-migration.log" 2>&1; then
    fail '失败用增量意外成功。'
fi
if ! rg -q 'division by zero' "$work_dir/failed-migration.log"; then
    tail -n 30 "$work_dir/failed-migration.log" >&2
    fail '未得到预期的事务回滚故障。'
fi
rm -- "$failure_migration"
schema_snapshot "$upgrade_db" > "$work_dir/after-failure.schema"
owner_sql "$upgrade_db" -c "$history_snapshot" > "$work_dir/after-failure.history"
owner_sql "$upgrade_db" -c "$order_snapshot" > "$work_dir/after-failure.order"
assert_same "$work_dir/upgrade.schema" "$work_dir/after-failure.schema" '失败迁移未回滚结构变更。'
assert_same "$work_dir/before-repeat.history" "$work_dir/after-failure.history" '失败迁移写入了历史记录。'
assert_same "$work_dir/before.order" "$work_dir/after-failure.order" '失败迁移未回滚历史订单变更。'
flyway_db "$upgrade_db" validate
printf '重复 migrate 保留原迁移历史和结构，事务故障后的结构、数据和迁移历史完整。\n'

# 将原库的纯 SQL 结构载入比较库。PostgreSQL 16 重解析转储时会等价改写部分 CHECK 表达式，
# 因此用重解析一次后的完整结构与另一路 pg_restore 结果比较，保留两端的全部 CHECK 定义。
create_database "$comparison_db"
initialize_database "$comparison_db" "$work_dir/before.schema"
schema_snapshot "$comparison_db" > "$work_dir/reference.schema"

# 从升级前的二进制备份恢复到另一空库，验证原始约束、完整结构、存量数据及未接管状态。
create_database "$restore_db"
owner_client pg_restore --exit-on-error --dbname="$restore_db" "$work_dir/before.dump"
schema_snapshot "$restore_db" > "$work_dir/restored.schema"
owner_sql "$restore_db" -c "$menu_snapshot" > "$work_dir/restored.menu"
owner_sql "$restore_db" -c "$order_snapshot" > "$work_dir/restored.order"
owner_sql "$restore_db" -c "$constraint_snapshot" > "$work_dir/restored.constraints"
assert_same "$work_dir/reference.schema" "$work_dir/restored.schema" '恢复后的完整结构与历史基线不同。'
assert_same "$work_dir/before.constraints" "$work_dir/restored.constraints" '恢复后约束名称、类型或配置发生变化。'
assert_same "$work_dir/before.menu" "$work_dir/restored.menu" '恢复后的菜单与历史基线不同。'
assert_same "$work_dir/before.order" "$work_dir/restored.order" '恢复后的订单内容与历史基线不同。'
[[ $(owner_sql "$restore_db" -Atc "SELECT to_regclass('public.flyway_schema_history') IS NULL
    AND to_regclass('public.biz_self_order') IS NULL") == t ]] || fail '历史备份恢复库含有升级后的对象。'

# 实测恢复出的订单状态 CHECK 仍拒绝非法值，不能把其他 CHECK 报错当成预期结果。
owner_sql "$restore_db" <<'SQL'
DO $$
DECLARE failed_constraint text;
BEGIN
    UPDATE biz_customer_order SET status = 'test_invalid' WHERE order_no = 'ZY-FLYWAY-HISTORY-001';
    RAISE EXCEPTION '恢复后的订单状态约束允许非法值';
EXCEPTION WHEN check_violation THEN
    GET STACKED DIAGNOSTICS failed_constraint = CONSTRAINT_NAME;
    IF failed_constraint IS DISTINCT FROM 'biz_customer_order_status_check' THEN
        RAISE;
    END IF;
END $$;
SQL
printf '历史基线 %s 恢复通过。\n' "$baseline"
