/*
 * 文件版本：1.0.0
 * 文件用途：验证款式删除保护自主订单和客户订单的历史款式与子款快照。
 * 功能目的：防止无 SKU 或已解除套装关联的款式被删除，留下无法回读或算料的订单。
 * 设计思路：隔离 PostgreSQL 验证历史快照与并发保存两种路径。
 * 实现方法：历史用例回滚，竞态用例使用两笔事务并核对数据库锁等待。
 * 关键约束：仅在专用测试库运行，提交的记录按本轮标识清理。
 * 依赖与引用：sql/初始化ERP开发库.sql、Docs/功能任务/ZY-ERP-20261217-自主订单.md。
 * 初始开发人员：Codex
 * 初始开发时间：2026-12-19
 * 当前责任人：待确认
 * 最近修改人员：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261217-自主订单，补历史款式引用与删除竞态回归。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex
 * 测试状态：隔离 PostgreSQL 及 Maven 回归通过。
 * 测试范围与记录位置：隔离 PostgreSQL 及 Maven Surefire 报告。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.CategoryAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ZY_SELF_ORDER_TEST_DB", matches = "1")
class StyleOrderSnapshotDeletionTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate transactions;
    private CategoryAccessService categories;

    @BeforeEach
    void configureIsolatedDatabase() {
        var env = System.getenv();
        assertTrue(Set.of("127.0.0.1", "localhost", "::1").contains(env.get("DB_HOST")));
        var datasource = new DriverManagerDataSource(
            "jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT") + "/" + env.get("DB_NAME")
                + "?connectTimeout=5&socketTimeout=15", env.get("DB_USER"), env.get("DB_PASSWORD"));
        jdbc = new JdbcTemplate(datasource);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(datasource));
        categories = mock(CategoryAccessService.class);
        doAnswer(call -> {
            ((StringBuilder) call.getArgument(0)).append("TRUE");
            return null;
        }).when(categories).appendScope(any(), anyList(), anyString(), nullable(CategoryAccessService.Scope.class));
        when(categories.categoryAllowed(anyLong())).thenReturn(true);
    }

    /** 两种订单均兼容数字和字符串 ID，历史子款已从现行套装移除，因而没有外键保护。 */
    @ParameterizedTest
    @CsvSource({"true,false", "true,true", "false,false", "false,true"})
    void preservesStylesReferencedOnlyByHistoricalOrderSnapshots(boolean selfOrder, boolean childSnapshot) {
        asUser(-1L, () -> transactions.execute(status -> {
            status.setRollbackOnly();
            String suffix = UUID.randomUUID().toString();
            long target = style("QA-HISTORY-" + suffix, "single");
            long unrelated = style("QA-UNUSED-" + suffix, "single");
            long parent = childSnapshot ? style("QA-PARENT-" + suffix, "separate") : target;
            String line = childSnapshot
                ? "{\"styleId\":\"" + parent + "\",\"configuration\":[{\"childId\":" + target + "}]}"
                : "{\"styleId\":\"" + target + "\",\"skuId\":null}";
            if (selfOrder) {
                jdbc.update("""
                    INSERT INTO biz_self_order(order_no,company_id,target_date,document,created_by)
                    VALUES (?, ?, CURRENT_DATE, ?::jsonb, -1)
                    """, "QA-" + suffix.substring(0, 20), company(), "{\"lines\":[" + line + "]}");
            } else {
                long order = OrderTestFixtures.approvedOrder(jdbc);
                jdbc.update("UPDATE biz_customer_order SET status='cancelled',document=?::jsonb WHERE id=?",
                    "{\"pos\":[{\"lines\":[" + line + "]}]}", order);
            }
            var styles = new StyleController(jdbc, categories, null);
            assertThrows(ServiceException.class, () -> styles.delete(target));
            assertEquals(1, countStyle(target));
            assertTrue(R.isSuccess(styles.delete(unrelated)));
            assertEquals(0, countStyle(unrelated));
            return null;
        }));
    }

    /** 验证先保存与先删除两种提交顺序，只有先取得款式事务锁的有效操作能完成。 */
    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void serializesStyleDeletionWithOrderSave(boolean selfOrder, boolean saveFirst) throws Exception {
        // 这组用例必须提交事务才能观察另一连接。可沿用仓库隔离库配置，其他临时库需显式启用。
        assumeTrue(("zy_accept".equals(System.getenv("DB_NAME")) && "zy_local_only".equals(System.getenv("DB_USER")))
            || "1".equals(System.getenv("ZY_STYLE_ORDER_LOCK_TEST_DB")), "使用隔离数据库后再启用提交式并发测试");
        String suffix = UUID.randomUUID().toString();
        long user = OrderTestFixtures.salesperson(jdbc);
        long customer = jdbc.queryForObject("""
            INSERT INTO customer_master(customer_name,sales_representative_id)
            VALUES ('【测试】款式并发保护',?) RETURNING customer_id
            """, Long.class, user);
        long style = style("QA-RACE-" + suffix, "single");
        long color = jdbc.queryForObject("""
            INSERT INTO base_color(color_code,color_name) VALUES (?,?) RETURNING color_id
            """, Long.class, "QA-" + suffix, "测试款式删除 " + suffix);
        long size = jdbc.queryForObject("INSERT INTO sys_size(name) VALUES ('测试订单保存尺码') RETURNING id", Long.class);
        jdbc.update("INSERT INTO rd_style_color(style_id,color_id) VALUES (?,?)", style, color);
        jdbc.update("INSERT INTO rd_style_size(style_id,size_id) VALUES (?,?)", style, size);
        long company = company();
        var styles = new StyleController(jdbc, categories, null);
        Supplier<R<?>> save = () -> saveOrder(selfOrder, style, color, size, user, customer, company, suffix);
        Supplier<R<?>> delete = () -> styles.delete(style);
        var lockOwner = new CompletableFuture<Integer>();
        var waiter = new CompletableFuture<Integer>();
        var release = new CountDownLatch(1);

        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> asUser(user, () -> transactions.execute(status -> {
                assertTrue(R.isSuccess((saveFirst ? save : delete).get()));
                lockOwner.complete(backendPid());
                awaitRelease(release);
                return null;
            })));
            Future<?> second;
            try {
                int blocker = lockOwner.get(8, TimeUnit.SECONDS);
                second = workers.submit(() -> asUser(user, () -> transactions.execute(status -> {
                    waiter.complete(backendPid());
                    var error = assertThrows(ServiceException.class, (saveFirst ? delete : save)::get);
                    assertTrue(error.getMessage().contains("款式"), error::getMessage);
                    return null;
                })));
                awaitAdvisoryLock(blocker, waiter.get(8, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
            first.get(8, TimeUnit.SECONDS);
            second.get(8, TimeUnit.SECONDS);
            int expected = saveFirst ? 1 : 0;
            assertEquals(expected, countStyle(style));
            String table = selfOrder ? "biz_self_order" : "biz_customer_order";
            assertEquals(expected, jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE created_by=?", Integer.class, user));
        } finally {
            jdbc.update("DELETE FROM biz_self_order WHERE created_by=?", user);
            jdbc.update("DELETE FROM biz_customer_order WHERE created_by=?", user);
            jdbc.update("DELETE FROM rd_style WHERE style_id=?", style);
            jdbc.update("DELETE FROM base_color WHERE color_id=?", color);
            jdbc.update("DELETE FROM sys_size WHERE id=?", size);
            jdbc.update("DELETE FROM customer_master WHERE customer_id=?", customer);
            jdbc.update("DELETE FROM sys_user_business_duty WHERE user_id=?", user);
            jdbc.update("DELETE FROM sys_user WHERE user_id=?", user);
        }
    }

    private R<?> saveOrder(boolean selfOrder, long style, long color, long size, long user, long customer, long company, String suffix) {
        var date = LocalDate.now();
        if (selfOrder) {
            var orders = new SelfOrderController(jdbc, categories, null, null);
            var line = new SelfOrderController.Line(style, "single:" + color + ":" + size, null, null, 2);
            return orders.save(new SelfOrderController.Input(null, null, company, date, date, "测试并发下单", "", List.of(line)));
        }
        var orders = new CustomerOrderController(jdbc, null, null, null, null, new StyleBomController(jdbc, categories), null);
        var line = new CustomerOrderController.Line(UUID.randomUUID(), style, color, size, null, 2, null, null);
        var po = new CustomerOrderController.Po("QA", date, date, null, "", "", null, List.of(line), List.of(), null);
        return orders.save(new CustomerOrderController.Input(null, null, "QA-" + suffix, null, customer,
            company, user, null, date, "", "", "", null, List.of(po), null, null));
    }

    private long style(String code, String mode) {
        return jdbc.queryForObject("""
            INSERT INTO rd_style(internal_code,style_name,category_id,create_by,production_mode)
            SELECT ?,'【测试】款式引用保护',category_id,-1,? FROM base_category ORDER BY category_id LIMIT 1
            RETURNING style_id
            """, Long.class, code, mode);
    }

    private long company() {
        return jdbc.queryForObject("SELECT company_id FROM sys_company WHERE status='0' AND del_flag='0' ORDER BY company_id LIMIT 1", Long.class);
    }

    private int countStyle(long id) {
        return jdbc.queryForObject("SELECT count(*) FROM rd_style WHERE style_id=?", Integer.class, id);
    }

    private int backendPid() {
        return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    private void awaitAdvisoryLock(int blocker, int blocked) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT ?=ANY(pg_blocking_pids(?))
                    AND EXISTS(SELECT 1 FROM pg_locks WHERE pid=? AND locktype='advisory' AND NOT granted)
                """, Boolean.class, blocker, blocked, blocked))) return;
            Thread.sleep(20);
        }
        fail("后发事务未等待款式事务锁");
    }

    private static void awaitRelease(CountDownLatch release) {
        try {
            assertTrue(release.await(12, TimeUnit.SECONDS), "先取得款式事务锁的操作未收到提交信号");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static <T> T asUser(long user, Supplier<T> operation) {
        try (var login = mockStatic(LoginHelper.class); var permissions = mockStatic(StpUtil.class);
             var spring = mockStatic(SpringUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(user);
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            return operation.get();
        }
    }
}
