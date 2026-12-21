/*
 * 文件版本：1.1.0
 * 文件用途：处理自主订单提审、审核和反审核。
 * 功能目的：复用审批绑定和流程办理，保护订单草稿编辑边界。
 * 设计思路：锁定订单后检查状态、修订号和权限，按绑定决定启动流程或直接办理。
 * 实现方法：更新单据状态或登记反审核申请，复用共享流程回调并记录审计。
 * 关键约束：依据订单原有规格快照审核，审核只推进订单状态。
 * 依赖与引用：sql/自主订单审批_20261218.sql；Docs/功能任务/ZY-ERP-20261217-自主订单.md
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-18
 * 当前责任人：JY
 * 最近修改人员：Codex（整合）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261217-自主订单，整合自主订单规格与审批。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex（整合）
 * 测试状态：隔离 PostgreSQL 及 Maven 契约测试通过。
 * 测试范围与记录位置：SelfOrderApprovalContractTest 的直接办理、回调及幂等性，见 Maven Surefire 报告。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，申请反审核时核对有效投产。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
/*
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，自主订单反审核前检查在途调整，固化已审目标完工日。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：OrderAdjustmentContractTest。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class SelfOrderApprovalService {
    public static final String REVIEW_TYPE = "self_order";
    public static final String REVERSAL_TYPE = "self_order_unapprove";
    private final JdbcTemplate jdbc;
    private final BusinessApprovalWorkflowService workflows;

    /** 页面按当前配置显示提审、直接审核和反审核入口。 */
    public Map<String,Object> configuration() {
        return Map.of("approvalConfigured", workflows.isBound(REVIEW_TYPE),
            "reverseApprovalConfigured", workflows.isBound(REVERSAL_TYPE));
    }

    /** 调用方锁定有权访问的订单后，按客户订单的状态和绑定规则办理。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void transition(Long id, Integer revision, String action, String reason, Map<String,Object> before) {
        requireRevision(revision, before);
        String state = before.get("status").toString();
        String note = Objects.toString(reason, "").strip();
        if (note.length() > 500) throw new ServiceException("审核意见最多500字");

        // 已进流程的单据只能走对应待办，流程解绑只影响新提交。
        if (Boolean.TRUE.equals(before.get("workflowManaged")))
            throw new ServiceException("该订单由审批流程管理，请在审批模块处理");
        String target;
        String operation;
        switch (Objects.toString(action, "")) {
            case "submit" -> {
                StpUtil.checkPermission("order:self-order:submit");
                if (!"draft".equals(state)) throw new ServiceException("仅草稿可提交");
                if (!workflows.lockBinding(REVIEW_TYPE)) throw new ServiceException("当前未配置审批流程，请直接审核");
                requireSavedLines(before);
                target = "submitted";
                operation = "提交自主订单";
            }
            case "approve" -> {
                StpUtil.checkPermission("order:self-order:review");
                if ("draft".equals(state)) {
                    if (workflows.lockBinding(REVIEW_TYPE)) throw new ServiceException("当前已配置审批流程，请先提审");
                    requireSavedLines(before);
                } else if (!"submitted".equals(state)) {
                    throw new ServiceException("订单已不在待审核状态");
                }
                target = "approved";
                operation = "审核通过自主订单";
            }
            case "return" -> {
                StpUtil.checkPermission("order:self-order:review");
                if (!"submitted".equals(state)) throw new ServiceException("订单已不在待审核状态");
                if (note.isEmpty()) throw new ServiceException("请填写操作原因");
                target = "draft";
                operation = "退回自主订单";
            }
            case "unsubmit" -> {
                StpUtil.checkPermission("order:self-order:submit");
                if (!"submitted".equals(state)) throw new ServiceException("仅待审核订单可以反提交");
                target = "draft";
                operation = "反提交自主订单";
            }
            default -> throw new ServiceException("未知的订单操作");
        }
        updateStatus(jdbc, id, revision, state, target, note);
        String number = before.get("orderNo").toString();
        // 审批实例关联刚提交后的版本，流程启动失败时单据状态和修订号一并回滚。
        if ("submit".equals(action)) workflows.submitRequired(REVIEW_TYPE, id, revision + 1, number);
        BusinessAudit.record(operation, id, "订单号", Map.of("订单号", number, "状态", state, "修订号", revision),
            Map.of("订单号", number, "状态", target, "审核意见", note, "修订号", revision + 1));
    }

    /** 发起反审核时保留已审核状态，只有直接处理或流程通过才回到可编辑草稿。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requestReverseApproval(Long id, Integer revision, String reason, Map<String,Object> before) {
        StpUtil.checkPermission("order:self-order:unapprove");
        requireRevision(revision, before);
        if (!"approved".equals(before.get("status"))) throw new ServiceException("只有已审核订单可以申请反审核");
        // 与公共调整共用原单行锁，阻止在途调整和反审核互相覆盖。
        OrderAdjustmentService.assertNoPendingAdjustment(jdbc, OrderAdjustmentSource.Type.SELF_ORDER, id);
        OrderAdjustmentImpact.assertNoSelfProduction(jdbc, id);
        String note = Objects.toString(reason, "").strip();
        if (note.isEmpty() || note.length() > 500) throw new ServiceException("请填写反审核原因（最多500字）");
        // 持有订单行锁后重新读取申请，第二个并发请求也能看到先提交的待办。
        Boolean pending = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_document_reversal_request
                WHERE business_type=? AND business_id=? AND state='pending')
            """, Boolean.class, REVERSAL_TYPE, id);
        if (Boolean.TRUE.equals(pending)) throw new ServiceException("该订单已有反审核申请正在审批");

        String number = before.get("orderNo").toString();
        Map<String,Object> source = Map.of("订单号", number, "状态", "approved", "修订号", revision);
        if (!workflows.lockBinding(REVERSAL_TYPE)) {
            updateStatus(jdbc, id, revision, "approved", "draft", note);
            BusinessAudit.record("自主订单反审核", id, "订单号", source,
                Map.of("订单号", number, "状态", "draft", "修订号", revision + 1, "反审核原因", note));
            return;
        }
        Long instance = workflows.submitRequired(REVERSAL_TYPE, id, revision, number);
        jdbc.update("""
            INSERT INTO biz_document_reversal_request
                (business_type,business_id,business_revision,instance_id,requested_by,reason,source_snapshot)
            VALUES (?,?,?,?,?,?,?::jsonb)
            """, REVERSAL_TYPE, id, revision, instance, LoginHelper.getUserId(), note,
            JsonUtils.toJsonString(Map.of("orderNo", number, "status", "approved")));
        BusinessAudit.record("发起自主订单反审核审批", id, "订单号", source,
            Map.of("订单号", number, "反审核原因", note, "审批实例", instance));
    }

    /** 反审核结果和直接反审核沿用同一状态更新，保留原订单及审核意见。 */
    static void updateStatus(JdbcTemplate jdbc, Long id, int revision, String state, String target, String note) {
        // 两条反审核路径共用同一个持锁状态变更，都先保留原审核目标日期。
        if ("approved".equals(state) && "draft".equals(target)) OrderApprovedSchedule.captureSelf(jdbc, id, revision);
        int changed = jdbc.update("""
            UPDATE biz_self_order SET status=?,revision=revision+1,updated_at=now(),
                document=jsonb_set(document,'{reviewNote}',to_jsonb(?::text),true)
            WHERE id=? AND revision=? AND status=?
            """, target, note, id, revision, state);
        if (changed != 1) throw new ServiceException("订单版本或状态已变化，请重新加载");
    }

    private void requireRevision(Integer revision, Map<String,Object> before) {
        if (revision == null || !Objects.equals(revision, before.get("revision")))
            throw new ServiceException("订单版本已变化，请重新加载");
    }

    /** 草稿保存已校验明细完整性，审核读取已存规格，不追取变化后的档案。 */
    private void requireSavedLines(Map<String,Object> before) {
        if (!(before.get("document") instanceof Map<?,?> document)
            || !(document.get("lines") instanceof List<?> lines) || lines.isEmpty()) {
            throw new ServiceException("请保存规格明细后再审核");
        }
    }
}
