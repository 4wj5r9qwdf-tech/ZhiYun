/*
 * 文件用途：承载织云 ERP 对上游框架“FlwTaskController”能力的项目扩展或适配。
 * 文件版本：1.0.0
 * 功能目的：承载织云 ERP 对上游框架“FlwTaskController”能力的项目扩展或适配。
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
 * 本次修改：ZY-ERP-20261211-超管审批待办；JY 决定超管可直接通过或退回他人待办，办理人使用会话身份。
 * 修改标记：2026-12-18，JY（Codex 辅助），自主订单和自主订单反审核按各自权限办理待办。
 * 修改标记：ZY-ERP-20261219-公共订单调整，按调整单授权及待审修订限制办理。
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

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.dromara.workflow.common.enums.ButtonPermissionEnum;
import org.dromara.common.core.domain.PageResult;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.web.core.BaseController;
import org.dromara.system.api.domain.UserDTO;
import org.dromara.warm.flow.core.entity.Node;
import org.dromara.warm.flow.orm.entity.FlowNode;
import org.dromara.workflow.api.domain.StartProcessReturnDTO;
import org.dromara.workflow.common.ConditionalOnEnable;
import org.dromara.workflow.domain.bo.*;
import org.dromara.workflow.domain.vo.FlowHisTaskVo;
import org.dromara.workflow.domain.vo.FlowTaskVo;
import org.dromara.workflow.service.IFlwTaskService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 任务管理 控制层
 *
 * @author may
 */
@ConditionalOnEnable
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/workflow/task")
public class FlwTaskController extends BaseController {

    private final org.dromara.common.core.service.PermissionService permissions;
    private final IFlwTaskService flwTaskService;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private static final List<String> INTERNAL_VARIABLES=List.of("ignore", "ignoreDepute", "ignoreCooperate", "autoPass", "initiator", "initiatorOrgId", "businessId", "businessCode", "submit");

    /** 保留工作流内部变量由服务端设置，避免调用方伪造身份或绕过审批控制。 */
    private boolean hasInternalVariable(java.util.Map<String,Object> variables) {
        return INTERNAL_VARIABLES.stream().anyMatch(variables::containsKey);
    }

