#!/usr/bin/env bash
# 文件版本：1.0.0
# 文件用途：Flyway Community 多任务分支合并回归。
# 功能目的：实测迁移版本、共享字段及已应用脚本的检查边界。
# 设计思路：任务从同一基线分叉，在临时 Git 仓库真实合并，各场景使用独立 schema。
# 实现方法：执行 Flyway validate/migrate，核对具体报错、迁移历史及 PostgreSQL 实际结构。
# 关键约束：只在同目录启动器创建的回环临时数据库执行，无业务数据。退出后由启动器统一清理。
# 依赖与引用：flyway-order-upgrade.sh、../README.md、../../Docs/规范/开发规范.md。
# 初始开发人员：JY
# 初始开发时间：2026-12-19
# 当前责任人：JY
# 最近修改人员：JY
# AI辅助工具：Codex
# 最近修改时间：2026-12-19
# 修改标记：ZY-ERP-20261219-开发联调测试服务器，覆盖多分支合并及迁移校验。
# 最近测试时间：2026-12-19
# 测试人员：JY
# 测试状态：Codex 执行。Flyway Community 11.8.2 与隔离 PostgreSQL 16 多分支回归通过。
# 测试范围与记录位置：本脚本输出及 ../../Docs/规划/系统与流程/开发联调测试服务器.md。

set -euo pipefail
umask 077

fail() {
    printf '%s\n' "$*" >&2
    exit 1
}

