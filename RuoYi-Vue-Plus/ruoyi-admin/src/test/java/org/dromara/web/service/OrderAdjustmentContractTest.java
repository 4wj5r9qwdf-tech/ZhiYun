/*
 * 文件版本：1.2.0
 * 文件用途：覆盖公共订单调整的订单范围、状态、生效与下游保留。
 * 功能目的：重现源版本失效、客户未确认、批次局部失败和重复回调。
 * 设计思路：以隔离 PostgreSQL 作为写入目标，流程引擎和当前登录身份使用受控测试替身。
 * 实现方法：执行服务的真实查询、事务及材料计划过期拦截，回查原单和下游。
 * 关键约束：需要经过隔离 PostgreSQL 脚本设置的实例标识。
 * 依赖与引用：tests/integration/order-adjustment-upgrade.sh；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentService.java
 * 初始开发人员：JY
 * 初始开发时间：2026-12-19
 * 当前责任人：JY
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，增加分岗流转及重复结案审计回归。
 * 最近测试时间：2026-12-19
 * 测试人员：JY（Codex 辅助）
 * 测试状态：新增用例的隔离数据库验证见本次 Surefire 结果。
 * 测试范围与记录位置：Maven Surefire OrderAdjustmentContractTest。
 * 修改标记：ZY-ERP-20261221-调整单联动，核对交期、授权与逐单隔离。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：Codex
 * 修改标记：公共订单调整，覆盖连续任务归并、审核退回及真实回调自动核对。
 * 测试状态：待复测。
 * 修改标记：ZY-ERP-20261221-调整单实时撤权，覆盖旧会话访问原单与维护权限。
 * 修改标记：ZY-ERP-20261221-调整任务，覆盖旧版需求审批和投产草稿办结约束。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，验证同号来源隔离、规格核销和自主订单反审核。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.system.service.ISysMessageService;
import org.dromara.web.controller.CustomerOrderController;
import org.dromara.web.controller.ProductionPlanController;
import org.dromara.workflow.api.event.ProcessEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.dromara.web.service.OrderAdjustmentService.*;
import static org.dromara.web.service.OrderAdjustmentSource.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "ZY_TEST_INSTANCE_NONCE", matches = ".+")
class OrderAdjustmentContractTest {
    private static final long MAKER = -12191L;
    private static final long REVIEWER = -12196L;
    private static final long RESPONSIBLE = -12193L;
    private static final long INITIAL_OWNER_WITHOUT_PERMISSION = -12194L;
    private static final long BACKUP_OWNER = -12195L;
    private static final String KEY = "b990f02c-ca44-4ef0-8d0b-5aad33914e46";
    private static final String SELF_KEY = "11:single:12:13";

    @Test
    void mixedBatchFailuresAreIndependentAndRetryReusesTheCreatedAdjustment() {
        withDb(test -> {
            long order = test.self();
            long anotherOrder = test.self();
            var request = new BatchInput(UUID.randomUUID().toString().replace("-", ""), List.of(
                self(order, 1, 6), self(anotherOrder, 123, 8)));
            var created = test.service.createBatch(request);
            var rows = maps(created.get("results"));
            assertNotNull(rows.getFirst().get("id"));
            assertTrue(rows.getLast().containsKey("error"));
            assertEquals(created, test.service.createBatch(request));
            long id = Long.parseLong(rows.getFirst().get("id").toString());

            var submitted = test.tx.execute(tx -> test.service.submit(id, 1));
            assertEquals("PENDING", submitted.get("status"));
            assertEquals("5", test.jdbc.queryForObject("SELECT document#>>'{lines,0,quantity}' FROM biz_self_order WHERE id=?", String.class, order));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.decision(id, new Decision(1, "approve", ""))));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> {
                OrderAdjustmentService.assertNoPendingAdjustment(test.jdbc, Type.SELF_ORDER, order);
                return null;
            }));

            var approved = test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "通过")));
            assertEquals("EFFECTIVE", approved.get("status"));
            assertEquals(approved, test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "通过"))));
            assertEquals("6", test.jdbc.queryForObject("SELECT document#>>'{lines,0,quantity}' FROM biz_self_order WHERE id=?", String.class, order));
            assertEquals(2, test.jdbc.queryForObject("SELECT revision FROM biz_self_order WHERE id=?", Integer.class, order));
            assertEquals(created, test.service.createBatch(request));
            test.login.when(LoginHelper::getUserId).thenReturn(-12192L);
            assertThrows(ServiceException.class, () -> test.service.detail(id));
            assertEquals(0L, test.service.list("", order, null, null, 1, 20).get("total"));
        });
    }

    @Test
    void heldWorkflowCannotBeBypassedAndReturnedDraftCanBeVoided() {
        withDb(test -> {
            long order = test.self();
            long id = test.create(self(order, 1, 9));
            long instance = -290000000L - id;
            String businessKey = UUID.randomUUID().toString();
            when(test.workflows.submit(eq(BUSINESS_TYPE), anyLong(), anyInt(), anyString())).thenAnswer(call -> {
                test.jdbc.update("""
                    INSERT INTO sys_approval_business_instance
                    (business_key,business_type,business_id,business_revision,flow_code,instance_id,state,initiator_id)
                    VALUES (?,?,?,?,?,?,'pending',?)
                    """, businessKey, BUSINESS_TYPE, id, call.getArgument(2), "qa-adjustment", instance, MAKER);
                return instance;
            });
            assertEquals(Long.toString(instance), test.tx.execute(tx -> test.service.submit(id, 1)).get("approvalInstanceId"));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "直审"))));
            var event = new ProcessEvent();
            event.setBusinessId(businessKey);
            event.setInstanceId(instance);
            event.setFlowCode("qa-adjustment");
            event.setStatus("back");
            event.setParams(Map.of("message", "复核后再提"));
            test.tx.executeWithoutResult(tx -> test.service.onProcess(event));
            test.tx.executeWithoutResult(tx -> test.service.onProcess(event));
            assertEquals("RETURNED", test.service.detail(id).get("status"));
            assertEquals(3, test.service.detail(id).get("revision"));
            assertEquals("VOIDED", test.tx.execute(tx -> test.service.voidDraft(id, 3, "已无需调整")).get("status"));
            assertEquals("已无需调整", test.service.detail(id).get("reviewReason"));
            assertEquals("5", test.jdbc.queryForObject("SELECT document#>>'{lines,0,quantity}' FROM biz_self_order WHERE id=?", String.class, order));
            OrderAdjustmentService.assertNoPendingAdjustment(test.jdbc, Type.SELF_ORDER, order);
        });
    }

    /** 以不同身份制单、审批和处理下游，在同一合成订单上检查责任和权限转换。 */
    @Test
    void submissionFailureRollsBackOnlyItsOwnOrder() {
        withDb(test -> {
            var ids = java.util.stream.LongStream.range(0, 3).map(i -> test.create(self(test.self(), 1, 8))).boxed().toList();
            when(test.workflows.submit(eq(BUSINESS_TYPE), eq(ids.get(1)), eq(2), anyString()))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("private detail"));
            var items = ids.stream().map(id -> new OrderAdjustmentService.Item(id, 1)).toList();
            var rows = maps(test.service.submitBatch(new OrderAdjustmentService.BatchAction(items, null, null)).get("results"));
            assertEquals(3, rows.size());
            assertFalse(rows.get(1).get("error").toString().contains("private detail"));
            assertEquals(List.of("PENDING", "DRAFT", "PENDING"),
                ids.stream().map(id -> test.service.detail(id).get("status")).toList());
        });
    }

    @Test
    void deliveryDateAloneDoesNotInvalidatePoDemandAndRevokedReviewerCannotApply() {
        withDb(test -> {
            long order = test.customer();
            long plan = test.jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,calculation_status,created_by,revision)
                VALUES (?,1,?,'draft','ready',?,4) RETURNING id
                """, Long.class, order, "QA-BATCH-DATE-" + order, INITIAL_OWNER_WITHOUT_PERMISSION);
            var change = new Change("p0/d0", null, null, LocalDate.of(2027, 1, 2));
            long id = test.create(draft("CUSTOMER_ORDER", order, 1, List.of(change), "客户确认分批调整"));
            test.tx.execute(tx -> test.service.submit(id, 1));
            var decision = new Decision(2, "approve", "同意");
            test.permissions.when(() -> StpUtil.hasPermission("order:order-adjustment:approve")).thenReturn(true);
            when(test.assignees.taskAccess(MAKER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of("order:order-adjustment:list")));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.decision(id, decision)));
            test.login.when(LoginHelper::getUserId).thenReturn(REVIEWER);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(true);
            // 旧会话仍有跨单审核权，实时授权只允许本人订单时必须拒绝。
            when(test.assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(
                List.of("order:order-adjustment:*", "order:customer-order:list")));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.decision(id, decision)));
            when(test.assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(
                List.of("order:order-adjustment:*", "order:customer-order:*")));
            test.tx.execute(tx -> test.service.decision(id, decision));
            test.demand.requireCurrentAdjustmentQuantities(plan);
            assertEquals("ready", test.jdbc.queryForObject("SELECT calculation_status FROM biz_material_demand_plan WHERE id=?", String.class, plan));
        });
    }

    @Test
    void onlyPoDueDateInvalidatesOrderBasedDemandDates() {
        withDb(test -> {
            long order = test.customer();
            long plan = test.jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,calculation_status,created_by,revision)
                VALUES (?,1,?,'draft','ready',?,4) RETURNING id
                """, Long.class, order, "QA-ADJ-DATE-" + order, INITIAL_OWNER_WITHOUT_PERMISSION);
            // 即使分批，默认交期仍影响订单算料。改默认值不改变两批交付安排。
            test.jdbc.update("""
                UPDATE biz_customer_order SET document=jsonb_set(document,
                    '{pos,0,due}', '"2026-12-26"'), demand='[{"sourceDueDate":"2026-12-26"}]' WHERE id=?
                """, order);
            for (int index = 0; index < 2; index++) {
                test.jdbc.update("""
                    INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,delivery_index,status,document,created_by,updated_by)
                    VALUES (?, ?, 1, 'PO-QA', ?, 'confirmed', '{}'::jsonb, ?, ?)
                    """, "QA-DATE-" + order + "-" + index, order, index, RESPONSIBLE, RESPONSIBLE);
            }
            String deliveryQuery = "SELECT (document#>'{pos,0,deliveries}')::text FROM biz_customer_order WHERE id=?";
            String deliveries = test.jdbc.queryForObject(deliveryQuery, String.class, order);
            var change = new Change("p0", null, null, LocalDate.of(2027, 1, 2));
            long id = test.create(draft("CUSTOMER_ORDER", order, 1, List.of(change), "客户已确认改期"));
            test.tx.execute(tx -> test.service.submit(id, 1));
            test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "同意")));
            assertEquals(0, test.jdbc.queryForObject("""
                SELECT count(*) FROM biz_order_adjustment_task WHERE adjustment_id=? AND target_type='PRODUCTION_PLAN'
                """, Integer.class, id));
            assertNotNull(deliveries);
            assertEquals(deliveries, test.jdbc.queryForObject(deliveryQuery, String.class, order));
            assertThrows(ServiceException.class, () -> test.demand.requireCurrentAdjustmentQuantities(plan));
            assertEquals("outdated", test.jdbc.queryForObject(
                "SELECT calculation_status FROM biz_material_demand_plan WHERE id=?", String.class, plan));
            assertEquals(0, test.jdbc.queryForObject(
                "SELECT jsonb_array_length(demand) FROM biz_customer_order WHERE id=?", Integer.class, order));
        });
    }

    @Test
    void differentRolesSubmitApproveAndResolveWithRevocationAndSafeRetries() {
        withDb(test -> {
            long order = test.customer();
            long plan = test.jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,calculation_status,created_by,revision)
                VALUES (?,1,?,'approved','ready',?,4) RETURNING id
                """, Long.class, order, "QA-ADJ-ROLES-" + order, RESPONSIBLE);
            var draft = draft("CUSTOMER_ORDER", order, 1, List.of(new Change("p0/d0", KEY, 7, null)), "");
            long adjustment = test.create(draft);
            long instance = -390000000L - adjustment;
            String businessKey = UUID.randomUUID().toString();
            when(test.workflows.submit(eq(BUSINESS_TYPE), eq(adjustment), eq(2), anyString())).thenAnswer(call -> {
                test.jdbc.update("""
                    INSERT INTO sys_approval_business_instance
                    (business_key,business_type,business_id,business_revision,flow_code,instance_id,state,initiator_id)
                    VALUES (?,?,?,?,?,?,'pending',?)
                    """, businessKey, BUSINESS_TYPE, adjustment, call.getArgument(2), "adjustment_roles_qa", instance, MAKER);
                return instance;
            });

            // 审核人可读取原单范围，但只有制单人可以提交该草稿。
            test.login.when(LoginHelper::getUserId).thenReturn(REVIEWER);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(true);
            assertEquals(false, test.service.detail(adjustment).get("canMaintain"));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.submit(adjustment, 1)));
            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            var pending = test.tx.execute(tx -> test.service.submit(adjustment, 1));
            assertEquals("PENDING", pending.get("status"));
            assertEquals(Long.toString(instance), pending.get("approvalInstanceId"));
            assertEquals(pending, test.tx.execute(tx -> test.service.submit(adjustment, 1)));
            verify(test.workflows).submit(eq(BUSINESS_TYPE), eq(adjustment), eq(2), anyString());
            assertEquals(1, test.jdbc.queryForObject("SELECT revision FROM biz_customer_order WHERE id=?", Integer.class, order));

            // 流程回调代表另一人完成已授权审批。重复回调只能取得同一个生效结果及下游任务。
            var approval = new ProcessEvent();
            approval.setBusinessId(businessKey);
            approval.setInstanceId(instance);
            approval.setFlowCode("adjustment_roles_qa");
            approval.setStatus("finish");
            approval.setParams(Map.of("message", "核对后通过"));
            test.login.when(LoginHelper::getUserId).thenReturn(REVIEWER);
            when(test.assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of("order:order-adjustment:list")));
            assertThrows(ServiceException.class, () -> test.tx.executeWithoutResult(tx -> test.service.onProcess(approval)));
            when(test.assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(
                "order:order-adjustment:*", "order:customer-order:*")));
            test.tx.executeWithoutResult(tx -> test.service.onProcess(approval));
            test.tx.executeWithoutResult(tx -> test.service.onProcess(approval));
            var effective = test.service.detail(adjustment);
            assertEquals("EFFECTIVE", effective.get("status"));
            assertEquals(3, effective.get("revision"));
            assertEquals(Long.toString(MAKER), effective.get("createdBy"));
            assertEquals(Long.toString(REVIEWER), effective.get("reviewedBy"));
            assertEquals(2, test.jdbc.queryForObject("SELECT revision FROM biz_customer_order WHERE id=?", Integer.class, order));
            assertEquals(1L, test.jdbc.queryForObject("SELECT count(*) FROM biz_order_adjustment_task WHERE adjustment_id=?", Long.class, adjustment));
            var task = maps(effective.get("impacts")).getFirst();
            long taskId = Long.parseLong(task.get("taskId").toString());
            assertEquals(Long.toString(RESPONSIBLE), task.get("ownerId"));

            // 同一会话的实时办理权限被撤回后，任务回到待分配，由审核岗交给仍有权限的办理人。
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:list")).thenReturn(false);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(false);
            assertThrows(ServiceException.class, () -> test.service.detail(adjustment));
            assertTrue(includesTask(test.service.myTasks("OPEN", 1, 20), taskId));
            when(test.assignees.canHandle(RESPONSIBLE)).thenReturn(false);
            doThrow(new ServiceException("测试撤销任务办理权限")).when(test.assignees).validateOwner(RESPONSIBLE);
            assertThrows(ServiceException.class, () -> test.service.myTasks("OPEN", 1, 20));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveMyTask(taskId, "OFFLINE", "越权结案")));
            test.login.when(LoginHelper::getUserId).thenReturn(REVIEWER);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:list")).thenReturn(true);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(true);
            assertTrue(includesTask(test.service.unassigned(1, 100), taskId));
            test.tx.execute(tx -> test.service.assign(taskId, BACKUP_OWNER, RESPONSIBLE));

            // 办理人无需原单权限。相同请求保留一次结案及一条审计，不同说明不能改写结果。
            test.login.when(LoginHelper::getUserId).thenReturn(BACKUP_OWNER);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:list")).thenReturn(false);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(false);
            assertThrows(ServiceException.class, () -> test.service.detail(adjustment));
            String note = "已核对原已审需求，差额线下处置完毕";
            var resolved = test.tx.execute(tx -> test.service.resolveMyTask(taskId, "OFFLINE", note));
            assertEquals("DONE", resolved.get("taskStatus"));
            assertEquals(resolved, test.tx.execute(tx -> test.service.resolveMyTask(taskId, "OFFLINE", note)));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveMyTask(taskId, "NO_CHANGE", note)));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveMyTask(taskId, "OFFLINE", "改写办理说明")));
            test.audit.verify(() -> BusinessAudit.record(eq("办结本人订单调整处理任务"), eq(taskId), eq("调整单号"), anyMap(), anyMap()));
            assertEquals(Map.of("status", "DONE", "resolved_by", BACKUP_OWNER, "resolution", "【线下处置】" + note), test.jdbc.queryForMap(
                "SELECT status,resolved_by,resolution FROM biz_order_adjustment_task WHERE id=?", taskId));
            assertEquals(Map.of("status", "approved", "revision", 4, "order_revision", 1), test.jdbc.queryForMap(
                "SELECT status,revision,order_revision FROM biz_material_demand_plan WHERE id=?", plan));
        });
    }

    @Test
    void customerBatchAdjustsOnlySelectedAllocationAndFreezesReviewedDownstreamValues() {
        withDb(test -> {
            long customerOrder = test.customer();
            long plan = test.jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,calculation_status,created_by,revision)
                VALUES (?,1,?,'submitted','ready',?,4) RETURNING id
                """, Long.class, customerOrder, "QA-ADJ-MRP-" + customerOrder, RESPONSIBLE);
            long productionPlan = test.jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,delivery_index,status,document,created_by,updated_by)
                VALUES (?, ?, 1, 'PO-QA', 0, 'draft', '{}'::jsonb, ?, ?) RETURNING id
                """, Long.class, "QA-ADJ-PROD-" + customerOrder, customerOrder, RESPONSIBLE, RESPONSIBLE);
            var change = new Change("p0/d0", KEY, 2, null);
            long id = test.create(draft("CUSTOMER_ORDER", customerOrder, 1, List.of(change), ""));
            test.tx.execute(tx -> test.service.submit(id, 1));
            var approved = test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "核准批次")));
            assertEquals("EFFECTIVE", approved.get("status"));
            assertEquals("2", test.jdbc.queryForObject("SELECT document#>>'{pos,0,deliveries,0,allocations," + KEY
                + "}' FROM biz_customer_order WHERE id=?", String.class, customerOrder));
            assertEquals("5", test.jdbc.queryForObject("SELECT document#>>'{pos,0,deliveries,1,allocations," + KEY
                + "}' FROM biz_customer_order WHERE id=?", String.class, customerOrder));
            assertEquals("7", test.jdbc.queryForObject("SELECT document#>>'{pos,0,lines,0,quantity}' FROM biz_customer_order WHERE id=?", String.class, customerOrder));
            assertEquals("14.00", test.jdbc.queryForObject("SELECT document#>>'{pos,0,lines,0,processingAmount}' FROM biz_customer_order WHERE id=?", String.class, customerOrder));
            var after = test.jdbc.queryForMap("SELECT status,revision,order_revision FROM biz_material_demand_plan WHERE id=?", plan);
            assertEquals(Map.of("status", "submitted", "revision", 4, "order_revision", 1), after);
            var tasks = maps(approved.get("impacts"));
            assertEquals(2, tasks.size());
            var material = tasks.stream().filter(task -> "MATERIAL_DEMAND_PLAN".equals(task.get("targetType"))).findFirst().orElseThrow();
            var production = tasks.stream().filter(task -> "PRODUCTION_PLAN".equals(task.get("targetType"))).findFirst().orElseThrow();
            assertEquals("OPEN", material.get("taskStatus"));
            assertThrows(ServiceException.class, () -> test.demand.requireCurrentAdjustmentQuantities(plan));
            long task = Long.parseLong(material.get("taskId").toString());
            long productionTask = Long.parseLong(production.get("taskId").toString());

            // 原单制单人不能从本人任务入口偷看或代结案；没有原订单范围的责任人可看并办本人两条任务。
            assertFalse(includesTask(test.service.myTasks("OPEN", 1, 20), task));
            assertFalse(includesTask(test.service.myTasks("OPEN", 1, 20), productionTask));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveMyTask(task, "OFFLINE", "越权办理")));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveTask(id, task, "NO_CHANGE", "越权办理")));
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:list")).thenReturn(false);
            assertThrows(ServiceException.class, () -> test.service.detail(id));
            var inbox = test.service.myTasks("OPEN", 1, 20);
            assertTrue(includesTask(inbox, productionTask));
            var minimal = maps(inbox.get("rows")).stream().filter(item -> Long.toString(task).equals(item.get("taskId")))
                .findFirst().orElseThrow();
            assertEquals("QA-ADJ-MRP-" + customerOrder, minimal.get("targetNo"));
            assertFalse(minimal.containsKey("orderId"));
            assertFalse(minimal.containsKey("customerConfirmation"));
            assertFalse(minimal.containsKey("changes"));
            var visibleTarget = maps(minimal.get("targetChanges")).getFirst();
            assertEquals(java.util.Set.of("scopeLabel", "lineLabel", "beforeQuantity", "afterQuantity", "beforeDate", "afterDate"),
                visibleTarget.keySet());
            assertEquals(List.of(5, 2), List.of(visibleTarget.get("beforeQuantity"), visibleTarget.get("afterQuantity")));
            // 旧版需求在途及撤回后仍需处置。审批撤回不直接取消原需求。
            String materialNote = "原需求已取消，多余物料已线下处置";
            assertTrue(assertThrows(ServiceException.class, () -> test.tx.execute(tx ->
                test.service.resolveMyTask(task, "OFFLINE", materialNote))).getMessage().contains("正在审批"));
            test.tx.executeWithoutResult(tx -> test.demand.onWorkflowResult(test.materialEvent(plan, 4, "cancel")));
            assertTrue(assertThrows(ServiceException.class, () -> test.tx.execute(tx ->
                test.service.resolveMyTask(task, "NO_CHANGE", materialNote))).getMessage().contains("已撤回"));
            test.jdbc.update("UPDATE biz_material_demand_plan SET status='cancelled',revision=revision+1 WHERE id=?", plan);
            var resolved = test.tx.execute(tx -> test.service.resolveMyTask(task, "OFFLINE", materialNote));
            assertEquals("DONE", resolved.get("taskStatus"));
            assertEquals(minimal.get("targetChanges"), resolved.get("targetChanges"));

            // 详情入口也阻止未确认的原投产草稿办结。已有正式确认事实后可记录线下核对结果。
            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:list")).thenReturn(true);
            test.permissions.when(() -> StpUtil.hasPermission("order:order-adjustment:approve")).thenReturn(true);
            String note = "核对确认，原计划事实保留";
            assertTrue(assertThrows(ServiceException.class, () -> test.tx.execute(tx ->
                test.service.resolveTask(id, productionTask, "NO_CHANGE", note))).getMessage().contains("投产计划尚未确认"));
            test.jdbc.update("""
                UPDATE biz_production_plan SET document=jsonb_build_object('outputConfirmedAt', '2026-12-21T10:00:00')
                WHERE id=?
                """, productionPlan);
            var fallback = test.tx.execute(tx -> test.service.resolveTask(id, productionTask, "NO_CHANGE", note));
            assertTrue(maps(fallback.get("impacts")).stream().allMatch(item -> "DONE".equals(item.get("taskStatus"))));
            assertEquals(fallback, test.tx.execute(tx -> test.service.resolveTask(id, productionTask, "NO_CHANGE", note)));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveTask(id, productionTask, "NO_CHANGE", "改写原说明")));
            test.audit.verify(() -> BusinessAudit.record(eq("办结订单调整处理任务"), eq(id), eq("调整单号"), anyMap(), anyMap()));
            verify(test.messages, times(2)).storeUsers(eq(List.of(RESPONSIBLE)), any());
        });
    }

    @Test
    void continuousChangesMergeOnlyOpenTasksAndApprovalVerifiesLatestDemand() {
        withDb(test -> {
            long order = test.customer();
            long plan = test.jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,calculation_status,created_by,revision)
                VALUES (?,1,?,'approved','ready',?,4) RETURNING id
                """, Long.class, order, "QA-ADJ-MERGE-" + order, RESPONSIBLE);
            var recorded = test.adjustCustomer(order, 1, List.of(new Change("p0/d0", KEY, 4, null)), "");
            long recordedTask = Long.parseLong(recorded.get("taskId").toString());
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveMyTask(recordedTask, null, "已通知")));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveMyTask(recordedTask, "NO_CHANGE", " ")));
            test.tx.execute(tx -> test.service.resolveMyTask(recordedTask, "OFFLINE", "已完成线下核实，保留凭据 QA-001"));
            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);

            var first = test.adjustCustomer(order, 2, List.of(new Change("p0/d0", KEY, 2, null),
                new Change("p0/d1", null, null, LocalDate.of(2027, 1, 3))), "已确认第二批交期");
            var latest = test.adjustCustomer(order, 3, List.of(new Change("p0/d0", KEY, 3, null)), "");
            var merged = maps(latest.get("targetChanges"));
            // 前一条已人工处理保持历史。仅尚未执行的 4→2→3 合并为 4→3，第二批交期仍待办理。
            assertEquals(2, merged.size());
            assertEquals(List.of(4, 3), List.of(merged.getFirst().get("beforeQuantity"), merged.getFirst().get("afterQuantity")));
            assertEquals("2027-01-03", String.valueOf(merged.getLast().get("afterDate")));
            assertEquals(List.of("MANUAL", "MERGED", "OPEN"), test.jdbc.queryForList("""
                SELECT COALESCE(outcome,status) FROM biz_order_adjustment_task WHERE target_type='MATERIAL_DEMAND_PLAN'
                    AND target_id=? ORDER BY id
                """, String.class, plan));
            assertEquals("【线下处置】已完成线下核实，保留凭据 QA-001", test.jdbc.queryForObject(
                "SELECT resolution FROM biz_order_adjustment_task WHERE id=?", String.class, recordedTask));
            assertNotEquals(first.get("taskId"), latest.get("taskId"));
            long latestTask = Long.parseLong(latest.get("taskId").toString());

            assertEquals(4, test.jdbc.queryForObject("SELECT revision FROM biz_customer_order WHERE id=?", Integer.class, order));

            // 模拟按当前订单重新算料后提交，复用需求的真实审核回调。
            test.jdbc.update("""
                UPDATE biz_material_demand_plan p SET status='submitted',revision=6,order_revision=o.revision,document=o.document
                FROM biz_customer_order o WHERE p.id=? AND p.order_id=o.id
                """, plan);
            test.jdbc.update("""
                INSERT INTO biz_material_demand_plan_item(plan_id,line_no,material_id,order_quantity,planned_quantity)
                VALUES (?,1,11,8,16)
                """, plan);
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            assertTrue(assertThrows(ServiceException.class, () -> test.tx.execute(tx ->
                test.service.resolveMyTask(latestTask, "OFFLINE", "供应商已收到消息"))).getMessage().contains("正在审批"));
            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            assertEquals("OPEN", test.jdbc.queryForObject("SELECT status FROM biz_order_adjustment_task WHERE id=?", String.class, latestTask));
            test.tx.executeWithoutResult(tx -> test.demand.onWorkflowResult(test.materialEvent(plan, 6, "back")));
            var blocked = test.jdbc.queryForMap("SELECT status,resolution FROM biz_order_adjustment_task WHERE id=?", latestTask);
            assertEquals("OPEN", blocked.get("status"));
            assertTrue(blocked.get("resolution").toString().contains("多余物料"));
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            assertTrue(assertThrows(ServiceException.class, () -> test.tx.execute(tx ->
                test.service.resolveMyTask(latestTask, "NO_CHANGE", "相关协调已通知"))).getMessage().contains("已退回"));
            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            test.jdbc.update("UPDATE biz_material_demand_plan SET status='submitted',revision=8 WHERE id=?", plan);
            var approved = test.materialEvent(plan, 8, "finish");
            test.tx.executeWithoutResult(tx -> test.demand.onWorkflowResult(approved));
            var resolved = test.jdbc.queryForMap("SELECT status,outcome,resolution,resolved_at FROM biz_order_adjustment_task WHERE id=?", latestTask);
            assertEquals("DONE", resolved.get("status"));
            assertEquals("AUTO_VERIFIED", resolved.get("outcome"));
            assertTrue(resolved.get("resolution").toString().contains("需求版本 9"));
            test.tx.executeWithoutResult(tx -> test.demand.onWorkflowResult(approved));
            assertEquals(resolved, test.jdbc.queryForMap("SELECT status,outcome,resolution,resolved_at FROM biz_order_adjustment_task WHERE id=?", latestTask));
        });
    }

    @Test
    void successfullyRefreshedDemandStaysReadyWhenItsEarlierTaskIsMerged() {
        withDb(test -> {
            long order = test.customer();
            long plan = test.jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,calculation_status,created_by)
                VALUES (?,1,?,'draft','pending',?) RETURNING id
                """, Long.class, order, "QA-ADJ-REFRESH-" + order, INITIAL_OWNER_WITHOUT_PERMISSION);
            test.adjustCustomer(order, 1, List.of(new Change("p0/d0", KEY, 4, null)), "");
            long next = test.create(draft("CUSTOMER_ORDER", order, 2, List.of(new Change("p0/d0", KEY, 3, null)), ""));
            var source = new OrderAdjustmentSource(test.jdbc);
            var plans = mock(MaterialDemandPlanService.class);
            when(plans.refreshAdjustmentDraft(order, plan)).thenReturn(true);
            var impacts = new OrderAdjustmentImpact(test.jdbc, mock(OrderMaterialCalculation.class), plans, test.messages, test.assignees);
            var result = test.tx.execute(tx -> {
                var original = source.readForWorkflow(Type.CUSTOMER_ORDER, order);
                var changes = source.calculate(original, List.of(new Change("p0/d0", KEY, 3, null)), "").changes();
                return impacts.apply(next, original, impacts.inspect(original, changes, true), true, true);
            });
            assertTrue(result.getFirst().message().contains("已按变更后的订单重算"));
            verify(plans).refreshAdjustmentDraft(order, plan);
            verify(plans, org.mockito.Mockito.never()).markAdjustmentDraftOutdated(order, plan);
        });
    }

    @Test
    void productionApprovalOnlyClosesAnExactScopedCommitment() {
        withDb(test -> {
            long order = test.customer();
            var production = new ProductionPlanController(test.jdbc, null, null);
            var full = new ProductionPlanController.OutputGroup("PO-QA", 0, "2026-12-26",
                List.of(new ProductionPlanController.Quantity(KEY, 4, 0)));
            var partial = new ProductionPlanController.OutputGroup("PO-QA", 1, "2026-12-27",
                List.of(new ProductionPlanController.Quantity(KEY, 2, 0)));
            long fullPlan = Long.parseLong(test.tx.execute(tx -> production.createOutput(order,
                new ProductionPlanController.OutputInput(null, List.of(full), "quantity", null, null))).getData().get("id").toString());
            long partialPlan = Long.parseLong(test.tx.execute(tx -> production.createOutput(order,
                new ProductionPlanController.OutputInput(null, List.of(partial), "quantity", null, null))).getData().get("id").toString());
            long id = test.create(draft("CUSTOMER_ORDER", order, 1, List.of(new Change("p0/d0", KEY, 4, null),
                new Change("p0/d1", KEY, 4, null)), ""));
            test.tx.execute(tx -> test.service.submit(id, 1));
            test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "同意")));
            test.tx.execute(tx -> production.confirmOutput(fullPlan, new ProductionPlanController.Action(1, "确认完整承接")));
            test.tx.execute(tx -> production.confirmOutput(partialPlan, new ProductionPlanController.Action(1, "确认部分承接")));
            assertEquals(Map.of("status", "DONE", "outcome", "AUTO_VERIFIED"), test.jdbc.queryForMap("""
                SELECT status,outcome FROM biz_order_adjustment_task WHERE adjustment_id=? AND target_id=?
                """, id, fullPlan));
            assertEquals("OPEN", test.jdbc.queryForObject("""
                SELECT status FROM biz_order_adjustment_task WHERE adjustment_id=? AND target_id=?
                """, String.class, id, partialPlan));
        });
    }

    @Test
    void selfProductionSelectsCreatesConfirmsAndReleasesOnlyItsOwnCommitment() {
        withDb(test -> {
            long order = test.self();
            var production = new ProductionPlanController(test.jdbc, null, null);
            String orderNo = test.jdbc.queryForObject("SELECT order_no FROM biz_self_order WHERE id=?", String.class, order);
            var options = production.orderOptions(orderNo, 1, "SELF_ORDER").getData();
            assertEquals(1L, options.get("total"));
            assertEquals(Long.toString(order), maps(options.get("rows")).getFirst().get("sourceOrderId"));

            var group = maps(production.orderOption(order, "SELF_ORDER").getData().get("groups")).getFirst();
            assertEquals("self", group.get("scopeKey"));
            assertNull(group.get("poNumber"));
            assertNull(group.get("deliveryIndex"));
            var initialLine = maps(group.get("lines")).getFirst();
            assertEquals(SELF_KEY, initialLine.get("sourceLineKey"));
            assertEquals(5L, ((Number) initialLine.get("available")).longValue());

            var created = test.tx.execute(tx -> production.createSelfOutput(order, selfOutput(group, 3))).getData();
            long plan = Long.parseLong(created.get("id").toString());
            assertEquals("SELF_ORDER", created.get("sourceType"));
            assertEquals(Long.toString(order), created.get("sourceOrderId"));
            // 投产列表同时做可见性和来源过滤，普通调度台不得混入自主投产。
            var mine = production.list(orderNo,"",1,20,"",true,"","",order,"SELF_ORDER",true).getData();
            assertEquals(1L,mine.get("total"));
            assertEquals("SELF_ORDER",maps(mine.get("rows")).getFirst().get("sourceType"));
            assertEquals(0L,production.list(orderNo,"",1,20,"",false,"","",null,"",false).getData().get("total"));
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            assertEquals(0L,production.list(orderNo,"",1,20,"",true,"","",order,"SELF_ORDER",true).getData().get("total"));
            assertThrows(ServiceException.class,()->production.outputDetail(plan));
            assertThrows(ServiceException.class,()->test.tx.execute(tx->production.cancel(plan,
                new ProductionPlanController.Action(1,"【测试】无原单权限拒绝取消"))));
            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            assertTrue(test.jdbc.queryForObject("""
                SELECT order_id IS NULL AND po_number IS NULL AND delivery_index IS NULL AND self_order_id=?
                FROM biz_production_plan WHERE id=?
                """, Boolean.class, order, plan));

            var remainder = maps(production.orderOption(order, "SELF_ORDER").getData().get("groups")).getFirst();
            assertEquals(2L, ((Number) maps(remainder.get("lines")).getFirst().get("available")).longValue());
            var over = assertThrows(ServiceException.class, () -> test.tx.execute(tx ->
                production.createSelfOutput(order, selfOutput(remainder, 3))));
            assertTrue(over.getMessage().contains("承接量超出可分配范围"));
            assertEquals(1, test.jdbc.queryForObject("SELECT count(*) FROM biz_production_plan WHERE self_order_id=?", Integer.class, order));

            var confirmed = test.tx.execute(tx -> production.confirmOutput(plan,
                new ProductionPlanController.Action(((Number) created.get("revision")).intValue(), "【测试】审核自主投产"))).getData();
            assertNotNull(confirmed.get("outputConfirmedAt"));
            var beforeCancel = maps(production.orderOption(order, "SELF_ORDER").getData().get("groups")).getFirst();
            assertEquals(2L, ((Number) maps(beforeCancel.get("lines")).getFirst().get("available")).longValue());

            var cancelled = test.tx.execute(tx -> production.cancel(plan,
                new ProductionPlanController.Action(((Number) confirmed.get("revision")).intValue(), "【测试】释放承接"))).getData();
            assertEquals("cancelled", cancelled.get("status"));
            assertEquals(confirmed.get("outputConfirmedAt"), cancelled.get("outputConfirmedAt"));
            var released = maps(production.orderOption(order, "SELF_ORDER").getData().get("groups")).getFirst();
            assertEquals(5L, ((Number) maps(released.get("lines")).getFirst().get("available")).longValue());
        });
    }

    private ProductionPlanController.OutputInput selfOutput(Map<String,Object> group, int assigned) {
        return new ProductionPlanController.OutputInput(null, List.of(new ProductionPlanController.OutputGroup(
            null, null, group.get("dueDate").toString(),
            List.of(new ProductionPlanController.Quantity(SELF_KEY, assigned, 0)), "self")), "quantity", null, null);
    }

    @Test
    void selfAdjustmentFollowsOnlyWorkAndDemandOfAffectedOutput() {
        withDb(test -> {
            long order=test.self();
            long output=test.selfProduction(order,"confirmed","single",SELF_KEY,SELF_KEY,5);
            long other=test.selfProduction(order,"confirmed","single","other","other",2);
            for (long plan:List.of(output,other)) {
                test.jdbc.update("""
                    INSERT INTO biz_production_work(work_no,kind,self_order_id,plan_id,order_based,document,created_by,updated_by)
                    VALUES (?,'schedule',?,?,false,'{}',?,?)
                    ""","PQ-TEST-"+plan,order,plan,MAKER,MAKER);
                test.jdbc.update("""
                    INSERT INTO biz_material_demand_plan(self_order_id,output_plan_id,order_revision,plan_no,status,calculation_status,document,created_by)
                    VALUES (?,?,1,?,'draft','pending','{}',?)
                    """,order,plan,"WL-TEST-"+plan,MAKER);
            }
            var impacts=(List<?>)test.service.preview(self(order,1,4)).get("impacts");
            assertEquals(List.of("PRODUCTION_PLAN","PRODUCTION_SCHEDULE","MATERIAL_DEMAND_PLAN"),
                impacts.stream().map(OrderAdjustmentImpact.Impact.class::cast).map(OrderAdjustmentImpact.Impact::targetType).toList());
            long adjustment=test.create(self(order,1,4));
            test.tx.execute(tx -> test.service.submit(adjustment,1));
            test.tx.execute(tx -> test.service.decision(adjustment,new Decision(2,"approve","核对投产需求")));
            String query="SELECT id FROM biz_material_demand_plan WHERE output_plan_id=?";
            long affected=test.jdbc.queryForObject(query,Long.class,output);
            assertThrows(ServiceException.class,()->test.demand.requireCurrentAdjustmentQuantities(affected));
            test.demand.requireCurrentAdjustmentQuantities(test.jdbc.queryForObject(query,Long.class,other));
        });
    }

    @Test
    void selfProductionAdjustmentsMatchSourceAndOriginalSpecificationAndPreserveExecution() {
        withDb(test -> {
            long initialSelf = test.self();
            long order = -10_000_000L - initialSelf;
            test.jdbc.update("UPDATE biz_self_order SET id=? WHERE id=?", order, initialSelf);
            test.jdbc.update("UPDATE biz_customer_order SET id=? WHERE id=?", order, test.customer());
            long customerPlan = test.jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,status,document,created_by,updated_by)
                VALUES (?, ?, 1, 'PO-QA', 'confirmed', '{}'::jsonb, ?, ?) RETURNING id
                """, Long.class, "QA-SAME-CUSTOMER-" + initialSelf, order, MAKER, MAKER);

            long exact = test.selfProduction(order, "draft", "single", SELF_KEY, SELF_KEY, 5);
            long partial = test.selfProduction(order, "draft", "single", SELF_KEY, SELF_KEY, 2);
            long separated = test.selfProduction(order, "draft", "separate", SELF_KEY + ":child:51", SELF_KEY, 6);
            long unrelated = test.selfProduction(order, "confirmed", "single", "other", "other", 1);
            long historical = test.selfProduction(order, "confirmed", "single", SELF_KEY, SELF_KEY, 5);
            assertEquals(List.of(Long.toString(customerPlan)), targetIds(test.service.preview(
                draft("CUSTOMER_ORDER", order, 1, List.of(new Change("p0/d0", KEY, 4, null)), ""))));
            assertEquals(List.of(Long.toString(exact), Long.toString(partial), Long.toString(separated), Long.toString(historical)),
                targetIds(test.service.preview(self(order, 1, 4))));
            assertEquals(List.of(Long.toString(exact), Long.toString(partial), Long.toString(separated),
                    Long.toString(unrelated), Long.toString(historical)), targetIds(test.service.preview(
                draft("SELF_ORDER", order, 1, List.of(new Change("self", null, null, LocalDate.of(2026, 12, 29))), ""))));

            String recorded = test.jdbc.queryForObject("SELECT document::text FROM biz_production_plan WHERE id=?", String.class, historical);
            long adjustment = test.create(self(order, 1, 4));
            test.tx.execute(tx -> test.service.submit(adjustment, 1));
            test.tx.execute(tx -> test.service.decision(adjustment, new Decision(2, "approve", "同意调整自主需求")));
            assertEquals(recorded, test.jdbc.queryForObject("SELECT document::text FROM biz_production_plan WHERE id=?", String.class, historical));
            assertEquals("confirmed", test.jdbc.queryForObject("SELECT status FROM biz_production_plan WHERE id=?", String.class, historical));

            long task = test.jdbc.queryForObject("""
                SELECT id FROM biz_order_adjustment_task WHERE adjustment_id=? AND target_id=?
                """, Long.class, adjustment, exact);
            test.permissions.when(() -> StpUtil.hasPermission("order:order-adjustment:approve")).thenReturn(true);
            var notReady = assertThrows(ServiceException.class, () -> test.tx.execute(tx ->
                test.service.resolveTask(adjustment, task, "NO_CHANGE", "确认已有承接")));
            assertTrue(notReady.getMessage().contains("投产计划尚未确认"));

            // 模拟投产子系统记录的新版本，使用真实 SQL 核对任务。拆套子款件数不可被套数目标核销。
            test.tx.executeWithoutResult(tx -> {
                test.jdbc.update("""
                    UPDATE biz_production_plan SET status='confirmed',order_revision=2,
                        document=jsonb_set(document,'{groups,0,lines,0,committed}', '4'::jsonb)
                    WHERE id IN (?,?)
                    """, exact, separated);
                test.jdbc.update("UPDATE biz_production_plan SET status='confirmed',order_revision=2 WHERE id=?", partial);
                for (long plan : List.of(exact, partial, separated, historical, customerPlan)) {
                    OrderAdjustmentTaskLifecycle.productionPlanApproved(test.jdbc, plan);
                }
            });
            assertEquals(List.of("AUTO_VERIFIED", "OPEN", "OPEN", "OPEN"), test.jdbc.queryForList("""
                SELECT coalesce(outcome,status) FROM biz_order_adjustment_task WHERE adjustment_id=? ORDER BY target_id
                """, String.class, adjustment));
        });
    }

    @Test
    void selfReversalRejectsActiveProductionAtRequestAndWorkflowEffect() {
        withDb(test -> {
            long order = test.self();
            var approval = new SelfOrderApprovalService(test.jdbc, test.workflows);
            var reversal = new BusinessDocumentReversalApprovalService(test.jdbc);
            long plan = test.selfProduction(order, "draft", "single", SELF_KEY, SELF_KEY, 5);
            var before = test.jdbc.queryForMap("""
                SELECT order_no AS "orderNo",status,revision FROM biz_self_order WHERE id=?
                """, order);
            var requestBlocked = assertThrows(ServiceException.class, () -> test.tx.executeWithoutResult(tx -> {
                test.jdbc.queryForObject("SELECT id FROM biz_self_order WHERE id=? FOR UPDATE", Long.class, order);
                approval.requestReverseApproval(order, 1, "【测试】申请反审核", before);
            }));
            assertTrue(requestBlocked.getMessage().contains("有效投产"));
            assertEquals(0, test.jdbc.queryForObject("""
                SELECT count(*) FROM biz_document_reversal_request WHERE business_type='self_order_unapprove' AND business_id=?
                """, Integer.class, order));

            // 模拟旧审批在新功能上线前已发起，回调仍需校验现存关联，失败后维持原审批状态。
            String key = UUID.randomUUID().toString();
            long instance = -391_000_000L - order;
            test.jdbc.update("""
                INSERT INTO sys_approval_business_instance(business_key,business_type,business_id,business_revision,flow_code,instance_id,state,initiator_id)
                VALUES (?,'self_order_unapprove',?,1,'qa-self-reversal',?,'pending',?)
                """, key, order, instance, MAKER);
            test.jdbc.update("""
                INSERT INTO biz_document_reversal_request(business_type,business_id,business_revision,instance_id,requested_by,reason)
                VALUES ('self_order_unapprove',?,1,?,?,'【测试】已申请')
                """, order, instance, MAKER);
            var event = new ProcessEvent();
            event.setBusinessId(key);
            event.setInstanceId(instance);
            event.setFlowCode("qa-self-reversal");
            event.setStatus("finish");
            var resultBlocked = assertThrows(ServiceException.class, () -> test.tx.executeWithoutResult(tx -> reversal.onProcess(event)));
            assertTrue(resultBlocked.getMessage().contains("有效投产"));
            assertEquals("approved", test.jdbc.queryForObject("SELECT status FROM biz_self_order WHERE id=?", String.class, order));
            assertEquals("pending", test.jdbc.queryForObject("SELECT state FROM biz_document_reversal_request WHERE instance_id=?", String.class, instance));

            test.jdbc.update("UPDATE biz_production_plan SET status='cancelled' WHERE id=?", plan);
            test.tx.executeWithoutResult(tx -> reversal.onProcess(event));
            assertEquals("draft", test.jdbc.queryForObject("SELECT status FROM biz_self_order WHERE id=?", String.class, order));
            assertEquals("approved", test.jdbc.queryForObject("SELECT state FROM biz_document_reversal_request WHERE instance_id=?", String.class, instance));
        });
    }

    private List<String> targetIds(Map<String,Object> preview) {
        return ((List<?>) preview.get("impacts")).stream().map(OrderAdjustmentImpact.Impact.class::cast)
            .map(OrderAdjustmentImpact.Impact::targetId).toList();
    }

    @Test
    void customerConfirmationIsRequiredAndNewTargetCannotPrecedeOriginalOrderDate() {
        withDb(test -> {
            long customerOrder = test.customer();
            long selfOrder = test.self();
            var customerChange = new Change("p0/d0", null, null, LocalDate.of(2026, 12, 31));
            assertThrows(ServiceException.class, () -> test.service.preview(draft("CUSTOMER_ORDER", customerOrder, 1,
                List.of(customerChange), "")));
            assertEquals(true, test.service.preview(draft("CUSTOMER_ORDER", customerOrder, 1,
                List.of(customerChange), "客户 12 月 20 日邮件确认")).get("canCreate"));
            assertEquals(true, test.service.preview(draft("CUSTOMER_ORDER", customerOrder, 1,
                List.of(new Change("p0/d0", KEY, 2, null)), "")).get("canCreate"));
            assertThrows(ServiceException.class, () -> test.service.preview(draft("SELF_ORDER", selfOrder, 1,
                List.of(new Change("self", null, null, LocalDate.of(2026, 12, 1))), "")));
        });
    }

    @Test
    void unassignedTasksFollowSourceScopeAndRejectStaleAssignmentOrRevokedHandlingPermission() {
        withDb(test -> {
            long order = test.customer();
            test.jdbc.update("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,delivery_index,status,document,created_by,updated_by)
                VALUES (?, ?, 1, 'PO-QA', 0, 'confirmed', '{}'::jsonb, ?, ?)
                """, "QA-ADJ-ASSIGN-" + order, order, INITIAL_OWNER_WITHOUT_PERMISSION, INITIAL_OWNER_WITHOUT_PERMISSION);
            long id = test.create(draft("CUSTOMER_ORDER", order, 1, List.of(new Change("p0/d0", KEY, 7, null)), ""));
            test.tx.execute(tx -> test.service.submit(id, 1));
            var approved = test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "无处理人时待分配")));
            long taskId = Long.parseLong(maps(approved.get("impacts")).getFirst().get("taskId").toString());
            assertNull(test.jdbc.queryForObject("SELECT owner_id FROM biz_order_adjustment_task WHERE id=?", Long.class, taskId));

            assertTrue(includesTask(test.service.unassigned(1, 100), taskId));
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            assertFalse(includesTask(test.service.unassigned(1, 100), taskId));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.assign(taskId, RESPONSIBLE, null)));

            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            var assigned = test.tx.execute(tx -> test.service.assign(taskId, RESPONSIBLE, null));
            assertEquals(Long.toString(RESPONSIBLE), assigned.get("ownerId"));
            assertFalse(includesTask(test.service.unassigned(1, 100), taskId));
            var conflict = assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.assign(taskId, BACKUP_OWNER, null)));
            assertTrue(conflict.getMessage().contains("责任人已变化"));

            when(test.assignees.canHandle(RESPONSIBLE)).thenReturn(false);
            doThrow(new ServiceException("该账号缺少任务办理权限")).when(test.assignees).validateOwner(RESPONSIBLE);
            assertTrue(includesTask(test.service.unassigned(1, 100), taskId));
            test.login.when(LoginHelper::getUserId).thenReturn(RESPONSIBLE);
            assertThrows(ServiceException.class, () -> test.service.myTasks("OPEN", 1, 20));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveMyTask(taskId, "OFFLINE", "已撤权")));
            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            var reassigned = test.tx.execute(tx -> test.service.assign(taskId, BACKUP_OWNER, RESPONSIBLE));
            assertEquals(Long.toString(BACKUP_OWNER), reassigned.get("ownerId"));
        });
    }

    /** 保留会话菜单，逐项撤销当前权限并验证浏览、重试和写入的限制。 */
    @Test
    void ordinaryAdjustmentRoutesRejectRevokedSourceAndMaintenancePermissions() {
        withDb(test -> {
            long order = test.customer();
            var input = draft("CUSTOMER_ORDER", order, 1, List.of(new Change("p0/d0", KEY, 7, null)), "");
            var request = new BatchInput(UUID.randomUUID().toString(), List.of(input));
            var batch = test.service.createBatch(request);
            long id = Long.parseLong(maps(batch.get("results")).getFirst().get("id").toString());
            var update = new DraftInput(input.sourceType(), order, 1, input.reason(), input.customerConfirmation(), input.changes(), 1);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(true);
            test.login.when(LoginHelper::getUserId).thenReturn(REVIEWER);
            assertEquals(1L, test.service.list("CUSTOMER_ORDER", order, null, null, 1, 20).get("total"));
            assertDoesNotThrow(() -> test.service.preview(input));

            when(test.assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(
                "order:order-adjustment:*", "order:customer-order:list")));
            assertEquals(0L, test.service.list("CUSTOMER_ORDER", order, null, null, 1, 20).get("total"));
            assertThrows(ServiceException.class, () -> test.service.source("CUSTOMER_ORDER", order));
            assertThrows(ServiceException.class, () -> test.service.preview(input));
            assertThrows(ServiceException.class, () -> test.service.detail(id));

            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            when(test.assignees.taskAccess(MAKER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of("order:order-adjustment:*")));
            assertThrows(ServiceException.class, () -> test.service.sources("CUSTOMER_ORDER", "", 1, 20));
            assertThrows(ServiceException.class, () -> test.service.detail(id));
            assertTrue(maps(test.service.createBatch(request).get("results")).getFirst().containsKey("error"));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.submit(id, 1)));

            when(test.assignees.taskAccess(MAKER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(
                "order:order-adjustment:list", "order:customer-order:list")));
            assertDoesNotThrow(() -> test.service.detail(id));
            assertThrows(ServiceException.class, () -> test.service.preview(input));
            assertTrue(maps(test.service.createBatch(request).get("results")).getFirst().containsKey("error"));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.update(id, update)));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.voidDraft(id, 1, "旧会话不能作废")));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.submit(id, 1)));
            assertEquals("DRAFT", test.service.detail(id).get("status"));
            assertEquals(1, test.service.detail(id).get("revision"));
        });
    }

    /** 会话仍持有旧授权时，不能查看、列候选、指派或代办失去权限的原单任务。 */
    @Test
    void taskAdministrationChecksLivePermissionsBeforeUsingCachedSourceScope() {
        withDb(test -> {
            long order = test.customer();
            test.jdbc.update("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,delivery_index,status,document,created_by,updated_by)
                VALUES (?, ?, 1, 'PO-QA', 0, 'confirmed', '{}'::jsonb, ?, ?)
                """, "QA-ADJ-LIVE-TASK-" + order, order, MAKER, MAKER);
            long id = test.create(draft("CUSTOMER_ORDER", order, 1, List.of(new Change("p0/d0", KEY, 7, null)), ""));
            test.tx.execute(tx -> test.service.submit(id, 1));
            var approved = test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "核对任务权限")));
            long taskId = Long.parseLong(maps(approved.get("impacts")).getFirst().get("taskId").toString());
            test.permissions.when(() -> StpUtil.hasPermission("order:order-adjustment:approve")).thenReturn(true);
            test.permissions.when(() -> StpUtil.hasPermission("order:customer-order:review")).thenReturn(true);

            var base = List.of("order:order-adjustment:list", "order:order-adjustment:handle");
            var withoutApprove = new OrderAdjustmentAssignee.TaskAccess(List.of(base.get(0), base.get(1), "order:customer-order:*"));
            when(test.assignees.taskAccess(MAKER)).thenReturn(withoutApprove);
            assertThrows(ServiceException.class, () -> test.service.unassigned(1, 20));
            assertThrows(ServiceException.class, () -> test.service.checkAssignableTask(taskId));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.assign(taskId, RESPONSIBLE, null)));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveTask(id, taskId, "NO_CHANGE", "旧会话不能代办")));

            when(test.assignees.taskAccess(MAKER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of("order:order-adjustment:*")));
            assertFalse(includesTask(test.service.unassigned(1, 20), taskId));
            assertThrows(ServiceException.class, () -> test.service.checkAssignableTask(taskId));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.assign(taskId, RESPONSIBLE, null)));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveTask(id, taskId, "NO_CHANGE", "已撤原单查看")));

            var customerListOnly = new OrderAdjustmentAssignee.TaskAccess(List.of("order:order-adjustment:*", "order:customer-order:list"));
            when(test.assignees.taskAccess(MAKER)).thenReturn(customerListOnly);
            assertTrue(includesTask(test.service.unassigned(1, 20), taskId));
            assertDoesNotThrow(() -> test.service.checkAssignableTask(taskId));

            // 同样权限的非制单人只能凭实时原单审核权限越过人员范围，旧会话的审核权单独无效。
            test.login.when(LoginHelper::getUserId).thenReturn(BACKUP_OWNER);
            when(test.assignees.taskAccess(BACKUP_OWNER)).thenReturn(customerListOnly);
            assertFalse(includesTask(test.service.unassigned(1, 20), taskId));
            assertThrows(ServiceException.class, () -> test.service.checkAssignableTask(taskId));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.assign(taskId, RESPONSIBLE, null)));
            assertThrows(ServiceException.class, () -> test.tx.execute(tx -> test.service.resolveTask(id, taskId, "NO_CHANGE", "旧审核权限不能代办")));
            assertEquals(Map.of("status", "OPEN", "resolution", ""), test.jdbc.queryForMap(
                "SELECT status,resolution FROM biz_order_adjustment_task WHERE id=? AND owner_id IS NULL", taskId));

            test.login.when(LoginHelper::getUserId).thenReturn(MAKER);
            test.tx.execute(tx -> test.service.resolveTask(id, taskId, "NO_CHANGE", "当前权限恢复后代办"));
            assertThrows(ServiceException.class, () -> test.service.checkAssignableTask(taskId));
        });
    }

    private boolean includesTask(Map<String,Object> page, long taskId) {
        return maps(page.get("rows")).stream().anyMatch(task -> Long.toString(taskId).equals(task.get("taskId")));
    }

    @Test
    void customerWithoutDownstreamCanAdjustQuantityMoreThanOnceAndStillUseReversal() {
        withDb(test -> {
            long order = test.customer();
            for (int revision : List.of(1, 2)) {
                var change = new Change("p0/d0", KEY, 6 + revision, null);
                long id = test.create(draft("CUSTOMER_ORDER", order, revision, List.of(change), ""));
                test.tx.execute(tx -> test.service.submit(id, 1));
                var approved = test.tx.execute(tx -> test.service.decision(id, new Decision(2, "approve", "审核改量")));
                assertEquals("EFFECTIVE", approved.get("status"));
                assertEquals(0, maps(approved.get("impacts")).size());
                OrderAdjustmentService.assertNoPendingAdjustment(test.jdbc, Type.CUSTOMER_ORDER, order);
            }
            assertEquals("13", test.jdbc.queryForObject("SELECT document#>>'{pos,0,lines,0,quantity}' FROM biz_customer_order WHERE id=?", String.class, order));
        });
    }

    @Test
    void reversedCustomerScheduleAllowsReorderQuantityAndDestinationEditsButRejectsDateSwaps() {
        withDb(test -> {
            long order = test.customer();
            var seeded = JsonUtils.parseMap(test.jdbc.queryForObject("SELECT document::text FROM biz_customer_order WHERE id=?", String.class, order));
            var seededPos = new ArrayList<>(maps(seeded.get("pos")));
            var seededBatches = maps(seededPos.getFirst().get("deliveries"));
            seededBatches.getFirst().put("destination", "北仓");
            seededBatches.getLast().put("destination", "南仓");
            seededPos.add(new java.util.LinkedHashMap<>(Map.of("number", "PO-SECOND", "due", "2026-12-31", "deliveries", List.of())));
            seeded.put("pos", seededPos);
            test.jdbc.update("UPDATE biz_customer_order SET document=?::jsonb WHERE id=?", JsonUtils.toJsonString(seeded), order);
            var controller = new CustomerOrderController(test.jdbc, null, test.workflows, test.demand, null, null, null);
            var reversed = test.tx.execute(tx -> controller.requestReverseApproval(order,
                new CustomerOrderController.ReverseApprovalRequest(1, "反审后修订数量")));
            assertEquals(true, reversed.getData().get("approvedScheduleLocked"));
            var document = JsonUtils.parseMap(test.jdbc.queryForObject("SELECT document::text FROM biz_customer_order WHERE id=?", String.class, order));
            var pos = new ArrayList<>(maps(document.get("pos")));
            document.put("pos", pos);
            var firstPo = pos.getFirst();
            var firstBatches = new ArrayList<>(maps(firstPo.get("deliveries")));
            firstPo.put("deliveries", firstBatches);
            assertNotNull(firstBatches.getFirst().get("batchKey"));
            assertNotNull(firstBatches.getLast().get("batchKey"));

            // 调换 PO 和交付批次的数组位置，改数量与目的地，不应误报交期修改。
            Collections.reverse(pos);
            Collections.reverse(firstBatches);
            firstBatches.getFirst().put("destination", "新南仓");
            map(firstBatches.getFirst().get("allocations")).put(KEY, 7);
            assertDoesNotThrow(() -> OrderApprovedSchedule.verifyCustomerSave(test.jdbc, order, document));

            // 分批交期未变时也不能绕过订单调整单改动正式 PO 默认交期。
            Object priorDue = firstPo.put("due", "2030-03-15");
            assertThrows(ServiceException.class, () -> OrderApprovedSchedule.verifyCustomerSave(test.jdbc, order, document));
            firstPo.put("due", priorDue);

            // 交换两个真实批次的日期时，整单日期集合未变，仍必须按稳定批次键拦截。
            var first = firstBatches.getFirst();
            var last = firstBatches.getLast();
            Object originalDate = first.get("date");
            first.put("date", last.get("date"));
            last.put("date", originalDate);
            assertThrows(ServiceException.class, () -> OrderApprovedSchedule.verifyCustomerSave(test.jdbc, order, document));
            first.remove("batchKey");
            last.remove("batchKey");
            assertThrows(ServiceException.class, () -> OrderApprovedSchedule.verifyCustomerSave(test.jdbc, order, document));
        });
    }

    @Test
    void refreshesReversalStateAfterAnEarlierTransactionReleasesTheSourceLock() {
        withDb(test -> {
            long order = test.self();
            // 先在主线程装载项目 JSON 配置，等待者只使用真实行锁和工作流来源读取逻辑。
            test.service.source("SELF_ORDER", order);
            var source = new OrderAdjustmentSource(test.jdbc);
            try (var executor = Executors.newSingleThreadExecutor()) {
                var workerPid = new AtomicInteger();
                var started = new CountDownLatch(1);
                var future = new AtomicReference<Future<Source>>();
                test.tx.executeWithoutResult(tx -> {
                    test.jdbc.queryForObject("SELECT id FROM biz_self_order WHERE id=? FOR UPDATE", Long.class, order);
                    test.jdbc.update("""
                        INSERT INTO biz_document_reversal_request
                            (business_type,business_id,business_revision,instance_id,requested_by,reason)
                        VALUES ('self_order_unapprove',?,1,?,?,'【测试】反审核申请先持有原单行锁')
                        """, order, -380000000L - order, MAKER);
                    future.set(executor.submit(() -> test.tx.execute(worker -> {
                        workerPid.set(test.jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        started.countDown();
                        return source.readForWorkflow(Type.SELF_ORDER, order);
                    })));
                    try {
                        assertTrue(started.await(5, TimeUnit.SECONDS));
                        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                        // 用阻塞 PID 确认读语句已经等锁，避免并发用例依赖固定 sleep 先后。
                        while (!Boolean.TRUE.equals(test.jdbc.queryForObject(
                            "SELECT cardinality(pg_blocking_pids(?)) > 0", Boolean.class, workerPid.get()))) {
                            assertTrue(System.nanoTime() < deadline, "等待者应被第一事务阻塞");
                            Thread.sleep(10);
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        fail(interrupted);
                    }
                });
                var loaded = future.get().get(5, TimeUnit.SECONDS);
                assertTrue(loaded.reversing());
                assertThrows(ServiceException.class, () -> loaded.requireApproved(1));
            } catch (Exception failure) {
                fail(failure);
            }
        });
    }

    private DraftInput self(long order, int revision, int quantity) {
        return draft("SELF_ORDER", order, revision, List.of(new Change("self", SELF_KEY, quantity, null)), "");
    }

    private DraftInput draft(String type, long order, int revision, List<Change> changes, String confirmation) {
        return new DraftInput(type, order, revision, "【测试】调整有效需求", confirmation, changes, null);
    }

    private void withDb(Consumer<TestContext> scenario) {
        var env = System.getenv();
        var dataSource = new DriverManagerDataSource(env.get("ZY_TEST_JDBC_URL"), env.get("ZY_TEST_DB_USER"), env.get("ZY_TEST_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        assertEquals(env.get("ZY_TEST_INSTANCE_NONCE"), jdbc.queryForObject("SELECT current_setting('zy.flyway_trial')", String.class));
        assertEquals("zy_flyway_scenario", jdbc.queryForObject("SELECT current_database()", String.class));
        var txManager = new DataSourceTransactionManager(dataSource);
        var workflows = mock(BusinessApprovalWorkflowService.class);
        // 默认场景没有审批绑定，按真实审批服务的返回约定明确返回空实例。
        when(workflows.submit(eq(BUSINESS_TYPE), anyLong(), anyInt(), anyString())).thenReturn(null);
        var calculator = mock(OrderMaterialCalculation.class);
        var demand = new MaterialDemandPlanService(jdbc, calculator);
        var source = new OrderAdjustmentSource(jdbc);
        var messages = mock(ISysMessageService.class);
        var assignees = mock(OrderAdjustmentAssignee.class);
        // Mockito 将未配置的 Long 返回为 0；显式让未找到办理人的语义对应数据库 NULL。
        when(assignees.findOwner(any(), any(), anyString(), anyLong())).thenReturn(null);
        when(assignees.findOwner(any(), eq(RESPONSIBLE), anyString(), anyLong())).thenReturn(RESPONSIBLE);
        when(assignees.canHandle(RESPONSIBLE)).thenReturn(true);
        when(assignees.canHandle(BACKUP_OWNER)).thenReturn(true);
        when(assignees.taskAccess(anyLong())).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(
            "order:order-adjustment:*", "order:customer-order:*", "order:self-order:*")));
        demand.useAdjustmentTaskLifecycle(new OrderAdjustmentTaskLifecycle(jdbc, assignees, messages));
        var impact = new OrderAdjustmentImpact(jdbc, calculator, demand, messages, assignees);
        var service = new OrderAdjustmentService(jdbc, source, impact, workflows, txManager);
        try (var login = mockStatic(LoginHelper.class); var permissions = mockStatic(StpUtil.class);
             var spring = mockStatic(SpringUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(MAKER);
            permissions.when(() -> StpUtil.hasPermission("order:customer-order:list")).thenReturn(true);
            permissions.when(() -> StpUtil.hasPermission("order:self-order:list")).thenReturn(true);
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            scenario.accept(new TestContext(jdbc, service, demand, workflows, messages, assignees,
                new TransactionTemplate(txManager), login, permissions, audit));
        }
    }

    private record TestContext(JdbcTemplate jdbc, OrderAdjustmentService service, MaterialDemandPlanService demand,
                               BusinessApprovalWorkflowService workflows, ISysMessageService messages, OrderAdjustmentAssignee assignees, TransactionTemplate tx,
                               MockedStatic<LoginHelper> login, MockedStatic<StpUtil> permissions, MockedStatic<BusinessAudit> audit) {
        Map<String,Object> adjustCustomer(long order, int revision, List<Change> changes, String confirmation) {
            long id = create(new DraftInput("CUSTOMER_ORDER", order, revision, "【测试】连续调整", confirmation, changes, null));
            tx.execute(status -> service.submit(id, 1));
            var effective = tx.execute(status -> service.decision(id, new Decision(2, "approve", "确认最新目标")));
            return maps(effective.get("impacts")).stream().filter(impact -> "MATERIAL_DEMAND_PLAN".equals(impact.get("targetType")))
                .findFirst().orElseThrow();
        }

        ProcessEvent materialEvent(long planId, int revision, String status) {
            String key = UUID.randomUUID().toString();
            long instanceId = -100 * planId - revision;
            jdbc.update("""
                INSERT INTO sys_approval_business_instance(business_key,business_type,business_id,business_revision,flow_code,instance_id,state,initiator_id)
                VALUES (?,'material_demand_plan',?,?,'qa-material-adjustment',?,'pending',?)
                """, key, planId, revision, instanceId, MAKER);
            var event = new ProcessEvent();
            event.setBusinessId(key);
            event.setFlowCode("qa-material-adjustment");
            event.setInstanceId(instanceId);
            event.setStatus(status);
            return event;
        }

        long self() {
            return jdbc.queryForObject("""
                INSERT INTO biz_self_order(order_no,company_id,target_date,document,created_by,status)
                SELECT ?,company_id,DATE '2026-12-26',
                  '{"date":"2026-12-18","lines":[{"styleId":"11","specKey":"single:12:13","quantity":5,"styleName":"QA款"}]}'::jsonb,
                  ?,'approved' FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1 RETURNING id
                """, Long.class, "QA-ADJ-" + UUID.randomUUID().toString().substring(0, 16), MAKER);
        }

        long selfProduction(long order, String status, String mode, String lineKey, String sourceLineKey, int committed) {
            return jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,self_order_id,order_revision,status,document,created_by,updated_by)
                VALUES (?, ?, 1, ?, jsonb_build_object('sourceType','SELF_ORDER','scopeKey','self','groups',jsonb_build_array(
                    jsonb_build_object('scopeKey','self','productionMode',?::text,'dueDate','2026-12-26','lines',jsonb_build_array(
                        jsonb_build_object('lineKey',?::text,'sourceLineKey',?::text,'committed',?::integer))))), ?, ?) RETURNING id
                """, Long.class, "QA-SELF-" + UUID.randomUUID().toString().substring(0, 16),
                order, status, mode, lineKey, sourceLineKey, committed, MAKER, MAKER);
        }

        long customer() {
            long customer = jdbc.queryForObject("""
                INSERT INTO customer_master(customer_name,sales_representative_id)
                SELECT '【测试】调整客户',user_id FROM sys_user ORDER BY user_id LIMIT 1 RETURNING customer_id
                """, Long.class);
            return jdbc.queryForObject("""
                INSERT INTO biz_customer_order(order_no,company_id,customer_id,sales_id,created_by,document,status)
                SELECT ?, (SELECT company_id FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1),customer_id,
                    (SELECT user_id FROM sys_user ORDER BY user_id LIMIT 1),?,
                    jsonb_build_object('pos',jsonb_build_array(jsonb_build_object('number','PO-QA','date','2026-12-18',
                        'lines',jsonb_build_array(jsonb_build_object('key',?::text,'quantity',10,'unitPrice',2.00,'styleId','11')),
                        'deliveries',jsonb_build_array(
                            jsonb_build_object('date','2026-12-26','allocations',jsonb_build_object(?::text,5)),
                            jsonb_build_object('date','2026-12-27','allocations',jsonb_build_object(?::text,5)))))),
                    'approved' FROM customer_master WHERE customer_id=? RETURNING id
                """, Long.class, "QA-ADJ-" + UUID.randomUUID(), MAKER, KEY, KEY, KEY, customer);
        }

        long create(DraftInput input) {
            var batch = service.createBatch(new BatchInput(UUID.randomUUID().toString(), List.of(input)));
            var result = maps(batch.get("results")).getFirst();
            assertFalse(result.containsKey("error"), result::toString);
            return Long.parseLong(result.get("id").toString());
        }
    }
}
