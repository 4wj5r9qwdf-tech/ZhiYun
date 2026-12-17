/*
 * 文件版本：1.0.0
 * 文件用途：验证投产取消、删除及投产口径需求审批之间的状态边界
 * 功能目的：验证投产取消、删除及投产口径需求审批之间的状态边界。
 * 设计思路：隔离 PostgreSQL 内调用控制器和回调，测试资料随事务回滚。
 * 实现方法：隔离 PostgreSQL 内调用控制器和回调，测试资料随事务回滚。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：生产计划、物料需求与审批关联表，ZY_OUTPUT_DEMAND_TEST_DB 及本地 DB_*。
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：待确认
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/*
 * 功能目的：验证投产取消、删除及投产口径需求审批之间的状态边界。
 * 设计与实现：隔离 PostgreSQL 内调用控制器和回调，测试资料随事务回滚。
 * 依赖：生产计划、物料需求与审批关联表，ZY_OUTPUT_DEMAND_TEST_DB 及本地 DB_*。
 * 维护与验证：JY（Codex 辅助），2026-12-17，见生产计划与物料需求计划任务文档。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.BusinessApprovalWorkflowService;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.MaterialDemandPlanService;
import org.dromara.workflow.api.event.ProcessEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ZY_OUTPUT_DEMAND_TEST_DB", matches = "1")
class OutputDemandLifecycleTest {
    private record Fixture(JdbcTemplate jdbc, ProductionPlanController production,
                           MaterialDemandPlanController demands, MaterialDemandPlanService plans, long orderId) {
        long output(String status) {
            return jdbc.queryForObject("""
                INSERT INTO biz_production_plan(plan_no,order_id,order_revision,po_number,status,document,created_by,updated_by)
                VALUES (?, ?,1,'QA',?,'{}',1,1) RETURNING id
                """, Long.class, "PP" + UUID.randomUUID(), orderId, status);
        }

        long demand(long outputId, String status) {
            long id = jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,output_plan_id,order_revision,plan_no,status,calculation_status,created_by)
                VALUES (?, ?,1,?,?,'ready',1) RETURNING id
                """, Long.class, orderId, outputId, "MRP" + UUID.randomUUID(), status);
            jdbc.update("""
                INSERT INTO biz_material_demand_plan_item(plan_id,line_no,material_id,original_quantity,planned_quantity)
                VALUES (?,1,1,100,100)
                """, id);
            return id;
        }

        String demandStatus(long id) {
            return jdbc.queryForObject("SELECT status FROM biz_material_demand_plan WHERE id=?", String.class, id);
        }
    }

    @Test
    void activeOutputDemandBlocksProductionCancellationAndDraftDeletion() {
        inRollbackTransaction(f -> {
            for (String status : Set.of("draft", "submitted", "approved")) {
                long output = f.output("confirmed");
                f.demand(output, status);
                var error = assertThrows(ServiceException.class, () -> f.production.cancel(output,
                    new ProductionPlanController.Action(1, "测试取消")));
                assertTrue(error.getMessage().contains("先取消关联"));
                assertEquals("confirmed", f.jdbc.queryForObject("SELECT status FROM biz_production_plan WHERE id=?", String.class, output));
            }
            long draft = f.output("draft");
            long demand = f.demand(draft, "draft");
            assertTrue(assertThrows(ServiceException.class, () -> f.production.delete(draft, 1)).getMessage().contains("先取消关联"));
            assertEquals("cancelled", f.demands.transition(demand, new MaterialDemandPlanController.Action(1, "cancel", "测试清理")).getData().get("status"));
            assertEquals("cancelled", f.production.cancel(draft, new ProductionPlanController.Action(1, "测试取消")).getData().get("status"));
            assertEquals(200, f.production.delete(draft, 2).getCode());
            assertEquals("cancelled", f.demandStatus(demand));
        });
    }

    @Test
    void invalidHistoricOutputBlocksRecalculationSubmissionAndDirectApproval() {
        inRollbackTransaction(f -> {
            long cancelled = f.output("cancelled");
            long first = f.demand(cancelled, "draft");
            assertThrows(ServiceException.class, () -> f.plans.calculateFromOrder(first, f.orderId, 1));
            assertTrue(assertThrows(ServiceException.class, () -> f.demands.transition(first,
                new MaterialDemandPlanController.Action(1, "approve", ""))).getMessage().contains("有效投产计划"));
            assertEquals("draft", f.demandStatus(first));

            long deleted = f.output("confirmed");
            long second = f.demand(deleted, "draft");
            // 模拟修复前留下的无效来源组合。
            f.jdbc.update("UPDATE biz_production_plan SET deleted_at=now() WHERE id=?", deleted);
            f.jdbc.update("""
                INSERT INTO sys_approval_binding(business_type,flow_code,update_by) VALUES ('material_demand_plan','qa',1)
                ON CONFLICT(business_type) DO NOTHING
                """);
            assertTrue(assertThrows(ServiceException.class, () -> f.demands.transition(second,
                new MaterialDemandPlanController.Action(1, "submit", ""))).getMessage().contains("有效投产计划"));
            assertEquals("draft", f.demandStatus(second));
        });
    }

    @Test
    void finishCallbackRechecksSourceAndPreservesPendingStateOnFailure() {
        inRollbackTransaction(f -> {
            long output = f.output("confirmed");
            long demand = f.demand(output, "submitted");
            String key = UUID.randomUUID().toString();
            f.jdbc.update("""
                INSERT INTO sys_approval_business_instance(business_key,business_type,business_id,business_revision,flow_code,instance_id,state,initiator_id)
                VALUES (?,'material_demand_plan',?,1,'qa',?,'pending',1)
                """, key, demand, demand);
            var event = new ProcessEvent();
            event.setBusinessId(key);
            event.setInstanceId(demand);
            event.setFlowCode("qa");
            event.setStatus("finish");

            // 旧数据可能已取消来源。验证回调失败时需求和关联审批状态均不推进。
            f.jdbc.update("UPDATE biz_production_plan SET status='cancelled' WHERE id=?", output);
            assertTrue(assertThrows(ServiceException.class, () -> f.plans.onWorkflowResult(event)).getMessage().contains("有效投产计划"));
            assertEquals("submitted", f.demandStatus(demand));
            assertEquals("pending", f.jdbc.queryForObject("SELECT state FROM sys_approval_business_instance WHERE business_key=?", String.class, key));

            f.jdbc.update("UPDATE biz_production_plan SET status='confirmed' WHERE id=?", output);
            f.plans.onWorkflowResult(event);
            f.plans.onWorkflowResult(event);
            assertEquals("approved", f.demandStatus(demand));
            assertEquals(2, f.jdbc.queryForObject("SELECT revision FROM biz_material_demand_plan WHERE id=?", Integer.class, demand));
        });
    }

    private void inRollbackTransaction(Consumer<Fixture> body) {
        var env = System.getenv();
        assertTrue(Set.of("127.0.0.1", "localhost", "::1").contains(env.get("DB_HOST")));
        var ds = new DriverManagerDataSource("jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT")
            + "/" + env.get("DB_NAME"), env.get("DB_USER"), env.get("DB_PASSWORD"));
        var jdbc = new JdbcTemplate(ds);
        var plans = new MaterialDemandPlanService(jdbc, null);
        var demands = new MaterialDemandPlanController(jdbc, plans, mock(BusinessApprovalWorkflowService.class), mock(CategoryAccessService.class));
        try (var spring = mockStatic(SpringUtil.class); var login = mockStatic(LoginHelper.class);
             var permission = mockStatic(StpUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            login.when(LoginHelper::getUserId).thenReturn(1L);
            login.when(() -> LoginHelper.isSuperAdmin(1L)).thenReturn(true);
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long order = OrderTestFixtures.approvedOrder(jdbc);
                body.accept(new Fixture(jdbc, new ProductionPlanController(jdbc, null, null), demands, plans, order));
            });
        }
    }
}
