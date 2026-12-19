#!/usr/bin/env bash
# 文件版本：1.0.0
# 文件用途：成品 SKU、自主订单及同批打印模板的 PostgreSQL 升级回归。
# 功能目的：验证从合并前基线升级、重复执行同批迁移、从升级前备份恢复。
# 设计思路：固定旧版 Git 提交及增量顺序，每次运行创建独立实例。
# 实现方法：归档旧版 SQL 初始化开发库，备份后应用两遍增量并比较菜单，另建库验证恢复。
# 关键约束：以普通系统账号运行，PostgreSQL 16 仅监听本轮私有 Unix 套接字。
# 依赖与引用：../../sql/初始化ERP开发库.sql、../../sql/主建表.sql、../../Docs/功能任务/ZY-ERP-20261217-自主订单.md。
# 初始开发人员：待确认
# 初始开发时间：2026-12-19
# 当前责任人：待确认
# 最近修改人员：待确认
# AI辅助工具：Codex
# 最近修改时间：2026-12-19
# 修改标记：ZY-ERP-20261217-自主订单，保留隔离升级、重跑及恢复用例。
# 最近测试时间：2026-12-19
# 测试人员：待确认
# 测试状态：隔离 PostgreSQL 16 升级、重跑及恢复通过。
# 测试范围与记录位置：本脚本输出，涵盖旧基线初始化、七份增量、存量菜单和备份恢复。

set -euo pipefail

repo_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)
baseline=e42fe82f00f1b5ba10575fb197aa46be558563da
postgres_bin=${PG16_BIN:-/usr/lib/postgresql/16/bin}
upgrade_db=zy_sku_upgrade
restore_db=zy_sku_restored
db_user=zy_upgrade_test
db_port=5432

# 与该版本主建表的引入顺序一致；后续新增迁移不会自动进入此用例。
migrations=(
    '打印模板_20261216.sql'
    '成品SKU_20261217.sql'
    '成品SKU编码维护_20261217.sql'
    '成品SKU自动编码规则_20261217.sql'
    '套装规格启停_20261217.sql'
    '自主订单_20261217.sql'
    '自主订单审批_20261218.sql'
)

# 清空数据库环境，并阻止 libpq 回退读取当前系统账号的默认密码文件。
run_pg() {
    local program=$1
    shift
    env -i PATH=/usr/bin:/bin LC_ALL=C PGPASSFILE="$work_dir/no-password-file" "$postgres_bin/$program" "$@"
}

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

if [[ $EUID == 0 ]]; then
    fail '请使用普通系统账号运行此回归。'
fi
work_dir=$(mktemp -d /tmp/zy-sku-order-upgrade.XXXXXXXX)
data_dir="$work_dir/data"
socket_dir="$work_dir/socket"

