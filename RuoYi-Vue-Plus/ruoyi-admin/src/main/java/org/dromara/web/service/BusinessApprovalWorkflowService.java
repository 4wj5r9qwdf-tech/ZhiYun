/*
 * 文件用途：集中处理织云 ERP 的业务单据审批流程服务业务规则，供控制器、事件或其他模块复用。
 * 文件版本：1.0.0
 * 功能目的：集中处理织云 ERP 的业务单据审批流程服务业务规则，供控制器、事件或其他模块复用。
 * 设计思路：在服务层统一放置状态校验、事务、数据锁定与流程协调，避免 REST/MCP 各自实现。
 * 实现方法：读取业务来源，校验状态/版本/权限，执行领域变更并记录必要审计。
 * 关键约束：单据、审批、事务和审计状态必须保持一致。
 * 依赖与引用：Docs/规划/系统与流程/生产流程规划.md；Docs/API/API文档.md；Docs/规范/开发规范.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：JY
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-20
 * 修改标记：ZY-ERP-20261120-注释整理；补齐文件说明和业务逻辑注释，不改变运行行为
 * 最近测试时间：本次整理未执行功能测试
 * 测试人员：本次整理未执行
 * 测试状态：待功能回归；历史测试记录待追溯
 * 测试范围与记录位置：本次为注释/元信息整理；见 Docs/功能任务/ZY-ERP-20261120-既有功能注释整理.md
 * 修改标记：2026-12-18，JY（Codex 辅助），接入自主订单审核与反审核，验证见自主订单任务记录。
 * 修改标记：ZY-ERP-20261219-公共订单调整，在审批实例启动前固定提交修订快照。
 */
package org.dromara.web.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.workflow.api.WorkflowService;
import org.dromara.workflow.api.domain.CompleteTaskDTO;
import org.dromara.workflow.api.domain.StartProcessDTO;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 通过共享审批绑定启动已发布流程并建立业务关联。 / Start a published workflow from the shared approval binding and link it to a business document. */
@Service
@RequiredArgsConstructor
public class BusinessApprovalWorkflowService {
    private static final Map<String,String> BUSINESS_TYPES = Map.of(
        "customer_order", "客户订单", "material_demand_plan", "物料需求计划",
        "customer_order_unapprove", "客户订单反审核", "material_demand_plan_unapprove", "物料需求计划反审核",
        "self_order", "自主订单", "self_order_unapprove", "自主订单反审核",
        "order_adjustment", "订单调整单");

    private final JdbcTemplate jdbc;
    private final ObjectProvider<WorkflowService> workflows;

