/*
 * 文件版本：1.2.0
 * 文件用途：分析公共订单调整的下游范围并跟踪处置。
 * 功能目的：预览受影响单据，按实际状态重算空白物料草稿或创建处理任务。
 * 设计思路：复用原单、计划与分项来源关系，按 PO 和交付批次核对变化。
 * 实现方法：生效时在原单锁下重新读库，有限度地委托物料需求重算，其余编号及执行数据原样保留。
 * 关键约束：已有明细、独立算料、人工编辑、审批或执行痕迹均不自动覆盖。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/MaterialDemandPlanService.java；Docs/规划/专项功能/自产与订单协同/05-公共单据与业务联动.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-19
 * 当前责任人：JY
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整
 * 修改标记：第103题，按有效任务权限分配责任人，无匹配时留待分配并通知可见范围内的管理员。
 * 最近测试时间：2026-12-19
 * 测试人员：JY（Codex 辅助）
 * 测试状态：直接运行 JUnit 定向责任匹配与消息用例通过。
 * 测试范围与记录位置：OrderAdjustmentContractTest、OrderAdjustmentAssigneeTest。
 * 修改标记：ZY-ERP-20261221-调整单联动，核对交期、授权与逐单隔离。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：Codex
 * 修改标记：公共订单调整，连续变更按目标单据归并未结任务。
 * 测试状态：待复测，见 OrderAdjustmentContractTest。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，按自主订单与原规格识别投产影响并保护执行事实。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
package org.dromara.web.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.enums.PushSourceEnum;
import org.dromara.common.core.enums.PushTypeEnum;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.api.domain.PushPayloadDTO;
import org.dromara.system.service.ISysMessageService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static org.dromara.web.service.OrderAdjustmentSource.*;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentImpact {
    static final String RECALCULATE = "AUTO_RECALCULATE";
    static final String TASK = "REQUIRES_TASK";
    private final JdbcTemplate jdbc;
    private final OrderMaterialCalculation calculator;
    private final MaterialDemandPlanService demandPlans;
    private final ISysMessageService messages;
    private final OrderAdjustmentAssignee assignees;

    record Impact(String targetType, String targetId, String targetNo, String targetStatus, String disposition,
                  String message, String ownerId, List<String> scopeKeys, List<ChangeView> targetChanges) {
        Impact(String type, String id, String number, String status, String disposition,
               String message, String owner, List<String> scopes) {
            this(type, id, number, status, disposition, message, owner, scopes, List.of());
        }

        Impact task(String reason) {
            return new Impact(targetType, targetId, targetNo, targetStatus, TASK, reason, ownerId, scopeKeys, targetChanges);
        }

        Impact withOwner(Long owner) {
            return new Impact(targetType, targetId, targetNo, targetStatus, disposition, message,
                owner == null ? null : owner.toString(), scopeKeys, targetChanges);
        }

        Impact withChanges(List<ChangeView> changes) {
            var mergedScopes = new LinkedHashSet<>(scopeKeys);
            changes.stream().map(ChangeView::scopeKey).forEach(mergedScopes::add);
            return new Impact(targetType, targetId, targetNo, targetStatus, disposition, message,
                ownerId, List.copyOf(mergedScopes), changes);
        }
    }

    /** 原单反审核检查实际投产、独立分项及仍有效的历史生产任务。调用方持有客户订单锁。 */
    public static boolean hasCustomerProduction(JdbcTemplate jdbc, long orderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_production_plan WHERE order_id=? AND status<>'cancelled' AND deleted_at IS NULL)
                OR EXISTS(SELECT 1 FROM biz_production_task WHERE order_id=? AND status<>'cancelled')
                OR EXISTS(SELECT 1 FROM biz_production_work WHERE order_id=? AND order_based)
            """, Boolean.class, orderId, orderId, orderId));
    }

    /** 自主订单反审核的两条生效路径均需持有原单锁，再检查尚有效的投产。 */
    static void assertNoSelfProduction(JdbcTemplate jdbc, long orderId) {
        boolean hasProduction = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_production_plan
                WHERE self_order_id=? AND status<>'cancelled' AND deleted_at IS NULL)
            """, Boolean.class, orderId));
        if (hasProduction) throw new ServiceException("自主订单仍有关联的有效投产计划，请通过订单调整单办理");
    }

    /** 客户保留计划、分项、旧任务和需求影响，自主按投产所承接的规格及整单目标日期关联。 */
    List<Impact> inspect(Source order, List<ChangeView> changes, boolean lock) {
        var result = new ArrayList<Impact>();
        // 投产及分项写入先锁来源订单。锁住现有投产行，状态和分项关系随同一事务检查。
        var outputs = jdbc.queryForList("""
            SELECT id,plan_no AS number,created_by,po_number,delivery_index,document::text AS document,
                   CASE WHEN document->>'outputConfirmedAt' IS NOT NULL AND status='draft' THEN 'confirmed' ELSE status END AS status
            FROM biz_production_plan WHERE %s=? AND status<>'cancelled' AND deleted_at IS NULL ORDER BY id
            """.formatted(order.type().productionOrderColumn) + (lock ? " FOR UPDATE" : ""), order.id());
        boolean self=order.type()==Type.SELF_ORDER;
        var selfChanges=new LinkedHashMap<Long,List<ChangeView>>();
        var productionChanges = self ? changes : effectiveProductionChanges(order, changes);
        var outputScopes = new LinkedHashMap<Long,List<ScopeReference>>();
        for (var output : outputs) {
            if (self) {
                var lines = selfProductionLines(output);
                var affected = changes.stream().filter(change -> "self".equals(change.scopeKey())
                    && (change.afterDate() != null || lines.contains(change.lineKey()))).toList();
                add(result, output, "PRODUCTION_PLAN", List.of(), affected, TASK, "核对承接、加放和已执行数量后办理投产调整");
                selfChanges.put(id(output,"id"),affected);
                continue;
            }
            var scopes = references(output);
            outputScopes.put(id(output, "id"), scopes);
            add(result, output, "PRODUCTION_PLAN", scopes, productionChanges, TASK, "核对承接、加放和已执行数量后办理投产调整");
        }

        var work = jdbc.queryForList("""
            SELECT w.id,w.work_no AS number,w.created_by,w.kind,w.plan_id,w.document::text AS document,
                   CASE WHEN p.status='confirmed' OR p.document->>'outputConfirmedAt' IS NOT NULL THEN 'confirmed' ELSE 'saved' END AS status
            FROM biz_production_work w LEFT JOIN biz_production_plan p ON p.id=w.plan_id
            WHERE w.%s=? AND (w.order_based OR (p.deleted_at IS NULL AND p.status<>'cancelled')) ORDER BY w.id
            """.formatted(order.type().productionOrderColumn) + (lock ? " FOR UPDATE OF w" : ""), order.id());
        for (var row : work) {
            // 自主分项继承投产实际命中的规格，不将整单的其他款一并派给经办人。
            var affected=self ? selfChanges.getOrDefault(id(row,"plan_id"),List.of()) : productionChanges;
            var scopes = self ? List.<ScopeReference>of() : references(row);
            if (scopes.isEmpty()) {
                Object parent = row.get("plan_id");
                scopes = parent == null ? List.of() : outputScopes.getOrDefault(((Number)parent).longValue(), List.of());
            }
            add(result, row, "PRODUCTION_" + row.get("kind").toString().toUpperCase(Locale.ROOT), scopes, affected, TASK,
                "保留分项计划与执行记录，按原单核对并记录处置");
        }

        var productionTasks = jdbc.queryForList("""
            SELECT id,task_no AS number,created_by,po_number,status,plan_id,delivery_index,line_key,document::text AS document
            FROM biz_production_task WHERE %s=? AND status<>'cancelled' ORDER BY id
            """.formatted(order.type().productionOrderColumn) + (lock ? " FOR UPDATE" : ""), order.id());
        for (var row : productionTasks) {
            var scopes = row.get("plan_id")==null ? references(row) : self ? List.<ScopeReference>of() : List.of(new ScopeReference(
                Objects.toString(row.get("po_number"),""),(Integer)row.get("delivery_index"),Set.of(row.get("line_key").toString())));
            var sourceLine=Objects.toString(JsonUtils.parseMap(row.get("document").toString()).get("sourceLineKey"),"");
            var affected = self ? selfChanges.getOrDefault(id(row,"plan_id"),List.of()).stream()
                .filter(change -> change.afterDate()!=null || sourceLine.equals(change.lineKey())).toList() : productionChanges;
            add(result, row, "PRODUCTION_TASK", scopes, affected, TASK, "保留已下达生产任务及执行记录");
        }

        var demand = jdbc.queryForList("""
            SELECT d.id,d.plan_no AS number,d.created_by,d.status,d.output_plan_id,
                d.output_plan_id IS NULL AND d.legacy_work_id IS NULL AND d.status='draft' AND d.revision=1
                    AND d.document->>'calculationSource' IS DISTINCT FROM 'plan'
                    AND NOT EXISTS (SELECT 1 FROM biz_material_demand_plan_item i WHERE i.plan_id=d.id)
                    AND NOT EXISTS (SELECT 1 FROM biz_material_demand_plan_adjustment a WHERE a.plan_id=d.id) AS pristine
            FROM biz_material_demand_plan d WHERE d.%s=? AND d.status<>'cancelled' AND d.deleted_at IS NULL
            ORDER BY d.id
            """.formatted(order.type().productionOrderColumn) + (lock ? " FOR UPDATE OF d" : ""), order.id());
        for (var row : demand) {
            Object output = row.get("output_plan_id");
            var scopes = output == null ? List.<ScopeReference>of() : outputScopes.getOrDefault(((Number)output).longValue(), List.of());
            var affected = self ? selfChanges.getOrDefault(id(row,"output_plan_id"),List.of())
                : output == null ? changes : productionChanges;
            boolean safe = !self && Boolean.TRUE.equals(row.get("pristine"));
            add(result, row, "MATERIAL_DEMAND_PLAN", scopes, affected, safe ? RECALCULATE : TASK,
                safe ? "尝试按变更后订单重算空白草稿，算料未通过时交由计划负责人处理"
                    : "保留原需求与人工调整，由计划负责人核对物料、采购和库存影响");
        }
        return result;
    }

    /** 仅为空白订单口径物料草稿试算完整结果；发现异常不覆盖原草稿。 */
    List<Map<String,Object>> recalculate(Calculated calculation, List<Impact> impacts) {
        if (impacts.stream().noneMatch(impact -> RECALCULATE.equals(impact.disposition))) return List.of();
        try {
            var demand = calculator.calculate(calculation.document(), true);
            if (demand.isEmpty() || demand.stream().anyMatch(row -> row.containsKey("issue")
                || row.get("gaps") instanceof Collection<?> gaps && !gaps.isEmpty())) return List.of();
            return demand;
        } catch (ServiceException invalidData) {
            // BOM 不可用、套装缺项或物料单位不完整时保留原计划并生成任务。
            return List.of();
        }
    }

    /** 写入前再次核对空白草稿条件，只有正式计划成功重算后才登记为自动处理。 */
    List<Impact> apply(long adjustmentId, Source order, List<Impact> impacts, boolean calculated, boolean demandBasisChanged) {
        var result = new ArrayList<Impact>();
        var recipients = new LinkedHashSet<Long>();
        boolean unassigned = false;
        for (var impact : impacts) {
            Impact applied = impact;
            long target = Long.parseLong(impact.targetId);
            // 同一原单在审核事务中已加锁。沿用实际办结记录，只锁同一目标上尚待处理的历史任务。
            var previous = lockOpenTasks(adjustmentId, order, impact, target);
            boolean refreshed = false;
            if (RECALCULATE.equals(impact.disposition)) {
                if (calculated && demandPlans.refreshAdjustmentDraft(order.id(), target)) {
                    refreshed = true;
                    applied = new Impact(impact.targetType, impact.targetId, impact.targetNo, impact.targetStatus,
                        RECALCULATE, "已按变更后的订单重算空白物料需求草稿", impact.ownerId, impact.scopeKeys, impact.targetChanges);
                } else {
                    applied = impact.task("自动算料未通过，原需求草稿保留，请核对 BOM 及供料安排");
                }
            }
            if (!previous.isEmpty()) {
                // 空白草稿重算可作为新方案，旧任务仍须等待关联业务生效或记录有权限的线下确认。
                applied = applied.withChanges(mergeTargets(previous, impact.targetChanges))
                    .task("已按最新订单目标归并待办，请核对已有执行量及剩余处置。" + applied.message);
            }
            if (TASK.equals(applied.disposition)) {
                // 已按本轮最新来源算料并写入的草稿等待审核，不再标成旧口径。
                if (!refreshed && demandBasisChanged && "MATERIAL_DEMAND_PLAN".equals(applied.targetType)) {
                    demandPlans.markAdjustmentDraftOutdated(order.id(), target);
                }
                // 给当前有办理权限的真实责任人分配，否则保留空责任人进入人工队列。
                Long targetCreator = applied.ownerId == null ? null : Long.valueOf(applied.ownerId);
                Long owner = previous.reversed().stream().map(row -> (Long) row.get("owner_id"))
                    .filter(Objects::nonNull).filter(assignees::canHandle).findFirst()
                    .orElseGet(() -> assignees.findOwner(order, targetCreator, impact.targetType, target));
                int inserted = jdbc.update("""
                    INSERT INTO biz_order_adjustment_task(adjustment_id,target_type,target_id,owner_id)
                    VALUES (?,?,?,?) ON CONFLICT (adjustment_id,target_type,target_id) DO NOTHING
                    """, adjustmentId, applied.targetType, target, owner);
                if (inserted == 1) {
                    // 新待办落库后才结束重复待办，旧任务继续显示自己的来源单和归并原因。
                    for (var task : previous) {
                        jdbc.update("""
                            UPDATE biz_order_adjustment_task SET status='DONE',outcome='MERGED',
                                resolution='未结事项已并入调整单 ' || a.adjustment_no,resolved_by=?,resolved_at=now()
                            FROM biz_order_adjustment a WHERE a.id=? AND biz_order_adjustment_task.id=?
                                AND biz_order_adjustment_task.status='OPEN'
                            """, LoginHelper.getUserId(), adjustmentId, task.get("id"));
                    }
                    if (owner == null) unassigned = true;
                    else recipients.add(owner);
                } else {
                    // 同一调整重放时沿用实际已落库的分配，避免盖掉人工指派或重复发消息。
                    owner = jdbc.queryForObject("""
                        SELECT owner_id FROM biz_order_adjustment_task WHERE adjustment_id=? AND target_type=? AND target_id=?
                        """, Long.class, adjustmentId, applied.targetType, target);
                }
                applied = applied.withOwner(owner);
            }
            result.add(applied);
        }
        notifyAssigned(recipients);
        if (unassigned) {
            var administrators = assignees.unassignedAdministrators(order);
            if (!administrators.isEmpty()) {
                // 消息只带可重新鉴权的入口，不携带订单、客户或受影响单据标识。
                messages.storeUsers(administrators, PushPayloadDTO.of(PushTypeEnum.MESSAGE, PushSourceEnum.WORKFLOW,
                    "有订单调整处理任务待分配，请在订单调整单中查阅。", null, "/order/adjustments?tab=unassigned"));
            }
        }
        return result;
    }

    private List<Map<String,Object>> lockOpenTasks(long adjustmentId, Source order, Impact impact, long target) {
        return jdbc.queryForList("""
            SELECT t.id,t.owner_id,COALESCE(previous.value->'targetChanges', (
                SELECT jsonb_agg(change ORDER BY position) FROM jsonb_array_elements(a.changes) WITH ORDINALITY c(change,position)
                WHERE previous.value IS NULL OR NOT jsonb_exists(previous.value,'scopeKeys')
                   OR jsonb_exists(previous.value->'scopeKeys',change->>'scopeKey')
            ),'[]'::jsonb)::text AS changes
            FROM biz_order_adjustment_task t JOIN biz_order_adjustment a ON a.id=t.adjustment_id
            LEFT JOIN biz_order_adjustment_task_replacement replacement ON replacement.task_id=t.id AND replacement.superseded_at IS NULL
            LEFT JOIN LATERAL (
                SELECT value FROM jsonb_array_elements(a.impacts) value
                WHERE value->>'targetType'=t.target_type AND value->>'targetId'=t.target_id::text LIMIT 1
            ) previous ON TRUE
            WHERE a.source_type=? AND a.order_id=? AND a.status='EFFECTIVE'
                AND a.id<>? AND t.status='OPEN' AND t.target_type=? AND COALESCE(replacement.replacement_id,t.target_id)=?
            ORDER BY a.source_revision,a.id,t.id FOR UPDATE OF t
            """, order.type().name(), order.id(), adjustmentId, impact.targetType, target);
    }

    private record TargetLine(String scopeKey, String lineKey) {}

    /** 同规格或同交期保留最早未结前值和最新后值；不同批次、规格和交期不相互冲销。 */
    private List<ChangeView> mergeTargets(List<Map<String,Object>> previous, List<ChangeView> latest) {
        var targets = new LinkedHashMap<TargetLine,ChangeView>();
        for (var task : previous) {
            for (var change : JsonUtils.parseArray(task.get("changes").toString(), ChangeView.class)) {
                mergeTarget(targets, change);
            }
        }
        latest.forEach(change -> mergeTarget(targets, change));
        return List.copyOf(targets.values());
    }

    private void mergeTarget(Map<TargetLine,ChangeView> targets, ChangeView change) {
        targets.merge(new TargetLine(change.scopeKey(), change.lineKey()), change, (first, last) ->
            new ChangeView(last.scopeKey(), last.lineKey(), last.scopeLabel(), last.lineLabel(),
                first.beforeQuantity(), last.afterQuantity(), first.beforeDate(), last.afterDate(),
                last.poNumber(), last.deliveryIndex()));
    }

    /** 供任务列表和办理在服务端复核当前账号的实际授权。 */
    public boolean canHandle(long userId) {
        return assignees.canHandle(userId);
    }

    /** 为待分配、指派及详情代办统一读取实时权限。 */
    OrderAdjustmentAssignee.TaskAccess taskAccess(long userId) {
        return assignees.taskAccess(userId);
    }

    /** 手工指派和任务办理都使用同一套账号状态及权限校验。 */
    public void validateOwner(long userId) {
        assignees.validateOwner(userId);
    }

    /** 同事务保存站内提醒，对刚失去授权的候选跳过提醒。 */
    public void notifyAssigned(Collection<Long> userIds) {
        var recipients = userIds.stream().distinct().filter(assignees::canHandle).toList();
        if (!recipients.isEmpty()) {
            messages.storeUsers(recipients, PushPayloadDTO.of(PushTypeEnum.MESSAGE, PushSourceEnum.WORKFLOW,
                "您有订单调整处理任务，请到订单调整单的我的任务中办理。", null, "/order/adjustments?tab=my-tasks"));
        }
    }

    private void add(List<Impact> result, Map<String,Object> row, String type, List<ScopeReference> scopes,
                     List<ChangeView> changes, String disposition, String message) {
        var affected = changes.stream().filter(change -> scopes.isEmpty() || scopes.stream().anyMatch(scope -> scope.matches(change))).toList();
        if (affected.isEmpty()) return;
        result.add(new Impact(type, row.get("id").toString(), row.get("number").toString(), row.get("status").toString(),
            disposition, message, Objects.toString(row.get("created_by"), null),
            affected.stream().map(ChangeView::scopeKey).distinct().toList(), affected));
    }

    /** 订单算料看 PO 默认交期，投产只看本批实际交期。旧批次未填日期时才继承 PO 默认值。 */
    private List<ChangeView> effectiveProductionChanges(Source order, List<ChangeView> changes) {
        var result = new ArrayList<ChangeView>();
        var pos = OrderAdjustmentSource.maps(order.document().get("pos"));
        for (var change : changes) {
            if (change.deliveryIndex() != null || change.afterDate() == null) {
                result.add(change);
                continue;
            }
            var deliveries = pos.stream().filter(po -> change.poNumber().equalsIgnoreCase(Objects.toString(po.get("number"), "")))
                .findFirst().map(po -> OrderAdjustmentSource.maps(po.get("deliveries"))).orElse(List.of());
            if (deliveries.isEmpty()) result.add(change);
            for (int index = 0; index < deliveries.size(); index++) {
                String key = change.scopeKey() + "/d" + index;
                if (deliveries.get(index).get("date") != null || changes.stream().anyMatch(other ->
                    key.equals(other.scopeKey()) && other.afterDate() != null)) continue;
                result.add(new ChangeView(key, null, "PO " + change.poNumber() + " · 交付批次 " + (index + 1),
                    null, null, null, change.beforeDate(), change.afterDate(), change.poNumber(), index));
            }
        }
        return result;
    }

    private record ScopeReference(String po, Integer batch, java.util.Set<String> keys) {
        boolean matches(ChangeView change) {
            // 同一交付批次可以分款投产，仅数量调整需要匹配订单行。旧单缺少行键时保留核对任务。
            if (change.afterQuantity()!=null && !keys.isEmpty() && !keys.contains(change.lineKey())) return false;
            return po.equalsIgnoreCase(change.poNumber()) && (batch == null || change.deliveryIndex() == null
                || batch.equals(change.deliveryIndex()));
        }
    }

    private Set<String> selfProductionLines(Map<String,Object> row) {
        var document = JsonUtils.parseMap(Objects.toString(row.get("document"), "{}"));
        var groups = OrderAdjustmentSource.maps(document.get("groups"));
        if (groups.isEmpty()) groups = List.of(document);
        return groups.stream().filter(group -> "self".equals(group.get("scopeKey")))
            .flatMap(group -> OrderAdjustmentSource.maps(group.get("lines")).stream())
            .map(line -> Objects.toString(line.get("sourceLineKey"), Objects.toString(line.get("lineKey"), "")))
            .filter(key -> !key.isEmpty())
            .collect(Collectors.toSet());
    }

    private List<ScopeReference> references(Map<String,Object> row) {
        var document = JsonUtils.parseMap(Objects.toString(row.get("document"), "{}"));
        var groups = OrderAdjustmentSource.maps(document.get("groups"));
        if (!groups.isEmpty()) {
            return groups.stream().map(group -> reference(group.get("poNumber"), group.get("deliveryIndex"), group))
                .filter(Objects::nonNull).toList();
        }
        var legacy = reference(row.get("po_number"), row.get("delivery_index"), document);
        return legacy == null ? List.of() : List.of(legacy);
    }

    private ScopeReference reference(Object po, Object batch, Map<String,Object> group) {
        if (po == null || po.toString().isBlank()) return null;
        var keys=OrderAdjustmentSource.maps(group.get("lines")).stream().map(line -> Objects.toString(line.get("lineKey"),""))
            .filter(key -> !key.isBlank()).collect(java.util.stream.Collectors.toSet());
        return new ScopeReference(po.toString(), batch == null ? null : Integer.valueOf(batch.toString()),keys);
    }

    private long id(Map<String,Object> row, String column) {
        return ((Number)row.get(column)).longValue();
    }
}
