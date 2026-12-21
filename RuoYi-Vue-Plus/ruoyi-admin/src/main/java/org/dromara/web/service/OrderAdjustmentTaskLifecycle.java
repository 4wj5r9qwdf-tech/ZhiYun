/*
 * 文件版本：1.1.0
 * 文件用途：在关联物料需求真实审核或受阻后核对订单调整待办。
 * 功能目的：保留已生效订单和下游事实，依据正式需求状态记录处理结果。
 * 设计思路：对同一来源订单和下游编号校验正式生效的订单口径需求，无法证明已处理时保留待办。
 * 实现方法：审核及退回事务调用，审核匹配当前源版本和 PO 快照，受阻时登记说明并通知有效责任人。
 * 关键约束：来源订单和下游单据写入已锁定。禁止依审核通知、保存草稿或旧版本自动核销。
 * 依赖与引用：MaterialDemandPlanService.java；sql/公共订单调整任务结案_20261221.sql。
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 当前责任人：JY
 * 最近修改人员：JY
 * 最近修改时间：2026-12-21
 * 修改标记：公共订单调整，接入订单口径物料需求真实业务流转。
 * AI辅助工具：Codex
 * 最近测试时间：待验证
 * 测试人员：JY
 * 测试状态：待复测。
 * 测试范围与记录位置：OrderAdjustmentContractTest。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，审核后按来源版本与规格核销可证实的自主投产待办。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
package org.dromara.web.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.enums.PushSourceEnum;
import org.dromara.common.core.enums.PushTypeEnum;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.api.domain.PushPayloadDTO;
import org.dromara.system.service.ISysMessageService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentTaskLifecycle {
    private final JdbcTemplate jdbc;
    private final OrderAdjustmentAssignee assignees;
    private final ISysMessageService messages;

    /** 核销能完整证明承接或交期目标的正式投产。分批、部分承接及执行冲突留给负责人。 */
    public static void productionPlanApproved(JdbcTemplate jdbc, long planId) {
        jdbc.update("""
            UPDATE biz_order_adjustment_task t SET status='DONE',outcome='AUTO_VERIFIED',
                resolution='投产计划 ' || p.plan_no || ' 已审核并核对承接数量及交期（投产版本 ' || p.revision || '）',
                resolved_by=?,resolved_at=now()
            FROM biz_production_plan p
            LEFT JOIN biz_customer_order customer ON customer.id=p.order_id
            LEFT JOIN biz_self_order self_order ON self_order.id=p.self_order_id
            CROSS JOIN LATERAL (SELECT CASE WHEN jsonb_typeof(p.document->'groups')='array'
                THEN p.document->'groups' ELSE jsonb_build_array(p.document) END AS scopes) plan_scope,
            biz_order_adjustment a
            CROSS JOIN LATERAL jsonb_array_elements(a.impacts) impact
            WHERE p.id=? AND t.target_type='PRODUCTION_PLAN' AND t.status='OPEN'
                AND COALESCE((SELECT r.replacement_id FROM biz_order_adjustment_task_replacement r
                    WHERE r.task_id=t.id AND r.superseded_at IS NULL),t.target_id)=p.id
                AND NOT EXISTS (SELECT 1 FROM biz_order_adjustment_task_replacement r WHERE r.task_id=t.id AND r.superseded_at IS NULL
                    AND r.production_scope IS DISTINCT FROM zy_adjustment_production_scope(p.document,
                        CASE WHEN p.self_order_id IS NOT NULL THEN 'self' ELSE p.po_number END,p.delivery_index))
                AND a.id=t.adjustment_id AND a.status='EFFECTIVE' AND p.order_revision>a.source_revision
                AND ((a.source_type='CUSTOMER_ORDER' AND a.order_id=customer.id
                        AND customer.status='approved' AND p.order_revision=customer.revision)
                    OR (a.source_type='SELF_ORDER' AND a.order_id=self_order.id
                        AND self_order.status='approved' AND p.order_revision=self_order.revision))
                AND p.deleted_at IS NULL AND (p.status='confirmed' OR p.status='draft' AND p.document->>'outputConfirmedAt' IS NOT NULL)
                AND impact->>'targetType'=t.target_type AND impact->>'targetId'=t.target_id::text
                AND CASE WHEN jsonb_typeof(impact->'targetChanges')='array'
                    THEN jsonb_array_length(impact->'targetChanges')>0 ELSE false END
                AND NOT EXISTS (
                    SELECT 1 FROM jsonb_array_elements(CASE WHEN jsonb_typeof(impact->'targetChanges')='array'
                        THEN impact->'targetChanges' ELSE '[]'::jsonb END) change
                    -- 自主拆套承接的是子款件数。证据不足时即使原规格键已不存在也不能按减至零核销。
                    WHERE (a.source_type='SELF_ORDER' AND change->>'afterQuantity' IS NOT NULL AND NOT EXISTS (
                        SELECT 1 FROM jsonb_array_elements(plan_scope.scopes) scope
                        WHERE scope->>'scopeKey'='self' AND scope->>'productionMode' IN ('single','combined')
                    ))
                    -- 目标减至零时，查到该承接行即未生效；其余目标必须查到匹配范围和承接值。
                    OR COALESCE(change->'afterQuantity'='0'::jsonb,false) = EXISTS (
                        SELECT 1 FROM jsonb_array_elements(plan_scope.scopes) scope
                        WHERE ((a.source_type='CUSTOMER_ORDER' AND lower(scope->>'poNumber')=lower(change->>'poNumber')
                                AND (scope->>'deliveryIndex') IS NOT DISTINCT FROM (change->>'deliveryIndex'))
                            OR (a.source_type='SELF_ORDER' AND scope->>'scopeKey'='self' AND change->>'scopeKey'='self'))
                            AND (change->>'afterDate' IS NULL OR scope->>'dueDate'=change->>'afterDate')
                            AND (change->>'afterQuantity' IS NULL OR EXISTS (
                                SELECT 1 FROM jsonb_array_elements(CASE WHEN jsonb_typeof(scope->'lines')='array'
                                    THEN scope->'lines' ELSE '[]'::jsonb END) line
                                WHERE line->>'lineKey'=change->>'lineKey'
                                    AND (change->'afterQuantity'='0'::jsonb OR line->'committed'=change->'afterQuantity')
                            ))
                    )
                )
            """, LoginHelper.getUserId(), planId);
    }

    /** 由已完成权限检查的真实业务流转调用，和业务状态同事务核对。 */
    void materialDemandReviewed(long planId, String target) {
        if ("approved".equals(target)) {
            // 只有当前已审核且具有明细的订单口径计划能证明数量和交期目标用于正式算料。
            // 投产口径只覆盖它所承接的范围，订单版本相同不能证明投产数量或供料处置一致。
            jdbc.update("""
                UPDATE biz_order_adjustment_task t SET status='DONE',outcome='AUTO_VERIFIED',
                    resolution='物料需求计划 ' || p.plan_no || ' 已审核并核对当前订单快照（需求版本 ' || p.revision || '）',
                    resolved_by=?,resolved_at=now()
                FROM biz_material_demand_plan p JOIN biz_customer_order o ON o.id=p.order_id, biz_order_adjustment a
                WHERE p.id=? AND t.target_type='MATERIAL_DEMAND_PLAN' AND t.status='OPEN'
                    AND COALESCE((SELECT r.replacement_id FROM biz_order_adjustment_task_replacement r
                        WHERE r.task_id=t.id AND r.superseded_at IS NULL),t.target_id)=p.id
                    AND a.id=t.adjustment_id AND a.status='EFFECTIVE' AND a.source_type='CUSTOMER_ORDER' AND a.order_id=o.id
                    AND o.status='approved' AND p.order_revision=o.revision AND p.order_revision>a.source_revision
                    AND p.status='approved' AND p.approved_at IS NOT NULL AND p.calculation_status='ready'
                    AND p.output_plan_id IS NULL AND p.legacy_work_id IS NULL AND p.deleted_at IS NULL
                    AND jsonb_typeof(o.document->'pos')='array' AND p.document->'pos'=o.document->'pos'
                    AND EXISTS (SELECT 1 FROM biz_material_demand_plan_item i WHERE i.plan_id=p.id)
                """, LoginHelper.getUserId(), planId);
        }
        // 保留仍未满足当前目标的待办及阻塞说明。版本号用于避免同一审核结果重放重复提醒。
        String result = "approved".equals(target) ? "物料需求已审核，当前订单目标仍待核对"
            : "物料需求审批退回、撤销或取消，请核对后续需求和多余物料";
        var owners = jdbc.queryForList("""
            UPDATE biz_order_adjustment_task t SET resolution=? || '（需求版本 ' || p.revision || '）'
            FROM biz_material_demand_plan p, biz_order_adjustment a
            WHERE p.id=? AND t.target_type='MATERIAL_DEMAND_PLAN' AND t.status='OPEN'
                AND COALESCE((SELECT r.replacement_id FROM biz_order_adjustment_task_replacement r
                    WHERE r.task_id=t.id AND r.superseded_at IS NULL),t.target_id)=p.id
                AND a.id=t.adjustment_id AND a.status='EFFECTIVE' AND ((a.source_type='CUSTOMER_ORDER' AND a.order_id=p.order_id)
                    OR (a.source_type='SELF_ORDER' AND a.order_id=p.self_order_id))
                AND t.resolution IS DISTINCT FROM (? || '（需求版本 ' || p.revision || '）')
            RETURNING t.owner_id
            """, Long.class, result, planId, result).stream()
            .filter(Objects::nonNull).distinct().filter(assignees::canHandle).toList();
        if (!owners.isEmpty()) {
            // 通知只含入口，任务及原单分别由各自真实授权重新鉴权。
            messages.storeUsers(owners, PushPayloadDTO.of(PushTypeEnum.MESSAGE, PushSourceEnum.WORKFLOW,
                "有订单调整的物料需求仍待核对，请到我的任务中查看。", null, "/order/adjustments?tab=my-tasks"));
        }
    }
}
