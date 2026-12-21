/*
 * 文件版本：1.0.0
 * 文件用途：回归订单调整替代单绑定、授权、审批和精确核销。
 * 功能目的：验证替代单不能因同原单而隐式核销，且有权绑定后等待正式审批。
 * 设计思路：一次性 PostgreSQL 内使用合成订单、下游单及审批实例，调用实际绑定和业务回调。
 * 实现方法：每个场景使用独立事务和回滚，替身只用于人员权限、日志与消息出口。
 * 关键约束：校验临时库标识后才写入数据。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentReplacement.java；tests/integration/order-adjustment-upgrade.sh
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 当前责任人：JY
 * 最近修改人员：JY
 * 最近修改时间：2026-12-21
 * 修改标记：公共订单调整，覆盖替代单关联及实际审批匹配。
 * AI辅助工具：Codex
 * 最近测试时间：待验证
 * 测试人员：JY
 * 测试状态：待复测。
 * 测试范围与记录位置：本文件及公共订单调整任务记录。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.system.service.ISysMessageService;
import org.dromara.web.controller.MaterialDemandPlanController;
import org.dromara.workflow.api.event.ProcessEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.dromara.web.service.OrderAdjustmentSource.Type.CUSTOMER_ORDER;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ZY_TEST_INSTANCE_NONCE", matches = ".+")
class OrderAdjustmentReplacementTest {
    private static final long USER = -11931L;
    private static final String MRP = "MATERIAL_DEMAND_PLAN";
    private static final String PRODUCTION = "PRODUCTION_PLAN";

    @Test
    void sameOrderDemandOnlyClosesAfterExplicitBindingAndRealApproval() {
        withDb(test -> {
            long original = test.material("submitted",1);
            long task = test.task(MRP,original);
            var returned = test.materialApprovalEvent(original);
            returned.setStatus("back");
            returned.setParams(Map.of("message","核对实际需求后重编"));
            test.plans.onWorkflowResult(returned);
            assertEquals("核对实际需求后重编",test.jdbc.queryForObject("SELECT review_note FROM biz_material_demand_plan WHERE id=?",String.class,original));
            var cancelled = test.materialController.transition(original,new MaterialDemandPlanController.Action(2,"cancel","取消旧草稿并重编"));
            assertEquals("cancelled",cancelled.getData().get("status"));
            long replacement = test.material("submitted",2);
            var request = new OrderAdjustmentReplacement.Request(test.name(replacement,"MRP"), Long.toString(original));
            var event = test.materialApprovalEvent(replacement);
            test.plans.onWorkflowResult(event);
            // 同源、同版本且已正式生效也不能推断业务关联。
            assertEquals("OPEN", test.status(task));
            test.jdbc.update("UPDATE biz_material_demand_plan SET status='submitted',approved_at=NULL,revision=3 WHERE id=?", replacement);
            var secondReview = test.materialApprovalEvent(replacement);

            when(test.assignees.taskAccess(USER)).thenReturn(new OrderAdjustmentAssignee.TaskAccess(List.of("order:order-adjustment:*")));
            assertThrows(ServiceException.class, () -> test.replacements.bind(task,request));
            when(test.assignees.taskAccess(USER)).thenReturn(test.access);
            assertThrows(ServiceException.class, () -> test.replacements.bind(task,
                new OrderAdjustmentReplacement.Request(request.replacementNo(),Long.toString(original + 876))));
            assertEquals("OPEN",test.replacements.bind(task,request).taskStatus());
            assertEquals("OPEN",test.replacements.bind(task,request).taskStatus());
            assertEquals(1,test.jdbc.queryForObject("SELECT count(*) FROM biz_order_adjustment_task_replacement WHERE task_id=?",Integer.class,task));
            test.plans.onWorkflowResult(secondReview);
            var resolved = test.replacements.bind(task,request);
            assertEquals("DONE",resolved.taskStatus());
            assertEquals("AUTO_VERIFIED",resolved.taskOutcome());
            assertEquals(Long.toString(replacement),resolved.currentTargetId());
            assertEquals(Long.toString(original),resolved.originalTargetId());
        });
    }

    @Test
    void historicApprovedDemandCannotBeTreatedAsACancelledDraft() {
        withDb(test -> {
            long original = test.material("submitted",2);
            test.plans.onWorkflowResult(test.materialApprovalEvent(original));
            test.jdbc.update("UPDATE biz_material_demand_plan SET status='cancelled',approved_at=NULL WHERE id=?",original);
            long task = test.task(MRP,original);
            long replacement = test.material("draft",2);
            var error = assertThrows(ServiceException.class, () -> test.bind(task,original,"MRP",replacement));
            assertTrue(error.getMessage().contains("无生效记录"));
            assertEquals("OPEN",test.status(task));
        });
    }

    @Test
    void productionReplacementMustMatchPoBatchAndLinesAndCanVerifyAnApprovedPlan() {
        withDb(test -> {
            long original = test.production("cancelled",1,0,"S1",5);
            long task = test.task(PRODUCTION,original);
            test.production("confirmed",2,1,"S1",4);
            test.production("confirmed",2,0,"OTHER",4);
            assertThrows(ServiceException.class, () -> test.bind(task,original,"PROD-1-S1"));
            assertThrows(ServiceException.class, () -> test.bind(task,original,"PROD-0-OTHER"));
            assertEquals("OPEN",test.status(task));
            long right = test.production("confirmed",2,0,"S1",4);
            var bound = test.bind(task,original,"PROD-0-S1");
            assertEquals(Long.toString(right),bound.currentTargetId());
            assertEquals("AUTO_VERIFIED",bound.taskOutcome());
        });
    }

    @Test
    void removesOnlyTheExplicitlyZeroQuantityLineAndRejectsAnyReplacementThatStillIncludesIt() {
        withDb(test -> {
            long original = test.production("cancelled",1,0,"S1",5);
            test.jdbc.update("""
                UPDATE biz_production_plan SET document=jsonb_set(document,'{lines}',(document->'lines') ||
                    '[{"lineKey":"KEEP","committed":2}]'::jsonb) WHERE id=?
                """,original);
            long task = test.task(PRODUCTION,original,0);
            long wrong = test.production("confirmed",2,0,"S1",1);
            test.jdbc.update("""
                UPDATE biz_production_plan SET document=jsonb_set(document,'{lines}',(document->'lines') ||
                    '[{"lineKey":"KEEP","committed":2}]'::jsonb) WHERE id=?
                """,wrong);
            assertThrows(ServiceException.class, () -> test.bind(task,original,"PROD-0-S1"));
            long right = test.production("confirmed",2,0,"KEEP",2);
            var bound = test.bind(task,original,"PROD-0-KEEP");
            assertEquals(Long.toString(right),bound.currentTargetId());
            assertEquals("AUTO_VERIFIED",bound.taskOutcome());
        });
    }

    @Test
    void approvalDoesNotCloseAReplacementWhoseUnchangedBatchWasRemovedAfterBinding() {
        withDb(test -> {
            long original = test.production("cancelled",1,0,"S1",5);
            long replacement = test.production("draft",2,0,"S1",4);
            test.jdbc.update("""
                UPDATE biz_production_plan SET document=jsonb_build_object('groups',jsonb_build_array(document,
                    '{"poNumber":"QA","deliveryIndex":1,"lines":[{"lineKey":"KEEP","committed":2}]}'::jsonb)) WHERE id IN (?,?)
                """,original,replacement);
            long task = test.task(PRODUCTION,original);
            assertEquals("OPEN",test.bind(task,original,"PROD-0-S1").taskStatus());
            test.jdbc.update("UPDATE biz_production_plan SET status='confirmed',document=document #- '{groups,1}' WHERE id=?",replacement);
            OrderAdjustmentTaskLifecycle.productionPlanApproved(test.jdbc,replacement);
            assertEquals("OPEN",test.status(task));
        });
    }

    private void withDb(Consumer<Fixture> scenario) {
        var env = System.getenv();
        var dataSource = new DriverManagerDataSource(env.get("ZY_TEST_JDBC_URL"),env.get("ZY_TEST_DB_USER"),env.get("ZY_TEST_DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        assertEquals(env.get("ZY_TEST_INSTANCE_NONCE"),jdbc.queryForObject("SELECT current_setting('zy.flyway_trial')",String.class));
        assertEquals("zy_flyway_scenario",jdbc.queryForObject("SELECT current_database()",String.class));
        var assignees = mock(OrderAdjustmentAssignee.class);
        var categories = mock(CategoryAccessService.class);
        when(categories.categoryAllowed(111L)).thenReturn(true);
        var access = new OrderAdjustmentAssignee.TaskAccess(List.of("order:order-adjustment:*", "order:customer-order:list",
            "order:material-demand-plan:list", "production:plan:list"));
        when(assignees.taskAccess(USER)).thenReturn(access);
        when(assignees.canAssignForOrder(eq(CUSTOMER_ORDER),anyLong(),eq(USER))).thenReturn(true);
        var lifecycle = new OrderAdjustmentTaskLifecycle(jdbc,assignees,mock(ISysMessageService.class));
        var plans = new MaterialDemandPlanService(jdbc,mock(OrderMaterialCalculation.class));
        plans.useAdjustmentTaskLifecycle(lifecycle);
        var materialController = new MaterialDemandPlanController(jdbc,plans,mock(BusinessApprovalWorkflowService.class),categories);
        var sources = new OrderAdjustmentSource(jdbc);
        var replacements = new OrderAdjustmentReplacement(jdbc,sources,assignees,categories,lifecycle);
        try (var login = mockStatic(LoginHelper.class); var permissions = mockStatic(StpUtil.class);
             var spring = mockStatic(SpringUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            login.when(LoginHelper::getUserId).thenReturn(USER);
            permissions.when(() -> StpUtil.hasPermission("order:customer-order:list")).thenReturn(true);
            permissions.when(() -> StpUtil.hasPermission("order:material-demand-plan:list")).thenReturn(true);
            permissions.when(() -> StpUtil.hasPermission("production:plan:list")).thenReturn(true);
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long customer = jdbc.queryForObject("""
                    INSERT INTO customer_master(customer_name,sales_representative_id)
                    SELECT '【测试】替代单客户',user_id FROM sys_user ORDER BY user_id LIMIT 1 RETURNING customer_id
                    """,Long.class);
                long order = jdbc.queryForObject("""
                    INSERT INTO biz_customer_order(order_no,company_id,customer_id,sales_id,created_by,document,status,revision)
                    SELECT ?,company_id,?,(SELECT user_id FROM sys_user ORDER BY user_id LIMIT 1),?,
                        '{"pos":[{"number":"QA","lines":[{"key":"S1","quantity":4}]}]}'::jsonb,'approved',2
                    FROM sys_company WHERE status='0' AND del_flag='0' LIMIT 1 RETURNING id
                    """,Long.class,"QA-REPLACE-" + UUID.randomUUID().toString().substring(0,10),customer,USER);
                scenario.accept(new Fixture(jdbc,plans,materialController,replacements,assignees,access,order));
            });
        }
    }

    private record Fixture(JdbcTemplate jdbc, MaterialDemandPlanService plans, MaterialDemandPlanController materialController,
                           OrderAdjustmentReplacement replacements,
                           OrderAdjustmentAssignee assignees, OrderAdjustmentAssignee.TaskAccess access, long order) {
        long material(String status, int orderRevision) {
            long plan = jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,status,calculation_status,created_by,document)
                SELECT id,?, ?,?,'ready',?,document FROM biz_customer_order WHERE id=? RETURNING id
                """,Long.class,orderRevision,name(orderRevision,"MRP-SOURCE"),status,USER,order);
            jdbc.update("INSERT INTO biz_material_demand_plan_item(plan_id,line_no,material_id,category_id) VALUES (?,1,11,111)",plan);
            jdbc.update("UPDATE biz_material_demand_plan SET plan_no=? WHERE id=?",name(plan,"MRP"),plan);
            return plan;
        }

        ProcessEvent materialApprovalEvent(long planId) {
            String key = UUID.randomUUID().toString();
            int revision = jdbc.queryForObject("SELECT revision FROM biz_material_demand_plan WHERE id=?",Integer.class,planId);
            long instance = -100 * planId - revision;
            jdbc.update("""
                INSERT INTO sys_approval_business_instance(business_key,business_type,business_id,business_revision,flow_code,instance_id,state,initiator_id)
                VALUES (?,'material_demand_plan',?,?,'qa-replace',?,'pending',?)
                """,key,planId,revision,instance,USER);
            var event = new ProcessEvent();
            event.setBusinessId(key);
            event.setInstanceId(instance);
            event.setFlowCode("qa-replace");
            event.setStatus("finish");
            return event;
        }

        long production(String status, int revision, int batch, String line, int committed) {
            String number = "PROD-" + batch + "-" + line + ("cancelled".equals(status) ? "-OLD" : "");
            return jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,delivery_index,status,document,created_by,updated_by)
                VALUES (?,?,?,'QA',?,?,jsonb_build_object('poNumber','QA','deliveryIndex',?::integer,
                    'lines',jsonb_build_array(jsonb_build_object('lineKey',?::text,'committed',?::integer))),?,?) RETURNING id
                """,Long.class,name(order,number),order,revision,batch,status,batch,line,committed,USER,USER);
        }

        long task(String type, long original) {
            return task(type,original,4);
        }

        long task(String type, long original, int quantity) {
            long adjustment = jdbc.queryForObject("""
                INSERT INTO biz_order_adjustment(adjustment_no,batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
                    source_revision,status,reason,changes,impacts,created_by,updated_by)
                VALUES (?,?,?,'qa','CUSTOMER_ORDER',?,'QA',1,'EFFECTIVE','测试','[]'::jsonb,
                    jsonb_build_array(jsonb_build_object('targetType',?::text,'targetId',?::text,'targetChanges',
                        jsonb_build_array(jsonb_build_object('scopeKey','p0/d0','poNumber','QA','deliveryIndex',0,'lineKey','S1',
                            'afterQuantity',?::integer)))),?,?)
                RETURNING id
                """,Long.class,name(order,"ADJ"),name(order,"BATCH"),UUID.randomUUID(),order,type,Long.toString(original),quantity,USER,USER);
            return jdbc.queryForObject("""
                INSERT INTO biz_order_adjustment_task(adjustment_id,target_type,target_id,owner_id) VALUES (?,?,?,?) RETURNING id
                """,Long.class,adjustment,type,original,USER);
        }

        String name(long id,String prefix) { return "QA-" + prefix + "-" + id; }

        String status(long task) {
            return jdbc.queryForObject("SELECT status FROM biz_order_adjustment_task WHERE id=?",String.class,task);
        }

        OrderAdjustmentReplacement.Result bind(long task, long original, String planName) {
            return bind(task,original,planName,order);
        }

        OrderAdjustmentReplacement.Result bind(long task, long original, String planName, long planNumberSuffix) {
            return replacements.bind(task,new OrderAdjustmentReplacement.Request(name(planNumberSuffix,planName),Long.toString(original)));
        }
    }
}