cleanup() {
    local result=$?
    # 先停止本轮实例，确认停止后才移除数据目录和套接字。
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
for migration in "${migrations[@]}"; do
    [[ -f "$repo_dir/sql/$migration" ]] || fail "缺少迁移 $migration"
done

# 固定使用私有套接字目录。端口号只决定套接字文件名，各次运行可以并行使用。
client() {
    local program=$1
    shift
    run_pg "$program" --host="$socket_dir" --port="$db_port" --username="$db_user" --no-password "$@"
}

sql() {
    local database=$1
    shift
    client psql --dbname="$database" -Xq -v ON_ERROR_STOP=1 "$@"
}

apply_file() {
    local file=$1
    if ! sql "$upgrade_db" --file="$file" >"$work_dir/sql.log" 2>&1; then
        tail -n 30 "$work_dir/sql.log" >&2
        fail "执行 SQL 失败：$file"
    fi
}

mkdir -m 700 -- "$socket_dir" "$work_dir/baseline"
# 旧版初始化通过 \ir 载入同版本的项目迁移和两份框架 SQL。
git -C "$repo_dir" archive "$baseline" -- sql \
    RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_vue.sql \
    RuoYi-Vue-Plus/script/sql/postgres/postgres_ry_workflow.sql | tar -xf - -C "$work_dir/baseline"
run_pg initdb -D "$data_dir" -E UTF8 --no-locale -U "$db_user" --auth-host=reject --auth-local=trust >/dev/null
if ! run_pg pg_ctl -D "$data_dir" -l "$work_dir/server.log" -w start \
    -o "-c listen_addresses='' -k '$socket_dir' -p $db_port -c unix_socket_permissions=0700" >/dev/null; then
    tail -n 30 "$work_dir/server.log" >&2
    fail '临时 PostgreSQL 启动失败。'
fi
[[ $(sql postgres -Atc "SELECT current_setting('listen_addresses') = '' AND inet_server_addr() IS NULL") == t ]] \
    || fail '临时 PostgreSQL 必须仅使用 Unix 套接字。'

# 用升级前的菜单主键和权限检查存量条目仍在，保存升级前备份用于另库恢复。
client createdb --maintenance-db=postgres "$upgrade_db"
apply_file "$work_dir/baseline/sql/初始化ERP开发库.sql"
sql "$upgrade_db" -c 'CREATE TABLE sku_upgrade_original_menu AS SELECT menu_id, perms FROM sys_menu'
client pg_dump --format=custom --file="$work_dir/before.dump" "$upgrade_db"
menu_snapshot='COPY (SELECT menu_id, parent_id, perms, visible, status FROM sys_menu ORDER BY menu_id) TO STDOUT'
sql "$upgrade_db" -c "$menu_snapshot" >"$work_dir/before.menu"

for pass in 1 2; do
    for migration in "${migrations[@]}"; do
        apply_file "$repo_dir/sql/$migration"
    done
    sql "$upgrade_db" <<'SQL'
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM sku_upgrade_original_menu)
        OR EXISTS (SELECT menu_id, perms FROM sku_upgrade_original_menu EXCEPT SELECT menu_id, perms FROM sys_menu)
    THEN
        RAISE EXCEPTION '升级后缺少存量菜单或原权限';
    END IF;
    IF to_regclass('sys_business_print_template') IS NULL OR to_regclass('rd_style_sku') IS NULL
        OR to_regclass('rd_style_sku_code_registry') IS NULL OR to_regclass('rd_style_set_sku_serial') IS NULL
        OR to_regclass('rd_style_sku_candidate') IS NULL OR to_regclass('biz_self_order') IS NULL
    THEN
        RAISE EXCEPTION '升级后缺少打印模板、SKU 或自主订单对象';
    END IF;
    -- 权限必须随迁移启用且唯一，不能因缺少父菜单静默跳过。
    IF EXISTS (
        SELECT required.permission FROM unnest(ARRAY[
            'system:print-template:list', 'order:self-order:list', 'order:self-order:submit',
            'order:self-order:review', 'order:self-order:unapprove'
        ]) AS required(permission)
        LEFT JOIN sys_menu menu ON menu.perms = required.permission AND menu.status = '0'
        GROUP BY required.permission
        HAVING count(menu.menu_id) <> 1
    ) THEN
        RAISE EXCEPTION '打印模板或自主订单权限缺失或重复';
    END IF;
    -- 核对编码配置和订单状态默认值，覆盖仅检查表是否存在无法发现的缺失。
    IF NOT EXISTS (SELECT FROM sys_config WHERE config_key = 'rd.style.sku.codeMode' AND config_value = 'sequence')
        OR NOT EXISTS (
            SELECT FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'biz_self_order' AND column_name = 'status'
              AND is_nullable = 'NO' AND column_default = quote_literal('draft') || '::character varying'
        )
    THEN
        RAISE EXCEPTION '成品 SKU 默认编码方式或自主订单默认草稿状态不正确';
    END IF;
END $$;
SQL
    sql "$upgrade_db" -c "$menu_snapshot" >"$work_dir/pass-$pass.menu"
    printf '第 %s 遍迁移通过，保留存量菜单和权限。\n' "$pass"
done
cmp -s "$work_dir/pass-1.menu" "$work_dir/pass-2.menu" || fail '重复应用增量后菜单内容发生变化。'

# 在同一临时实例的另一个数据库恢复，核对旧菜单内容和新增对象均回到升级前状态。
client createdb --maintenance-db=postgres "$restore_db"
client pg_restore --exit-on-error --dbname="$restore_db" "$work_dir/before.dump"
[[ $(sql "$restore_db" -Atc "SELECT to_regclass('sys_business_print_template') IS NULL
    AND to_regclass('biz_self_order') IS NULL AND to_regclass('rd_style_sku') IS NULL") == t ]] \
    || fail '恢复结果中出现了增量迁移新增的表。'
sql "$restore_db" -c "$menu_snapshot" >"$work_dir/restored.menu"
cmp -s "$work_dir/before.menu" "$work_dir/restored.menu" || fail '恢复后的菜单与升级前备份不一致。'
printf '基线 %s 的升级、重跑及备份恢复均通过。\n' "$baseline"
