/*
 * 文件用途：承载织云 ERP 对上游框架“FlwTaskControllerSecurityTest”能力的项目扩展或适配。
 * 文件版本：1.0.0
 * 功能目的：承载织云 ERP 对上游框架“FlwTaskControllerSecurityTest”能力的项目扩展或适配。
 * 设计思路：保留上游框架结构和原版权，仅在必要扩展点接入织云组织、权限、审批、审计或 AI 契约。
 * 实现方法：沿用既有框架接口和服务，在本项目改动处完成适配；具体影响以关联任务和代码为准。
 * 关键约束：必须保留原作者和许可证声明；JY 仅登记实际项目改造责任。
 * 依赖与引用：Docs/规范/开发规范.md；Docs/规范/多人协作与任务交接.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：上游原作者/许可证：保留源文件既有声明；本项目改造责任人：JY
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：JY
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-20
 * 修改标记：ZY-ERP-20261120-注释整理；补齐文件说明和业务逻辑注释，不改变运行行为
 * 本次修改：ZY-ERP-20261211-超管审批待办；验证超管审批、退回及普通人权限边界。
 * 修改标记：ZY-ERP-20261219-公共订单调整，验证调整类型办理权限与过期修订阻断。
 * 本次测试：2026-12-19，JY（Codex 辅助），50 项通过，见本类 Surefire 报告。
 * 最近测试时间：本次整理未执行功能测试
 * 测试人员：本次整理未执行
 * 测试状态：待功能回归；历史测试记录待追溯
 * 测试范围与记录位置：本次为注释/元信息整理；见 Docs/功能任务/ZY-ERP-20261120-既有功能注释整理.md
 * 修改标记：ZY-ERP-20261221-审批办理，复核调整单的实时授权与账号状态。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：Codex
 */
package org.dromara.workflow.controller;

import org.dromara.common.core.constant.HttpStatus;
import org.dromara.workflow.domain.bo.CompleteTaskBo;
import org.dromara.workflow.domain.bo.StartProcessBo;
import org.dromara.workflow.service.IFlwTaskService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 审批 HTTP 入口不能接受客户端传入的内部越权控制参数。 / Verify that HTTP callers cannot forge internal workflow authorization variables. */
class FlwTaskControllerSecurityTest {
    private final IFlwTaskService service = mock(IFlwTaskService.class);
    private final org.springframework.jdbc.core.JdbcTemplate jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
    private final org.dromara.common.core.service.PermissionService permissions = mock(org.dromara.common.core.service.PermissionService.class);
    private final FlwTaskController controller = new FlwTaskController(permissions, service, jdbc);

    /** 完成任务时逐项拒绝客户端伪造的引擎内部变量，并确认服务层未执行。 / Reject forged engine variables on task completion and verify that the service is untouched. */
    @ParameterizedTest
    @ValueSource(strings={"ignore","ignoreDepute","ignoreCooperate","autoPass","initiator","initiatorOrgId","businessId","businessCode","submit"})
    void rejectsInternalVariables(String key) {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        request.getVariables().put(key,true);
        assertEquals(HttpStatus.ERROR,controller.completeTask(request).getCode());
        verifyNoInteractions(service);
    }

    /** 发起流程时拒绝客户端注入审批身份、业务主键和自动通过标记。 / Reject forged identity, business-key and auto-pass variables when a process starts. */
    @ParameterizedTest
    @ValueSource(strings={"ignore","ignoreDepute","ignoreCooperate","autoPass","initiator","initiatorOrgId","businessId","businessCode","submit"})
    void rejectsInternalVariablesWhenStarting(String key) {
        StartProcessBo request=new StartProcessBo(); request.setFlowCode("test"); request.setBusinessId("1");
        request.getVariables().put(key,true);
        assertEquals(HttpStatus.ERROR,controller.startWorkFlow(request).getCode());
        verifyNoInteractions(service);
    }

    /** 发起人身份只能由服务端登录上下文确定。 / Ensure the initiator is derived from the authenticated server context. */
    @Test
    void rejectsForgedInitiator() {
        StartProcessBo request=new StartProcessBo(); request.setFlowCode("test"); request.setBusinessId("1"); request.setHandler("123");
        assertEquals(HttpStatus.ERROR,controller.startWorkFlow(request).getCode());
        verifyNoInteractions(service);
    }

