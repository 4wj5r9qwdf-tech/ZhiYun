/*
 * 文件版本：1.0.1
 * 文件用途：验证自主订单审核和反审核的 PostgreSQL 状态与审批关联。
 * 功能目的：覆盖状态版本、操作权限和重复回调。
 * 设计思路：在回滚事务内写入测试单据。
 * 实现方法：模拟登录与流程启动，调用真实 ERP 单据逻辑及共享结果监听器。
 * 关键约束：Warm-Flow 启动及办理由测试替身处理。
 * 依赖与引用：sql/自主订单审批_20261218.sql；Docs/功能任务/ZY-ERP-20261217-自主订单.md
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-18
 * 当前责任人：待确认
 * 最近修改人员：Codex（整合）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261217-自主订单，整合自主订单规格与审批，覆盖历史反审核的订单查看范围。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex（整合）
 * 测试状态：隔离 PostgreSQL 及 Maven 契约测试通过。
 * 测试范围与记录位置：直接办理、回调和旧反审核详情访问边界，见 Maven Surefire 报告。
 */
/*
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，回归直接和流程反审核交期保护。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：Maven Surefire SelfOrderApprovalContractTest。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.BusinessApprovalWorkflowService;
import org.dromara.web.service.BusinessDocumentReversalApprovalService;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.CustomerOrderApprovalService;
import org.dromara.web.service.MaterialDemandPlanService;
import org.dromara.web.service.OrderMaterialCalculation;
import org.dromara.web.service.SelfOrderApprovalService;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "ZY_SELF_ORDER_TEST_DB", matches = "1")
class SelfOrderApprovalContractTest {
    private static final long ORDER_MAKER = -12181L;
    private static final long OTHER_EMPLOYEE = -12182L;

    /** 无绑定时走订单权限，按版本回读状态和审核意见。 */
    @Test
    void editsOnlyDraftsAndEnforcesOwnerPermissionsAndRevisionOnDirectActions() {
        withOrder(test -> {
            var controller = test.controller();
            long order = test.order();
            test.login().when(LoginHelper::getUserId).thenReturn(OTHER_EMPLOYEE);
            assertThrows(ServiceException.class, () -> controller.transition(order, new SelfOrderController.Action(1, "submit", null)));
            test.login().when(LoginHelper::getUserId).thenReturn(ORDER_MAKER);
            assertState(test, "draft", 1);

            var noFlow = assertThrows(ServiceException.class, () -> controller.transition(order, new SelfOrderController.Action(1, "submit", null)));
            assertEquals("当前未配置审批流程，请直接审核", noFlow.getMessage());
            test.permissions().verify(() -> StpUtil.checkPermission("order:self-order:submit"));
            assertState(test, "draft", 1);

            String review = "order:self-order:review";
            test.permissions().when(() -> StpUtil.checkPermission(review)).thenThrow(new NotPermissionException(review));
            assertThrows(NotPermissionException.class, () -> controller.transition(order, new SelfOrderController.Action(1, "approve", "无权办理")));
            assertState(test, "draft", 1);
            test.permissions().reset();

            test.login().when(LoginHelper::getUserId).thenReturn(OTHER_EMPLOYEE);
            test.permissions().when(() -> StpUtil.hasPermission(review)).thenReturn(true);
            assertFalse((Boolean) controller.transition(order, new SelfOrderController.Action(1, "approve", " 核对完成 ")).getData().get("canMaintain"));
            test.login().when(LoginHelper::getUserId).thenReturn(ORDER_MAKER);
            assertState(test, "approved", 2);
            assertEquals("核对完成", reviewNote(test));
            var locked = assertThrows(ServiceException.class, () -> controller.save(edit(test, 2)));
            assertEquals("仅草稿自主订单可以编辑", locked.getMessage());
            assertThrows(ServiceException.class, () -> controller.requestReverseApproval(order,
                new SelfOrderController.ReverseApprovalRequest(1, "旧页面")));

            assertThrows(ServiceException.class, () -> controller.requestReverseApproval(order,
                new SelfOrderController.ReverseApprovalRequest(2, " ")));
            assertState(test, "approved", 2);
            controller.requestReverseApproval(order, new SelfOrderController.ReverseApprovalRequest(2, "修订生产批次"));
            test.permissions().verify(() -> StpUtil.checkPermission("order:self-order:unapprove"), org.mockito.Mockito.atLeastOnce());
            assertState(test, "draft", 3);
            assertEquals(true, controller.detail(order).getData().get("approvedScheduleLocked"));
            var changedDate = new SelfOrderController.Input(order, 3, test.company(), LocalDate.of(2026, 12, 18),
                LocalDate.of(2026, 12, 27), "【测试】反审后改期", "", edit(test, 3).lines());
            var protectedDate = assertThrows(ServiceException.class, () -> controller.save(changedDate));
            assertTrue(protectedDate.getMessage().contains("已审目标完工日"));
            controller.save(edit(test, 3));
            assertState(test, "draft", 4);
            assertEquals(6, quantity(test));
            assertEquals(0L, test.jdbc().queryForObject("""
                SELECT count(*) FROM biz_document_reversal_request WHERE business_type='self_order_unapprove' AND business_id=?
                """, Long.class, order));
        });
    }

    /** 已绑定流程时复用业务关联和回调，保留原审核实例及每次反审核历史。 */
    @Test
    void workflowCallbacksKeepApprovedOrderUntilReversalPasses() {
        withOrder(test -> {
            var controller = test.controller();
            long order = test.order();
            var ordinary = new ApprovalLink("self_order", "self_order_QA", -10 * order - 1, UUID.randomUUID().toString());
            var rejected = new ApprovalLink("self_order_unapprove", "self_order_unapprove_QA", -10 * order - 2, UUID.randomUUID().toString());
            var approved = new ApprovalLink("self_order_unapprove", "self_order_unapprove_QA", -10 * order - 3, UUID.randomUUID().toString());
            var demandPlans = mock(MaterialDemandPlanService.class);
            var orderListener = new CustomerOrderApprovalService(test.jdbc(), test.workflows(), demandPlans);
            var reversalListener = new BusinessDocumentReversalApprovalService(test.jdbc());

            when(test.workflows().lockBinding(ordinary.type())).thenReturn(true);
            when(test.workflows().isBound(ordinary.type())).thenReturn(true);
            when(test.workflows().submitRequired(ordinary.type(), order, 2, test.orderNo()))
                .thenAnswer(call -> addLink(test, ordinary, 2));
            assertThrows(ServiceException.class, () -> controller.transition(order, new SelfOrderController.Action(1, "approve", null)));
            controller.transition(order, new SelfOrderController.Action(1, "submit", null));
            assertState(test, "submitted", 2);
            assertThrows(ServiceException.class, () -> controller.transition(order, new SelfOrderController.Action(2, "approve", "绕过待办")));
            assertThrows(ServiceException.class, () -> controller.transition(order, new SelfOrderController.Action(2, "unsubmit", null)));
            var mismatched = event(ordinary, "finish", "其他流程");
            mismatched.setFlowCode("customer_order_QA");
            orderListener.onProcess(mismatched);
            assertState(test, "submitted", 2);
            orderListener.onProcess(event(ordinary, "finish", "待办审核通过"));
            orderListener.onProcess(event(ordinary, "finish", "重复事件"));
            assertState(test, "approved", 3);
            assertEquals("待办审核通过", reviewNote(test));
            assertEquals("approved", linkState(test, ordinary));
            verifyNoInteractions(demandPlans);

            when(test.workflows().lockBinding(rejected.type())).thenReturn(true);
            when(test.workflows().isBound(rejected.type())).thenReturn(true);
            when(test.workflows().submitRequired(rejected.type(), order, 3, test.orderNo()))
                .thenAnswer(call -> addLink(test, rejected, 3))
                .thenAnswer(call -> addLink(test, approved, 3));
            var reverse = new SelfOrderController.ReverseApprovalRequest(3, "重新核对数量");
            controller.requestReverseApproval(order, reverse);
            assertState(test, "approved", 3);
            assertTrue((Boolean) controller.detail(order).getData().get("reverseApprovalPending"));
            assertThrows(ServiceException.class, () -> controller.requestReverseApproval(order, reverse));
            reversalListener.onProcess(event(rejected, "back", "保持原单"));
            assertState(test, "approved", 3);
            assertFalse((Boolean) controller.detail(order).getData().get("reverseApprovalPending"));
            assertEquals(Map.of("state", "rejected", "reason", "重新核对数量", "result_message", "保持原单"), request(test, rejected));
            assertEquals("rejected", linkState(test, rejected));

            controller.requestReverseApproval(order, reverse);
            reversalListener.onProcess(event(approved, "finish", "同意重新确认"));
            reversalListener.onProcess(event(approved, "finish", "重复事件"));
            assertState(test, "draft", 4);
            assertEquals(true, controller.detail(order).getData().get("approvedScheduleLocked"));
            assertEquals("2026-12-26", test.jdbc().queryForObject("""
                SELECT schedule->>'targetDate' FROM biz_order_approved_schedule
                WHERE source_type='SELF_ORDER' AND order_id=? AND order_revision=3
                """, String.class, order));
            assertEquals("同意重新确认", reviewNote(test));
            assertEquals(Map.of("state", "approved", "reason", "重新核对数量", "result_message", "同意重新确认"), request(test, approved));
            assertEquals("approved", linkState(test, approved));
            assertEquals("approved", linkState(test, ordinary));
            assertEquals(5, quantity(test));
        });
    }

    /** 反审核办理权只开放待办对应的版本，已办和抄送不能穿透到后续草稿。 */
    @Test
    void historicalReversalDoesNotGrantAccessToLaterDraft() {
        withOrder(test -> {
            var jdbc = test.jdbc();
            var link = new ApprovalLink("self_order_unapprove", "self_order_history_QA", -10 * test.order() - 4, UUID.randomUUID().toString());
            long definition = link.instanceId() - 1;
            long task = link.instanceId() - 2;
            long finished = link.instanceId() - 3;
            long copy = link.instanceId() - 4;
            var orders = test.controller();
            orders.transition(test.order(), new SelfOrderController.Action(1, "approve", "首次审核"));
            when(test.workflows().lockBinding(link.type())).thenReturn(true);
            when(test.workflows().submitRequired(link.type(), test.order(), 2, test.orderNo()))
                .thenAnswer(call -> addLink(test, link, 2));
            orders.requestReverseApproval(test.order(), new SelfOrderController.ReverseApprovalRequest(2, "核对订单"));
            jdbc.update("INSERT INTO flow_definition(id,flow_code,flow_name,version) VALUES (?,?,'测试自主反审','1')",
                definition, link.flowCode());
            jdbc.update("""
                INSERT INTO flow_instance(id,definition_id,business_id,node_type,node_code,flow_status,create_by)
                VALUES (?,?,?,1,'review','waiting',?)
                """, link.instanceId(), definition, link.businessKey(), Long.toString(ORDER_MAKER));
            jdbc.update("""
                INSERT INTO flow_task(id,definition_id,instance_id,node_code,node_type,flow_status)
                VALUES (?,?,?,'review',1,'pending')
                """, task, definition, link.instanceId());
            jdbc.update("INSERT INTO flow_user(id,type,processed_by,associated) VALUES (?,'1',?,?)",
                task, Long.toString(OTHER_EMPLOYEE), task);
            jdbc.update("""
                INSERT INTO flow_his_task(id,definition_id,instance_id,task_id,node_code,node_type,skip_type,flow_status,approver)
                VALUES (?,?,?,?,'review',1,'PASS','finish',?), (?,?,?,?,'review',1,'NONE','copy',?)
                """, finished, definition, link.instanceId(), task, Long.toString(OTHER_EMPLOYEE),
                copy, definition, link.instanceId(), copy, Long.toString(ORDER_MAKER));
            jdbc.update("INSERT INTO flow_user(id,type,processed_by,associated) VALUES (?,'4',?,?)",
                copy, Long.toString(OTHER_EMPLOYEE), copy);

            var approvals = new CustomerOrderApprovalController(jdbc, null, null, null, null);
            test.login().when(LoginHelper::getUserId).thenReturn(OTHER_EMPLOYEE);
            test.login().when(LoginHelper::getUserIdStr).thenReturn(Long.toString(OTHER_EMPLOYEE));
            test.permissions().when(() -> StpUtil.hasPermission("order:self-order:unapprove")).thenReturn(true);
            assertEquals("approved", approvals.detail(task).getData().get("status"));
            new BusinessDocumentReversalApprovalService(jdbc).onProcess(event(link, "finish", "同意重新确认"));
            jdbc.update("UPDATE flow_instance SET flow_status='finish' WHERE id=?", link.instanceId());
            test.login().when(LoginHelper::getUserId).thenReturn(ORDER_MAKER);
            var input = edit(test, 3);
            orders.save(new SelfOrderController.Input(input.id(), input.revision(), input.companyId(), input.date(),
                input.targetDate(), input.batch(), "仅新草稿可见的备注", input.lines()));
            assertState(test, "draft", 4);
            assertEquals(6, quantity(test));

            test.login().when(LoginHelper::getUserId).thenReturn(OTHER_EMPLOYEE);
            assertThrows(ServiceException.class, () -> approvals.finishedDetail(finished));
            assertThrows(ServiceException.class, () -> approvals.copiedHistory(copy));
            // 有当前订单审核范围时，原有的详情查看能力仍在。
            test.permissions().when(() -> StpUtil.hasPermission("order:self-order:review")).thenReturn(true);
            var document = (Map<?,?>) approvals.finishedDetail(finished).getData().get("document");
            assertEquals("仅新草稿可见的备注", document.get("remark"));
            assertEquals(document, approvals.copiedHistory(copy).getData().get("document"));

            // 模拟残留待办指向另一已审核版本，使用当前版本仍须重新授权。
            jdbc.update("UPDATE flow_instance SET flow_status='waiting' WHERE id=?", link.instanceId());
            jdbc.update("UPDATE sys_approval_business_instance SET state='pending' WHERE instance_id=?", link.instanceId());
            jdbc.update("UPDATE biz_self_order SET status='approved' WHERE id=?", test.order());
            assertThrows(ServiceException.class, () -> approvals.detail(task));
        });
    }

    /** 事务内建立一笔符合提交条件的历史快照，例程结束自动回滚。 */
    private void withOrder(Consumer<ApprovalTest> scenario) {
        var env = System.getenv();
        assertTrue(Set.of("localhost", "127.0.0.1", "::1").contains(env.get("DB_HOST")));
        var ds = new DriverManagerDataSource("jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT") + "/" + env.get("DB_NAME"),
            env.get("DB_USER"), env.get("DB_PASSWORD"));
        var jdbc = new JdbcTemplate(ds);
        var workflows = mock(BusinessApprovalWorkflowService.class);
        var controller = new SelfOrderController(jdbc, mock(CategoryAccessService.class), mock(OrderMaterialCalculation.class),
            new SelfOrderApprovalService(jdbc, workflows));
        try (var login = mockStatic(LoginHelper.class); var permissions = mockStatic(StpUtil.class);
             var spring = mockStatic(SpringUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(ORDER_MAKER);
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                String orderNo = "QA-SOA-" + UUID.randomUUID().toString().substring(0, 16);
                long company = jdbc.queryForObject("SELECT company_id FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1", Long.class);
                long order = jdbc.queryForObject("""
                    INSERT INTO biz_self_order(order_no,company_id,target_date,document,created_by)
                    VALUES (?,?,DATE '2026-12-26','{
                      "date":"2026-12-18","batch":"【测试】自主订单审核","companyName":"测试公司",
                      "lines":[{"styleId":"-1","specKey":"single:-1:-1","quantity":5,"productionMode":"single","brandId":null,"skuCode":"QA-SKU"}]
                    }'::jsonb,?) RETURNING id
                    """, Long.class, orderNo, company, ORDER_MAKER);
                scenario.accept(new ApprovalTest(jdbc, controller, workflows, login, permissions, orderNo, order, company));
            });
        }
    }

    private record ApprovalTest(JdbcTemplate jdbc, SelfOrderController controller, BusinessApprovalWorkflowService workflows,
                                MockedStatic<LoginHelper> login, MockedStatic<StpUtil> permissions, String orderNo, long order, long company) {}

    private record ApprovalLink(String type, String flowCode, long instanceId, String businessKey) {}

    private SelfOrderController.Input edit(ApprovalTest test, int revision) {
        return new SelfOrderController.Input(test.order(), revision, test.company(), LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 26),
            "【测试】审核后改量", "", List.of(new SelfOrderController.Line(-1L, "single:-1:-1", null, null, 6)));
    }

    /** 模拟共享流程启动成功后的业务关联，仍由生产代码创建反审核申请和处理事件。 */
    private Long addLink(ApprovalTest test, ApprovalLink link, int revision) {
        test.jdbc().update("""
            INSERT INTO sys_approval_business_instance(business_key,business_type,business_id,business_revision,flow_code,instance_id,state,initiator_id)
            VALUES (?,?,?,?,?,?,'pending',?)
            """, link.businessKey(), link.type(), test.order(), revision, link.flowCode(), link.instanceId(), ORDER_MAKER);
        return link.instanceId();
    }

    private ProcessEvent event(ApprovalLink link, String status, String message) {
        var event = new ProcessEvent();
        event.setBusinessId(link.businessKey());
        event.setInstanceId(link.instanceId());
        event.setFlowCode(link.flowCode());
        event.setStatus(status);
        event.setParams(Map.of("message", message));
        return event;
    }

    /** 单据详情和按状态过滤的分页读取同一落库结果。 */
    private void assertState(ApprovalTest test, String status, int revision) {
        var detail = test.controller().detail(test.order()).getData();
        assertEquals(status, detail.get("status"));
        assertEquals(revision, detail.get("revision"));
        assertEquals(1, test.controller().list(test.orderNo(), status, 1, 20).getData().total());
        assertEquals(0, test.controller().list(test.orderNo(), "draft".equals(status) ? "approved" : "draft", 1, 20).getData().total());
    }

    private String reviewNote(ApprovalTest test) {
        return test.jdbc().queryForObject("SELECT document->>'reviewNote' FROM biz_self_order WHERE id=?", String.class, test.order());
    }

    private int quantity(ApprovalTest test) {
        return test.jdbc().queryForObject("SELECT (document#>>'{lines,0,quantity}')::integer FROM biz_self_order WHERE id=?", Integer.class, test.order());
    }

    private String linkState(ApprovalTest test, ApprovalLink link) {
        return test.jdbc().queryForObject("SELECT state FROM sys_approval_business_instance WHERE instance_id=?", String.class, link.instanceId());
    }

    private Map<String, Object> request(ApprovalTest test, ApprovalLink link) {
        return test.jdbc().queryForMap("SELECT state,reason,result_message FROM biz_document_reversal_request WHERE instance_id=?", link.instanceId());
    }
}