    /** 按业务类型、实例状态及任务分配校验；超管仅在通过或退回时可处理他人待办。 */
    private void requireBusinessTaskPermission(Long taskId, boolean allowAdminDecision) {
        cn.dev33.satoken.stp.StpUtil.checkPermission("approval:waiting:list");
        var rows=jdbc.queryForList("""
            SELECT a.business_type,a.state, EXISTS(SELECT 1 FROM flow_user u WHERE u.associated=t.id
              AND u.processed_by=? AND u.type IN ('1','2','3') AND u.del_flag='0') AS assigned
            FROM flow_task t JOIN sys_approval_business_instance a
              ON a.instance_id=t.instance_id
            WHERE t.id=? AND t.del_flag='0'
            """,org.dromara.common.satoken.utils.LoginHelper.getUserIdStr(),taskId);
        if (rows.size()>1) throw new org.dromara.common.core.exception.ServiceException("任务关联单据异常，请联系管理员");
        // 普通工作流没有织云单据关联，继续走框架原办理权限及后续节点检查。
        if (rows.isEmpty()) {
            cn.dev33.satoken.stp.StpUtil.checkPermission("approval:waiting:handle");
            return;
        }
        // 超管代审是明确授权的例外；委派、转办、加减签及终止仍保留本人分配校验。
        boolean assigned = Boolean.TRUE.equals(rows.getFirst().get("assigned"));
        if (!assigned && !(allowAdminDecision && org.dromara.common.satoken.utils.LoginHelper.isSuperAdmin()))
            throw new org.dromara.common.core.exception.ServiceException("该待办未分配给当前人员");
        if (!"pending".equals(rows.getFirst().get("state"))) throw new org.dromara.common.core.exception.ServiceException("审批实例状态已变化，请刷新待办");
        // 常规审批与反审核是不同业务授权。超管代审例外也不跳过实例及业务类型检查。
        String businessType=java.util.Objects.toString(rows.getFirst().get("business_type"), "");
        String permission=switch(businessType) {
            case "customer_order" -> "order:customer-order:review";
            case "material_demand_plan" -> "order:material-demand-plan:review";
            case "customer_order_unapprove" -> "order:customer-order:unapprove";
            case "material_demand_plan_unapprove" -> "order:material-demand-plan:unapprove";
            case "self_order" -> "order:self-order:review";
            case "self_order_unapprove" -> "order:self-order:unapprove";
            case "order_adjustment" -> "order:order-adjustment:approve";
            default -> throw new org.dromara.common.core.exception.ServiceException("该单据尚未配置审批权限");
        };
        cn.dev33.satoken.stp.StpUtil.checkPermission(permission);
        if ("order_adjustment".equals(businessType)) {
            cn.dev33.satoken.stp.StpUtil.checkPermission("order:order-adjustment:list");
            // 中间节点、改派和终止不一定触发终审回调，进引擎前按实际办理人复查。
            Long actor = org.dromara.common.satoken.utils.LoginHelper.getUserId();
            var grants = List.copyOf(permissions.getMenuPermission(actor));
            var matches = cn.dev33.satoken.strategy.SaStrategy.instance.hasElement;
            if (!matches.apply(grants, permission) || !matches.apply(grants, "order:order-adjustment:list")
                || !matches.apply(grants, "approval:waiting:list"))
                throw new org.dromara.common.core.exception.ServiceException("待办或订单调整权限已变更，请刷新");
            // 校验当前调整单仍对应本待审实例及发起修订，旧待办不能办理新版本。
            Boolean current = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM flow_task t JOIN sys_approval_business_instance a ON a.instance_id=t.instance_id
                    JOIN biz_order_adjustment o ON o.id=a.business_id AND o.approval_instance_id=a.instance_id
                    WHERE t.id=? AND t.del_flag='0' AND a.business_type='order_adjustment' AND a.state='pending'
                      AND o.status='PENDING' AND o.revision=a.business_revision
                      AND EXISTS (SELECT 1 FROM sys_user s WHERE s.user_id=? AND s.status='0' AND s.del_flag='0'
                        AND NOT EXISTS (SELECT 1 FROM sys_person_ext e WHERE e.user_id=s.user_id AND e.emp_status='离职')))
                """, Boolean.class, taskId, actor);
            if (!Boolean.TRUE.equals(current)) throw new org.dromara.common.core.exception.ServiceException("订单调整单已变更，请刷新审批待办");
        }
    }

    /** 节点开关与角色权限共同限制办理操作。 / Enforce node settings in addition to role permissions. */
    private void requireNodeAction(Long taskId, ButtonPermissionEnum action) {
        var task = flwTaskService.selectById(taskId);
        if (task == null) throw new org.dromara.common.core.exception.ServiceException("任务不存在或已处理");
        var rules = task.getButtonList();
        // 旧节点未保存动作配置时使用框架默认开关。显式配置时必须找到已启用的当前动作。
        boolean enabled = rules == null || rules.isEmpty() ? action.isSelected()
            : rules.stream().anyMatch(rule -> action.getValue().equals(rule.getCode()) && Boolean.TRUE.equals(rule.getShow()));
        if (!enabled) throw new org.dromara.common.core.exception.ServiceException("当前审批节点未启用此操作");
    }

    /**
     * 启动流程任务。
     *
     * @param startProcessBo 启动流程参数
     * @return 启动结果及后续流程信息
     */
    @Log(title = "任务管理", businessType = BusinessType.INSERT)
    @RepeatSubmit()
    @PostMapping("/startWorkFlow")
    public R<StartProcessReturnDTO> startWorkFlow(@Validated(AddGroup.class) @RequestBody StartProcessBo startProcessBo) {
        if (startProcessBo.getHandler()!=null && !startProcessBo.getHandler().isBlank()) return R.fail("发起人由当前登录账号确定");
        if (hasInternalVariable(startProcessBo.getVariables())) return R.fail("请求包含不允许的审批控制参数");
        StartProcessReturnDTO startProcessReturn = flwTaskService.startWorkFlow(startProcessBo);
        return R.ok("提交成功", startProcessReturn);
    }

    /**
     * 办理当前任务节点。
     *
     * @param completeTaskBo 办理任务参数
     * @return 操作结果
     */
    @Log(title = "任务管理", businessType = BusinessType.INSERT)
    @RepeatSubmit()
    @PostMapping("/completeTask")
    public R<Void> completeTask(@Validated(AddGroup.class) @RequestBody CompleteTaskBo completeTaskBo) {
        // HTTP 调用必须以当前登录人办理，不能由客户端传入内部权限绕过标记或伪造办理人。
        // Never accept internal permission bypass flags or an impersonated handler from an HTTP client.
        if (completeTaskBo.getHandler()!=null && !completeTaskBo.getHandler().isBlank()) {
            return R.fail("办理人由当前登录账号确定");
        }
        if (hasInternalVariable(completeTaskBo.getVariables())) return R.fail("请求包含不允许的审批控制参数");
        requireBusinessTaskPermission(completeTaskBo.getTaskId(), true);
        if (completeTaskBo.getFlowCopyList() != null) requireNodeAction(completeTaskBo.getTaskId(), ButtonPermissionEnum.COPY);
        // 办理人必须来自服务端会话，让代审历史记录真实操作者，不能冒用原审批人。
        completeTaskBo.setHandler(org.dromara.common.satoken.utils.LoginHelper.getUserIdStr());
        return toAjax(flwTaskService.completeTask(completeTaskBo));
    }

    /**
     * 查询当前用户的待办任务。
     *
     * @param flowTaskBo 参数
     * @param pageQuery  分页
     * @return 待办任务分页数据
     */
    @SaCheckPermission("approval:waiting:list")
    @GetMapping("/pageByTaskWait")
    public R<PageResult<FlowTaskVo>> pageByTaskWait(FlowTaskBo flowTaskBo, PageQuery pageQuery) {
        return R.ok(org.dromara.common.satoken.utils.LoginHelper.isSuperAdmin()
            ? flwTaskService.pageByAllTaskWait(flowTaskBo, pageQuery) : flwTaskService.pageByTaskWait(flowTaskBo, pageQuery));
    }

    /**
     * 查询当前用户的已办任务。
     *
     * @param flowTaskBo 参数
     * @param pageQuery  分页
     * @return 已办任务分页数据
     */
    @SaCheckPermission("approval:finished:list")
    @GetMapping("/pageByTaskFinish")
    public R<PageResult<FlowHisTaskVo>> pageByTaskFinish(FlowTaskBo flowTaskBo, PageQuery pageQuery) {
        return R.ok(org.dromara.common.satoken.utils.LoginHelper.isSuperAdmin()
            ? flwTaskService.pageByAllTaskFinish(flowTaskBo, pageQuery) : flwTaskService.pageByTaskFinish(flowTaskBo, pageQuery));
    }

    /**
     * 查询全部待办任务。
     *
     * @param flowTaskBo 参数
     * @param pageQuery  分页
     * @return 待办任务分页数据
     */
    @SaCheckPermission("workflow:task:list")
    @GetMapping("/pageByAllTaskWait")
    public R<PageResult<FlowTaskVo>> pageByAllTaskWait(FlowTaskBo flowTaskBo, PageQuery pageQuery) {
        return R.ok(flwTaskService.pageByAllTaskWait(flowTaskBo, pageQuery));
    }

    /**
     * 查询全部已办任务。
     *
     * @param flowTaskBo 参数
     * @param pageQuery  分页
     * @return 已办任务分页数据
     */
    @SaCheckPermission("workflow:task:list")
    @GetMapping("/pageByAllTaskFinish")
    public R<PageResult<FlowHisTaskVo>> pageByAllTaskFinish(FlowTaskBo flowTaskBo, PageQuery pageQuery) {
        return R.ok(flwTaskService.pageByAllTaskFinish(flowTaskBo, pageQuery));
    }

    /**
     * 查询当前用户收到的抄送任务。
     *
     * @param flowTaskBo 参数
     * @param pageQuery  分页
     * @return 抄送任务分页数据
     */
    @SaCheckPermission("approval:copy:list")
    @GetMapping("/pageByTaskCopy")
    public R<PageResult<FlowTaskVo>> pageByTaskCopy(FlowTaskBo flowTaskBo, PageQuery pageQuery) {
        return R.ok(flwTaskService.pageByTaskCopy(flowTaskBo, pageQuery));
    }

    /**
     * 根据任务 id 查询任务详情。
     *
     * @param taskId 任务id
     * @return 任务详情
     */
    @GetMapping("/getTask/{taskId}")
    public R<FlowTaskVo> getTask(@PathVariable Long taskId) {
        return R.ok(flwTaskService.selectById(taskId));
    }

    /**
     * 获取流程下一节点信息。
     *
     * @param bo 参数
     * @return 下一节点列表
     */
    @PostMapping("/getNextNodeList")
    public R<List<FlowNode>> getNextNodeList(@RequestBody FlowNextNodeBo bo) {
        return R.ok(flwTaskService.getNextNodeList(bo));
    }

    /**
     * 终止流程任务。
     *
     * @param bo 参数
     * @return 处理结果
     */
    @Log(title = "任务管理", businessType = BusinessType.INSERT)
    @RepeatSubmit()
    @PostMapping("/terminationTask")
    public R<Boolean> terminationTask(@RequestBody FlowTerminationBo bo) {
        requireBusinessTaskPermission(bo.taskId(), false);
        requireNodeAction(bo.taskId(), ButtonPermissionEnum.TERMINATION);
        return R.ok(flwTaskService.terminationTask(bo));
    }

    /**
     * 执行任务操作，例如委派、转办、加签或减签。
     *
     * @param bo            参数
     * @param taskOperation 操作类型，委派 delegateTask、转办 transferTask、加签 addSignature、减签 reductionSignature
     * @return 操作结果
     */
    @Log(title = "任务管理", businessType = BusinessType.UPDATE)
    @RepeatSubmit
    @PostMapping("/taskOperation/{taskOperation}")
    public R<Void> taskOperation(@Validated @RequestBody TaskOperationBo bo, @PathVariable String taskOperation) {
        requireBusinessTaskPermission(bo.getTaskId(), false);
        ButtonPermissionEnum action = switch (taskOperation) {
            case "delegateTask" -> ButtonPermissionEnum.TRUST;
            case "transferTask" -> ButtonPermissionEnum.TRANSFER;
            case "addSignature" -> ButtonPermissionEnum.ADD_SIGN;
            case "reductionSignature" -> ButtonPermissionEnum.SUB_SIGN;
            default -> throw new org.dromara.common.core.exception.ServiceException("不支持的审批操作");
        };
        requireNodeAction(bo.getTaskId(), action);
        return toAjax(flwTaskService.taskOperation(bo, taskOperation));
    }

    /**
     * 批量修改任务办理人。
     *
     * @param taskIdList 任务id
     * @param userId     办理人id
     * @return 操作结果
     */
    @Log(title = "任务管理", businessType = BusinessType.UPDATE)
    @RepeatSubmit()
    @SaCheckPermission("workflow:task:edit")
    @PutMapping("/updateAssignee/{userId}")
    public R<Void> updateAssignee(@RequestBody List<Long> taskIdList, @PathVariable String userId) {
        return toAjax(flwTaskService.updateAssignee(taskIdList, userId));
    }

    /**
     * 驳回审批到前置节点。
     *
     * @param bo 参数
     * @return 操作结果
     */
    @Log(title = "任务管理", businessType = BusinessType.INSERT)
    @RepeatSubmit()
    @PostMapping("/backProcess")
    public R<Void> backProcess(@Validated({AddGroup.class}) @RequestBody BackProcessBo bo) {
        requireBusinessTaskPermission(bo.getTaskId(), true);
        if (hasInternalVariable(bo.getVariables())) return R.fail("请求包含不允许的审批控制参数");
        requireNodeAction(bo.getTaskId(), ButtonPermissionEnum.BACK);
        return toAjax(flwTaskService.backProcess(bo));
    }

    /**
     * 获取当前任务可驳回的前置节点。
     *
     * @param taskId      任务id
     * @param nowNodeCode 当前节点
     * @return 可驳回节点列表
     */
    @SaCheckPermission("approval:waiting:list")
    @GetMapping("/getBackTaskNode/{taskId}/{nowNodeCode}")
    public R<List<Node>> getBackTaskNode(@PathVariable Long taskId, @PathVariable String nowNodeCode) {
        return R.ok(flwTaskService.getBackTaskNode(taskId, nowNodeCode));
    }

    /**
     * 获取当前任务的所有办理人。
     *
     * @param taskId 任务id
     * @return 办理人列表
     */
    @GetMapping("/currentTaskAllUser/{taskId}")
    public R<List<UserDTO>> currentTaskAllUser(@PathVariable Long taskId) {
        return R.ok(flwTaskService.currentTaskAllUser(List.of(taskId)));
    }

    /**
     * 催办任务。
     *
     * @param bo 参数
     * @return 结果
     */
    @PostMapping("/urgeTask")
    @Log(title = "任务管理", businessType = BusinessType.INSERT)
    @SaCheckPermission("workflow:task:edit")
    public R<Void> urgeTask(@RequestBody FlowUrgeTaskBo bo) {
        return toAjax(flwTaskService.urgeTask(bo));
    }
}