    /** 办理人只能由当前待办和服务端上下文确定。 / Ensure a task handler cannot be impersonated by request data. */
    @Test
    void rejectsForgedHandler() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L); request.setHandler("123");
        assertEquals(HttpStatus.ERROR,controller.completeTask(request).getCode());
        verifyNoInteractions(service);
    }

    /** 普通审批请求仍正常委托给工作流服务。 / Preserve normal task completion through the workflow service. */
    @Test
    void forwardsNormalTaskToWorkflow() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L); request.setMessage("同意");
        when(service.completeTask(any())).thenReturn(true);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("1");
            when(jdbc.queryForList(anyString(), eq("1"), eq(1L))).thenReturn(java.util.List.of());
            assertEquals(HttpStatus.SUCCESS,controller.completeTask(request).getCode());
            auth.verify(() -> cn.dev33.satoken.stp.StpUtil.checkPermission("approval:waiting:handle"));
            verify(service).completeTask(request);
        }
    }
    /** 业务待办按实际业务类型授权，办理人和单据权限同时满足才放行。 */
    @Test
    void businessTaskRequiresCorrectPermissionAndAssignment() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("1");
            when(jdbc.queryForList(anyString(), eq("1"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type","material_demand_plan", "state","pending", "assigned",true)));
            auth.when(() -> cn.dev33.satoken.stp.StpUtil.checkPermission("order:material-demand-plan:review")).thenThrow(new SecurityException("无审核权限"));
            org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class, () -> controller.completeTask(request));
            verifyNoInteractions(service);
        }
    }
    @Test
    void assignedPermissionDoesNotAllowAnotherPersonsTask() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("1");
            when(jdbc.queryForList(anyString(), eq("1"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type","customer_order_unapprove", "state","pending", "assigned",false)));
            org.junit.jupiter.api.Assertions.assertThrows(org.dromara.common.core.exception.ServiceException.class, () -> controller.completeTask(request));
            verifyNoInteractions(service);
        }
    }
    /** 超管可审批他人待办，但必须将会话中的实际办理人交给工作流记录。 */
    @Test
    void superAdminCanApproveUnassignedTaskAsSelf() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("admin-id");
            login.when(org.dromara.common.satoken.utils.LoginHelper::isSuperAdmin).thenReturn(true);
            when(jdbc.queryForList(anyString(), eq("admin-id"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type","customer_order", "state","pending", "assigned",false)));
            when(service.completeTask(any())).thenReturn(true);
            assertEquals(HttpStatus.SUCCESS,controller.completeTask(request).getCode());
            assertEquals("admin-id",request.getHandler());
            auth.verify(() -> cn.dev33.satoken.stp.StpUtil.checkPermission("order:customer-order:review"));
            verify(service).completeTask(request);
        }
    }
    /** 已接入的每种业务审批和反审核都支持超管以本人身份介入。 */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "customer_order,order:customer-order:review",
        "customer_order_unapprove,order:customer-order:unapprove",
        "material_demand_plan,order:material-demand-plan:review",
        "material_demand_plan_unapprove,order:material-demand-plan:unapprove",
        "self_order,order:self-order:review",
        "self_order_unapprove,order:self-order:unapprove",
        "order_adjustment,order:order-adjustment:approve"
    })
    void superAdminCanDecideEachSupportedBusinessType(String type, String permission) {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("admin-id");
            login.when(org.dromara.common.satoken.utils.LoginHelper::isSuperAdmin).thenReturn(true);
            when(jdbc.queryForList(anyString(), eq("admin-id"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type",type,"state","pending","assigned",false)));
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserId).thenReturn(2L);
            when(permissions.getMenuPermission(2L)).thenReturn(java.util.Set.of("approval:waiting:list", "order:order-adjustment:*"));
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(1L), eq(2L))).thenReturn(true);
            when(service.completeTask(any())).thenReturn(true);
            assertEquals(HttpStatus.SUCCESS,controller.completeTask(request).getCode());
            assertEquals("admin-id",request.getHandler());
            auth.verify(() -> cn.dev33.satoken.stp.StpUtil.checkPermission(permission));
            verify(service).completeTask(request);
        }
    }
    /** 未关联业务单据的工作流继续使用框架办理权限，并使用当前会话身份。 */
    @Test
    void superAdminCanSubmitGenericWorkflowDecisionAsSelf() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("admin-id");
            login.when(org.dromara.common.satoken.utils.LoginHelper::isSuperAdmin).thenReturn(true);
            when(jdbc.queryForList(anyString(),eq("admin-id"),eq(1L))).thenReturn(java.util.List.of());
            when(service.completeTask(any())).thenReturn(true);
            assertEquals(HttpStatus.SUCCESS,controller.completeTask(request).getCode());
            assertEquals("admin-id",request.getHandler());
            auth.verify(() -> cn.dev33.satoken.stp.StpUtil.checkPermission("approval:waiting:handle"));
        }
    }
    /** 从控制器走到引擎命令，确认代审操作者为真实超管而非原办理人。 */
    @Test
    void superAdminDecisionPassesAuthenticatedIdentityToEngine() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        var engine=mock(org.dromara.warm.flow.core.workflow.WorkflowService.class);
        var component=spy(new org.dromara.workflow.liteflow.complete.CompleteExecuteComponent());
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class); var flow=mockStatic(org.dromara.warm.flow.core.FlowEngine.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("admin-id");
            login.when(org.dromara.common.satoken.utils.LoginHelper::isSuperAdmin).thenReturn(true);
            flow.when(org.dromara.warm.flow.core.FlowEngine::workflow).thenReturn(engine);
            when(jdbc.queryForList(anyString(), eq("admin-id"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type","customer_order", "state","pending", "assigned",false)));
            when(service.completeTask(any())).thenAnswer(invocation -> {
                var context=new org.dromara.workflow.domain.context.CompleteTaskContext(invocation.getArgument(0));
                var task=new org.dromara.warm.flow.orm.entity.FlowTask(); task.setId(1L); context.setFlowTask(task);
                doReturn(context).when(component).getContextBean(org.dromara.workflow.domain.context.CompleteTaskContext.class);
                component.process();
                return true;
            });
            assertEquals(HttpStatus.SUCCESS,controller.completeTask(request).getCode());
            var command=org.mockito.ArgumentCaptor.forClass(org.dromara.warm.flow.core.workflow.command.CompleteCommand.class);
            verify(engine).complete(command.capture());
            assertEquals("admin-id",command.getValue().getOperator().getHandler());
            org.junit.jupiter.api.Assertions.assertTrue(command.getValue().getOperator().isIgnore());
        }
    }
    /** 超管介入也不能处理已结束或状态发生变化的业务审批。 */
    @Test
    void superAdminCannotApproveClosedBusinessTask() {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("admin-id");
            login.when(org.dromara.common.satoken.utils.LoginHelper::isSuperAdmin).thenReturn(true);
            when(jdbc.queryForList(anyString(), eq("admin-id"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type","customer_order", "state","approved", "assigned",false)));
            org.junit.jupiter.api.Assertions.assertThrows(org.dromara.common.core.exception.ServiceException.class, () -> controller.completeTask(request));
            verifyNoInteractions(service);
        }
    }
    /** 超管退回他人待办仍遵守节点操作配置。 */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"customer_order","customer_order_unapprove","material_demand_plan","material_demand_plan_unapprove",
        "self_order","self_order_unapprove","order_adjustment"})
    void superAdminCanReturnUnassignedTaskWhenNodeAllows(String type) {
        var request=new org.dromara.workflow.domain.bo.BackProcessBo(); request.setTaskId(1L); request.setNodeCode("apply");
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("admin-id");
            login.when(org.dromara.common.satoken.utils.LoginHelper::isSuperAdmin).thenReturn(true);
            when(jdbc.queryForList(anyString(), eq("admin-id"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type",type, "state","pending", "assigned",false)));
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserId).thenReturn(2L);
            when(permissions.getMenuPermission(2L)).thenReturn(java.util.Set.of("approval:waiting:list", "order:order-adjustment:*"));
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(1L), eq(2L))).thenReturn(true);
            when(service.selectById(1L)).thenReturn(new org.dromara.workflow.domain.vo.FlowTaskVo());
            when(service.backProcess(request)).thenReturn(true);
            assertEquals(HttpStatus.SUCCESS,controller.backProcess(request).getCode());
            verify(service).backProcess(request);
        }
    }
    /** 直接审批的例外不扩大到终止其他人的任务。 */
    @Test
    void superAdminCannotTerminateUnassignedBusinessTask() {
        var request=new org.dromara.workflow.domain.bo.FlowTerminationBo(1L,"测试");
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("admin-id");
            login.when(org.dromara.common.satoken.utils.LoginHelper::isSuperAdmin).thenReturn(true);
            when(jdbc.queryForList(anyString(), eq("admin-id"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type","customer_order", "state","pending", "assigned",false)));
            org.junit.jupiter.api.Assertions.assertThrows(org.dromara.common.core.exception.ServiceException.class, () -> controller.terminationTask(request));
            verifyNoInteractions(service);
        }
    }
    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "customer_order,order:customer-order:review",
        "customer_order_unapprove,order:customer-order:unapprove",
        "material_demand_plan,order:material-demand-plan:review",
        "material_demand_plan_unapprove,order:material-demand-plan:unapprove",
        "self_order,order:self-order:review",
        "self_order_unapprove,order:self-order:unapprove",
        "order_adjustment,order:order-adjustment:approve"
    })
    void assignedTaskUsesExactBusinessPermission(String type, String permission) {
        CompleteTaskBo request=new CompleteTaskBo(); request.setTaskId(1L);
        try (var auth=mockStatic(cn.dev33.satoken.stp.StpUtil.class); var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("1");
            when(jdbc.queryForList(anyString(), eq("1"), eq(1L))).thenReturn(java.util.List.of(java.util.Map.of("business_type",type,"state","pending","assigned",true)));
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserId).thenReturn(2L);
            when(permissions.getMenuPermission(2L)).thenReturn(java.util.Set.of("approval:waiting:list", "order:order-adjustment:*"));
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(1L), eq(2L))).thenReturn(true);
            when(service.completeTask(any())).thenReturn(true);
            assertEquals(HttpStatus.SUCCESS,controller.completeTask(request).getCode());
            auth.verify(() -> cn.dev33.satoken.stp.StpUtil.checkPermission(permission));
            verify(service).completeTask(request);
        }
    }

    /** 已分派的调整待办仍需读权限和当前修订，过期任务不能触发引擎。 */
    @Test
    void adjustmentDecisionRequiresListAndCurrentRevision() {
        var request = new CompleteTaskBo();
        request.setTaskId(1L);
        try (var auth = mockStatic(cn.dev33.satoken.stp.StpUtil.class);
             var login = mockStatic(org.dromara.common.satoken.utils.LoginHelper.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserIdStr).thenReturn("1");
            when(jdbc.queryForList(anyString(), eq("1"), eq(1L))).thenReturn(java.util.List.of(
                java.util.Map.of("business_type", "order_adjustment", "state", "pending", "assigned", true)));
            auth.when(() -> cn.dev33.satoken.stp.StpUtil.checkPermission("order:order-adjustment:list"))
                .thenThrow(new SecurityException("无调整单查看权限"));
            org.junit.jupiter.api.Assertions.assertThrows(SecurityException.class, () -> controller.completeTask(request));
            auth.reset();
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserId).thenReturn(2L);
            // 已有旧会话但缺实时查看授权，即使版本仍有效也不能推进节点。
            when(permissions.getMenuPermission(2L)).thenReturn(java.util.Set.of("approval:waiting:list", "order:order-adjustment:approve"));
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(1L), eq(2L))).thenReturn(true);
            org.junit.jupiter.api.Assertions.assertThrows(org.dromara.common.core.exception.ServiceException.class,
                () -> controller.completeTask(request));
            when(permissions.getMenuPermission(2L)).thenReturn(java.util.Set.of("*:*:*"));
            when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(1L), eq(2L))).thenReturn(false);
            org.junit.jupiter.api.Assertions.assertThrows(org.dromara.common.core.exception.ServiceException.class,
                () -> controller.completeTask(request));
            verifyNoInteractions(service);
        }
    }
}
