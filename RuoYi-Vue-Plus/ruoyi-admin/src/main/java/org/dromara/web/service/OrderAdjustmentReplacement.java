/*
 * 文件版本：1.1.0
 * 文件用途：验证并保存订单调整任务的替代业务单据。
 * 功能目的：旧草稿已取消时，允许有权人员明确指定同来源及同范围的新单。
 * 设计思路：保留最初目标及历次绑定；绑定与关联审批均按实际业务状态核对。
 * 实现方法：锁原单并核对任务、业务状态、两张单据权限，写入当前关联后尝试核销已生效新单。
 * 关键约束：不按同订单猜测替代单，禁止替换在用单或正常生效、已有执行记录的旧单。
 * 依赖与引用：sql/公共订单调整替代单_20261221.sql；OrderAdjustmentTaskLifecycle.java。
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 当前责任人：JY
 * 最近修改人员：JY
 * 最近修改时间：2026-12-21
 * 修改标记：公共订单调整，增加审核岗显式绑定替代单。
 * AI辅助工具：Codex
 * 最近测试时间：待验证
 * 测试人员：JY
 * 测试状态：待复测。
 * 测试范围与记录位置：OrderAdjustmentReplacementTest。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，同一自主来源及规格的投产替代单。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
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
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.dromara.web.service.OrderAdjustmentSource.Type;
import static org.dromara.web.service.OrderAdjustmentSource.Type.SELF_ORDER;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentReplacement {
    private static final String TASK = """
        SELECT t.id,t.target_type,t.target_id,t.status,a.order_id,a.source_type,a.source_revision,t.outcome,
            COALESCE((SELECT impact->'targetChanges' FROM jsonb_array_elements(a.impacts) impact
                WHERE impact->>'targetType'=t.target_type AND impact->>'targetId'=t.target_id::text LIMIT 1),'[]'::jsonb)::text AS targets
        FROM biz_order_adjustment_task t JOIN biz_order_adjustment a ON a.id=t.adjustment_id
        WHERE t.id=? AND a.status='EFFECTIVE'
        """;
    private static final String ACTIVE_LINK = """
        SELECT previous_target_id,replacement_id,replacement_no FROM biz_order_adjustment_task_replacement
        WHERE task_id=? AND superseded_at IS NULL
        """;

    private final JdbcTemplate jdbc;
    private final OrderAdjustmentSource sources;
    private final OrderAdjustmentAssignee assignees;
    private final CategoryAccessService categories;
    private final OrderAdjustmentTaskLifecycle lifecycle;

    public record Request(String replacementNo, String expectedCurrentTargetId) {}

    public record Result(String taskId, String targetType, String originalTargetId, String currentTargetId,
                         String replacementNo, String taskStatus, String taskOutcome) {}

    private enum Target {
        MATERIAL_DEMAND_PLAN("order:material-demand-plan:list"),
        PRODUCTION_PLAN("production:plan:list");

        private final String readPermission;

        Target(String readPermission) {
            this.readPermission = readPermission;
        }
    }

    private record ScopeLine(String po, String deliveryIndex, String lineKey) {}

    /** 新单编号必须由经办者明确指定。相同请求可以重放，旧绑定或其他目标的冲突会失败。 */
    @Transactional(rollbackFor = Exception.class)
    public Result bind(long taskId, Request input) {
        if (input == null || input.replacementNo() == null || input.replacementNo().isBlank()
            || input.replacementNo().strip().length() > 80) throw new ServiceException("请填写有效的替代单号");
        long expected = parseId(input.expectedCurrentTargetId());
        long actor = LoginHelper.getUserId();
        var access = assignees.taskAccess(actor);
        if (!access.canHandle() || !access.canApprove()) throw new ServiceException("缺少订单调整单查看、任务办理或审核权限");
        var task = task(taskId, false);
        long orderId = id(task, "order_id");
        var sourceType = Type.parse(task.get("source_type").toString());
        if (!assignees.canAssignForOrder(sourceType, orderId, actor))
            throw new ServiceException("调整任务不存在或超出可见范围");
        var type = target(task.get("target_type"));
        if (sourceType == SELF_ORDER && type == Target.MATERIAL_DEMAND_PLAN)
            throw new ServiceException("自主订单投产暂不支持正式需求替代单");
        if (!access.canReadTarget(type.readPermission) || !StpUtil.hasPermission(type.readPermission))
            throw new ServiceException("缺少目标业务单据查看权限");

        // 先锁原单，和下游建单、审核与连续调整使用同一串行顺序。
        var source = sources.read(sourceType, orderId, true, access);
        if (!"approved".equals(source.status()) || source.reversing()) throw new ServiceException("原订单当前无法绑定替代单");
        var currentLink = jdbc.queryForList(ACTIVE_LINK, taskId);
        long originalTarget = id(task, "target_id");
        long currentTarget = currentLink.isEmpty() ? originalTarget : id(currentLink.getFirst(), "replacement_id");
        var replacement = document(type, sourceType, orderId, input.replacementNo().strip(), null);
        long replacementId = id(replacement, "id");
        // 先锁并复核目标单据，再锁任务。拒绝、取消与人工办理均不能覆盖已经落库的关联。
        var previous = document(type, sourceType, orderId, null, currentTarget);
        if (type == Target.MATERIAL_DEMAND_PLAN) {
            requireMaterialVisibility(currentTarget);
            if (replacementId != currentTarget) requireMaterialVisibility(replacementId);
        }
        task = task(taskId, true);
        if (!currentLink.isEmpty() && replacementId == currentTarget
            && (expected == currentTarget || expected == id(currentLink.getFirst(), "previous_target_id"))) {
            return result(task, replacement);
        }
        if (expected != currentTarget || !"OPEN".equals(task.get("status"))) throw new ServiceException("任务当前目标或状态已变化，请刷新后重试");
        if (replacementId == currentTarget || !"cancelled".equals(previous.get("status"))
            || Boolean.TRUE.equals(previous.get("has_execution"))) throw new ServiceException("只允许替换已取消且无生效记录的旧草稿");
        if ("cancelled".equals(replacement.get("status")) || id(replacement, "order_revision") != source.revision()
            || id(replacement, "order_revision") <= id(task, "source_revision")) {
            throw new ServiceException("替代单须为基于当前订单版本编制的有效单据");
        }
        requireMatchingScope(type, source, previous, replacement, task.get("targets").toString());

        // 旧关联只结束效力，绑定人、单据及时间继续可追溯。
        jdbc.update("UPDATE biz_order_adjustment_task_replacement SET superseded_at=now() WHERE task_id=? AND superseded_at IS NULL", taskId);
        jdbc.update("""
            INSERT INTO biz_order_adjustment_task_replacement(task_id,previous_target_id,replacement_id,replacement_no,linked_by,production_scope)
            VALUES (?,?,?,?,?,?::jsonb)
            """, taskId, currentTarget, replacementId, replacement.get("plan_no"), actor, replacement.get("scope"));
        jdbc.update("""
            UPDATE biz_order_adjustment_task SET resolution='已关联替代单 ' || ? || '，等待业务生效核对' WHERE id=?
            """, replacement.get("plan_no"), taskId);
        if (type == Target.PRODUCTION_PLAN) {
            OrderAdjustmentTaskLifecycle.productionPlanApproved(jdbc, replacementId);
        } else if ("approved".equals(replacement.get("status"))) {
            lifecycle.materialDemandReviewed(replacementId, "approved");
        }
        BusinessAudit.record("关联订单调整替代单",taskId,"替代单号",Map.of("原目标ID",Long.toString(currentTarget)),
            Map.of("替代单号",replacement.get("plan_no"),"当前目标ID",Long.toString(replacementId)));
        return result(task(taskId, false), replacement);
    }

    private Map<String,Object> task(long id, boolean lock) {
        var rows = jdbc.queryForList(TASK + (lock ? " FOR UPDATE OF t" : ""), id);
        if (rows.isEmpty()) throw new ServiceException("调整任务不存在或超出可见范围");
        return rows.getFirst();
    }

    private Target target(Object value) {
        return switch (value.toString()) {
            case "MATERIAL_DEMAND_PLAN" -> Target.MATERIAL_DEMAND_PLAN;
            case "PRODUCTION_PLAN" -> Target.PRODUCTION_PLAN;
            default -> throw new ServiceException("该任务暂无可核对的替代单据类型");
        };
    }

    private Map<String,Object> document(Target type, Type sourceType, long orderId, String number, Long targetId) {
        String sql = switch (type) {
            case PRODUCTION_PLAN -> """
                SELECT p.id,p.plan_no,p.status,p.order_revision,
                    zy_adjustment_production_scope(p.document,
                        CASE WHEN p.self_order_id IS NOT NULL THEN 'self' ELSE p.po_number END,p.delivery_index)::text AS scope,
                    (p.confirmed_at IS NOT NULL OR p.document->>'outputConfirmedAt' IS NOT NULL
                        OR EXISTS (SELECT 1 FROM biz_production_work w WHERE w.plan_id=p.id)
                        OR EXISTS (SELECT 1 FROM biz_material_demand_plan d WHERE d.output_plan_id=p.id)) AS has_execution
                FROM biz_production_plan p
                """;
            case MATERIAL_DEMAND_PLAN -> """
                SELECT p.id,p.plan_no,p.status,p.order_revision,p.document::text AS document,p.output_plan_id,p.legacy_work_id,
                    (p.approved_at IS NOT NULL OR p.approved_by IS NOT NULL
                        OR EXISTS (SELECT 1 FROM biz_document_reversal_request r WHERE r.business_type='material_demand_plan_unapprove'
                            AND r.business_id=p.id AND r.state='approved')
                        OR EXISTS (SELECT 1 FROM sys_approval_business_instance i WHERE i.business_type='material_demand_plan'
                            AND i.business_id=p.id AND i.state='approved')) AS has_execution
                FROM biz_material_demand_plan p
                """;
        };
        // 自主投产用固定的 self 范围规范化键，不写入虚构 PO；正式需求只查询客户来源。
        String orderColumn = type == Target.PRODUCTION_PLAN ? sourceType.productionOrderColumn : "order_id";
        var documents = jdbc.queryForList(sql + " WHERE p." + orderColumn + "=? AND p.deleted_at IS NULL AND "
            + (targetId == null ? "p.plan_no=?" : "p.id=?") + " FOR UPDATE OF p", orderId, targetId == null ? number : targetId);
        if (documents.isEmpty()) throw new ServiceException("业务单据不存在、不可见或不属于同一来源订单");
        return documents.getFirst();
    }

    private void requireMaterialVisibility(long planId) {
        var items = jdbc.queryForList("SELECT category_id AS \"categoryId\" FROM biz_material_demand_plan_item WHERE plan_id=?", planId);
        MaterialDemandPlanService.assertItemCategories(Map.of("items", items), categories);
    }

    private void requireMatchingScope(Target type, OrderAdjustmentSource.Source source, Map<String,Object> previous,
                                      Map<String,Object> replacement, String targets) {
        if (type == Target.MATERIAL_DEMAND_PLAN) {
            // 两张需求都必须覆盖同一整单口径。投产和历史分项需求需要独立的执行级关联证据。
            if (previous.get("output_plan_id") != null || previous.get("legacy_work_id") != null
                || replacement.get("output_plan_id") != null || replacement.get("legacy_work_id") != null
                || !(source.document().get("pos") instanceof List<?> sourcePos) || sourcePos.isEmpty()
                || !sourcePos.equals(JsonUtils.parseMap(replacement.get("document").toString()).get("pos"))) {
                throw new ServiceException("替代需求单须匹配同一订单口径及当前 PO 快照");
            }
        } else {
            var existing = productionScopes(previous);
            var removed = JsonUtils.parseArray(targets, OrderAdjustmentSource.ChangeView.class).stream()
                .filter(change -> Integer.valueOf(0).equals(change.afterQuantity())).toList();
            // 只有生效后明确减到零的同来源、同批次规格可以移出。子款计划仍按原子款范围核对。
            var expected = existing.stream().filter(line -> removed.stream().noneMatch(change -> {
                String scope = source.type() == SELF_ORDER ? change.scopeKey() : change.poNumber();
                return line.po.equalsIgnoreCase(scope) && Objects.equals(line.deliveryIndex, Objects.toString(change.deliveryIndex(), null))
                    && line.lineKey.equals(change.lineKey());
            }))
                .collect(Collectors.toSet());
            if (existing.isEmpty() || expected.isEmpty() || !expected.equals(productionScopes(replacement))) {
                throw new ServiceException(source.type() == SELF_ORDER ? "替代投产单须覆盖与旧单相同的承接规格"
                    : "替代投产单须覆盖与旧单相同的 PO、交付批次及承接规格");
            }
        }
    }

    private Set<ScopeLine> productionScopes(Map<String,Object> row) {
        return JsonUtils.parseArrayMap(row.get("scope").toString()).stream()
            .map(line -> new ScopeLine(line.get("po").toString(),Objects.toString(line.get("batch"),null),line.get("line").toString()))
            .collect(Collectors.toSet());
    }

    private Result result(Map<String,Object> task, Map<String,Object> replacement) {
        return new Result(task.get("id").toString(),task.get("target_type").toString(),task.get("target_id").toString(),
            replacement.get("id").toString(),replacement.get("plan_no").toString(),task.get("status").toString(),
            Objects.toString(task.get("outcome"),null));
    }

    private long id(Map<String,Object> row, String column) {
        return ((Number)row.get(column)).longValue();
    }

    private long parseId(String value) {
        try {
            long id = Long.parseLong(value);
            if (id > 0) return id;
        } catch (NumberFormatException ignored) {
            // Java long IDs travel as strings to preserve full precision across clients.
        }
        throw new ServiceException("缺少有效的当前目标标识，请刷新后重试");
    }
}
