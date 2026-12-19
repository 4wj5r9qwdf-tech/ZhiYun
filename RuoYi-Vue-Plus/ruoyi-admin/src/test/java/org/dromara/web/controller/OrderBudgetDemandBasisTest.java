/*
 * 文件版本：1.0.1
 * 文件用途：验证订单预算与独立需求的投产来源版本
 * 功能目的：允许仅预算保存后的独立需求继续参与投产，拦截真实订单变化和过期提交。
 * 设计思路：在独立初始化的 PostgreSQL 内执行订单、需求和投产控制器及服务。
 * 实现方法：通过回滚事务检验选单、草稿保存、确认、人工调整和预算历史。
 * 关键约束：仅使用专用临时库及测试订单；身份与预算算料返回值由夹具提供。
 * 依赖与引用：CustomerOrderController、MaterialDemandPlanController、ProductionPlanController、OrderTestFixtures。
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-19
 * 当前责任人：待确认
 * 最近修改人员：待确认
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-套装历史配套，切换为接收已保存订单文档的预算算料入口。
 * 修改标记：ZY-ERP-20261219-审批实例与套装历史配套，订单预算同步保留独立需求备注，覆盖投产引用删除保护回归。
 * 联合测试记录：Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 定向回归，见 Surefire 报告。
 * 测试范围与记录位置：OutputDemandBomBasisTest、OrderBudgetDemandBasisTest，Maven Surefire 报告。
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
import org.dromara.web.service.OrderMaterialCalculation;
import org.dromara.web.service.ProductionDemandBasisService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "ZY_OUTPUT_DEMAND_TEST_DB", matches = "1")
class OrderBudgetDemandBasisTest {
    private static final String LINE = "d3f9bcf4-bfa0-4a43-b14f-e0de43c4d5e8";

    @Test
    void firstAndRepeatedBudgetSavesKeepIndependentApprovedDemandUsable() {
        inRollbackTransaction(f -> {
            var reference = f.approvedDemand();
            var output = f.createOutput(reference);
            long outputId = Long.parseLong(output.get("id").toString());

            f.saveBudget(1, false);
            assertAll("首次预算保存后仍能使用原需求",
                () -> assertTrue(f.inOutputOptions(reference)),
                () -> assertEquals(reference, f.production.outputDemandOption(reference.id()).getData().get("demandBasis")),
                () -> f.production.saveOutput(outputId, outputInput(1, reference)));

            f.saveBudget(2, true);
            assertTrue(f.inOutputOptions(reference));
            assertThrows(ServiceException.class, () -> f.orders.calculateApprovedDemand(f.orderId,
                new CustomerOrderController.DemandRequest(2, true)));
            assertThrows(ServiceException.class, () -> f.production.saveOutput(outputId, outputInput(1, reference)));
            var staleDemand = new ProductionDemandBasisService.Reference(reference.id(), reference.revision() - 1, reference.planNo());
            assertTrue(assertThrows(ServiceException.class,
                () -> f.production.saveOutput(outputId, outputInput(2, staleDemand))).getMessage().contains("引用的物料需求计划版本已变化"));
            var confirmed = f.production.confirmOutput(outputId, new ProductionPlanController.Action(2, "")).getData();
            assertNotNull(confirmed.get("outputConfirmedAt"));
            assertEquals(30, ((Number) confirmed.get("productionTotal")).intValue());
            assertEquals(reference.id(), f.jdbc.queryForObject("""
                SELECT document #>> '{demandBasis,id}' FROM biz_production_plan WHERE id=?
                """, String.class, outputId));

            long planId = Long.parseLong(reference.id());
            var saved = f.plans.detail(planId, false);
            assertEquals(reference.revision(), saved.get("revision"));
            assertEquals(1, saved.get("orderRevision"));
            var item = (Map<?, ?>) ((List<?>) saved.get("items")).getFirst();
            assertEquals("15", item.get("plannedRaw"));
            assertEquals("【测试】人工备货", item.get("adjustmentReason"));
            assertEquals(1, f.jdbc.queryForObject("""
                SELECT count(*) FROM biz_material_demand_plan_adjustment WHERE plan_id=?
                """, Integer.class, planId));
            assertEquals(List.of("[]", "[{\"poNumber\": \"QA\"}]"), f.jdbc.queryForList("""
                SELECT demand::text FROM biz_order_demand_history WHERE order_id=? ORDER BY order_revision
                """, String.class, f.orderId));
        });
    }

    @Test
    void actualOrderChangeLeavesRevisionGapEvenAfterAnotherBudgetSave() {
        inRollbackTransaction(f -> {
            var reference = f.approvedDemand();
            long outputId = Long.parseLong(f.createOutput(reference).get("id").toString());
            f.saveBudget(1, false);
            // 模拟已发生的真实来源数量改动。保持当前投产量仍有余额，让拦截只能来自来源修订。
            f.jdbc.update("""
                UPDATE biz_customer_order SET revision=revision+1,
                    document=jsonb_set(document,'{pos,0,lines,0,quantity}','120'::jsonb)
                WHERE id=?
                """, f.orderId);
            f.saveBudget(3, true);
            // 旧历史即使有重复记录，也不能弥补实际订单变更留下的修订断档。
            f.jdbc.update("""
                INSERT INTO biz_order_demand_history(order_id,order_revision,demand,replaced_by)
                VALUES (?,1,'[]',?)
                """, f.orderId, f.userId);
            assertFalse(f.inOutputOptions(reference));
            assertTrue(assertThrows(ServiceException.class, () -> f.production.outputDemandOption(reference.id()))
                .getMessage().contains("与当前订单版本不一致"));
            assertTrue(assertThrows(ServiceException.class, () -> f.production.saveOutput(outputId, outputInput(1, reference)))
                .getMessage().contains("与当前订单版本不一致"));
            assertTrue(assertThrows(ServiceException.class, () -> f.production.confirmOutput(outputId, new ProductionPlanController.Action(1, "")))
                .getMessage().contains("与当前订单版本不一致"));
            assertEquals(1, f.jdbc.queryForObject("SELECT revision FROM biz_production_plan WHERE id=?", Integer.class, outputId));
        });
    }

    @Test
    void demandFromAnotherOrderCannotBeUsedForProduction() {
        inRollbackTransaction(f -> {
            var reference = f.approvedDemand();
            long otherOrder = OrderTestFixtures.approvedOrder(f.jdbc);
            putPo(f.jdbc, otherOrder);
            assertTrue(assertThrows(ServiceException.class, () -> f.production.createOutput(otherOrder, outputInput(null, reference)))
                .getMessage().contains("与当前订单版本不一致"));
        });
    }

    @Test
    void orderBudgetUpdatesPreserveTheOwnRemarkAndAnExplicitEmptyRemark() {
        inRollbackTransaction(f -> {
            f.jdbc.update("""
                UPDATE biz_customer_order SET document=jsonb_set(document,'{remark}',to_jsonb(?::text)) WHERE id=?
                """, "【测试】订单原备注", f.orderId);
            long planId = f.plans.ensureDraftForApprovedOrder(f.orderId);
            var initial = f.demands.detail(planId).getData();
            assertEquals("【测试】订单原备注", document(initial).get("remark"));
            assertFalse(document(initial).containsKey("demandRemark"));

            f.plans.saveRemark(planId, 1, "【测试】需求独立备注");
            f.saveBudget(1, false);
            var reopened = f.demands.detail(planId).getData();
            assertEquals(Long.toString(planId), reopened.get("id"));
            assertEquals(2, reopened.get("orderRevision"));
            assertEquals(3, reopened.get("revision"));
            assertEquals("【测试】需求独立备注", document(reopened).get("demandRemark"));
            assertEquals("【测试】订单原备注", document(reopened).get("remark"));

            // 空字符串表示经办人明确清空。上游准备新快照后，不能用订单备注填回或丢掉该清空值。
            f.plans.saveRemark(planId, 3, "");
            f.jdbc.update("""
                UPDATE biz_customer_order SET document=jsonb_set(document,'{remark}',to_jsonb(?::text)) WHERE id=?
                """, "【测试】订单新备注", f.orderId);
            f.saveBudget(2, true);
            var cleared = f.demands.detail(planId).getData();
            assertEquals(Long.toString(planId), cleared.get("id"));
            assertEquals(3, cleared.get("orderRevision"));
            assertEquals(5, cleared.get("revision"));
            assertEquals("", document(cleared).get("demandRemark"));
            assertEquals("【测试】订单新备注", document(cleared).get("remark"));
        });
    }

    @Test
    void savedOutputBasisBlocksDemandDeletionUntilProductionIsCancelled() {
        inRollbackTransaction(f -> {
            var reference = f.approvedDemand();
            long outputId = f.outputId(reference);
            long planId = Long.parseLong(reference.id());
            int cancelledRevision = f.cancelDemand(reference);
            assertEquals(reference.id(), f.outputBasis(outputId));
            assertNull(f.scheduledDemand(outputId));

            f.assertDemandRemovalBlocked(planId, cancelledRevision);
            var cancelled = f.production.cancel(outputId, new ProductionPlanController.Action(1, "【测试】释放投产")).getData();
            assertEquals("cancelled", cancelled.get("status"));
            assertEquals(reference.id(), f.outputBasis(outputId));
            f.assertDemandRemoved(planId, cancelledRevision);
        });
    }

    @Test
    void schedulingSelectionStillBlocksDemandDeletionUntilCleared() {
        inRollbackTransaction(f -> {
            var reference = f.approvedDemand();
            long outputId = f.outputId(null);
            long planId = Long.parseLong(reference.id());
            assertEquals(200, f.demands.selectForProduction(outputId,
                new MaterialDemandPlanController.DemandSelection(1, reference.id())).getCode());
            assertEquals(planId, f.scheduledDemand(outputId));
            assertNull(f.outputBasis(outputId));
            int cancelledRevision = f.cancelDemand(reference);

            f.assertDemandRemovalBlocked(planId, cancelledRevision);
            assertEquals(200, f.demands.selectForProduction(outputId,
                new MaterialDemandPlanController.DemandSelection(2, null)).getCode());
            assertNull(f.scheduledDemand(outputId));
            f.assertDemandRemoved(planId, cancelledRevision);
        });
    }

    @Test
    void clearingSchedulingSelectionDoesNotReleaseTheSavedOutputBasis() {
        inRollbackTransaction(f -> {
            var reference = f.approvedDemand();
            long outputId = f.outputId(reference);
            long planId = Long.parseLong(reference.id());
            assertEquals(200, f.demands.selectForProduction(outputId,
                new MaterialDemandPlanController.DemandSelection(1, reference.id())).getCode());
            int cancelledRevision = f.cancelDemand(reference);

            f.assertDemandRemovalBlocked(planId, cancelledRevision);
            assertEquals(200, f.demands.selectForProduction(outputId,
                new MaterialDemandPlanController.DemandSelection(2, null)).getCode());
            assertNull(f.scheduledDemand(outputId));
            assertEquals(reference.id(), f.outputBasis(outputId));
            f.assertDemandRemovalBlocked(planId, cancelledRevision);

            // 生产草稿已移出业务列表后，保留的投产快照只供追溯。
            assertEquals(200, f.production.delete(outputId, 3).getCode());
            assertEquals(reference.id(), f.outputBasis(outputId));
            f.assertDemandRemoved(planId, cancelledRevision);
        });
    }

    private static Map<?,?> document(Map<String,Object> detail) {
        return (Map<?,?>)detail.get("document");
    }

    private static ProductionPlanController.OutputInput outputInput(Integer revision, ProductionDemandBasisService.Reference reference) {
        var group = new ProductionPlanController.OutputGroup("QA", null, "2027-01-05",
            List.of(new ProductionPlanController.Quantity(LINE, 30, 0)));
        return new ProductionPlanController.OutputInput(revision, List.of(group), "quantity", null, reference);
    }

    private record Fixture(JdbcTemplate jdbc, CustomerOrderController orders, MaterialDemandPlanController demands,
                           MaterialDemandPlanService plans, ProductionPlanController production, long orderId, long userId) {
        ProductionDemandBasisService.Reference approvedDemand() {
            // 预置独立算料结果，再走实际手工改量和审核流程。预算接口只生成订单自己的快照。
            long plan = jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan(order_id,order_revision,plan_no,calculation_status,document,created_by)
                VALUES (?,1,?,'ready','{"calculationSource":"plan","orderRevision":1}',?) RETURNING id
                """, Long.class, orderId, "QA-MRP-" + orderId, userId);
            long scheme = jdbc.queryForObject("""
                INSERT INTO base_category_scheme(scheme_code,scheme_name) VALUES ('QA-MRP','【测试】需求分类') RETURNING scheme_id
                """, Long.class);
            long category = jdbc.queryForObject("""
                INSERT INTO base_category(scheme_id,category_code,category_name)
                VALUES (?,'QA-MAT','【测试】物料') RETURNING category_id
                """, Long.class, scheme);
            long item = jdbc.queryForObject("""
                INSERT INTO biz_material_demand_plan_item(plan_id,line_no,po_number,material_id,category_id,original_quantity,planned_quantity)
                VALUES (?,1,'QA',1,?,10,10) RETURNING item_id
                """, Long.class, plan, category);
            plans.saveQuantities(plan, 1, List.of(new MaterialDemandPlanService.QuantityChange(item, BigDecimal.valueOf(15))), "【测试】人工备货");
            return ProductionDemandBasisService.reference(demands.transition(plan,
                new MaterialDemandPlanController.Action(2, "approve", "")).getData());
        }

        Map<String, Object> createOutput(ProductionDemandBasisService.Reference reference) {
            return production.createOutput(orderId, outputInput(null, reference)).getData();
        }

        long outputId(ProductionDemandBasisService.Reference reference) {
            return Long.parseLong(createOutput(reference).get("id").toString());
        }

        int cancelDemand(ProductionDemandBasisService.Reference reference) {
            long planId = Long.parseLong(reference.id());
            var draft = demands.transition(planId, new MaterialDemandPlanController.Action(reference.revision(),
                "request_unapprove", "【测试】反审核")).getData();
            assertEquals("draft", draft.get("status"));
            var cancelled = demands.transition(planId, new MaterialDemandPlanController.Action((Integer) draft.get("revision"),
                "cancel", "【测试】取消需求")).getData();
            assertEquals("cancelled", cancelled.get("status"));
            return (Integer)cancelled.get("revision");
        }

        String outputBasis(long outputId) {
            return jdbc.queryForObject("SELECT document #>> '{demandBasis,id}' FROM biz_production_plan WHERE id=?",
                String.class, outputId);
        }

        Long scheduledDemand(long outputId) {
            return jdbc.queryForObject("SELECT selected_demand_id FROM biz_production_plan WHERE id=?", Long.class, outputId);
        }

        void assertDemandRemovalBlocked(long planId, int revision) {
            assertTrue(assertThrows(ServiceException.class, () -> demands.delete(planId, revision))
                .getMessage().contains("引用"));
            var retained = demands.detail(planId).getData();
            assertEquals(revision, retained.get("revision"));
            assertEquals("cancelled", retained.get("status"));
        }

        void assertDemandRemoved(long planId, int revision) {
            assertEquals(200, demands.delete(planId, revision).getCode());
            assertThrows(ServiceException.class, () -> demands.detail(planId));
            assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM biz_material_demand_plan
                WHERE id=? AND revision=? AND status='cancelled' AND deleted_at IS NOT NULL AND deleted_by=?
                """, Integer.class, planId, revision + 1, userId));
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan_item WHERE plan_id=?",
                Integer.class, planId));
        }

        boolean inOutputOptions(ProductionDemandBasisService.Reference reference) {
            var options = demands.outputOptions(reference.planNo(), 1, 10).getData();
            return ((List<?>) options.get("rows")).stream().anyMatch(row -> reference.id().equals(((Map<?, ?>) row).get("id")));
        }

        void saveBudget(int revision, boolean recalculate) {
            var result = orders.calculateApprovedDemand(orderId, new CustomerOrderController.DemandRequest(revision, recalculate)).getData();
            assertEquals(true, result.get("saved"));
            assertEquals(revision + 1, ((Map<?, ?>) result.get("order")).get("revision"));
        }
    }

    private static void putPo(JdbcTemplate jdbc, long orderId) {
        jdbc.update("""
            UPDATE biz_customer_order SET document=?::jsonb WHERE id=?
            """, """
            {"customerName":"【测试】客户","supply":"customer","pos":[{"number":"QA","due":"2027-01-05","lines":[
                {"key":"%s","styleId":"12","colorId":"13","sizeId":"14","colorName":"红色","sizeName":"M","quantity":100}
            ],"deliveries":[]}]}
            """.formatted(LINE), orderId);
    }

    private void inRollbackTransaction(Consumer<Fixture> body) {
        var env = System.getenv();
        assertTrue(Set.of("127.0.0.1", "localhost", "::1").contains(env.get("DB_HOST")));
        var dataSource = new DriverManagerDataSource("jdbc:postgresql://" + env.get("DB_HOST") + ":" + env.get("DB_PORT")
            + "/" + env.get("DB_NAME"), env.get("DB_USER"), env.get("DB_PASSWORD"));
        var jdbc = new JdbcTemplate(dataSource);
        var calculation = mock(OrderMaterialCalculation.class);
        when(calculation.calculate(anyMap(), eq(false)))
            .thenReturn(List.of(Map.of("poNumber", "QA")));
        var plans = new MaterialDemandPlanService(jdbc, calculation);
        var workflows = mock(BusinessApprovalWorkflowService.class);
        var categories = new CategoryAccessService(jdbc);
        var orders = new CustomerOrderController(jdbc, null, workflows, plans, null, null, calculation);
        var demands = new MaterialDemandPlanController(jdbc, plans, workflows, categories);
        var production = new ProductionPlanController(jdbc, null, new ProductionDemandBasisService(plans, categories, jdbc));
        try (var spring = mockStatic(SpringUtil.class); var login = mockStatic(LoginHelper.class);
             var permission = mockStatic(StpUtil.class); var audit = mockStatic(BusinessAudit.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().findAndAddModules().build());
            // 只使用夹具创建的订单业务员，实际数据库仍执行订单可见性和物料分类校验。
            new TransactionTemplate(new DataSourceTransactionManager(dataSource)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long orderId = OrderTestFixtures.approvedOrder(jdbc);
                long userId = jdbc.queryForObject("SELECT created_by FROM biz_customer_order WHERE id=?", Long.class, orderId);
                login.when(LoginHelper::getUserId).thenReturn(userId);
                putPo(jdbc, orderId);
                body.accept(new Fixture(jdbc, orders, demands, plans, production, orderId, userId));
            });
        }
    }
}