[[ $# == 0 ]] || fail "用法：FLYWAY_BIN=/path/to/flyway bash ${0##*/}"
script=$(realpath -- "${BASH_SOURCE[0]}")
if [[ -z ${ZY_TEST_WORK_DIR:-} ]]; then
    exec bash "$(dirname -- "$script")/flyway-order-upgrade.sh" --run bash "$script"
fi

# 复用启动器的临时目录和实例标记。即使传入同名数据库，也须通过回环实例身份检查。
work_dir=${ZY_TEST_WORK_DIR:?}
db_name=zy_flyway_scenario
db_port=${ZY_TEST_PG_PORT:?}
db_user=${ZY_TEST_DB_USER:?}
[[ $work_dir =~ ^/tmp/zy-flyway-order-upgrade\.[[:alnum:]]{8}$ &&
   -O $work_dir && ! -L $work_dir &&
   ${ZY_TEST_PG_SOCKET:-} == "$work_dir/socket" &&
   -S "$work_dir/socket/.s.PGSQL.$db_port" &&
   $db_port =~ ^[0-9]{1,5}$ &&
   $db_user =~ ^zy_flyway_[a-f0-9]{16}$ &&
   ${ZY_TEST_DB_PASSWORD:-} =~ ^[a-f0-9]{48}$ &&
   ${ZY_TEST_DB_NAME:-} == "$db_name" ]] || fail '只允许使用启动器生成的临时 PostgreSQL。'
jdbc_url="jdbc:postgresql://127.0.0.1:$db_port/$db_name?sslmode=disable&connectTimeout=5"
[[ ${ZY_TEST_JDBC_URL:-} == "$jdbc_url" ]] || fail '测试 JDBC 地址与临时 PostgreSQL 不符。'
instance_nonce=$(sed -n "s/^zy\.flyway_trial = '\([a-f0-9]\{32\}\)'$/\1/p" "$work_dir/data/postgresql.conf")
[[ $instance_nonce =~ ^[a-f0-9]{32}$ ]] || fail '缺少临时 PostgreSQL 实例标记。'

query() {
    env -i PATH=/usr/bin:/bin LC_ALL=C.UTF-8 PGSSLMODE=disable PGCONNECT_TIMEOUT=5 \
        PGPASSWORD="$ZY_TEST_DB_PASSWORD" PGPASSFILE="$work_dir/no-password-file" \
        "${ZY_TEST_PG_BIN:?}/psql" --no-password -XqAt -v ON_ERROR_STOP=1 -F '|' \
        --host=127.0.0.1 --port="$db_port" --username="$db_user" --dbname="$db_name" -c "$1"
}

identity=$(query "SELECT concat_ws('|', current_database(), current_user, inet_server_addr(), inet_server_port(), current_setting('zy.flyway_trial', true))")
[[ $identity == "$db_name|$db_user|127.0.0.1|$db_port|$instance_nonce" ]] \
    || fail '当前回环连接未通过临时 PostgreSQL 实例身份检查。'
[[ $(query "SELECT count(*) FROM pg_namespace WHERE starts_with(nspname, 'fw_')") == 0 ]] \
    || fail '请使用启动器新建的测试库。'

flyway_bin=${FLYWAY_BIN:-}
if [[ -z $flyway_bin ]]; then
    flyway_bin=$(command -v flyway) || fail '请把 FLYWAY_BIN 指向本地 Flyway Community CLI。'
fi
flyway_bin=$(realpath -- "$flyway_bin")
[[ -x $flyway_bin ]] || fail 'Flyway CLI 路径不可执行。'

# Git 文件、提交及日志写入本轮临时目录，禁用个人 Git 配置和初始化模板。
workspace=$(mktemp -d "$work_dir/branches.XXXXXXXX")
git_repo="$workspace/git"
git_trial() {
    env -i PATH=/usr/bin:/bin LC_ALL=C.UTF-8 GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null \
        git -C "$git_repo" -c user.name='Migration Trial' -c user.email='migration-trial@example.invalid' "$@"
}
mkdir -- "$git_repo"
git_trial init -q --template= --initial-branch=main
cd -- "$git_repo"
mkdir -- migration
: > "$workspace/flyway.conf"

flyway() {
    # 固定 schema，禁用更新检查和 clean，保留默认 validateOnMigrate 和 outOfOrder 策略。
    env -i PATH="$PATH" LC_ALL=C.UTF-8 FLYWAY_PASSWORD="$ZY_TEST_DB_PASSWORD" \
        "$flyway_bin" -skipCheckForUpdate -cleanDisabled=true \
        -configFiles="$workspace/flyway.conf" -url="$jdbc_url" -user="$db_user" \
        -defaultSchema="$schema" -locations="filesystem:$git_repo/migration" "$@"
}

run_flyway() {
    local action=$1
    if ! flyway "$action" > "$workspace/flyway.log" 2>&1; then
        cat "$workspace/flyway.log" >&2
        fail "$schema 的 Flyway $action 未通过。"
    fi
}

expect_flyway_error() {
    local action=$1 pattern=$2
    if flyway "$action" > "$workspace/flyway.log" 2>&1 ||
       ! rg -qi -- "$pattern" "$workspace/flyway.log"; then
        cat "$workspace/flyway.log" >&2
        fail "$schema 的 Flyway $action 未返回预期错误 $pattern。"
    fi
    rg --color=never -im1 -- "$pattern" "$workspace/flyway.log"
}

# 统一比较完整的行或迁移历史。查询本身出错时，不能用空输出误判为通过。
expect_sql() {
    local expected=$1 statement=$2 actual
    actual=$(query "$statement") || fail "$schema 的数据库断言查询失败。"
    [[ $actual == "$expected" ]] || fail "$schema 的数据库断言失败，预期 [$expected]，实际 [$actual]。"
}

history() {
    query "SELECT row_to_json(h) FROM $schema.flyway_schema_history h ORDER BY installed_rank"
}

expect_versions() {
    local expected=$1
    expect_sql "$expected" "SELECT string_agg(version, ',' ORDER BY installed_rank)
        FROM $schema.flyway_schema_history WHERE version IS NOT NULL"
    expect_sql 0 "SELECT count(*) FROM $schema.flyway_schema_history WHERE NOT success"
}

order_structure() {
    local source_schema=$1
    # 仅比较样例业务对象。保留原列顺序和约束定义，移除隔离 schema 的名称差异。
    query "SELECT 'column', table_name,
            concat_ws('|', ordinal_position, column_name, data_type, is_nullable, column_default)
        FROM information_schema.columns
        WHERE table_schema = '$source_schema' AND table_name IN ('trial_order', 'trial_order_event')
        UNION ALL
        SELECT 'constraint', relation.relname,
            concat_ws('|', conname, replace(pg_get_constraintdef(constraint_row.oid), '$source_schema.', ''))
        FROM pg_constraint constraint_row
        JOIN pg_class relation ON relation.oid = constraint_row.conrelid
        JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
        WHERE namespace.nspname = '$source_schema' AND relation.relname IN ('trial_order', 'trial_order_event')
        UNION ALL
        SELECT 'index', tablename, replace(indexdef, '$source_schema.', '')
        FROM pg_indexes WHERE schemaname = '$source_schema' AND tablename IN ('trial_order', 'trial_order_event')
        ORDER BY 1, 2, 3"
}

order_data() {
    local source_schema=$1
    query "SELECT jsonb_agg(to_jsonb(o) ORDER BY id) FROM $source_schema.trial_order o;
        SELECT jsonb_agg(to_jsonb(e) ORDER BY order_id) FROM $source_schema.trial_order_event e"
}

# 用同一订单样例模拟旧记录。每个分支分别从基线创建，合并分支由 Git 生成。
cat > migration/V1__orders.sql <<'SQL'
CREATE TABLE trial_order (id bigint PRIMARY KEY, quantity integer NOT NULL);
INSERT INTO trial_order VALUES (1, 8);
SQL
git_trial add migration
git_trial commit -qm '建立合成订单基线'
git_trial branch baseline

task_branch() {
    local branch=$1 migration_file=$2
    git_trial switch -q -c "$branch" baseline
    cat > "migration/$migration_file"
    git_trial add "migration/$migration_file"
    git_trial commit -qm "$migration_file"
}

merge_tasks() {
    local combination=$1
    shift
    git_trial switch -q -c "$combination" baseline
    # 逐一合入两条独立分支。后合入仍成功才说明 Git 没有文本冲突。
    for branch in "$@"; do
        git_trial merge -q --no-ff --no-edit "$branch"
    done
}

task_branch task/sku V2__sku.sql <<'SQL'
ALTER TABLE trial_order ADD COLUMN sku_code text NOT NULL DEFAULT 'SKU-DEMO';
SQL
task_branch task/order-event V3__order_event.sql <<'SQL'
CREATE TABLE trial_order_event (
    order_id bigint PRIMARY KEY REFERENCES trial_order (id),
    event_type text NOT NULL
);
INSERT INTO trial_order_event VALUES (1, 'submitted');
SQL
# 即使 Git 先接入较高版本的任务，空库也应按版本号执行完整的迁移组合。
merge_tasks combined/normal task/order-event task/sku
schema=fw_normal
run_flyway migrate
run_flyway validate
expect_versions '1,2,3'
normal_history=$(history)
run_flyway migrate
[[ $(history) == "$normal_history" ]] || fail '重复迁移改动了已应用的历史记录。'
expect_sql '1|8|SKU-DEMO|submitted' "SELECT o.id, o.quantity, o.sku_code, e.event_type
    FROM $schema.trial_order o JOIN $schema.trial_order_event e ON e.order_id = o.id"
expect_sql 1 "SELECT count(*) FROM $schema.trial_order_event"
printf '正常组合通过：按 1、2、3 应用，重跑保留完整历史和合成订单。\n'

task_branch task/duplicate V2__duplicate.sql <<'SQL'
CREATE TABLE trial_duplicate (id bigint PRIMARY KEY);
SQL
schema=fw_duplicate
git_trial switch -q baseline
run_flyway migrate
baseline_history=$(history)
merge_tasks combined/duplicate task/sku task/duplicate
expect_flyway_error migrate 'Found more than one migration with version 2'
[[ $(history) == "$baseline_history" ]] || fail '重复版本修改了基线历史。'
expect_sql t "SELECT to_regclass('$schema.trial_duplicate') IS NULL AND NOT EXISTS (
    SELECT FROM information_schema.columns
    WHERE table_schema = '$schema' AND table_name = 'trial_order' AND column_name = 'sku_code'
)"
printf '重复版本被拦截：两条 V2 都未修改结构或迁移历史。\n'

task_branch task/text-reference V2__text_reference.sql <<'SQL'
ALTER TABLE trial_order ADD COLUMN source_reference text NOT NULL DEFAULT 'SRC-A';
SQL
task_branch task/numeric-reference V3__numeric_reference.sql <<'SQL'
ALTER TABLE trial_order ADD COLUMN rollback_probe integer;
ALTER TABLE trial_order ADD COLUMN source_reference bigint NOT NULL DEFAULT 100;
SQL
# 两条分支必须能各自通过。合并后先执行的 V2 保留，V3 内先新增的探针字段应一起回滚。
schema=fw_text_reference
git_trial switch -q task/text-reference
run_flyway migrate
expect_versions '1,2'
expect_sql 'SRC-A' "SELECT source_reference FROM $schema.trial_order"
schema=fw_numeric_reference
git_trial switch -q task/numeric-reference
run_flyway migrate
expect_versions '1,3'
expect_sql 100 "SELECT source_reference FROM $schema.trial_order"
merge_tasks combined/shared-column task/text-reference task/numeric-reference
schema=fw_shared_column
expect_flyway_error migrate 'column "source_reference".*already exists'
expect_versions '1,2'
expect_sql 'text|NO' "SELECT data_type, is_nullable FROM information_schema.columns
    WHERE table_schema = '$schema' AND table_name = 'trial_order' AND column_name = 'source_reference'"
expect_sql '8|SRC-A' "SELECT quantity, source_reference FROM $schema.trial_order"
expect_sql 0 "SELECT count(*) FROM information_schema.columns WHERE table_schema = '$schema'
    AND table_name = 'trial_order' AND column_name = 'rollback_probe'"
printf '不同版本改同字段：两个分支单测通过，组合时 V3 失败并回滚，V2 及原订单保留。\n'

git_trial switch -q -c task/edit-applied combined/normal
cat >> migration/V2__sku.sql <<'SQL'
ALTER TABLE trial_order ADD COLUMN edited_probe boolean;
SQL
git_trial commit -qam '修改已应用的 V2'
schema=fw_normal
expect_flyway_error validate 'Migration checksum mismatch for migration version 2'
expect_flyway_error migrate 'Migration checksum mismatch for migration version 2'
[[ $(history) == "$normal_history" ]] || fail '修改已应用脚本后迁移历史发生变化。'
expect_sql 0 "SELECT count(*) FROM information_schema.columns WHERE table_schema = '$schema'
    AND table_name = 'trial_order' AND column_name = 'edited_probe'"
printf '已应用脚本被修改：validate 和 migrate 均报 V2 校验值不符。\n'

# 使用独立 schema 模拟 V3 已部署之后，才合入编号更低的 V2。
git_trial switch -q task/order-event
schema=fw_late_lower_version
run_flyway migrate
expect_versions '1,3'
late_history=$(history)
git_trial switch -q combined/normal
expect_flyway_error validate 'Detected resolved migration not applied to database: 2'
expect_flyway_error migrate 'Detected resolved migration not applied to database: 2'
[[ $(history) == "$late_history" ]] || fail '较低版本晚合入后修改了迁移历史。'
expect_sql 0 "SELECT count(*) FROM information_schema.columns WHERE table_schema = '$schema'
    AND table_name = 'trial_order' AND column_name = 'sku_code'"
expect_sql 'submitted' "SELECT event_type FROM $schema.trial_order_event WHERE order_id = 1"
printf '低版本晚合入被拦截：默认策略下 V2 未应用，V3 和原历史保留。\n'

# V2 在此环境从未执行，用一个独立修订分支把相同变更顺延到 V4。
# 已应用 V2 的正常组合及其迁移文件保持原样。
late_sql=$(git_trial show task/sku:migration/V2__sku.sql)
task_branch task/late-sku V4__sku.sql <<< "$late_sql"
merge_tasks combined/reordered task/order-event task/late-sku
run_flyway migrate
run_flyway validate
expect_versions '1,3,4'
[[ $(history) == "$late_history"$'\n'* ]] || fail '顺延迁移改动了已有的 V1、V3 历史。'
normal_structure=$(order_structure fw_normal)
late_structure=$(order_structure "$schema")
[[ $late_structure == "$normal_structure" ]] || fail '顺延路径的列、约束或索引与正常组合不一致。'
normal_data=$(order_data fw_normal)
late_data=$(order_data "$schema")
[[ $late_data == "$normal_data" ]] || fail '顺延路径的订单或事件数据与正常组合不一致。'
printf '未执行的 V2 顺延为 V4 后验证通过：历史顺序为 1、3、4，结构与数据等价，原历史保留。\n'
