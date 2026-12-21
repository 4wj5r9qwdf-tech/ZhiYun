/*
 * 文件版本：1.1.0
 * 文件用途：登记、撤销和查询订单调整下游任务的有效交接。
 * 功能目的：依据已核实的交接登记选择有权的接手人，同事务处理登记入口对应的在办任务。
 * 设计思路：按原单来源与下游目标隔离交接，并复核原制单人身份及接手人的当前权限。
 * 实现方法：使用 PostgreSQL 有效登记唯一索引和任务行锁，复用现有调整任务授权与指派逻辑。
 * 关键约束：不从账号更名推断交接，不授予权限，不覆盖历史指派、结案或下游单据。
 * 依赖与引用：sql/订单调整任务人员交接_20261221.sql、OrderAdjustmentAssignee、OrderAdjustmentService。
 * 初始开发人员：JY；初始开发时间：2026-12-21。
 * 当前责任人：JY；最近修改人员：JY；最近修改时间：2026-12-21。
 * AI辅助工具：Codex。
 * 修改标记：ZY-ERP-20261221-公共订单调整人员交接。
 * 最近测试时间：待测；测试人员：JY；测试状态：待复测。
 * 测试范围与记录位置：OrderAdjustmentHandoverTest 及公共订单调整交付记录。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，按原订单外键核实自主投产实际制单人。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
package org.dromara.web.service;

import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

import org.dromara.web.service.OrderAdjustmentSource.Type;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentHandover implements OrderAdjustmentAssignee.ResponsibilityLookup {
    private final JdbcTemplate jdbc;
    private final OrderAdjustmentAssignee assignees;
    private final OrderAdjustmentService adjustments;

    public record Registration(Long successorId, Long previousOwnerId, String reason) {}

    public record View(boolean canRegister, String message, String id, String predecessorId, String predecessorName,
                       String successorId, String successorName, String reason) {}

    private record Target(Type sourceType, long orderId, String type, long id) {}
    private record Task(Target target, boolean open, Long ownerId) {}
    private record Person(long id, String name) {}

    /** 后续派发同时匹配来源、目标和仍在目标单上登记的原制单人，由责任解析器复核接手人的实时权限。 */
    @Override
    public Long effectiveHandover(OrderAdjustmentAssignee.AssignmentContext context) {
        if (context.targetCreator() == null) return null;
        return jdbc.queryForList("""
            SELECT successor_id FROM biz_order_adjustment_handover
            WHERE source_type=? AND order_id=? AND target_type=? AND target_id=?
              AND predecessor_id=? AND revoked_at IS NULL
            """, Long.class, context.sourceType().name(), context.orderId(), context.targetType(), context.targetId(),
            context.targetCreator()).stream().findFirst().orElse(null);
    }

    /** 当前目标类型无独立责任人登记。保留组织负责人及待分配兜底。 */
    @Override
    public Long responsibleUser(OrderAdjustmentAssignee.AssignmentContext context) {
        return null;
    }

    /** 已办结的任务也可查询当前有效登记，供有权人员撤销。 */
    @Transactional(readOnly = true)
    public View read(long taskId) {
        var task = authorizedTask(taskId);
        var handover = active(task.target());
        if (handover != null) return handover;
        if (!task.open()) return unavailable("任务已办结，不能登记新的交接");
        var predecessor = predecessor(task.target());
        if (predecessor == null) return unavailable("原制单人无法核实，请使用任务指派");
        if (assignees.canHandle(predecessor.id())) return unavailable("原制单人仍具备办理权限");
        return new View(true, null, null, Long.toString(predecessor.id()), predecessor.name(), null, null, null);
    }

    /** 保存本次交接和指派。任务状态、旧责任人及有效交接冲突均在事务内复核。 */
    @Transactional(rollbackFor = Exception.class)
    public View register(long taskId, Registration input) {
        if (input == null || input.successorId() == null || input.reason() == null
            || input.reason().isBlank() || input.reason().strip().length() > 500) {
            throw new ServiceException("请选择接手人并填写不超过500字的交接原因");
        }
        var checked = authorizedTask(taskId);
        // 授权通过后锁住任务；等待锁期间可能已经办结或更换负责人。
        var task = readTask(taskId, true);
        if (!task.open()) throw new ServiceException("任务已办结，不能登记新的交接");
        if (!task.target().equals(checked.target())) throw new ServiceException("任务已变更，请刷新后重试");
        var target = task.target();
        long successorId = input.successorId();
        String reason = input.reason().strip();

        var predecessor = predecessor(target);
        if (predecessor == null || assignees.canHandle(predecessor.id())) {
            throw new ServiceException("原制单人无法核实或仍可办理，请刷新后核对");
        }
        assignees.validateOwner(successorId);
        if (successorId == predecessor.id()) throw new ServiceException("接手人不能是原制单人");

        // 上次请求已保存并且本任务仍交给相同人员时，允许相同请求重试。
        var existing = active(target);
        if (existing != null) {
            boolean sameRegistration = Objects.equals(task.ownerId(), successorId)
                && existing.successorId().equals(Long.toString(successorId)) && existing.reason().equals(reason)
                && Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM biz_order_adjustment_handover WHERE id=? AND task_id=?)
                    """, Boolean.class, Long.parseLong(existing.id()), taskId));
            if (sameRegistration) return existing;
            throw new ServiceException("已有有效交接，请先撤销原登记");
        }
        if (!Objects.equals(task.ownerId(), input.previousOwnerId())) {
            throw new ServiceException("责任人已变化，请刷新后重新交接");
        }

        var successor = person(successorId);
        if (successor == null) throw new ServiceException("接手人不存在");
        // 同一目标可从不同调整单进入。数据库唯一约束拒绝跨任务并发登记。
        int recorded = jdbc.update("""
            INSERT INTO biz_order_adjustment_handover(
                source_type,order_id,target_type,target_id,task_id,predecessor_id,predecessor_name,
                successor_id,successor_name,reason,registered_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT (source_type,order_id,target_type,target_id) WHERE revoked_at IS NULL DO NOTHING
            """, target.sourceType().name(), target.orderId(), target.type(), target.id(), taskId, predecessor.id(),
            predecessor.name(), successorId, successor.name(), reason, LoginHelper.getUserId());
        if (recorded == 0) throw new ServiceException("交接登记已变化，请刷新后重试");

        // 已持任务锁。复用实际指派的授权、审计及站内消息，失败时交接登记一同回滚。
        if (!Objects.equals(task.ownerId(), successorId)) {
            adjustments.assign(taskId, successorId, input.previousOwnerId());
        }
        return active(target);
    }

    /** 只撤销明确点选的有效登记，保留已分配任务、历史办理人及登记记录。 */
    @Transactional(rollbackFor = Exception.class)
    public void revoke(long taskId, long handoverId) {
        var target = authorizedTask(taskId).target();
        int updated = jdbc.update("""
            UPDATE biz_order_adjustment_handover SET revoked_by=?,revoked_at=now()
            WHERE id=? AND source_type=? AND order_id=? AND target_type=? AND target_id=? AND revoked_at IS NULL
            """, LoginHelper.getUserId(), handoverId, target.sourceType().name(), target.orderId(), target.type(), target.id());
        if (updated == 0) throw new ServiceException("交接登记已变化，请刷新后重试");
    }

    private Task authorizedTask(long taskId) {
        Long actor = LoginHelper.getUserId();
        if (actor == null) throw new ServiceException("请先登录");
        var task = readTask(taskId, false);
        var target = task.target();
        // 与现有任务指派共用实时候选权限与原订单数据范围，禁止通过旧会话继续维护交接。
        if (!target.sourceType().hasListPermission()
            || !assignees.canAssignForOrder(target.sourceType(), target.orderId(), actor)) {
            throw new ServiceException("任务不存在或超出可见范围");
        }
        return task;
    }

    private Task readTask(long taskId, boolean lock) {
        return jdbc.query("""
            SELECT a.source_type,a.order_id,t.target_type,t.target_id,t.status,t.owner_id
            FROM biz_order_adjustment_task t JOIN biz_order_adjustment a ON a.id=t.adjustment_id
            WHERE t.id=? AND a.status='EFFECTIVE'
            """ + (lock ? " FOR UPDATE OF t" : ""), (row, index) ->
            new Task(new Target(Type.parse(row.getString("source_type")), row.getLong("order_id"),
                row.getString("target_type"), row.getLong("target_id")),
                "OPEN".equals(row.getString("status")), row.getObject("owner_id", Long.class)), taskId)
            .stream().findFirst().orElseThrow(() -> new ServiceException("任务不存在或超出可见范围"));
    }

    private View active(Target target) {
        return jdbc.query("""
            SELECT id,predecessor_id,predecessor_name,successor_id,successor_name,reason
            FROM biz_order_adjustment_handover
            WHERE source_type=? AND order_id=? AND target_type=? AND target_id=? AND revoked_at IS NULL
            """, (row, index) -> new View(false, null, row.getString("id"),
            row.getString("predecessor_id"), row.getString("predecessor_name"), row.getString("successor_id"),
            row.getString("successor_name"), row.getString("reason")), target.sourceType().name(),
            target.orderId(), target.type(), target.id()).stream().findFirst().orElse(null);
    }

    /** 使用已关联下游单据的实际制单人。无下游适配的来源不能借相同主键读到客户订单数据。 */
    private Person predecessor(Target target) {
        if ("PRODUCTION_PLAN".equals(target.type())) {
            return creator("""
                SELECT created_by FROM biz_production_plan WHERE id=? AND %s=? AND status<>'cancelled' AND deleted_at IS NULL
                """.formatted(target.sourceType().productionOrderColumn), target.id(), target.orderId());
        }
        // 生产任务、分项和需求均按真实原单类型核对来源。
        // 分项类型来自真实任务行，仍按 kind 匹配，防止不同类别的同 ID 混用。
        if (target.type().equals("PRODUCTION_ARRIVAL") || target.type().equals("PRODUCTION_SCHEDULE")
            || target.type().equals("PRODUCTION_OUTSOURCING") || target.type().equals("PRODUCTION_DEMAND")) {
            return creator("""
                SELECT w.created_by FROM biz_production_work w LEFT JOIN biz_production_plan p ON p.id=w.plan_id
                WHERE w.id=? AND w.%s=? AND 'PRODUCTION_' || upper(w.kind)=?
                  AND (w.order_based OR (p.deleted_at IS NULL AND p.status<>'cancelled'))
                """.formatted(target.sourceType().productionOrderColumn), target.id(), target.orderId(), target.type());
        }
        String sql = switch (target.type()) {
            case "PRODUCTION_TASK" -> """
                SELECT created_by FROM biz_production_task WHERE id=? AND %s=? AND status<>'cancelled'
                """;
            case "MATERIAL_DEMAND_PLAN" -> """
                SELECT created_by FROM biz_material_demand_plan WHERE id=? AND %s=? AND status<>'cancelled' AND deleted_at IS NULL
                """;
            default -> null;
        };
        return sql == null ? null : creator(sql.formatted(target.sourceType().productionOrderColumn), target.id(), target.orderId());
    }

    private Person creator(String sql, Object... keys) {
        Long creator = jdbc.queryForList(sql, Long.class, keys).stream().filter(Objects::nonNull).findFirst().orElse(null);
        return creator == null ? null : person(creator);
    }

    private Person person(long id) {
        return jdbc.query("""
            SELECT user_id,COALESCE(NULLIF(nick_name,''),user_name) AS name FROM sys_user WHERE user_id=?
            """, (row, index) -> new Person(row.getLong("user_id"), row.getString("name")), id).stream().findFirst().orElse(null);
    }

    private View unavailable(String message) {
        return new View(false, message, null, null, null, null, null, null);
    }
}