    /** 读取当前绑定状态，供单据决定显示提审或直接审核。 */
    public boolean isBound(String businessType) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM sys_approval_binding WHERE business_type=?)", Boolean.class, businessType));
    }

    /** 将是否走审批的决定与绑定变更串行化，避免配置生效时仍走直接审核。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockBinding(String businessType) {
        lockBindingChange(businessType);
        return isBound(businessType);
    }

    private void lockBindingChange(String businessType) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))", Object.class, "approval-binding:" + businessType);
    }

    /** 绑定流程时启动 Warm-Flow 并完成申请人节点；未绑定时返回 false，由业务单据按审核权限处理。 / Start Warm-Flow and complete its initiator node when a binding exists; otherwise let the document use its direct-review permission. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long submit(String businessType, Long businessId, int revision, String documentNo) {
        return submit(businessType,businessId,revision,documentNo,false);
    }

    /** 反审核等强制走审批的操作不得因缺少流程绑定而退回直接权限处理。 / Require a configured workflow for operations that must never fall back to direct review. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long submitRequired(String businessType, Long businessId, int revision, String documentNo) {
        return submit(businessType,businessId,revision,documentNo,true);
    }

    /** 启动已发布流程并按调用方策略处理未绑定状态。 / Start the published workflow and apply the caller's configured-binding requirement. */
    private Long submit(String businessType, Long businessId, int revision, String documentNo, boolean required) {
        String typeName = BUSINESS_TYPES.get(businessType);
        if (typeName == null) throw new ServiceException("该业务单据尚未接入审批流程");

        // 绑定修改和单据提交使用同一事务锁，避免提交瞬间使用未确认的流程配置。
        // Serialize binding changes with submission so a document never starts against an indeterminate workflow.
        lockBindingChange(businessType);
        List<String> codes = jdbc.queryForList("""
            SELECT flow_code FROM sys_approval_binding
            WHERE business_type=? FOR SHARE
            """, String.class, businessType);
        if (codes.isEmpty()) {
            if(required) throw new ServiceException("尚未配置该反审核事项的审批流程，请先到审批对象配置中绑定已发布流程");
            return null;
        }
        if (codes.size() != 1) throw new ServiceException("审批对象流程绑定异常，请联系管理员");

        WorkflowService workflow = workflows.getIfAvailable();
        if (workflow == null) throw new ServiceException("审批服务未启用");
        String flowCode = codes.getFirst();
        Boolean active = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM flow_definition
                WHERE flow_code=? AND is_publish=1 AND activity_status=1 AND del_flag='0')
            """, Boolean.class, flowCode);
        if (!Boolean.TRUE.equals(active)) throw new ServiceException("绑定的审批流程未发布或已停用，请重新配置");

        String businessKey = UUID.randomUUID().toString();
        jdbc.update("""
            INSERT INTO sys_approval_business_instance
                (business_key,business_type,business_id,business_revision,flow_code,state,initiator_id)
            VALUES (?,?,?,?,?,'starting',?)
            """, businessKey, businessType, businessId, revision, flowCode, LoginHelper.getUserId());

        // 在创建引擎实例前固定提交版内容。引擎变量允许通过配置调整，审批历史独立读取已固定的快照。
        if ("order_adjustment".equals(businessType)) {
            int snapshots = jdbc.update("""
                INSERT INTO biz_order_adjustment_approval_snapshot(business_key,document)
                SELECT ?,jsonb_build_object(
                    'id',id::text,'adjustmentNo',adjustment_no,'batchNo',batch_no,'sourceType',source_type,
                    'orderId',order_id::text,'orderNo',order_no,'sourceRevision',source_revision,
                    'revision',revision,'reason',reason,'customerConfirmation',customer_confirmation,
                    'changes',changes,'impacts',impacts)
                FROM biz_order_adjustment WHERE id=? AND revision=?
                """, businessKey, businessId, revision);
            if (snapshots != 1) throw new ServiceException("订单调整单版本已变化，请刷新后重新提交");
        }

        var start = new StartProcessDTO();
        start.setBusinessId(businessKey);
        start.setFlowCode(flowCode);
        start.getBizExt().setBusinessTitle(typeName + " " + documentNo);
        start.getBizExt().setBusinessCode(documentNo);
        var started = workflow.startWorkFlow(start);

        Boolean applicantNode = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM flow_task t JOIN flow_node n
                ON n.definition_id=t.definition_id AND n.node_code=t.node_code
                WHERE t.id=? AND n.permission_flag='${initiator}' AND n.del_flag='0')
            """, Boolean.class, started.taskId());
        if (!Boolean.TRUE.equals(applicantNode)) throw new ServiceException("流程首个办理节点必须设置为申请人");

        jdbc.update("""
            UPDATE sys_approval_business_instance
            SET instance_id=?,state='pending',update_time=now() WHERE business_key=?
            """, started.processInstanceId(), businessKey);
        var complete = new CompleteTaskDTO();
        complete.setTaskId(started.taskId());
        complete.setMessageType(List.of("1"));
        complete.setMessage("提交" + typeName);
        if (!workflow.completeTask(complete)) throw new ServiceException(typeName + "提交审批失败");

        Boolean hasReviewer = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM flow_task t JOIN flow_user u ON u.associated=t.id
                JOIN sys_user employee ON employee.user_id::text=u.processed_by
                WHERE t.instance_id=? AND t.del_flag='0' AND u.del_flag='0' AND u.type IN ('1','2','3')
                  AND employee.status='0' AND employee.del_flag='0')
            """, Boolean.class, started.processInstanceId());
        if (!Boolean.TRUE.equals(hasReviewer)) throw new ServiceException("流程未产生有效的审批待办，请核对审批节点和办理人");
        return started.processInstanceId();
    }
}
