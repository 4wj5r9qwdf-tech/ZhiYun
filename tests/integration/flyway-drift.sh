#!/usr/bin/env bash
# 文件版本：1.0.0
# 文件用途：验证迁移历史校验与实际列类型比对的区别。
# 功能目的：复现脚本未变但列被改动，以及事务内加列后回填失败。
# 设计思路：使用隔离库和合成行，分别检查迁移记录、表结构和数据。
# 实现方法：注入类型变化和非空约束异常，断言实际状态。
# 关键约束：仅由本轮隔离实例运行，不接受业务库连接串。
# 依赖与引用：tests/integration/flyway-order-upgrade.sh
# 初始开发人员：JY
# 初始开发时间：2026-12-19
# 当前责任人：JY
# 最近修改人员：JY
# AI辅助工具：Codex
# 最近修改时间：2026-12-19
# 修改标记：ZY-ERP-20261219-开发联调测试服务器
# 最近测试时间：2026-12-19
# 测试人员：JY
# 测试状态：Codex 执行。隔离 PostgreSQL 16 实测，结果见本轮记录。
# 测试范围与记录位置：tests/README.md
set -euo pipefail
if [[ $# == 0 ]]; then
    dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
    exec bash "$dir/flyway-order-upgrade.sh" --run bash "$dir/flyway-drift.sh" --isolated
fi
[[ $1 == --isolated && $ZY_TEST_DB_NAME == zy_flyway_scenario &&
   $ZY_TEST_WORK_DIR =~ ^/tmp/zy-flyway-order-upgrade\.[[:alnum:]]{8}$ &&
   -O $ZY_TEST_WORK_DIR && ! -L $ZY_TEST_WORK_DIR &&
   $ZY_TEST_INSTANCE_NONCE =~ ^[a-f0-9]{32}$ &&
   $ZY_TEST_DB_USER =~ ^zy_flyway_[a-f0-9]{16}$ ]]
[[ $ZY_TEST_PG_SOCKET == "$ZY_TEST_WORK_DIR/socket" && $ZY_TEST_PG_PORT =~ ^[0-9]+$ ]]
[[ $ZY_TEST_JDBC_URL == "jdbc:postgresql://127.0.0.1:$ZY_TEST_PG_PORT/$ZY_TEST_DB_NAME?sslmode=disable&connectTimeout=5" ]]
[[ $FLYWAY_BIN == /* && -x $FLYWAY_BIN ]] || { echo '请设置 FLYWAY_BIN 为 Flyway CLI 绝对路径。' >&2; exit 1; }
cd "$ZY_TEST_WORK_DIR"
[[ -S "$ZY_TEST_PG_SOCKET/.s.PGSQL.$ZY_TEST_PG_PORT" ]]
grep -Fxq "zy.flyway_trial = '$ZY_TEST_INSTANCE_NONCE'" data/postgresql.conf
mkdir changes
export FLYWAY_URL="$ZY_TEST_JDBC_URL" FLYWAY_USER="$ZY_TEST_DB_USER" FLYWAY_PASSWORD="$ZY_TEST_DB_PASSWORD" FLYWAY_LOCATIONS="filesystem:$PWD/changes" FLYWAY_CLEAN_DISABLED=true FLYWAY_OUT_OF_ORDER=false
sql() {
 PGSSLMODE=disable PGCONNECT_TIMEOUT=5 PGPASSWORD="$ZY_TEST_DB_PASSWORD" "$ZY_TEST_PG_BIN/psql" -XAtq -v ON_ERROR_STOP=1 -h 127.0.0.1 -p "$ZY_TEST_PG_PORT" -U "$ZY_TEST_DB_USER" -d "$ZY_TEST_DB_NAME" -c "$1"
}
[[ $(sql "select current_setting('zy.flyway_trial')") == "$ZY_TEST_INSTANCE_NONCE" ]]
# 先建立可信基准，保存原始列类型供实际结构比较。
cat > changes/V1__test.sql <<'SQL'
CREATE TABLE zy_test_order (id bigint primary key, qty integer NOT NULL);
INSERT INTO zy_test_order VALUES (1,35);
SQL
"$FLYWAY_BIN" -skipCheckForUpdate migrate
expected=$(sql "select data_type from information_schema.columns where table_schema='public' and table_name='zy_test_order' and column_name='qty'")
[[ $expected == integer ]]
# 故意绕过迁移改变列类型，验证仅检查历史不能发现这类差异。
sql "ALTER TABLE zy_test_order ALTER COLUMN qty TYPE text"
"$FLYWAY_BIN" -skipCheckForUpdate validate
actual=$(sql "select data_type from information_schema.columns where table_schema='public' and table_name='zy_test_order' and column_name='qty'")
[[ $actual == text && $actual != "$expected" ]]
echo "DRIFT confirmed: Flyway validation passed despite integer -> text"
# 回填异常必须连同加列一并回滚，历史中也不应留下成功记录。
echo 'ALTER TABLE zy_test_order ADD COLUMN new_qty int; UPDATE zy_test_order SET qty = NULL;' > changes/V2__fail.sql
if "$FLYWAY_BIN" -skipCheckForUpdate migrate >err 2>&1; then exit 1; fi
grep -q "SQL State .*23502" err
[[ $(sql "select qty from zy_test_order") == 35 ]]
[[ $(sql "select count(*) from information_schema.columns where table_name='zy_test_order' and column_name='new_qty'") == 0 ]]
[[ $(sql "select count(*) from flyway_schema_history where version='2'") == 0 ]]
echo 'FAILED MIGRATION rollback confirmed'
