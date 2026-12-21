/*
 * 文件版本：1.1.0
 * 文件用途：按客户 PO、交付批次及自主订单规格适配公共订单调整。
 * 功能目的：只在审核生效时更新原单的有效数量、交期及其派生合计。
 * 设计思路：同单同版本引用快照中的位置及规格键，保留原有规格、配套、货权和单价。
 * 实现方法：从订单快照提取可调整范围，按范围校验并应用修改，原单修订随生效递增。
 * 关键约束：源类型由枚举限定，原单读权限和数据范围逐项校验，分批数量与 PO 数量一致。
 * 依赖与引用：sql/订单算料快照历史_20261114.sql；Docs/规划/专项功能/自产与订单协同/03-订单与生产需求管理.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-19
 * 当前责任人：JY
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261219-公共订单调整，按 PO 公开默认交期并保留批次数量校验。
 * 最近测试时间：待复测
 * 测试人员：JY（Codex 辅助）
 * 测试状态：分批 PO 默认交期和数量范围待复测。
 * 测试范围与记录位置：OrderApprovedScheduleTest、OrderAdjustmentContractTest。
 * 修改标记：ZY-ERP-20261221-调整单实时撤权，区分实际原单权限和已鉴权流程回调。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，登记两种来源对应的投产外键列。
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class OrderAdjustmentSource {
    private static final int MAX_QUANTITY = 10_000_000;
    private final JdbcTemplate jdbc;

    public enum Type {
        CUSTOMER_ORDER("biz_customer_order", "order_id", "customer_order_unapprove", "order:customer-order"),
        SELF_ORDER("biz_self_order", "self_order_id", "self_order_unapprove", "order:self-order");

        final String table;
        // 仅由固定枚举提供 SQL 列名，按真实外键区分两张订单表中可重复的主键。
        final String productionOrderColumn;
        final String reversalType;
        final String permission;

        Type(String table, String productionOrderColumn, String reversalType, String permission) {
            this.table = table;
            this.productionOrderColumn = productionOrderColumn;
            this.reversalType = reversalType;
            this.permission = permission;
        }

        static Type parse(String value) {
            if (value != null) {
                for (Type type : values()) if (type.name().equals(value)) return type;
            }
            throw new ServiceException("请选择有效的订单来源");
        }

        String accessSql(String alias) {
            return this == CUSTOMER_ORDER ? "(" + alias + ".created_by=? OR " + alias + ".sales_id=? OR "
                + alias + ".follower_id=? OR ?)" : "(" + alias + ".created_by=? OR ?)";
        }

        List<Object> accessArgs(OrderAdjustmentAssignee.TaskAccess live) {
            var userId = LoginHelper.getUserId();
            // 普通会话仍受原有范围限制，实时撤销审核授权后仅保留本人原单范围。
            boolean canReview = live.canReview(this)
                && (LoginHelper.isSuperAdmin() || StpUtil.hasPermission(permission + ":review"));
            return this == CUSTOMER_ORDER ? List.of(userId, userId, userId, canReview) : List.of(userId, canReview);
        }

        boolean hasListPermission(OrderAdjustmentAssignee.TaskAccess live) {
            return live.canRead(this) && hasListPermission();
        }

        boolean hasListPermission() {
            return StpUtil.hasPermission(permission + ":list");
        }
    }

    record Source(Type type, long id, String orderNo, String status, int revision, long ownerId,
                  Map<String,Object> document, LocalDate targetDate, String demand, boolean reversing) {
        void requireApproved(int expectedRevision) {
            if (!"approved".equals(status)) throw new ServiceException("只能调整已审核订单");
            if (reversing) throw new ServiceException("原订单正在反审核，暂不能调整");
            if (revision != expectedRevision) throw new ServiceException("原订单版本已变化，请重新选择调整范围");
        }
    }

    public record Change(String scopeKey, String lineKey, Integer afterQuantity, LocalDate afterDate) {}
    public record ChangeView(String scopeKey, String lineKey, String scopeLabel, String lineLabel,
                             Integer beforeQuantity, Integer afterQuantity, LocalDate beforeDate, LocalDate afterDate,
                             String poNumber, Integer deliveryIndex) {
        Change request() {
            return new Change(scopeKey, lineKey, afterQuantity, afterDate);
        }
    }

    public record LineView(String lineKey, String label, int beforeQuantity) {}
    public record ScopeView(String scopeKey, String label, LocalDate beforeDate, List<LineView> lines) {}

    private record Scope(String key, String label, String poNumber, Integer deliveryIndex, LocalDate orderedOn,
                         Map<String,Object> dateRecord, String dateField, Map<String,Object> allocations,
                         Map<String,Map<String,Object>> lines) {
        LocalDate date() { return dateValue(dateRecord.get(dateField)); }

        int quantity(String lineKey) {
            Object value = allocations == null ? lines.get(lineKey).get("quantity") : allocations.getOrDefault(lineKey, 0);
            if (value instanceof Number number) return number.intValue();
            throw new ServiceException("原订单数量记录无效，请核对原单");
        }
    }

    /** 普通入口同时核对实时原单查看权限和人员范围。 */
    Source read(Type type, long id, boolean lock, OrderAdjustmentAssignee.TaskAccess live) {
        if (!type.hasListPermission(live)) throw new ServiceException("没有原订单查看权限");
        return read(type, id, lock, type.accessArgs(live));
    }

    /** 仅供已经核对当前审批流程和必需权限的完成回调。 */
    Source readForWorkflow(Type type, long id) {
        return read(type, id, true, List.of());
    }

    private Source read(Type type, long id, boolean lock, List<Object> accessArgs) {
        String sourceFields = type == Type.CUSTOMER_ORDER ? "NULL::date AS target_date,o.demand::text AS demand"
            : "o.target_date,'' AS demand";
        var args = new ArrayList<Object>(List.of(id));
        args.addAll(accessArgs);
        var rows = jdbc.queryForList("""
            SELECT o.id,o.order_no,o.status,o.revision,o.created_by,o.document::text AS document,
            """ + sourceFields + " FROM " + type.table + " o WHERE o.id=?"
            + (accessArgs.isEmpty() ? "" : " AND " + type.accessSql("o")) + (lock ? " FOR UPDATE OF o" : ""), args.toArray());
        if (rows.isEmpty()) throw new ServiceException("原订单不存在或超出访问范围");
        // 在拿到原单锁后用下一条语句读取。反审核发起只插入申请，等待行锁前的快照可能看不到该记录。
        boolean reversing = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_document_reversal_request
                WHERE business_type=? AND business_id=? AND state='pending')
            """, Boolean.class, type.reversalType, id));
        var row = rows.getFirst();
        return new Source(type, id, row.get("order_no").toString(), row.get("status").toString(),
            ((Number)row.get("revision")).intValue(), ((Number)row.get("created_by")).longValue(),
            JsonUtils.parseMap(row.get("document").toString()), dateValue(row.get("target_date")),
            row.get("demand").toString(), reversing);
    }

    /** 返回已审核原单能够调整的范围，批次内列出本 PO 的规格，包括当前未分配数量的规格。 */
    List<ScopeView> scopes(Source source) {
        return sourceScopes(source).values().stream().map(scope -> new ScopeView(scope.key, scope.label, scope.date(),
            scope.lines.entrySet().stream().map(entry -> new LineView(entry.getKey(), label(entry.getValue()),
                scope.quantity(entry.getKey()))).toList())).toList();
    }

    /** 修改独立副本以完成校验，审批调用再将该副本一次性写回原单。 */
    Calculated calculate(Source origin, List<Change> changes, String customerConfirmation) {
        if (changes == null || changes.isEmpty() || changes.size() > 500) throw new ServiceException("请填写 1 至 500 条调整");
        var target = new Source(origin.type, origin.id, origin.orderNo, origin.status, origin.revision, origin.ownerId,
            JsonUtils.parseMap(JsonUtils.toJsonString(origin.document)), origin.targetDate, origin.demand, origin.reversing);
        var scopes = sourceScopes(target);
        var view = new ArrayList<ChangeView>();
        var seen = new HashSet<List<String>>();
        var quantityLines = new IdentityHashMap<Map<String,Map<String,Object>>, Map<String,Map<String,Object>>>();
        // 同一字段只接受一次调整。校验来源、范围和实际变化后才写入新快照。
        for (var change : changes) {
            if (change == null) throw new ServiceException("调整明细不能为空");
            Scope scope = scopes.get(change.scopeKey());
            if (scope == null) throw new ServiceException("PO 或交付批次已变化，请重新选择");
            String lineKey = Objects.toString(change.lineKey(), "").strip();
            if (!seen.add(List.of(scope.key, lineKey))) throw new ServiceException("同一个调整范围重复填写");
            if (lineKey.isEmpty()) {
                LocalDate before = scope.date();
                if (change.afterQuantity() != null || change.afterDate() == null || change.afterDate().equals(before)
                    || change.afterDate().getYear() < 1900 || change.afterDate().getYear() > 9999)
                    throw new ServiceException("请填写不同于原交期的有效日期");
                // 新交期须在订单日期或之后，客户承诺与内部目标分别保存。
                if (scope.orderedOn != null && change.afterDate().isBefore(scope.orderedOn))
                    throw new ServiceException("调整后日期不能早于原订单日期");
                if (origin.type == Type.CUSTOMER_ORDER && customerConfirmation.isBlank())
                    throw new ServiceException("修改客户承诺交期前，请记录客户确认");
                scope.dateRecord.put(scope.dateField, change.afterDate().toString());
                view.add(new ChangeView(scope.key, null, scope.label, null, null, null, before, change.afterDate(),
                    scope.poNumber, scope.deliveryIndex));
                continue;
            }
            var line = scope.lines.get(lineKey);
            Integer quantity = change.afterQuantity();
            if (line == null || quantity == null || change.afterDate() != null
                || quantity < (scope.allocations == null ? 1 : 0) || quantity > MAX_QUANTITY)
                throw new ServiceException("请为选中的订单规格填写有效数量");
            int before = scope.quantity(lineKey);
            if (quantity == before) throw new ServiceException("调整后数量须与原数量不同");
            if (scope.allocations == null) {
                updateQuantity(line, quantity);
            } else {
                // 分批调整只改变指定批次，PO 总量在所有变化施加后统一按批次重算。
                scope.allocations.put(lineKey, quantity);
                quantityLines.computeIfAbsent(scope.lines, ignored -> new LinkedHashMap<>()).put(lineKey, line);
            }
            view.add(new ChangeView(scope.key, lineKey, scope.label, label(line), before, quantity, null, null,
                scope.poNumber, scope.deliveryIndex));
        }
        for (var po : quantityLines.entrySet()) {
            // 行内容是可变的，按同一次解析所得 Map 实例归集同一 PO；不同 PO 的同名或同规格从不互加。
            var batches = scopes.values().stream().filter(scope -> scope.lines == po.getKey()).toList();
            for (var line : po.getValue().entrySet()) {
                long total = batches.stream().mapToLong(batch -> batch.quantity(line.getKey())).sum();
                if (total < 1 || total > MAX_QUANTITY) throw new ServiceException("调整后同一 PO 规格在各交付批次的总量须为 1 至 10000000");
                updateQuantity(line.getValue(), (int)total);
            }
        }
        LocalDate targetDate = origin.type == Type.SELF_ORDER ? scopes.get("self").date() : null;
        return new Calculated(target.document, targetDate, List.copyOf(view));
    }

    record Calculated(Map<String,Object> document, LocalDate targetDate, List<ChangeView> changes) {}

    /** 按已持有的原单锁和修订更新有效值。旧预算已失效时存历史，新算料结果来自独立规则。 */
    void apply(Source before, Calculated after, String demand, long actor) {
        int changed;
        if (before.type == Type.CUSTOMER_ORDER) {
            if (!"[]".equals(before.demand) && !before.demand.equals(demand)) {
                jdbc.update("""
                    INSERT INTO biz_order_demand_history(order_id,order_revision,demand,replaced_by)
                    VALUES (?,?,?::jsonb,?)
                    """, before.id, before.revision, before.demand, actor);
            }
            changed = jdbc.update("""
                UPDATE biz_customer_order SET document=?::jsonb,demand=?::jsonb,revision=revision+1,updated_at=now()
                WHERE id=? AND status='approved' AND revision=?
                """, JsonUtils.toJsonString(after.document), demand, before.id, before.revision);
        } else {
            changed = jdbc.update("""
                UPDATE biz_self_order SET document=?::jsonb,target_date=?,revision=revision+1,updated_at=now()
                WHERE id=? AND status='approved' AND revision=?
                """, JsonUtils.toJsonString(after.document), after.targetDate, before.id, before.revision);
        }
        if (changed != 1) throw new ServiceException("原订单已变化，请重新核对调整");
    }

    private Map<String,Scope> sourceScopes(Source source) {
        var scopes = new LinkedHashMap<String,Scope>();
        if (source.type == Type.SELF_ORDER) {
            var date = new LinkedHashMap<String,Object>();
            date.put("targetDate", source.targetDate);
            scopes.put("self", new Scope("self", "自主订单", null, null, dateValue(source.document.get("date")), date, "targetDate", null,
                indexedLines(maps(source.document.get("lines")), source.type)));
            return scopes;
        }
        var pos = maps(source.document.get("pos"));
        for (int i = 0; i < pos.size(); i++) {
            var po = pos.get(i);
            String prefix = "p" + i;
            String poNumber = Objects.toString(po.get("number"), "");
            var lines = indexedLines(maps(po.get("lines")), source.type);
            var deliveries = maps(po.get("deliveries"));
            LocalDate orderedOn = dateValue(po.get("date"));
            // 分批 PO 仍有独立默认交期供算料使用。空规格映射将数量调整限制在各批次，保留 PO 汇总校验。
            String poLabel = "PO " + poNumber + (deliveries.isEmpty() ? "" : " · 默认交期");
            scopes.put(prefix, new Scope(prefix, poLabel, poNumber, null, orderedOn, po, "due", null,
                deliveries.isEmpty() ? lines : Map.of()));
            for (int j = 0; j < deliveries.size(); j++) {
                var delivery = deliveries.get(j);
                var allocations = map(delivery.get("allocations"));
                if (allocations == null) {
                    allocations = new LinkedHashMap<>();
                    delivery.put("allocations", allocations);
                }
                String key = prefix + "/d" + j;
                scopes.put(key, new Scope(key, "PO " + poNumber + " · 交付批次 " + (j + 1), poNumber, j,
                    orderedOn, delivery, "date", allocations, lines));
            }
        }
        return scopes;
    }

    private static Map<String,Map<String,Object>> indexedLines(List<Map<String,Object>> rows, Type type) {
        var map = new LinkedHashMap<String,Map<String,Object>>();
        for (var row : rows) {
            // 客户行 UUID、自主订单款式和规格键都来自已保存的原单，整个审批期由修订号作保护。
            String key = type == Type.CUSTOMER_ORDER ? Objects.toString(row.get("key"), "")
                : Objects.toString(row.get("styleId"), "") + ":" + Objects.toString(row.get("specKey"),
                    Objects.toString(row.get("skuId"), ""));
            if (key.isBlank() || ":".equals(key) || map.putIfAbsent(key, row) != null)
                throw new ServiceException("原订单规格无法唯一识别，请先核对原单");
        }
        return map;
    }

    private static String label(Map<String,Object> line) {
        String style = Objects.toString(line.get("styleName"), "款式 " + line.get("styleId"));
        var parts = new ArrayList<String>(List.of(style));
        for (String field : List.of("colorName", "sizeName", "skuCode")) {
            String value = Objects.toString(line.get(field), "");
            if (!value.isBlank()) parts.add(value);
        }
        if (parts.size() == 1) {
            for (String field : List.of("colorId", "sizeId", "setSpecId", "specKey")) {
                String value = Objects.toString(line.get(field), "");
                if (!value.isBlank()) parts.add(value);
            }
        }
        return String.join(" · ", parts);
    }

    static LocalDate dateValue(Object value) {
        return value == null || value.toString().isBlank() ? null : LocalDate.parse(value.toString());
    }

    private static void updateQuantity(Map<String,Object> line, int quantity) {
        line.put("quantity", quantity);
        // 保留原单价，仅按已审核数量乘以原单价重算两位小数的行金额。
        if (line.get("unitPrice") != null) {
            BigDecimal price = new BigDecimal(line.get("unitPrice").toString());
            line.put("processingAmount", price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP));
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String,Object> map(Object raw) {
        return raw instanceof Map<?,?> ? (Map<String,Object>) raw : null;
    }

    static List<Map<String,Object>> maps(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        return list.stream().map(OrderAdjustmentSource::map).filter(Objects::nonNull).toList();
    }
}
