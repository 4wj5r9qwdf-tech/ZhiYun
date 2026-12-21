/*
 * 文件版本：1.0.0
 * 文件用途：隔离验证订单调整处理任务的交接登记、撤销和后续派发。
 * 功能目的：验证真实 PostgreSQL 关系、委派权限、同事务回滚及历史责任保留。
 * 设计思路：用临时实例中的合成单据，权限、审计和消息发送使用测试替身。
 * 实现方法：复用临时数据库标记和事务外壳，调用登记及调整单派发的实际服务实现。
 * 关键约束：仅向有本次隔离实例标记的测试数据库写入。
 * 依赖与引用：OrderAdjustmentHandover、tests/integration/order-adjustment-upgrade.sh。
 * 初始开发人员：JY；初始开发时间：2026-12-21。
 * 当前责任人：JY；最近修改人员：JY；最近修改时间：2026-12-21。
 * AI辅助工具：Codex。
 * 修改标记：ZY-ERP-20261221-公共订单调整人员交接。
 * 最近测试时间：待测；测试人员：JY；测试状态：待隔离库验证。
 * 测试范围与记录位置：本测试及公共订单调整交付记录。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.system.service.ISysMessageService;
import org.dromara.system.service.ISysPermissionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.dromara.web.service.OrderAdjustmentSource.Type.CUSTOMER_ORDER;
import static org.dromara.web.service.OrderAdjustmentSource.Type.SELF_ORDER;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ZY_TEST_INSTANCE_NONCE", matches = ".+")
class OrderAdjustmentHandoverTest {
    private static final String HANDLE = "order:order-adjustment:handle";
    private static final String LIST = "order:order-adjustment:list";
    private static final String APPROVE = "order:order-adjustment:approve";
    private static final String CUSTOMER_LIST = "order:customer-order:list";
    private static final String PLAN = "PRODUCTION_PLAN";

    /** 原制单人失效后登记真实接手人，后续任务先查交接，接手人撤权时继续走兜底。 */
    @Test
    void registersAndUsesHandoverForLaterTasksWithoutTouchingPastOwnership() {
        withDb(test -> {
            var input = new OrderAdjustmentHandover.Registration(test.next, null, "【测试】经确认接手");
            assertTrue(test.handover.read(test.task).canRegister());
            var registered = test.tx.execute(tx -> test.handover.register(test.task, input));
            assertNotNull(registered.id());
            assertEquals("【测试】原制单人", registered.predecessorName());
            assertEquals("【测试】接手人", registered.successorName());
            assertEquals(test.next, test.owner());
            assertEquals(registered, test.tx.execute(tx -> test.handover.register(test.task, input)));
            verify(test.messages, times(1)).storeUsers(eq(List.of(test.next)), any());

            // 相同数字主键在不同来源、目标或前任时不能命中。
            assertNull(test.handover.effectiveHandover(new OrderAdjustmentAssignee.AssignmentContext(
                SELF_ORDER, test.order, PLAN, test.plan, test.previous)));
            assertNull(test.handover.effectiveHandover(new OrderAdjustmentAssignee.AssignmentContext(
                CUSTOMER_ORDER, test.order + 1, PLAN, test.plan, test.previous)));
            assertNull(test.handover.effectiveHandover(new OrderAdjustmentAssignee.AssignmentContext(
                CUSTOMER_ORDER, test.order, "PRODUCTION_TASK", test.plan, test.previous)));
            assertNull(test.handover.effectiveHandover(new OrderAdjustmentAssignee.AssignmentContext(
                CUSTOMER_ORDER, test.order, PLAN, test.plan, test.operator)));

            assertEquals(test.next, test.assignees.findOwner(test.source(), test.previous, PLAN, test.plan));
            when(test.permissions.getMenuPermission(test.next)).thenReturn(Set.of(LIST));
            assertNull(test.assignees.findOwner(test.source(), test.previous, PLAN, test.plan));
            when(test.permissions.getMenuPermission(test.next)).thenReturn(Set.of(LIST, HANDLE));

            // 通过下游处理的真实任务生成功能验证后续调整会写入接手人。
            long adjustment = test.adjustment();
            var impact = new OrderAdjustmentImpact.Impact(PLAN, Long.toString(test.plan), "QA-PLAN", "confirmed",
                OrderAdjustmentImpact.TASK, "【测试】处理", Long.toString(test.previous), List.of());
            test.tx.executeWithoutResult(tx -> test.impacts.apply(adjustment, test.source(), List.of(impact), false, false));
            assertEquals(test.next, test.jdbc.queryForObject(
                "SELECT owner_id FROM biz_order_adjustment_task WHERE adjustment_id=?", Long.class, adjustment));

            // 已办结任务仍可取消以后自动指派的登记，既有任务保持原结案和责任人。
            test.jdbc.update("UPDATE biz_order_adjustment_task SET status='DONE',resolution='【测试】已办结' WHERE id=?", test.task);
            assertEquals(registered, test.handover.read(test.task));
            long id = Long.parseLong(registered.id());
            assertThrows(ServiceException.class, () -> test.tx.executeWithoutResult(tx -> test.handover.revoke(test.task, id + 1)));
            test.tx.executeWithoutResult(tx -> test.handover.revoke(test.task, id));
            assertFalse(test.handover.read(test.task).canRegister());
            assertNull(test.assignees.findOwner(test.source(), test.previous, PLAN, test.plan));
            assertEquals(test.next, test.owner());
            assertEquals(test.operator, test.jdbc.queryForObject(
                "SELECT revoked_by FROM biz_order_adjustment_handover WHERE id=?", Long.class, id));
        });
    }

    /** 缺少授权或实际数据范围不能读写，过期指派和消息失败均不能留下有效交接。 */
    @Test
    void rejectsOutOfScopeAndRollsBackFailedAssignment() {
        withDb(test -> {
            var input = new OrderAdjustmentHandover.Registration(test.next, null, "【测试】经确认接手");
            when(test.permissions.getMenuPermission(test.operator)).thenReturn(Set.of(LIST, HANDLE, APPROVE, CUSTOMER_LIST));
            assertThrows(ServiceException.class, () -> test.handover.read(test.task));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.handover.register(test.task, input)));
            when(test.permissions.getMenuPermission(test.operator)).thenReturn(Set.of(LIST, HANDLE, APPROVE, "order:customer-order:*"));

            var stale = new OrderAdjustmentHandover.Registration(test.next, test.previous, "【测试】过期指派");
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.handover.register(test.task, stale)));
            when(test.permissions.getMenuPermission(test.next)).thenReturn(Set.of(LIST));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.handover.register(test.task, input)));
            when(test.permissions.getMenuPermission(test.next)).thenReturn(Set.of(LIST, HANDLE));
            when(test.messages.storeUsers(any(), any())).thenThrow(new IllegalStateException("【测试】消息保存失败"));
            assertThrows(IllegalStateException.class, () -> test.tx.execute(tx -> test.handover.register(test.task, input)));

            assertNull(test.owner());
            assertTrue(test.handover.read(test.task).canRegister());
            assertEquals(0L, test.jdbc.queryForObject(
                "SELECT count(*) FROM biz_order_adjustment_handover WHERE task_id=?", Long.class, test.task));
        });
    }

    @SuppressWarnings("unchecked")
    private void withDb(Consumer<Fixture> scenario) {
        var env = System.getenv();
        var dataSource = new DriverManagerDataSource(env.get("ZY_TEST_JDBC_URL"), env.get("ZY_TEST_DB_USER"), env.get("ZY_TEST_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        assertEquals(env.get("ZY_TEST_INSTANCE_NONCE"), jdbc.queryForObject("SELECT current_setting('zy.flyway_trial')", String.class));
        assertEquals("zy_flyway_scenario", jdbc.queryForObject("SELECT current_database()", String.class));

        var txManager = new DataSourceTransactionManager(dataSource);
        var permissions = mock(ISysPermissionService.class);
        var provider = (ObjectProvider<OrderAdjustmentAssignee.ResponsibilityLookup>) mock(ObjectProvider.class);
        var assignees = new OrderAdjustmentAssignee(jdbc, permissions, provider);
        var messages = mock(ISysMessageService.class);
        var impacts = new OrderAdjustmentImpact(jdbc, mock(OrderMaterialCalculation.class),
            mock(MaterialDemandPlanService.class), messages, assignees);
        var adjustments = new OrderAdjustmentService(jdbc, new OrderAdjustmentSource(jdbc), impacts,
            mock(BusinessApprovalWorkflowService.class), txManager);
        var handover = new OrderAdjustmentHandover(jdbc, assignees, adjustments);
        when(provider.getIfUnique()).thenReturn(handover);

        try (var login = mockStatic(LoginHelper.class); var session = mockStatic(StpUtil.class);
             var audit = mockStatic(BusinessAudit.class)) {
            var test = new Fixture(jdbc, new TransactionTemplate(txManager), permissions, messages, assignees, impacts, handover);
            login.when(LoginHelper::getUserId).thenReturn(test.operator);
            session.when(() -> StpUtil.hasPermission(CUSTOMER_LIST)).thenReturn(true);
            session.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(true);
            when(permissions.getMenuPermission(test.operator)).thenReturn(Set.of(LIST, HANDLE, APPROVE, "order:customer-order:*"));
            when(permissions.getMenuPermission(test.next)).thenReturn(Set.of(LIST, HANDLE));
            scenario.accept(test);
        }
    }

    private static final class Fixture {
        final JdbcTemplate jdbc;
        final TransactionTemplate tx;
        final ISysPermissionService permissions;
        final ISysMessageService messages;
        final OrderAdjustmentAssignee assignees;
        final OrderAdjustmentImpact impacts;
        final OrderAdjustmentHandover handover;
        final long previous;
        final long next;
        final long operator;
        final long order;
        final long plan;
        final long task;

        Fixture(JdbcTemplate jdbc, TransactionTemplate tx, ISysPermissionService permissions, ISysMessageService messages,
                OrderAdjustmentAssignee assignees, OrderAdjustmentImpact impacts, OrderAdjustmentHandover handover) {
            this.jdbc = jdbc;
            this.tx = tx;
            this.permissions = permissions;
            this.messages = messages;
            this.assignees = assignees;
            this.impacts = impacts;
            this.handover = handover;

            // 原制单人使用停用账号，当前管理人员只依赖真实业务权限进入原单范围。
            previous = user(jdbc, "原制单人", "1");
            next = user(jdbc, "接手人", "0");
            operator = user(jdbc, "管理员", "0");
            order = order(jdbc, previous);
            plan = plan(jdbc, order, previous);
            task = jdbc.queryForObject("""
                INSERT INTO biz_order_adjustment_task(adjustment_id,target_type,target_id)
                VALUES (?,'PRODUCTION_PLAN',?) RETURNING id
                """, Long.class, adjustment(), plan);
        }

        Long owner() {
            return jdbc.queryForObject("SELECT owner_id FROM biz_order_adjustment_task WHERE id=?", Long.class, task);
        }

        OrderAdjustmentSource.Source source() {
            return new OrderAdjustmentSource.Source(CUSTOMER_ORDER, order, "QA-HANDOVER", "approved", 1,
                previous, Map.of(), null, "[]", false);
        }

        long adjustment() {
            return adjustment(jdbc, order, previous);
        }

        private static long user(JdbcTemplate jdbc, String name, String status) {
            return jdbc.queryForObject("""
                INSERT INTO sys_user(user_id,user_name,nick_name,status,del_flag)
                VALUES (?,?,?,?,'0') RETURNING user_id
                """, Long.class, -Math.abs(UUID.randomUUID().getLeastSignificantBits() / 2),
                "QA" + UUID.randomUUID().toString().substring(0, 18), "【测试】" + name, status);
        }

        private static long order(JdbcTemplate jdbc, long creator) {
            long customer = jdbc.queryForObject("""
                INSERT INTO customer_master(customer_name,sales_representative_id)
                VALUES ('【测试】交接客户',?) RETURNING customer_id
                """, Long.class, creator);
            return jdbc.queryForObject("""
                INSERT INTO biz_customer_order(order_no,company_id,customer_id,sales_id,created_by,document,status)
                SELECT ?,company_id,?,?,?,'{}','approved'
                FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1 RETURNING id
                """, Long.class, "QA-H-" + UUID.randomUUID(), customer, creator, creator);
        }

        private static long plan(JdbcTemplate jdbc, long order, long creator) {
            return jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,status,document,created_by,updated_by)
                VALUES (?,?,1,'PO-QA','confirmed','{}',?,?) RETURNING id
                """, Long.class, "QH-" + UUID.randomUUID(), order, creator, creator);
        }

        private static long adjustment(JdbcTemplate jdbc, long order, long creator) {
            return jdbc.queryForObject("""
                INSERT INTO biz_order_adjustment(adjustment_no,batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
                    source_revision,status,reason,changes,impacts,created_by,updated_by)
                VALUES (?,'QA-HANDOVER',?,'fixture','CUSTOMER_ORDER',?,'QA-HANDOVER',1,'EFFECTIVE','【测试】减量','[]','[]',?,?)
                RETURNING id
                """, Long.class, "QA-H-" + UUID.randomUUID(), UUID.randomUUID(), order, creator, creator);
        }
    }
}
