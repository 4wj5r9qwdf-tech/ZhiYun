/*
 * 文件版本：1.0.0
 * 文件用途：验证分批 PO 的默认交期锁定和调整范围。
 * 功能目的：在保护已审默认交期的同时兼容旧快照，避免通过 PO 日期范围绕过批次分配。
 * 设计思路：使用合成分批 PO、已审快照和持久化单据，分别校验旧快照普通保存及日期调整。
 * 实现方法：模拟快照查询，执行实际日期校验和订单调整计算。
 * 关键约束：测试不连接真实业务库。
 * 依赖与引用：OrderApprovedSchedule、OrderAdjustmentSource。
 * 初始开发人员：JY；初始开发时间：2026-12-21。
 * 当前责任人：JY；最近修改人员：JY；最近修改时间：2026-12-21。
 * AI辅助工具：Codex。
 * 修改标记：ZY-ERP-20261219-公共订单调整，覆盖分批 PO 默认交期。
 * 最近测试时间：待复测；测试人员：JY；测试状态：待自动回归。
 * 测试范围与记录位置：本类及公共订单调整任务记录。
 */
package org.dromara.web.service;

import cn.hutool.extra.spring.SpringUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.web.service.OrderAdjustmentSource.Change;
import org.dromara.web.service.OrderAdjustmentSource.Source;
import org.dromara.web.service.OrderAdjustmentSource.Type;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;

import static org.dromara.web.service.OrderAdjustmentSource.maps;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class OrderApprovedScheduleTest {
    private static final long ORDER_ID = 40L;
    private static final String ORDER = """
        {"pos":[{"number":"PO40","date":"2026-12-01","due":"2026-12-25",
                 "lines":[{"key":"line-a","quantity":6}],
                 "deliveries":[{"batchKey":"batch-a","date":"2026-12-20","allocations":{"line-a":6}}]}]}
        """;
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    @BeforeAll
    static void provideJsonMapper() {
        try (var spring = mockStatic(SpringUtil.class)) {
            spring.when(() -> SpringUtil.getBean(JsonMapper.class)).thenReturn(JsonMapper.builder().build());
            JsonUtils.getJsonMapper();
        }
    }

    @Test
    void legacyBatchSnapshotPreservesPersistedDefaultDate() {
        when(jdbc.queryForList(contains("FROM biz_order_approved_schedule"),
            eq(String.class), eq("CUSTOMER_ORDER"), eq(ORDER_ID))).thenReturn(List.of("""
            {"pos":[{"number":"PO40","deliveries":[{"key":"batch-a","date":"2026-12-20"}]}]}
            """));
        when(jdbc.queryForObject(contains("FROM biz_customer_order"), eq(String.class), eq(ORDER_ID))).thenReturn(ORDER);
        var candidate = JsonUtils.parseMap(ORDER);
        var po = maps(candidate.get("pos")).getFirst();

        // 旧快照没有默认日期，允许保留持久化值，拒绝从普通草稿修改它。
        assertDoesNotThrow(() -> OrderApprovedSchedule.verifyCustomerSave(jdbc, ORDER_ID, candidate));
        po.put("due", "2026-12-26");
        assertThrows(ServiceException.class, () -> OrderApprovedSchedule.verifyCustomerSave(jdbc, ORDER_ID, candidate));
    }

    @Test
    void defaultDateAndDeliveryDateUseDifferentScopes() {
        var service = new OrderAdjustmentSource(jdbc);
        var source = new Source(Type.CUSTOMER_ORDER, ORDER_ID, "QA-40", "approved", 1, 1L,
            JsonUtils.parseMap(ORDER), null, "[]", false);
        var scopes = service.scopes(source);
        assertEquals(List.of("p0", "p0/d0"), scopes.stream().map(OrderAdjustmentSource.ScopeView::scopeKey).toList());
        assertTrue(scopes.getFirst().lines().isEmpty());
        assertEquals(6, scopes.getLast().lines().getFirst().beforeQuantity());

        // 默认日期可以独立调整，变更没有交付批次号，以便下游识别订单口径的交期变化。
        var defaultDate = LocalDate.parse("2026-12-26");
        var defaultChange = new Change("p0", null, null, defaultDate);
        assertThrows(ServiceException.class, () -> service.calculate(source, List.of(defaultChange), ""));
        var adjustedDefault = service.calculate(source, List.of(defaultChange), "客户书面确认");
        var defaultPo = maps(adjustedDefault.document().get("pos")).getFirst();
        assertEquals("2026-12-26", defaultPo.get("due"));
        assertEquals("2026-12-20", maps(defaultPo.get("deliveries")).getFirst().get("date"));
        assertNull(adjustedDefault.changes().getFirst().deliveryIndex());

        // 单独修改批次日期保留默认日期，PO 默认日期范围拒绝规格数量修改。
        var adjustedDelivery = service.calculate(source,
            List.of(new Change("p0/d0", null, null, LocalDate.parse("2026-12-21"))), "客户书面确认");
        var deliveryPo = maps(adjustedDelivery.document().get("pos")).getFirst();
        assertEquals("2026-12-25", deliveryPo.get("due"));
        assertEquals("2026-12-21", maps(deliveryPo.get("deliveries")).getFirst().get("date"));
        assertEquals(0, adjustedDelivery.changes().getFirst().deliveryIndex());
        assertThrows(ServiceException.class,
            () -> service.calculate(source, List.of(new Change("p0", "line-a", 7, null)), ""));
    }
}
