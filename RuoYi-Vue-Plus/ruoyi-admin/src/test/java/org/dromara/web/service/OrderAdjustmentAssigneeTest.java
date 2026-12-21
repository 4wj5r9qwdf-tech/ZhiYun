/*
 * 文件版本：1.0.0
 * 文件用途：覆盖订单调整下游任务的自动分配、权限拒绝及待分配提醒。
 * 功能目的：验证候选按本人账号和权限处理，且无权人员不会收到来源提示。
 * 设计思路：使用明确业务关系和合成权限，另验证创建任务时保存实际责任人与消息链接。
 * 实现方法：模拟权限服务及 JDBC 结果，直接执行责任解析和影响应用逻辑。
 * 关键约束：测试不使用真实账号、业务数据或站内消息。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentAssignee.java；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentImpact.java。
 * 初始开发人员：JY（Codex 辅助）；初始开发时间：2026-12-19。
 * 当前责任人：JY；最近修改人员：JY（Codex 辅助）；最近修改时间：2026-12-19。
 * 修改标记：ZY-ERP-20261219-公共订单调整，第103题。
 * 最近测试时间：2026-12-19；测试人员：JY（Codex 辅助）；测试状态：直接运行 JUnit 定向用例 6 项通过。
 * 测试范围与记录位置：本类用例及任务交付记录。
 */
package org.dromara.web.service;

