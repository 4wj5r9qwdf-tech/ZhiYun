/*
 * 文件用途：验证仓库定位层级与同仓货位状态的并发校验。
 * 文件版本：1.0.0
 * 功能目的：避免将仓库提高到已无可用位置的层级。
 * 设计思路：两个真实 PostgreSQL 事务调用仓库和位置控制器，用数据库行锁确定提交顺序。
 * 实现方法：停用唯一货位并延后提交，确认仓库编辑在同一行锁等待后放行停用事务，再回读配置和货位状态。
 * 关键约束：只在独立初始化的临时 PostgreSQL 库中执行，身份与审计使用测试替身。
 * 依赖与引用：sql/初始化ERP开发库.sql；Docs/功能任务/ZY-ERP-20261104-库位管理.md
 * 初始开发人员：待确认（Codex 辅助）
 * 初始开发时间：2026-12-19
 * 当前责任人：待确认
 * 最近修改人员：待确认（Codex 辅助）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-仓库入库定位并发校验
 * 最近测试时间：2026-12-19
 * 测试人员：待确认（Codex 辅助验证）
 * 测试状态：隔离 PostgreSQL 双事务定向回归通过；真实账户操作未验证。
 * 测试范围与记录位置：本类记录仓库入库定位配置及货位启停的双事务断言。
 */
package org.dromara.web.controller;

import org.dromara.common.core.domain.R;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

@EnabledIfEnvironmentVariable(named = "ZY_WAREHOUSE_LOCK_TEST_DB", matches = "1")
class WarehouseInboundLocationLockTest {

    @Test
    void rechecksAvailableBinAfterConcurrentDisableCommits() throws Exception {
        var env = System.getenv();
        assertEquals("127.0.0.1", env.get("DB_HOST"));
        assertEquals("zy_accept", env.get("DB_NAME"));
        assertEquals("zy_local_only", env.get("DB_USER"));
        var dataSource = new DriverManagerDataSource(
            "jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT") + "/" + env.get("DB_NAME")
                + "?connectTimeout=5&socketTimeout=15", env.get("DB_USER"), env.get("DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        var warehouse = new WarehouseController(jdbc);
        var locations = new WarehouseLocationController(jdbc);
        var fixture = transactions.execute(tx -> fixture(jdbc));
        var edit = Map.<String, Object>of("warehouseId", fixture.warehouse(), "warehouseCode", fixture.code(),
            "warehouseName", "【测试】仓库定位", "inboundLocationLevel", 3, "status", "0");
        var releaseDisable = new CountDownLatch(1);
        var disablePid = new CompletableFuture<Integer>();
        var editPid = new CompletableFuture<Integer>();

        try (var workers = Executors.newFixedThreadPool(2)) {
            // 位置控制器已完成停用写入后继续占有仓库行锁，让编辑事务在停用提交前进入。
            var disabled = workers.submit(() -> asTestUser(() -> transactions.execute(tx -> {
                var result = locations.changeStatus(fixture.bin(), Map.of("locationStatus", "disabled"));
                assertTrue(R.isSuccess(result), result::getMsg);
                disablePid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                awaitCommit(releaseDisable);
                return result;
            })));
            Future<R<Void>> edited;
            try {
                int blocker = disablePid.get(8, TimeUnit.SECONDS);
                edited = workers.submit(() -> asTestUser(() -> transactions.execute(tx -> {
                    editPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return warehouse.edit(edit);
                })));
                awaitWarehouseLock(jdbc, blocker, editPid.get(8, TimeUnit.SECONDS));
            } finally {
                releaseDisable.countDown();
            }

            assertTrue(R.isSuccess(disabled.get(8, TimeUnit.SECONDS)));
            var rejected = edited.get(8, TimeUnit.SECONDS);
            // 两笔事务均已结束，检查另一连接读到的最终结果以及控制器拒绝原因。
            assertAll(
                () -> assertEquals("请先建立并启用对应层级的位置，再提高入库定位深度", rejected.getMsg()),
                () -> assertEquals(2, jdbc.queryForObject(
                    "SELECT inbound_location_level FROM inv_warehouse WHERE warehouse_id=?", Integer.class, fixture.warehouse())),
                () -> assertEquals("disabled", jdbc.queryForObject(
                    "SELECT location_status FROM inv_warehouse_location WHERE location_id=?", String.class, fixture.bin()))
            );

            // 重新启用同一货位后，使用同一仓库编辑入口仍能正常提高定位深度。
            assertTrue(R.isSuccess(asTestUser(() -> transactions.execute(tx ->
                locations.changeStatus(fixture.bin(), Map.of("locationStatus", "active"))))));
            assertTrue(R.isSuccess(asTestUser(() -> transactions.execute(tx -> warehouse.edit(edit)))));
            assertEquals(3, jdbc.queryForObject(
                "SELECT inbound_location_level FROM inv_warehouse WHERE warehouse_id=?", Integer.class, fixture.warehouse()));
        } finally {
            jdbc.update("DELETE FROM inv_warehouse_location WHERE warehouse_id=?", fixture.warehouse());
            jdbc.update("DELETE FROM inv_warehouse WHERE warehouse_id=?", fixture.warehouse());
        }
    }

    private static <T> T asTestUser(Supplier<T> operation) {
        // Mockito 静态替身按线程生效，各事务线程各自提供登录测试身份并隔离审计副作用。
        try (var login = mockStatic(LoginHelper.class); var audit = mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(1L);
            return operation.get();
        }
    }

    private static void awaitCommit(CountDownLatch release) {
        try {
            assertTrue(release.await(10, TimeUnit.SECONDS), "仓库编辑未在约定时间内进入行锁等待");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError("货位事务等待时被中断", ex);
        }
    }

    private static void awaitWarehouseLock(JdbcTemplate jdbc, int blocker, int blocked) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT ?=ANY(pg_blocking_pids(?))", Boolean.class, blocker, blocked))) return;
            Thread.sleep(20);
        }
        throw new AssertionError("仓库编辑未等待停用事务持有的 PostgreSQL 行锁");
    }

    private static Fixture fixture(JdbcTemplate jdbc) {
        String code = "QA-WH-" + UUID.randomUUID();
        long warehouse = jdbc.queryForObject("""
            INSERT INTO inv_warehouse(warehouse_code,warehouse_name,inbound_location_level)
            VALUES (?,'【测试】仓库定位',2) RETURNING warehouse_id
            """, Long.class, code);
        long zone = location(jdbc, warehouse, null, "ZONE", 1);
        long rack = location(jdbc, warehouse, zone, "RACK", 2);
        return new Fixture(warehouse, location(jdbc, warehouse, rack, "BIN", 3), code);
    }

    private static long location(JdbcTemplate jdbc, long warehouse, Long parent, String code, int level) {
        return jdbc.queryForObject("""
            INSERT INTO inv_warehouse_location(warehouse_id,parent_location_id,location_code,location_name,location_level)
            VALUES (?,?,?,'【测试】仓储位置',?) RETURNING location_id
            """, Long.class, warehouse, parent, code, level);
    }

    private record Fixture(long warehouse, long bin, String code) {}
}
