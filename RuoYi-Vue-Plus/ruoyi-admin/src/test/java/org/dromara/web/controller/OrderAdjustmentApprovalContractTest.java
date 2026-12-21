/*
 * 文件版本：1.0.0
 * 文件用途：验证订单调整单审批的启动快照、参与权限和历史版本。
 * 功能目的：退回后再次提交时，旧审批、旧待办和新调整单内容保持正确对应。
 * 设计思路：使用隔离 PostgreSQL 持久化合成记录，模拟流程引擎的入口和返回。
 * 实现方法：用同一调整单的两个修订验证提交快照、发起人、办理人、抄送及越权拒绝。
 * 关键约束：连接前限定隔离 JDBC 地址；写入前核对本轮实例标记，在事务结束时回滚。
 * 依赖与引用：tests/integration/order-adjustment-upgrade.sh；sql/公共订单调整_20261219.sql。
 * 初始开发人员：JY（Codex 辅助）；初始开发时间：2026-12-19。
 * 当前责任人：JY；最近修改人员：JY（Codex 辅助）；最近修改时间：2026-12-19。
 * 修改标记：ZY-ERP-20261219-公共订单调整。
 * 最近测试时间：2026-12-19；测试人员：JY（Codex 辅助）；测试状态：隔离 PostgreSQL 契约用例通过。
 * 测试范围与记录位置：本类 Surefire 报告与任务交付记录。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.BusinessApprovalWorkflowService;
import org.dromara.web.service.OrderAdjustmentAssignee;
import org.dromara.workflow.api.WorkflowService;
import org.dromara.workflow.api.domain.CompleteTaskDTO;
import org.dromara.workflow.api.domain.StartProcessDTO;
import org.dromara.workflow.api.domain.StartProcessReturnDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@EnabledIfEnvironmentVariable(named = "ZY_TEST_JDBC_URL", matches = "jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/zy_flyway_scenario\\?.+")
class OrderAdjustmentApprovalContractTest {
    private static final long MAKER = -121921;
    private static final long REVIEWER = -121922;
    private static final long OTHER_EMPLOYEE = -121923;
    private static final long ADJUSTMENT = -121924;
    private static final long DEFINITION = -121925;
    private static final String LIST = "order:order-adjustment:list";
    private static final String APPROVE = "order:order-adjustment:approve";
    private static final Attempt FIRST = new Attempt(-121931, -121932, -121933);
    private static final Attempt SECOND = new Attempt(-121941, -121942, -121943);

    /** 退回后修改并重提，旧实例保留原调整与影响，当前待办严格识别版本、分派和权限。 */
    @Test
    void returnedThenResubmittedKeepsIndependentAuthorizedSnapshots() {
        var env = System.getenv();
        assertNotNull(env.get("ZY_TEST_INSTANCE_NONCE"));
        var dataSource = new DriverManagerDataSource(env.get("ZY_TEST_JDBC_URL"), env.get("ZY_TEST_DB_USER"), env.get("ZY_TEST_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        assertEquals(env.get("ZY_TEST_INSTANCE_NONCE"), jdbc.queryForObject("SELECT current_setting('zy.flyway_trial')", String.class));
        try (var login = mockStatic(LoginHelper.class); var perms = mockStatic(StpUtil.class);
             var spring = mockStatic(SpringUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                initializeFixture(jdbc);
                var bindings = new ApprovalBindingController(jdbc);
                var assignees = mock(OrderAdjustmentAssignee.class);
                var liveReviewer = new OrderAdjustmentAssignee.TaskAccess(List.of(LIST, APPROVE));
                when(assignees.taskAccess(MAKER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(LIST)));
                when(assignees.taskAccess(REVIEWER)).thenReturn(liveReviewer);
                var details = new CustomerOrderApprovalController(jdbc, null, null, null, assignees);
                var workflow = mock(WorkflowService.class);
                @SuppressWarnings("unchecked") var provider = (ObjectProvider<WorkflowService>) mock(ObjectProvider.class);
                when(provider.getIfAvailable()).thenReturn(workflow);
                var approvals = new BusinessApprovalWorkflowService(jdbc, provider);

                loginAs(login, MAKER);
                assertEquals("adjustment_", ApprovalBindingController.flowPrefix("order_adjustment"));
                var flows = (List<?>) bindings.list().getData().get("flows");
                assertTrue(flows.stream().anyMatch(flow -> flow instanceof Map<?,?> row
                    && "adjustment_QA".equals(row.get("flowCode")) && "order_adjustment".equals(row.get("businessType"))));
                assertThrows(ServiceException.class, () -> bindings.save("customer_order", new ApprovalBindingController.BindingRequest("adjustment_QA")));
                assertThrows(ServiceException.class, () -> bindings.save("order_adjustment", new ApprovalBindingController.BindingRequest("order_QA")));
                bindings.save("order_adjustment", new ApprovalBindingController.BindingRequest("adjustment_QA"));

                arrangeWorkflow(jdbc, workflow, FIRST);
                assertEquals(FIRST.instance(), approvals.submit("order_adjustment", ADJUSTMENT, 2, "TEST-APPROVAL-AOJ"));
                jdbc.update("UPDATE biz_order_adjustment SET approval_instance_id=? WHERE id=?", FIRST.instance(), ADJUSTMENT);
                assertEquals("TEST-APPROVAL-AOJ", details.initiated().getData().getFirst().get("businessNo"));
                assertSnapshot(details.initiatedDocument(FIRST.instance()).getData(), "初次提交", 7, "旧影响");

                loginAs(login, OTHER_EMPLOYEE);
                assertThrows(ServiceException.class, () -> details.detail(FIRST.reviewerTask()));
                assertThrows(ServiceException.class, () -> details.initiatedDocument(FIRST.instance()));
                loginAs(login, REVIEWER);
                // 登录会话仍有旧授权，当前审核菜单和查看菜单分别撤销。
                perms.when(() -> StpUtil.hasPermission(APPROVE)).thenReturn(true);
                perms.when(() -> StpUtil.hasPermission(LIST)).thenReturn(true);
                when(assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(LIST)));
                assertThrows(ServiceException.class, () -> details.detail(FIRST.reviewerTask()));
                when(assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(APPROVE)));
                assertThrows(ServiceException.class, () -> details.detail(FIRST.reviewerTask()));
                when(assignees.taskAccess(REVIEWER)).thenReturn(liveReviewer);
                assertSnapshot(details.detail(FIRST.reviewerTask()).getData(), "初次提交", 7, "旧影响");

                // 模拟引擎已处理退回，调整单在退回后编辑并进入下一次提审。
                jdbc.update("UPDATE sys_approval_business_instance SET state='rejected' WHERE instance_id=?", FIRST.instance());
                jdbc.update("UPDATE flow_instance SET flow_status='back' WHERE id=?", FIRST.instance());
                jdbc.update("""
                    INSERT INTO flow_his_task(id,definition_id,instance_id,task_id,node_type,skip_type,flow_status,approver)
                    VALUES (?,?,?, ?,1,'REJECT','back',?), (?,?,?, ?,1,'NONE','copy',?)
                    """, FIRST.reviewerTask(), DEFINITION, FIRST.instance(), FIRST.reviewerTask(), Long.toString(REVIEWER),
                    FIRST.applicantTask(), DEFINITION, FIRST.instance(), FIRST.applicantTask(), Long.toString(MAKER));
                jdbc.update("INSERT INTO flow_user(id,type,processed_by,associated) VALUES (?,'4',?,?)",
                    FIRST.applicantTask(), Long.toString(REVIEWER), FIRST.applicantTask());
                jdbc.update("""
                    UPDATE biz_order_adjustment SET revision=4,reason='退回后重提',changes='[{"afterQuantity":9}]',
                        impacts='[{"message":"新影响"}]' WHERE id=?
                    """, ADJUSTMENT);
                loginAs(login, MAKER);
                arrangeWorkflow(jdbc, workflow, SECOND);
                assertEquals(SECOND.instance(), approvals.submit("order_adjustment", ADJUSTMENT, 4, "TEST-APPROVAL-AOJ"));
                jdbc.update("UPDATE biz_order_adjustment SET approval_instance_id=? WHERE id=?", SECOND.instance(), ADJUSTMENT);
                assertSnapshot(details.initiatedDocument(SECOND.instance()).getData(), "退回后重提", 9, "新影响");
                assertSnapshot(details.initiatedDocument(FIRST.instance()).getData(), "初次提交", 7, "旧影响");

                loginAs(login, OTHER_EMPLOYEE);
                assertThrows(ServiceException.class, () -> details.finishedDetail(FIRST.reviewerTask()));
                assertThrows(ServiceException.class, () -> details.copiedHistory(FIRST.applicantTask()));
                loginAs(login, REVIEWER);
                when(assignees.taskAccess(REVIEWER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of(LIST)));
                assertSnapshot(details.finishedDetail(FIRST.reviewerTask()).getData(), "初次提交", 7, "旧影响");
                assertSnapshot(details.copiedHistory(FIRST.applicantTask()).getData(), "初次提交", 7, "旧影响");
                when(assignees.taskAccess(REVIEWER)).thenReturn(liveReviewer);
                assertSnapshot(details.detail(SECOND.reviewerTask()).getData(), "退回后重提", 9, "新影响");
                jdbc.update("UPDATE biz_order_adjustment SET revision=5 WHERE id=?", ADJUSTMENT);
                assertThrows(ServiceException.class, () -> details.detail(SECOND.reviewerTask()));
            });
        }
    }

    private static void loginAs(MockedStatic<LoginHelper> login, long userId) {
        login.when(LoginHelper::getUserId).thenReturn(userId);
        login.when(LoginHelper::getUserIdStr).thenReturn(Long.toString(userId));
    }

    private static void initializeFixture(JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO sys_user(user_id,user_name,nick_name) VALUES (?,?,?),(?,?,?)",
            MAKER, "qa_aoj_maker", "【测试】调整申请人", REVIEWER, "qa_aoj_reviewer", "【测试】调整审批人");
        jdbc.update("""
            INSERT INTO biz_order_adjustment(id,adjustment_no,batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
                source_revision,status,revision,reason,changes,impacts,created_by,updated_by)
            VALUES(?,'TEST-APPROVAL-AOJ','TEST-APPROVAL-BATCH',?,'fixture','CUSTOMER_ORDER',-121920,'TEST-APPROVAL-ORDER',
                3,'PENDING',2,'初次提交','[{"afterQuantity":7}]','[{"message":"旧影响"}]',?,?)
            """, ADJUSTMENT, UUID.randomUUID(), MAKER, MAKER);
        jdbc.update("INSERT INTO flow_definition(id,flow_code,flow_name,version,is_publish) VALUES (?,'adjustment_QA','【测试】订单调整','1',1)", DEFINITION);
        jdbc.update("""
            INSERT INTO flow_node(id,node_type,definition_id,node_code,permission_flag)
            VALUES (?,1,?,'apply','${initiator}')
            """, DEFINITION, DEFINITION);
    }

    private static void arrangeWorkflow(JdbcTemplate jdbc, WorkflowService workflow, Attempt attempt) {
        doAnswer(call -> {
            StartProcessDTO start = call.getArgument(0);
            // 先有业务快照再启动流程，避免即时进入下一节点时尚无审批数据。
            assertEquals(1L, jdbc.queryForObject("SELECT count(*) FROM biz_order_adjustment_approval_snapshot WHERE business_key=?",
                Long.class, start.getBusinessId()));
            jdbc.update("""
                INSERT INTO flow_instance(id,definition_id,business_id,node_type,node_code,flow_status)
                VALUES (?,?,?,1,'apply','waiting')
                """, attempt.instance(), DEFINITION, start.getBusinessId());
            jdbc.update("""
                INSERT INTO flow_task(id,definition_id,instance_id,node_code,node_type,flow_status)
                VALUES (?,?,?,'apply',1,'pending')
                """, attempt.applicantTask(), DEFINITION, attempt.instance());
            return new StartProcessReturnDTO(attempt.instance(), attempt.applicantTask());
        }).when(workflow).startWorkFlow(any());
        doAnswer(call -> {
            CompleteTaskDTO completed = call.getArgument(0);
            assertEquals(attempt.applicantTask(), completed.getTaskId());
            jdbc.update("UPDATE flow_task SET del_flag='1' WHERE id=?", attempt.applicantTask());
            jdbc.update("""
                INSERT INTO flow_task(id,definition_id,instance_id,node_code,node_type,flow_status)
                VALUES (?,?,?,'review',1,'pending')
                """, attempt.reviewerTask(), DEFINITION, attempt.instance());
            jdbc.update("INSERT INTO flow_user(id,type,processed_by,associated) VALUES (?,'1',?,?)",
                attempt.reviewerTask(), Long.toString(REVIEWER), attempt.reviewerTask());
            return true;
        }).when(workflow).completeTask(any());
    }

    private static void assertSnapshot(Map<String,Object> row, String reason, int quantity, String impact) {
        assertEquals("TEST-APPROVAL-ORDER", row.get("orderNo"));
        assertEquals("TEST-APPROVAL-AOJ", row.get("adjustmentNo"));
        assertEquals(reason, row.get("reason"));
        assertEquals(quantity, ((Number) ((Map<?,?>) ((List<?>) row.get("changes")).getFirst()).get("afterQuantity")).intValue());
        assertEquals(impact, ((Map<?,?>) ((List<?>) row.get("impacts")).getFirst()).get("message"));
        assertFalse(((Map<?,?>) row.get("document")).containsKey("status"));
    }

    private record Attempt(long instance, long applicantTask, long reviewerTask) {}
}
