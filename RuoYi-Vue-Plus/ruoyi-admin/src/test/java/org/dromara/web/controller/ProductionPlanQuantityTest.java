/*
 * 文件版本：1.1.1
 * 文件用途：验证生产计划保存和确认时的投产数量快照。
 * 功能目的：验证负加放的承接数量、投产量和外协校验。
 * 设计思路：调用新旧计划写入路径共用的快照计算，使用独立的模拟订单规格。
 * 实现方法：按保存草稿和确认的参数调用，断言明细字段、数量边界和下游额度。
 * 关键约束：测试不访问数据库或处理真实客户订单。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-08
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
 * 文件用途：验证生产计划保存和确认时的投产数量快照。
 * 文件版本：1.1.1
 * 功能目的：验证负加放的承接数量、投产量和外协校验。
 * 设计思路：调用新旧计划写入路径共用的快照计算，使用独立的模拟订单规格。
 * 实现方法：按保存草稿和确认的参数调用，断言明细字段、数量边界和下游额度。
 * 关键约束：测试不访问数据库或处理真实客户订单。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/controller/ProductionPlanController.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间：2026-12-08
 * 最近修改时间：2026-12-12
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261212-审核后保护各色码承接及加裁
 * 最近测试时间、测试人员及结果：见任务文档。
 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProductionPlanQuantityTest {
    private static final LocalDate PLAN_DAY = LocalDate.of(2026, 12, 8);
    private final ProductionPlanController controller = new ProductionPlanController(null,null,null);

    @Test
    void saveAndConfirmKeepCommittedQuantityAndDeductFromProduction() {
        var quantities = List.of(new ProductionPlanController.Quantity("a", 10, -3),
            new ProductionPlanController.Quantity("b", 5, -5),
            new ProductionPlanController.Quantity("c", 5, 2));

        for (boolean confirm : List.of(false, true)) {
            var document = document(quantities, List.of(), confirm);
            assertEquals(20L, document.get("committedTotal"));
            assertEquals(14L, document.get("productionTotal"));
            var lines = (List<?>) document.get("lines");
            assertEquals(3, lines.size());
            var reduced = (Map<?, ?>) lines.getFirst();
            assertEquals(10, reduced.get("committed"));
            assertEquals(-3, reduced.get("extra"));
            assertEquals(7, reduced.get("production"));
            var zero = (Map<?, ?>) lines.get(1);
            assertEquals(5, zero.get("committed"));
            assertEquals(-5, zero.get("extra"));
            assertEquals(0, zero.get("production"));
            assertEquals(7, ((Map<?, ?>) lines.get(2)).get("production"));
        }
    }

    @Test
    void rejectsNegativeProductionOrIntegerOverflow() {
        for (int extra : List.of(-11, Integer.MIN_VALUE, Integer.MAX_VALUE)) {
            var quantities = List.of(new ProductionPlanController.Quantity("a", 10, extra));
            var error = assertThrows(ServiceException.class, () -> document(quantities, List.of(), false));
            assertTrue(error.getMessage().contains("投产量须在"));
        }
    }

    @Test
    void outsourcingUsesProductionQuantityAfterReduction() {
        var quantities = List.of(new ProductionPlanController.Quantity("a", 10, -3));
        var withinLimit = new ProductionPlanController.Outsourcing("route", null, null, "a", 7);
        var overLimit = new ProductionPlanController.Outsourcing("route", null, null, "a", 8);

        assertEquals(7L, document(quantities, List.of(withinLimit), false).get("productionTotal"));
        var error = assertThrows(ServiceException.class, () -> document(quantities, List.of(overLimit), false));
        assertTrue(error.getMessage().contains("外协量超过投产量"));
    }

    @Test
    void confirmedOutputAllowsScheduleChangesAndKeepsConfirmationMetadata() {
        var saved=output(2,-2);
        saved.put("outputConfirmedAt","2026-12-09T01:00:00Z");
        saved.put("outputConfirmedBy","8");
        var updated=output(2,-2);
        updated.put("shippingDate","2026-12-22");
        ReflectionTestUtils.invokeMethod(ProductionPlanController.class,"preserveOutputConfirmation",Map.of("document",saved),updated);
        assertEquals("2026-12-09T01:00:00Z",updated.get("outputConfirmedAt"));
        assertEquals("8",updated.get("outputConfirmedBy"));
        assertEquals("2026-12-22",updated.get("shippingDate"));
    }

    @Test
    void confirmedOutputRejectsMovingAllowanceBetweenSpecificationsEvenWhenTotalStaysTheSame() {
        var saved=output(2,-2);
        saved.put("outputConfirmedAt","2026-12-09T01:00:00Z");
        var error=assertThrows(ServiceException.class,()->ReflectionTestUtils.invokeMethod(
            ProductionPlanController.class,"preserveOutputConfirmation",Map.of("document",saved),output(1,-1)));
        assertTrue(error.getMessage().contains("已审核，不能直接修改承接范围或加裁量"));
    }

    private Map<String,Object> output(int firstExtra,int secondExtra) {
        var document=new LinkedHashMap<String,Object>();
        document.put("groups",List.of(Map.of("poNumber","PO-TEST","lines",List.of(
            Map.of("lineKey","a","committed",10,"extra",firstExtra),
            Map.of("lineKey","b","committed",5,"extra",secondExtra)))));
        return document;
    }

    private Map<String, Object> document(List<ProductionPlanController.Quantity> quantities,
                                         List<ProductionPlanController.Outsourcing> outsourcing, boolean confirm) {
        Map<String, Object> source = Map.of("lines", List.of(
            Map.of("lineKey", "a", "available", 10),
            Map.of("lineKey", "b", "available", 5),
            Map.of("lineKey", "c", "available", 5)));
        var stages = List.of(new ProductionPlanController.Stage("cut", "裁剪", PLAN_DAY, PLAN_DAY));
        var input = new ProductionPlanController.Input("PO-TEST", null, 1, quantities, PLAN_DAY, PLAN_DAY, stages, outsourcing, "");
        return ReflectionTestUtils.invokeMethod(controller, "document", source, input, confirm);
    }
}