import org.dromara.common.core.constant.SystemConstants;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.system.api.domain.PushPayloadDTO;
import org.dromara.system.service.ISysMessageService;
import org.dromara.system.service.ISysPermissionService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderAdjustmentAssigneeTest {
    private static final String LIST = "order:order-adjustment:list";
    private static final String HANDLE = "order:order-adjustment:handle";
    private static final String APPROVE = "order:order-adjustment:approve";
    private static final long CREATOR = 801L;
    private static final long HANDOVER = 802L;
    private static final long RESPONSIBLE = 803L;
    private static final long LEADER = 804L;
    private static final long ADMIN = 805L;
    private static final long OUT_OF_SCOPE = 806L;
    private static final long NO_APPROVE = 807L;
    private static final long TARGET = 700L;
    private static final long ADJUSTMENT = 750L;
    private static final OrderAdjustmentSource.Source ORDER = new OrderAdjustmentSource.Source(
        OrderAdjustmentSource.Type.CUSTOMER_ORDER, 900L, "TEST-ORDER-SECRET", "approved", 3,
        CREATOR, Map.of(), null, "[]", false);

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ISysPermissionService permissions = mock(ISysPermissionService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<OrderAdjustmentAssignee.ResponsibilityLookup> lookupProvider = mock(ObjectProvider.class);
    private final OrderAdjustmentAssignee assignees = new OrderAdjustmentAssignee(jdbc, permissions, lookupProvider);

    /** 登录态之外按目标身份重新读取授权；缺任一权限或账号停用均不能接单。 */
    @Test
    void requiresActiveOwnerAndBothPermissions() {
        allow(CREATOR, LIST);
        allow(HANDOVER, HANDLE);
        allow(RESPONSIBLE, "order:order-adjustment:*");
        assertFalse(assignees.canHandle(CREATOR));
        assertThrows(ServiceException.class, () -> assignees.validateOwner(HANDOVER));
        assertFalse(assignees.canHandle(LEADER));
        verify(permissions, never()).getMenuPermission(LEADER);
        assertTrue(assignees.canHandle(RESPONSIBLE));
        allow(RESPONSIBLE, LIST, HANDLE, APPROVE, "order:customer-order:*");
        assertTrue(assignees.taskAccess(RESPONSIBLE).canApprove());
        assertTrue(assignees.taskAccess(RESPONSIBLE).canRead(ORDER.type()));
        assertTrue(assignees.taskAccess(RESPONSIBLE).canReview(ORDER.type()));
        allow(RESPONSIBLE, LIST, HANDLE, "order:customer-order:list");
        var afterRevocation = assignees.taskAccess(RESPONSIBLE);
        assertTrue(afterRevocation.canHandle());
        assertTrue(afterRevocation.canRead(ORDER.type()));
        assertFalse(afterRevocation.canApprove());
        assertFalse(afterRevocation.canReview(ORDER.type()));
    }

    /** 有权制单人优先，随后才读取有效交接和已登记的责任人。 */
    @Test
    void picksCreatorThenEffectiveHandoverThenResponsibleUser() {
        allow(CREATOR, LIST, HANDLE);
        var lookup = mock(OrderAdjustmentAssignee.ResponsibilityLookup.class);
        when(lookupProvider.getIfUnique()).thenReturn(lookup);
        assertEquals(CREATOR, assignees.findOwner(ORDER, CREATOR, "PRODUCTION_PLAN", TARGET));
        verifyNoInteractions(lookup);

        allow(CREATOR, LIST);
        allow(HANDOVER, LIST, HANDLE);
        var context = new OrderAdjustmentAssignee.AssignmentContext(ORDER.type(), ORDER.id(), "PRODUCTION_PLAN", TARGET, CREATOR);
        when(lookup.effectiveHandover(context)).thenReturn(HANDOVER);
        assertEquals(HANDOVER, assignees.findOwner(ORDER, CREATOR, "PRODUCTION_PLAN", TARGET));
        verify(lookup, never()).responsibleUser(any());

        allow(HANDOVER, LIST);
        allow(RESPONSIBLE, LIST, HANDLE);
        when(lookup.responsibleUser(context)).thenReturn(RESPONSIBLE);
        assertEquals(RESPONSIBLE, assignees.findOwner(ORDER, CREATOR, "PRODUCTION_PLAN", TARGET));
    }

    /** 无明确接替人时，只使用登记的直属部门负责人；没有可办人员时留空。 */
    @Test
    void fallsBackToAuthorizedDepartmentLeaderOrUnassigned() {
        when(jdbc.queryForList(contains("JOIN sys_org"), eq(Long.class), eq(CREATOR))).thenReturn(List.of(LEADER));
        allow(LEADER, LIST);
        assertNull(assignees.findOwner(ORDER, CREATOR, "PRODUCTION_PLAN", TARGET));
        allow(LEADER, LIST, HANDLE);
        assertEquals(LEADER, assignees.findOwner(ORDER, CREATOR, "PRODUCTION_PLAN", TARGET));
        assertNull(assignees.findOwner(ORDER, null, "PRODUCTION_PLAN", TARGET));
    }

    /** 仅具备三项调整权限及原单访问权限的管理员收到通知，且不会顺带通知无权人员。 */
    @Test
    void unassignedNoticeGoesToScopedAdministratorsOrSuperAdmin() {
        long superAdmin = SystemConstants.SUPER_ADMIN_USER_ID;
        when(jdbc.queryForList(contains("sys_role_menu"), eq(Long.class), eq(superAdmin), eq(APPROVE)))
            .thenReturn(List.of(ADMIN, OUT_OF_SCOPE, NO_APPROVE));
        allow(ADMIN, LIST, HANDLE, APPROVE, "order:customer-order:list", "order:customer-order:review");
        allow(OUT_OF_SCOPE, LIST, HANDLE, APPROVE, "order:customer-order:list");
        allow(NO_APPROVE, LIST, HANDLE, "order:customer-order:list");
        allow(superAdmin, "*:*:*");
        when(jdbc.queryForObject(contains("FROM biz_customer_order"), eq(Boolean.class), eq(ORDER.id()),
            eq(ADMIN), eq(ADMIN), eq(ADMIN), eq(true))).thenReturn(true);
        when(jdbc.queryForObject(contains("FROM biz_customer_order"), eq(Boolean.class), eq(ORDER.id()),
            eq(superAdmin), eq(superAdmin), eq(superAdmin), eq(true))).thenReturn(true);
        assertEquals(List.of(ADMIN), assignees.unassignedAdministrators(ORDER));

        allow(ADMIN, LIST, HANDLE, APPROVE);
        assertEquals(List.of(superAdmin), assignees.unassignedAdministrators(ORDER));
        when(jdbc.queryForObject(contains("FROM sys_user WHERE"), eq(Boolean.class), eq(superAdmin))).thenReturn(false);
        assertEquals(List.of(), assignees.unassignedAdministrators(ORDER));
    }

    /** 实际生成的待分配任务保存空负责人，站内消息只含已鉴权入口。 */
    @Test
    void newUnassignedTaskUsesNullOwnerAndGenericNoticeForScopedAdmins() {
        var resolver = mock(OrderAdjustmentAssignee.class);
        var messages = mock(ISysMessageService.class);
        var impacts = new OrderAdjustmentImpact(jdbc, mock(OrderMaterialCalculation.class),
            mock(MaterialDemandPlanService.class), messages, resolver);
        var impact = targetImpact();
        when(resolver.findOwner(ORDER, CREATOR, impact.targetType(), TARGET)).thenReturn(null);
        when(jdbc.update(contains("INSERT INTO biz_order_adjustment_task"), eq(ADJUSTMENT),
            eq(impact.targetType()), eq(TARGET), isNull())).thenReturn(1);
        when(resolver.unassignedAdministrators(ORDER)).thenReturn(List.of(ADMIN));

        assertNull(impacts.apply(ADJUSTMENT, ORDER, List.of(impact), false, false).getFirst().ownerId());
        verify(jdbc).update(contains("INSERT INTO biz_order_adjustment_task"), eq(ADJUSTMENT),
            eq(impact.targetType()), eq(TARGET), isNull());
        var notice = ArgumentCaptor.forClass(PushPayloadDTO.class);
        verify(messages).storeUsers(eq(List.of(ADMIN)), notice.capture());
        assertEquals("/order/adjustments?tab=unassigned", notice.getValue().getPath());
        assertNull(notice.getValue().getData());
        assertFalse(notice.getValue().getMessage().contains(ORDER.orderNo()));
        assertFalse(notice.getValue().getMessage().contains(impact.targetNo()));
    }

    /** 重放任务创建时保留已落库负责人，手工通知仍会过滤失去权限的候选。 */
    @Test
    void repeatedTaskKeepsStoredOwnerAndNeverAlertsAgain() {
        var resolver = mock(OrderAdjustmentAssignee.class);
        var messages = mock(ISysMessageService.class);
        var impacts = new OrderAdjustmentImpact(jdbc, mock(OrderMaterialCalculation.class),
            mock(MaterialDemandPlanService.class), messages, resolver);
        var impact = targetImpact();
        when(resolver.findOwner(ORDER, CREATOR, impact.targetType(), TARGET)).thenReturn(HANDOVER);
        when(jdbc.queryForObject(contains("SELECT owner_id FROM biz_order_adjustment_task"), eq(Long.class),
            eq(ADJUSTMENT), eq(impact.targetType()), eq(TARGET))).thenReturn(LEADER);
        assertEquals(Long.toString(LEADER), impacts.apply(ADJUSTMENT, ORDER, List.of(impact), false, false).getFirst().ownerId());
        verifyNoInteractions(messages);

        when(resolver.canHandle(LEADER)).thenReturn(true);
        impacts.notifyAssigned(List.of(LEADER, HANDOVER, LEADER));
        var notice = ArgumentCaptor.forClass(PushPayloadDTO.class);
        verify(messages).storeUsers(eq(List.of(LEADER)), notice.capture());
        assertEquals("/order/adjustments?tab=my-tasks", notice.getValue().getPath());
        verify(messages, never()).storeUsers(eq(List.of(HANDOVER)), any());
    }

    private static OrderAdjustmentImpact.Impact targetImpact() {
        return new OrderAdjustmentImpact.Impact("PRODUCTION_PLAN", Long.toString(TARGET), "TEST-PLAN-SECRET",
            "confirmed", OrderAdjustmentImpact.TASK, "待核对", Long.toString(CREATOR), List.of());
    }

    private void allow(long userId, String... grants) {
        when(jdbc.queryForObject(contains("FROM sys_user WHERE"), eq(Boolean.class), eq(userId))).thenReturn(true);
        when(permissions.getMenuPermission(userId)).thenReturn(Set.of(grants));
    }
}
