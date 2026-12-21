/*
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.1.0
 * 文件用途：维护两类订单共用的调整单、核准流程和下游任务。
 * 功能目的：按原单保存前后值，逐单提交、审核或退回，并原子更新原单有效值。
 * 设计思路：调整文档与原单分别校验版本，发起流程时固定审阅内容，生效时重新核对下游。
 * 实现方法：按来源数据权限读写，复用 Warm-Flow 和现有业务审计，批量逐单事务隔离。
 * 关键约束：配置流程优先，已产生的执行事实保留，多次操作不能重复生效或生成任务。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/BusinessApprovalWorkflowService.java；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentSource.java；RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/OrderAdjustmentImpact.java
 * 初始开发人员：JY
 * 初始开发时间：2026-12-19
 * 当前责任人：JY
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-调整任务，只有首次办结记录审计。
 * 修改标记：ZY-ERP-20261221-调整任务，要求先处置在途需求与未确认的原投产或替代投产草稿。
 * 修改标记：ZY-ERP-20261219-公共订单调整
 * 修改标记：第103题，管理任务时复核实时权限及原单可见范围。
 * 最近测试时间：2026-12-21
 * 测试人员：JY（Codex 辅助）
 * 测试状态：本地隔离数据库和服务回归通过。
 * 测试范围与记录位置：OrderAdjustmentContractTest。
 * 修改标记：ZY-ERP-20261221-调整单实时撤权，普通入口复核原单范围和新增、编辑、提审授权。
 * 测试状态：撤权用例待隔离库复测。
 * 修改标记：ZY-ERP-20261221-调整单联动，核对交期、授权与逐单隔离。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：Codex
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，自主投产草稿沿用办理约束。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.crypto.digest.DigestUtil;
import tools.jackson.core.type.TypeReference;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.workflow.api.event.ProcessEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.dromara.web.service.OrderAdjustmentSource.*;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentService {
    public static final String BUSINESS_TYPE = "order_adjustment";
    private static final String PREFIX = "order:order-adjustment:";
    private static final String DRAFT = "DRAFT";
    private static final String PENDING = "PENDING";
    private static final String RETURNED = "RETURNED";
    private static final String EFFECTIVE = "EFFECTIVE";
    private static final String VOIDED = "VOIDED";
    private static final int MAX_BATCH = 100;
    private static final TypeReference<List<ChangeView>> CHANGE_LIST = new TypeReference<>() {};
    private static final String HEAD = """
        SELECT a.id::text AS id,a.adjustment_no AS "adjustmentNo",a.batch_no AS "batchNo",
            a.source_type AS "sourceType",a.order_id::text AS "orderId",a.order_no AS "orderNo",
            a.source_revision AS "sourceRevision",a.status,a.revision,a.reason,
            a.customer_confirmation AS "customerConfirmation",a.approval_instance_id::text AS "approvalInstanceId",
            a.reviewed_at AS "reviewedAt",a.review_reason AS "reviewReason",a.created_by::text AS "createdBy",
            a.reviewed_by::text AS "reviewedBy",a.updated_at AS "updatedAt",
            a.status='PENDING' AND a.approval_instance_id IS NOT NULL AS "workflowManaged"
        FROM biz_order_adjustment a
        """;

    private static final String TASK_FROM = """
        FROM biz_order_adjustment_task t JOIN biz_order_adjustment a ON a.id=t.adjustment_id
        """;
    private static final String TASK_FIELDS = """
        SELECT t.id::text AS "taskId",t.owner_id::text AS "ownerId",a.adjustment_no AS "adjustmentNo",t.target_type AS "targetType",
            t.target_id::text AS "targetId",t.status AS "taskStatus",t.outcome AS "taskOutcome",t.resolution,
            COALESCE(replacement.replacement_id,t.target_id)::text AS "currentTargetId",replacement.replacement_no AS "replacementNo",
            t.created_at AS "createdAt",t.resolved_at AS "resolvedAt",
            impact.value->>'targetNo' AS "targetNo",impact.value->>'message' AS message
        """;
    private static final String TASK_WITH_IMPACT = TASK_FROM + """
        LEFT JOIN biz_order_adjustment_task_replacement replacement ON replacement.task_id=t.id AND replacement.superseded_at IS NULL
        LEFT JOIN LATERAL (
            SELECT value FROM jsonb_array_elements(a.impacts) value
            WHERE value->>'targetType'=t.target_type AND value->>'targetId'=t.target_id::text
            LIMIT 1
        ) impact ON TRUE
        """;
    private static final String TASK_SELECT = TASK_FIELDS + TASK_WITH_IMPACT;
    private static final String MY_TASK_SELECT = TASK_FIELDS
        + ", (impact.value->'targetChanges')::text AS \"taskTargets\" " + TASK_WITH_IMPACT;
    private static final List<String> VISIBLE_TASK_TARGET_FIELDS = List.of("scopeLabel", "lineLabel",
        "beforeQuantity", "afterQuantity", "beforeDate", "afterDate");

    private final JdbcTemplate jdbc;
    private final OrderAdjustmentSource sources;
    private final OrderAdjustmentImpact impacts;
    private final BusinessApprovalWorkflowService workflows;
    private final PlatformTransactionManager transactions;

    public record DraftInput(String sourceType, Long orderId, Integer sourceRevision, String reason,
                             String customerConfirmation, List<Change> changes, Integer revision) {}
    public record Item(Long id, Integer revision) {}
    public record Decision(Integer revision, String action, String reason) {}
    public record BatchInput(String requestId, List<DraftInput> orders) {}
    public record BatchAction(List<Item> orders, String action, String reason) {}

    private record Prepared(Source source, Calculated calculated, String reason, String confirmation,
                            List<OrderAdjustmentImpact.Impact> impacts, String restriction) {}

    /** 查询只覆盖调用方目前拥有原单查看权限且处于原单数据范围内的调整记录。 */
    @Transactional(readOnly = true)
    public Map<String,Object> list(String source, Long orderId, String batchNo, String status, int pageNum, int pageSize) {
        var access = requireLiveList();
        var predicates = new ArrayList<String>();
        var parameters = new ArrayList<Object>();
        var alternatives = visibleSources(source, parameters, access);
        if (alternatives.isEmpty()) return Map.of("rows", List.of(), "total", 0);
        predicates.add("(" + String.join(" OR ", alternatives) + ")");
        if (orderId != null) {
            predicates.add("a.order_id=?");
            parameters.add(orderId);
        }
        if (batchNo != null && !batchNo.isBlank()) {
            predicates.add("a.batch_no=?");
            parameters.add(batchNo.strip());
        }
        if (status != null && !status.isBlank()) {
            predicates.add("a.status=?");
            parameters.add(status.strip());
        }
        var result = page("SELECT count(*) FROM biz_order_adjustment a", HEAD,
            " WHERE " + String.join(" AND ", predicates), "a.updated_at DESC,a.id DESC", parameters, pageNum, pageSize);
        for (var row : OrderAdjustmentSource.maps(result.get("rows"))) row.put("canMaintain", canMaintain(row));
        return result;
    }

    /** 只展示能读取的已审核订单。客户订单实际能否走调整单，在计算所选范围时按下游确认。 */
    @Transactional(readOnly = true)
    public Map<String,Object> sources(String typeValue, String keyword, int pageNum, int pageSize) {
        Type type = Type.parse(typeValue);
        var access = requireLiveList();
        if (!type.hasListPermission(access)) throw new ServiceException("没有原订单查看权限");
        String from = " FROM " + type.table + " o ";
        String where = " WHERE o.status='approved' AND o.order_no ILIKE ? AND " + type.accessSql("o");
        var parameters = new ArrayList<Object>();
        parameters.add("%" + Objects.toString(keyword, "").strip() + "%");
        parameters.addAll(type.accessArgs(access));
        var result = page("SELECT count(*)" + from, """
            SELECT o.id::text AS "orderId",o.order_no AS "orderNo",o.revision AS "sourceRevision"
            """ + from, where, "o.updated_at DESC,o.id DESC", parameters, pageNum, pageSize);
        for (var row : OrderAdjustmentSource.maps(result.get("rows"))) row.put("sourceType", type.name());
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> source(String typeValue, long orderId) {
        var source = sources.read(Type.parse(typeValue), orderId, false, requireLiveList());
        String restriction = restriction(source);
        var result = base(source, restriction);
        result.put("scopes", sources.scopes(source));
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> preview(DraftInput input) {
        var access = requireLiveList();
        // 预览服务和入口一致，允许仍有新增或编辑权限的人员试算。
        if (!access.canMaintain("add") && !access.canMaintain("edit")) throw new ServiceException("缺少订单调整新增或编辑权限");
        var prepared = prepare(input, false, access);
        var result = base(prepared.source, prepared.restriction);
        result.put("changes", prepared.calculated.changes());
        result.put("impacts", prepared.impacts);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> detail(long id) {
        var access = requireLiveList();
        var row = head(id, false);
        sources.read(type(row), number(row, "orderId"), false, access);
        return approvalDocument(id);
    }

    /** 前置校验通过后的调整单详情；审批中心独立按实例返回提交快照。 */
    private Map<String,Object> approvalDocument(long id) {
        var row = head(id, false);
        var details = jdbc.queryForMap("SELECT changes::text AS changes,impacts::text AS impacts FROM biz_order_adjustment WHERE id=?", id);
        row.put("changes", JsonUtils.parseArrayMap(details.get("changes").toString()));
        var result = JsonUtils.parseArrayMap(details.get("impacts").toString());
        var tasks = jdbc.queryForList("""
            SELECT t.id::text AS "taskId",t.target_type AS "targetType",t.target_id::text AS "targetId",
                t.owner_id::text AS "ownerId",t.status AS "taskStatus",t.outcome AS "taskOutcome",t.resolution,t.resolved_at AS "resolvedAt",
                COALESCE(replacement.replacement_id,t.target_id)::text AS "currentTargetId",replacement.replacement_no AS "replacementNo"
            FROM biz_order_adjustment_task t
            LEFT JOIN biz_order_adjustment_task_replacement replacement ON replacement.task_id=t.id AND replacement.superseded_at IS NULL
            WHERE t.adjustment_id=?
            """, id);
        var tasksByTarget = new LinkedHashMap<List<Object>, Map<String,Object>>();
        for (var task : tasks) tasksByTarget.put(List.of(task.get("targetType"), task.get("targetId")), task);
        for (var impact : result) {
            var task = tasksByTarget.get(List.of(impact.get("targetType"), impact.get("targetId")));
            if (task != null) impact.putAll(task);
        }
        row.put("impacts", result);
        row.put("canCreate", false);
        row.put("canMaintain", canMaintain(row));
        return row;
    }

    /** 同一请求的各原单独立提交。成功原单的响应丢失时，原请求重试仍返回同一调整单。 */
    public Map<String,Object> createBatch(BatchInput input) {
        requireBatch(input == null ? null : input.orders());
        UUID requestId = requestId(input.requestId());
        long actor = LoginHelper.getUserId();
        String batchNo = "OAB-" + actor + "-" + requestId.toString().replace("-", "");
        var results = new ArrayList<Map<String,Object>>();
        var seen = new HashSet<List<Object>>();
        var tx = perOrderTransaction();
        for (var draft : input.orders()) {
            var row = new LinkedHashMap<String,Object>();
            row.put("sourceType", draft == null ? null : draft.sourceType());
            row.put("orderId", draft == null ? null : Objects.toString(draft.orderId(), null));
            try {
                if (draft == null || draft.orderId() == null) throw new ServiceException("请选择原订单");
                var type = Type.parse(draft.sourceType());
                if (!seen.add(List.of(type, draft.orderId()))) throw new ServiceException("同一批次只能对一张原单建立一张调整单");
                row.put("id", tx.execute(status -> create(requestId, batchNo, actor, type, draft)));
            } catch (ServiceException error) {
                row.put("error", error.getMessage());
            } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException error) {
                recordBatchFailure(row, error);
            }
            results.add(row);
        }
        return Map.of("batchNo", batchNo, "results", results);
    }

    // 独立事务退出后逐单报告，提交结果不确定时先核实，禁止向客户端暴露 SQL 或资金信息。
    private void recordBatchFailure(Map<String,Object> row, RuntimeException error) {
        org.slf4j.LoggerFactory.getLogger(OrderAdjustmentService.class).warn(
            "调整单批次处理异常，单据标识={}，异常类型={}", row.getOrDefault("id", row.get("orderId")), error.getClass().getSimpleName());
        row.put("error", "单据处理异常，请刷新核实该单状态后重试");
    }

    private String create(UUID requestId, String batchNo, long actor, Type type, DraftInput input) {
        // 先按原单行锁串行化同来源的幂等请求，端到端重试即使原单已生效也能查回同一结果。
        var source = sources.read(type, input.orderId(), true, requireLiveMaintenance("add", "新增"));
        String fingerprint = DigestUtil.sha256Hex(JsonUtils.toJsonString(input));
        var before = jdbc.queryForList("""
            SELECT id::text AS id,request_fingerprint,created_by FROM biz_order_adjustment
            WHERE request_id=? AND source_type=? AND order_id=?
            """, requestId, type.name(), source.id());
        if (!before.isEmpty()) {
            var previous = before.getFirst();
            if (((Number)previous.get("created_by")).longValue() != actor || !fingerprint.equals(previous.get("request_fingerprint")))
                throw new ServiceException("此批次请求已使用，请重新发起本次调整");
            return previous.get("id").toString();
        }
        var prepared = prepare(input, source);
        requireEligible(prepared.restriction);
        String id = jdbc.queryForObject("""
            WITH number AS (SELECT nextval(pg_get_serial_sequence('biz_order_adjustment','id')) AS id)
            INSERT INTO biz_order_adjustment
                (id,adjustment_no,batch_no,request_id,request_fingerprint,source_type,order_id,order_no,
                 source_revision,reason,customer_confirmation,changes,impacts,created_by,updated_by)
            SELECT id,'OA'||lpad(id::text,greatest(length(id::text),8),'0'),?,?,?, ?,?,?, ?,?,?,?::jsonb,?::jsonb,?,?
            FROM number RETURNING id::text
            """, String.class, batchNo, requestId, fingerprint, type.name(), source.id(), source.orderNo(), source.revision(),
            prepared.reason, prepared.confirmation, JsonUtils.toJsonString(prepared.calculated.changes()),
            JsonUtils.toJsonString(prepared.impacts), actor, actor);
        audit("建立订单调整单", Long.parseLong(id), null, DRAFT);
        return id;
    }

    /** 草稿或退回单可基于最新原单版本重做，但不能更换已记录的来源。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String,Object> update(long id, DraftInput input) {
        var access = requireLiveMaintenance("edit", "编辑");
        var head = head(id, true);
        requireMaintainer(head);
        var source = sources.read(type(head), number(head, "orderId"), true, access);
        requireEditable(head, input == null ? null : input.revision());
        if (!Objects.equals(type(head).name(), input.sourceType()) || !Objects.equals(number(head, "orderId"), input.orderId()))
            throw new ServiceException("调整单不能更换原订单");
        var prepared = prepare(input, source);
        requireEligible(prepared.restriction);
        jdbc.update("""
            UPDATE biz_order_adjustment SET source_revision=?,reason=?,customer_confirmation=?,changes=?::jsonb,
                impacts=?::jsonb,revision=revision+1,updated_by=?,updated_at=now()
            WHERE id=?
            """, prepared.source.revision(), prepared.reason, prepared.confirmation,
            JsonUtils.toJsonString(prepared.calculated.changes()), JsonUtils.toJsonString(prepared.impacts),
            LoginHelper.getUserId(), id);
        audit("保存订单调整单", id, status(head), status(head));
        return approvalDocument(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String,Object> submit(long id, Integer revision) {
        var access = requireLiveMaintenance("submit", "提审");
        var head = head(id, true);
        requireMaintainer(head);
        if (PENDING.equals(status(head)) && nextRevision(head, revision)) {
            sources.read(type(head), number(head, "orderId"), false, access);
            return approvalDocument(id);
        }
        requireEditable(head, revision);
        var source = sources.read(type(head), number(head, "orderId"), true, access);
        var prepared = prepare(storedDraft(head), source);
        requireEligible(prepared.restriction);

        // 在源单锁内阻止同一订单有两张在途审批。返回时可从提交前同一修订号幂等重试。
        boolean pending = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_order_adjustment WHERE source_type=? AND order_id=? AND status='PENDING')
            """, Boolean.class, source.type().name(), source.id()));
        if (pending) throw new ServiceException("原订单已有待审核调整单，请先办理");
        jdbc.update("""
            UPDATE biz_order_adjustment SET status='PENDING',revision=revision+1,changes=?::jsonb,impacts=?::jsonb,
                approval_instance_id=NULL,reviewed_by=NULL,reviewed_at=NULL,review_reason='',
                updated_by=?,updated_at=now() WHERE id=?
            """, JsonUtils.toJsonString(prepared.calculated.changes()), JsonUtils.toJsonString(prepared.impacts),
            LoginHelper.getUserId(), id);
        Long instance = workflows.submit(BUSINESS_TYPE, id, revision + 1, head.get("adjustmentNo").toString());
        if (instance != null)
            jdbc.update("UPDATE biz_order_adjustment SET approval_instance_id=? WHERE id=?", instance, id);
        audit("提交订单调整单", id, status(head), PENDING);
        return approvalDocument(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String,Object> decision(long id, Decision input) {
        if (input == null || !Set.of("approve", "return").contains(Objects.toString(input.action(), "")))
            throw new ServiceException("请选择通过或退回");
        String note = note(input.reason(), "审核意见", "return".equals(input.action()));
        boolean approved = "approve".equals(input.action());
        var access = requireLiveApproval();
        var head = head(id, true);
        // 直审与普通详情使用同一实时原单范围，审批流程参与例外只走已验证的回调。
        var source = sources.read(type(head), number(head, "orderId"), approved, access);
        // 曾进入流程的单只能由其流程完成，新绑定也不能被早先的待直接审核单绕开。
        if (head.get("approvalInstanceId") != null)
            throw new ServiceException("该调整单由审批流程管理，请在审批中心处理");
        if (nextRevision(head, input.revision()) && (approved ? EFFECTIVE : RETURNED).equals(status(head)))
            return approvalDocument(id);
        requirePending(head, input.revision());
        // 新绑定出现时允许退回，重新提交后会按新绑定走流程。
        if (approved && workflows.lockBinding(BUSINESS_TYPE))
            throw new ServiceException("已配置订单调整审批流程，请退回后重新提交");
        if (approved) apply(id, head, source, note);
        else review(id, RETURNED, note, null);
        return approvalDocument(id);
    }

    /** 放弃草稿或退回调整时保留原始内容和审计，禁止改动已提交或生效的单据。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String,Object> voidDraft(long id, Integer revision, String reason) {
        var access = requireLiveMaintenance("edit", "编辑");
        var head = head(id, true);
        sources.read(type(head), number(head, "orderId"), false, access);
        requireMaintainer(head);
        String explanation = note(reason, "作废原因", true);
        if (nextRevision(head, revision) && VOIDED.equals(status(head)) && explanation.equals(head.get("reviewReason")))
            return approvalDocument(id);
        requireEditable(head, revision);
        jdbc.update("""
            UPDATE biz_order_adjustment SET status='VOIDED',review_reason=?,reviewed_by=?,reviewed_at=now(),
                revision=revision+1,updated_by=?,updated_at=now() WHERE id=?
            """, explanation, LoginHelper.getUserId(), LoginHelper.getUserId(), id);
        audit("作废订单调整单", id, status(head), VOIDED);
        return approvalDocument(id);
    }

    public Map<String,Object> submitBatch(BatchAction input) {
        // 批量调用与单张调用使用相同的权限注解和事务校验。
        return batchAction(input, item -> submit(item.id(), item.revision()));
    }

    public Map<String,Object> decisionBatch(BatchAction input) {
        return batchAction(input, item -> decision(item.id(), new Decision(item.revision(), input.action(), input.reason())));
    }

    private Map<String,Object> batchAction(BatchAction input, Consumer<Item> operation) {
        requireBatch(input == null ? null : input.orders());
        var results = new ArrayList<Map<String,Object>>();
        var tx = perOrderTransaction();
        var seen = new HashSet<Long>();
        for (var item : input.orders()) {
            var row = new LinkedHashMap<String,Object>();
            row.put("id", item == null ? null : Objects.toString(item.id(), null));
            try {
                if (item == null || item.id() == null || item.revision() == null || !seen.add(item.id()))
                    throw new ServiceException("请选择有效且不重复的调整单");
                tx.executeWithoutResult(transaction -> operation.accept(item));
            } catch (ServiceException error) {
                row.put("error", error.getMessage());
            } catch (org.springframework.dao.DataAccessException | org.springframework.transaction.TransactionException error) {
                recordBatchFailure(row, error);
            }
            results.add(row);
        }
        return Map.of("results", results);
    }

    /** 将流程终态和调整生效绑定在同一事务；旧实例和重复回调不能改变当前调整单。 */
    @EventListener
    @Transactional(rollbackFor = Exception.class)
    public void onProcess(ProcessEvent event) {
        // 申请人首节点的提交事件只建立待办，不能被视为核准结果。
        if (Boolean.TRUE.equals(event.getSubmit())) return;
        String finalStatus = Objects.toString(event.getStatus(), "");
        boolean approved = "finish".equals(finalStatus);
        if (!approved && !Set.of("back", "cancel", "invalid", "termination").contains(finalStatus)) return;
        var links = jdbc.queryForList("""
            SELECT business_id,business_revision FROM sys_approval_business_instance
            WHERE business_key=? AND instance_id=? AND flow_code=? AND business_type=? AND state='pending'
            FOR UPDATE
            """, event.getBusinessId(), event.getInstanceId(), event.getFlowCode(), BUSINESS_TYPE);
        if (links.isEmpty()) return;
        var link = links.getFirst();
        long id = number(link, "business_id");
        var head = head(id, true);
        Integer revision = ((Number)link.get("business_revision")).intValue();
        requirePending(head, revision);
        if (!Objects.equals(head.get("approvalInstanceId"), Objects.toString(event.getInstanceId(), "")))
            throw new ServiceException("流程与调整单审批版本不一致");
        String note = note(event.getParams() == null ? null : Objects.toString(event.getParams().get("message"), ""),
            "审核意见", false);
        // 取消和撤销可由发起人执行，仅终审和退回要求当前审核权限。
        if (approved || "back".equals(finalStatus)) requireLiveApproval();
        if (approved) {
            var source = sources.readForWorkflow(type(head), number(head, "orderId"));
            apply(id, head, source, note);
        } else {
            review(id, RETURNED, note, null);
        }
        jdbc.update("""
            UPDATE sys_approval_business_instance SET state=?,update_time=now() WHERE business_key=? AND state='pending'
            """, approved ? "approved" : "back".equals(finalStatus) ? "rejected" : "cancelled", event.getBusinessId());
    }

    private OrderAdjustmentAssignee.TaskAccess requireLiveApproval() {
        var access = impacts.taskAccess(LoginHelper.getUserId());
        if (!access.canApprove())
            throw new ServiceException("账号不可用或订单调整审核权限已变更，请刷新后重试");
        return access;
    }

    /** 旧会话的菜单授权不能替代有效账号状态和当前调整单查看授权。 */
    private OrderAdjustmentAssignee.TaskAccess requireLiveList() {
        var access = impacts.taskAccess(LoginHelper.getUserId());
        if (!access.canList()) throw new ServiceException("缺少订单调整单查看权限");
        return access;
    }

    private OrderAdjustmentAssignee.TaskAccess requireLiveMaintenance(String action, String label) {
        var access = requireLiveList();
        if (!access.canMaintain(action)) throw new ServiceException("缺少订单调整" + label + "权限");
        return access;
    }

    private void apply(long id, Map<String,Object> head, Source source, String note) {
        var prepared = prepare(storedDraft(head), source);
        requireEligible(prepared.restriction);
        // 提交时的预览随审批留档，生效以重新锁定的真实下游为准。审批期间新增或执行的单据不能被静默覆盖。
        var current = impacts.inspect(source, prepared.calculated.changes(), true);
        var calculation = impacts.recalculate(prepared.calculated, current);
        // 订单算料快照引用 PO 默认交期。单独调整分批日期不清空订单口径结果。
        boolean demandBasisChanged = prepared.calculated.changes().stream().anyMatch(change ->
            change.afterQuantity() != null || (source.type() == Type.CUSTOMER_ORDER
                && change.afterDate() != null && change.deliveryIndex() == null));
        String demand = calculation.isEmpty() ? (demandBasisChanged ? "[]" : source.demand()) : JsonUtils.toJsonString(calculation);
        sources.apply(source, prepared.calculated, demand, LoginHelper.getUserId());
        var applied = impacts.apply(id, source, current, !calculation.isEmpty(), demandBasisChanged);
        review(id, EFFECTIVE, note, JsonUtils.toJsonString(applied));
    }

    private void review(long id, String status, String note, String impactJson) {
        jdbc.update("""
            UPDATE biz_order_adjustment SET status=?,revision=revision+1,review_reason=?,reviewed_by=?,
                reviewed_at=now(),updated_by=?,updated_at=now(),impacts=COALESCE(?::jsonb,impacts)
            WHERE id=?
            """, status, note, LoginHelper.getUserId(), LoginHelper.getUserId(), impactJson, id);
        audit(EFFECTIVE.equals(status) ? "审核生效订单调整单" : "退回订单调整单", id, PENDING, status);
    }

    /** 调整记录与待分配任务共用原订单可见范围，防止通过任务号跨来源取数。 */
    private List<String> visibleSources(String source, List<Object> parameters, OrderAdjustmentAssignee.TaskAccess live) {
        var alternatives = new ArrayList<String>();
        Type requested = source == null || source.isBlank() ? null : Type.parse(source);
        for (var type : Type.values()) {
            if ((requested != null && requested != type) || !type.hasListPermission(live)) continue;
            alternatives.add("(a.source_type=? AND EXISTS (SELECT 1 FROM " + type.table
                + " o WHERE o.id=a.order_id AND " + type.accessSql("o") + "))");
            parameters.add(type.name());
            parameters.addAll(type.accessArgs(live));
        }
        return alternatives;
    }

    private OrderAdjustmentAssignee.TaskAccess assignmentAccess() {
        var access = impacts.taskAccess(LoginHelper.getUserId());
        if (!access.canHandle() || !access.canApprove()) throw new ServiceException("缺少订单调整单查看、任务办理或审核权限");
        return access;
    }

    /** 未分配或已失去办理权限的责任人需要补派。同一人员的权限在一次查询内只核对一次。 */
    @Transactional(readOnly = true)
    public Map<String,Object> unassigned(int pageNum, int pageSize) {
        var args = new ArrayList<Object>();
        var scopes = visibleSources(null, args, assignmentAccess());
        if (scopes.isEmpty()) return Map.of("rows", List.of(), "total", 0);
        String filter = " WHERE t.status='OPEN' AND a.status='EFFECTIVE' AND (" + String.join(" OR ", scopes) + ")";
        var invalidOwners = jdbc.queryForList("SELECT DISTINCT t.owner_id " + TASK_FROM + filter
            + " AND t.owner_id IS NOT NULL", Long.class, args.toArray()).stream()
            .filter(owner -> !impacts.canHandle(owner)).toList();
        if (invalidOwners.isEmpty()) {
            filter += " AND t.owner_id IS NULL";
        } else {
            filter += " AND (t.owner_id IS NULL OR t.owner_id IN ("
                + String.join(",", java.util.Collections.nCopies(invalidOwners.size(), "?")) + "))";
            args.addAll(invalidOwners);
        }
        return page("SELECT count(*) " + TASK_FROM, TASK_SELECT, filter, "t.created_at,t.id", args, pageNum, pageSize);
    }

    /** 手工指派只改变当前任务责任人，不更改来源单据或自动授予权限。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String,Object> assign(long taskId, Long ownerId, Long previousOwnerId) {
        if (ownerId == null) throw new ServiceException("请选择新的任务办理人");
        var task = assignmentTask(taskId, true);
        String previous = Objects.toString(task.get("ownerId"), "");
        if (!previous.equals(Objects.toString(previousOwnerId, "")))
            throw new ServiceException("责任人已变化，请刷新后重新指派");
        if (ownerId.equals(previousOwnerId)) throw new ServiceException("请选择不同的办理人");
        impacts.validateOwner(ownerId);
        jdbc.update("UPDATE biz_order_adjustment_task SET owner_id=? WHERE id=?", ownerId, taskId);
        impacts.notifyAssigned(List.of(ownerId));
        BusinessAudit.record("指派订单调整处理任务", taskId, "调整单号",
            Map.of("调整单号", task.get("adjustmentNo"), "原办理人", previous),
            Map.of("调整单号", task.get("adjustmentNo"), "新办理人", ownerId.toString()));
        task.put("ownerId", ownerId.toString());
        return task;
    }

    /** 候选人员查询与实际指派共用权限、原单范围和任务状态验证。 */
    @Transactional(readOnly = true)
    public void checkAssignableTask(long taskId) {
        assignmentTask(taskId, false);
    }

    private Map<String,Object> assignmentTask(long taskId, boolean lock) {
        var args = new ArrayList<Object>();
        var scopes = visibleSources(null, args, assignmentAccess());
        if (scopes.isEmpty()) throw new ServiceException("任务不存在或超出可见范围");
        args.add(taskId);
        var rows = jdbc.queryForList(TASK_SELECT + " WHERE (" + String.join(" OR ", scopes)
            + ") AND t.id=? AND t.status='OPEN' AND a.status='EFFECTIVE'" + (lock ? " FOR UPDATE OF t" : ""), args.toArray());
        if (rows.isEmpty()) throw new ServiceException("任务已办结、不存在或超出可见范围");
        return rows.getFirst();
    }

    /** 处理人只读本人获派任务的下游信息；该视图不要求查看原单。 */
    @Transactional(readOnly = true)
    public Map<String,Object> myTasks(String status, int pageNum, int pageSize) {
        // 重新核对账号与实际办理权限，防止已撤权的旧会话继续操作。
        impacts.validateOwner(LoginHelper.getUserId());
        String filter = " WHERE t.owner_id=? AND a.status='EFFECTIVE'";
        var args = new ArrayList<Object>(List.of(LoginHelper.getUserId()));
        if (status != null && !status.isBlank()) {
            if (!Set.of("OPEN", "DONE").contains(status)) throw new ServiceException("请选择有效的任务状态");
            filter += " AND t.status=?";
            args.add(status);
        }
        var result = page("SELECT count(*) " + TASK_FROM, MY_TASK_SELECT, filter, "t.created_at DESC,t.id DESC", args, pageNum, pageSize);
        OrderAdjustmentSource.maps(result.get("rows")).forEach(this::exposeTaskTargets);
        return result;
    }

    /** 结案本人任务并返回相同的最小信息；即使审核人员也不能透过该入口办理他人任务。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String,Object> resolveMyTask(long taskId, String mode, String reason) {
        // 重新核对账号与实际办理权限，防止已撤权的旧会话继续操作。
        impacts.validateOwner(LoginHelper.getUserId());
        String result = manualResolution(mode, reason);
        long user = LoginHelper.getUserId();
        var task = myTask(taskId, user, true);
        if (finishTask(taskId, task.get("taskStatus"), task.get("taskOutcome"), task.get("resolution"), result, user)) {
            BusinessAudit.record("办结本人订单调整处理任务", taskId, "调整单号",
                Map.of("调整单号", task.get("adjustmentNo"), "状态", task.get("taskStatus")),
                Map.of("调整单号", task.get("adjustmentNo"), "状态", "DONE"));
        }
        return myTask(taskId, user, false);
    }

    private Map<String,Object> myTask(long taskId, long user, boolean lock) {
        var tasks = jdbc.queryForList(MY_TASK_SELECT + " WHERE t.id=? AND t.owner_id=? AND a.status='EFFECTIVE'"
            + (lock ? " FOR UPDATE OF t" : ""), taskId, user);
        if (tasks.isEmpty()) throw new ServiceException("处理任务不存在或不是本人任务");
        return exposeTaskTargets(tasks.getFirst());
    }

    /** 本人任务仅呈现本目标范围的业务标签和前后值，字段白名单同时隔离原单标识与内部定位键。 */
    private Map<String,Object> exposeTaskTargets(Map<String,Object> task) {
        Object targets = task.remove("taskTargets");
        if (targets == null) return task;
        var visible = JsonUtils.parseArrayMap(targets.toString()).stream().map(target -> {
            var fields = new LinkedHashMap<String,Object>();
            for (String field : VISIBLE_TASK_TARGET_FIELDS) fields.put(field, target.get(field));
            return fields;
        }).toList();
        task.put("targetChanges", visible);
        return task;
    }

    /** 责任人可在授权范围内关闭任务，该动作只保存处理说明。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String,Object> resolveTask(long id, long taskId, String mode, String reason) {
        long user = LoginHelper.getUserId();
        var access = impacts.taskAccess(user);
        if (!access.canHandle()) throw new ServiceException("缺少订单调整单查看或任务办理权限");
        var args = new ArrayList<Object>(List.of(id));
        var scopes = visibleSources(null, args, access);
        if (scopes.isEmpty()) throw new ServiceException("调整单不存在或超出可见范围");
        var orders = jdbc.queryForList(HEAD + " WHERE a.id=? AND (" + String.join(" OR ", scopes) + ") FOR UPDATE OF a", args.toArray());
        if (orders.isEmpty()) throw new ServiceException("调整单不存在或超出可见范围");
        if (!EFFECTIVE.equals(status(orders.getFirst()))) throw new ServiceException("调整单生效后才可办理下游任务");
        String result = manualResolution(mode, reason);
        var rows = jdbc.queryForList("""
            SELECT owner_id,status,outcome,resolution FROM biz_order_adjustment_task WHERE id=? AND adjustment_id=? FOR UPDATE
            """, taskId, id);
        if (rows.isEmpty()) throw new ServiceException("处理任务不存在或不属于此调整单");
        var task = rows.getFirst();
        if (!Objects.equals(task.get("owner_id"), user) && (!access.canApprove() || !StpUtil.hasPermission(PREFIX + "approve")))
            throw new ServiceException("只有任务责任人或调整审核人员可以办理");
        if (finishTask(taskId, task.get("status"), task.get("outcome"), task.get("resolution"), result, user)) {
            audit("办结订单调整处理任务", id, null, EFFECTIVE);
        }
        return approvalDocument(id);
    }

    /** 人工只接受已完成线下处置或确认无需变更，具体处理依据随审计留在任务中。 */
    private String manualResolution(String mode, String reason) {
        String label = switch (Objects.toString(mode, "")) {
            case "OFFLINE" -> "【线下处置】";
            case "NO_CHANGE" -> "【无需变更】";
            default -> throw new ServiceException("请选择线下已处理或无需变更");
        };
        String evidence = note(reason, "处理依据", true);
        if (evidence.length() > 500 - label.length()) throw new ServiceException("处理依据最多494字");
        return label + evidence;
    }

    /** 调用方已锁定任务行。返回值表示本次是否真正办结，重试不再追加审计。 */
    private boolean finishTask(long taskId, Object status, Object outcome, Object previousResult, String result, long user) {
        // 同一处理说明可重放请求，办结后不允许悄悄替换原处理记录。
        if ("DONE".equals(status)) {
            if (outcome != null && !"MANUAL".equals(outcome)) throw new ServiceException("处理任务已归并或自动核对");
            if (!result.equals(previousResult)) throw new ServiceException("处理任务已办结");
            return false;
        }
        // 新旧需求只要在审批或已退回、撤回待处置，就必须先处理关联业务单据。
        // 当前投产计划可能是原单或替代单，两者在草稿未确认时都不能手工办结。
        boolean awaitingApproval = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (
                SELECT 1 FROM biz_order_adjustment_task t JOIN biz_order_adjustment a ON a.id=t.adjustment_id
                LEFT JOIN biz_order_adjustment_task_replacement replacement ON replacement.task_id=t.id AND replacement.superseded_at IS NULL
                JOIN biz_material_demand_plan p ON p.id=COALESCE(replacement.replacement_id,t.target_id) AND ((a.source_type='CUSTOMER_ORDER' AND p.order_id=a.order_id)
                    OR (a.source_type='SELF_ORDER' AND p.self_order_id=a.order_id))
                WHERE t.id=? AND t.target_type='MATERIAL_DEMAND_PLAN'
                    AND p.deleted_at IS NULL
                    AND (p.status='submitted' OR p.status='draft' AND (
                        replacement.replacement_id IS NOT NULL OR p.submitted_by IS NOT NULL
                        OR nullif(p.review_note,'') IS NOT NULL OR EXISTS (
                            SELECT 1 FROM sys_approval_business_instance approval
                            WHERE approval.business_type='material_demand_plan' AND approval.business_id=p.id
                                AND approval.business_revision=p.revision-1 AND approval.state IN ('rejected','cancelled')
                        )))
            ) OR EXISTS (
                SELECT 1 FROM biz_order_adjustment_task t JOIN biz_order_adjustment a ON a.id=t.adjustment_id
                LEFT JOIN biz_order_adjustment_task_replacement replacement ON replacement.task_id=t.id AND replacement.superseded_at IS NULL
                JOIN biz_production_plan p ON p.id=COALESCE(replacement.replacement_id,t.target_id)
                  AND ((a.source_type='CUSTOMER_ORDER' AND p.order_id=a.order_id)
                    OR (a.source_type='SELF_ORDER' AND p.self_order_id=a.order_id))
                WHERE t.id=? AND t.target_type='PRODUCTION_PLAN'
                    AND p.status='draft' AND p.deleted_at IS NULL AND nullif(p.document->>'outputConfirmedAt','') IS NULL
            )
            """, Boolean.class, taskId, taskId));
        if (awaitingApproval) throw new ServiceException("关联需求正在审批、已退回或已撤回，或投产计划尚未确认，请先处理关联单据");
        jdbc.update("""
            UPDATE biz_order_adjustment_task SET status='DONE',outcome='MANUAL',resolution=?,resolved_by=?,resolved_at=now() WHERE id=?
            """, result, user, taskId);
        return true;
    }

    /**
     * 原单反审调用方须先锁原单。在途调整与反审互斥，生效调整作为历史保留，不禁止无下游的数量维护。
     * 原单修订递增后，未生效调整必须重新选择最新版本才能提交。
     */
    public static void assertNoPendingAdjustment(JdbcTemplate jdbc, Type type, long orderId) {
        boolean blocked = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_order_adjustment
              WHERE source_type=? AND order_id=? AND status='PENDING')
            """, Boolean.class, type.name(), orderId));
        if (blocked) throw new ServiceException("已有在途审核的订单调整单，请在订单调整单处理");
    }

    private Prepared prepare(DraftInput input, boolean lock, OrderAdjustmentAssignee.TaskAccess access) {
        if (input == null || input.orderId() == null) throw new ServiceException("请选择原订单");
        return prepare(input, sources.read(Type.parse(input.sourceType()), input.orderId(), lock, access));
    }

    private Prepared prepare(DraftInput input, Source source) {
        if (input.sourceRevision() == null) throw new ServiceException("请选择当前版本的原订单");
        source.requireApproved(input.sourceRevision());
        String reason = note(input.reason(), "调整原因", true);
        String confirmation = note(input.customerConfirmation(), "客户确认记录", false);
        var calculation = sources.calculate(source, input.changes(), confirmation);
        return new Prepared(source, calculation, reason, confirmation, impacts.inspect(source, calculation.changes(), false),
            restriction(source));
    }

    private String restriction(Source source) {
        if (!"approved".equals(source.status())) return "只能调整已审核订单";
        if (source.reversing()) return "原订单正在反审核";
        return "";
    }

    private static void requireEligible(String restriction) {
        if (!restriction.isEmpty()) throw new ServiceException(restriction);
    }

    private Map<String,Object> base(Source source, String restriction) {
        var result = new LinkedHashMap<String,Object>();
        result.put("sourceType", source.type().name());
        result.put("orderId", Long.toString(source.id()));
        result.put("orderNo", source.orderNo());
        result.put("sourceRevision", source.revision());
        result.put("canCreate", restriction.isEmpty());
        result.put("message", restriction);
        return result;
    }

    private DraftInput storedDraft(Map<String,Object> head) {
        String json = jdbc.queryForObject("SELECT changes::text FROM biz_order_adjustment WHERE id=?", String.class, number(head, "id"));
        List<ChangeView> changes = JsonUtils.parseObject(json, CHANGE_LIST);
        return new DraftInput(type(head).name(), number(head, "orderId"), ((Number)head.get("sourceRevision")).intValue(),
            head.get("reason").toString(), head.get("customerConfirmation").toString(),
            changes.stream().map(ChangeView::request).toList(), ((Number)head.get("revision")).intValue());
    }

    private Map<String,Object> head(long id, boolean lock) {
        var rows = jdbc.queryForList(HEAD + " WHERE a.id=?" + (lock ? " FOR UPDATE OF a" : ""), id);
        if (rows.isEmpty()) throw new ServiceException("订单调整单不存在或不可访问");
        return rows.getFirst();
    }

    private void requireEditable(Map<String,Object> head, Integer revision) {
        if (!Set.of(DRAFT, RETURNED).contains(status(head))) throw new ServiceException("只有草稿或退回调整单可以办理");
        requireRevision(head, revision);
    }

    private void requirePending(Map<String,Object> head, Integer revision) {
        if (!PENDING.equals(status(head))) throw new ServiceException("只有待审核调整单可以办理");
        requireRevision(head, revision);
    }

    private void requireRevision(Map<String,Object> head, Integer revision) {
        if (revision == null || revision <= 0 || !Objects.equals(head.get("revision"), revision))
            throw new ServiceException("调整单版本已变化，请重新加载");
    }

    private boolean nextRevision(Map<String,Object> head, Integer revision) {
        return revision != null && ((Number)head.get("revision")).longValue() == (long)revision + 1;
    }

    private void requireMaintainer(Map<String,Object> head) {
        if (!canMaintain(head)) throw new ServiceException("只有调整单制单人可以修改、提交或作废");
    }

    private boolean canMaintain(Map<String,Object> head) {
        return LoginHelper.isSuperAdmin() || LoginHelper.getUserId().toString().equals(head.get("createdBy"));
    }

    private Map<String,Object> page(String count, String select, String filter, String order, List<Object> values, int pageNum, int pageSize) {
        int size = Math.clamp(pageSize, 1, 100);
        long total = jdbc.queryForObject(count + filter, Long.class, values.toArray());
        var page = new ArrayList<>(values);
        page.add(size);
        page.add((Math.max(1L, pageNum) - 1L) * size);
        return Map.of("rows", jdbc.queryForList(select + filter + " ORDER BY " + order + " LIMIT ? OFFSET ?", page.toArray()),
            "total", total);
    }

    private static long number(Map<String,Object> row, String name) {
        return Long.parseLong(row.get(name).toString());
    }

    private static Type type(Map<String,Object> head) { return Type.parse(head.get("sourceType").toString()); }

    private static String status(Map<String,Object> head) { return head.get("status").toString(); }

    private String note(String value, String label, boolean required) {
        String clean = Objects.toString(value, "").strip();
        if (required && clean.isEmpty()) throw new ServiceException("请填写" + label);
        if (clean.length() > 500) throw new ServiceException(label + "最多500字");
        return clean;
    }

    private void requireBatch(List<?> orders) {
        if (orders == null || orders.isEmpty() || orders.size() > MAX_BATCH)
            throw new ServiceException("每批请选择 1 至 " + MAX_BATCH + " 张订单");
    }

    private UUID requestId(String value) {
        String normalized = Objects.toString(value, "").strip();
        if (normalized.matches("[0-9A-Fa-f]{32}"))
            normalized = normalized.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5");
        if (!normalized.matches("[0-9A-Fa-f]{8}(-[0-9A-Fa-f]{4}){3}-[0-9A-Fa-f]{12}"))
            throw new ServiceException("缺少有效的批次请求标识，请刷新后重试");
        return UUID.fromString(normalized);
    }

    private TransactionTemplate perOrderTransaction() {
        var template = new TransactionTemplate(transactions);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    private void audit(String operation, long id, String before, String after) {
        var row = head(id, false);
        String number = row.get("adjustmentNo").toString();
        // 操作日志记录编号与状态。客户确认内容与审核结果存于调整单及受授权审批快照，避免复制到通用日志。
        BusinessAudit.record(operation, id, "调整单号",
            before == null ? Map.of() : Map.of("调整单号", number, "状态", before),
            Map.of("调整单号", number, "状态", after, "修订号", row.get("revision")));
    }
}
