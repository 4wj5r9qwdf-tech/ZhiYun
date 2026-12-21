/*
 * 文件版本：1.0.1
 * 文件用途：保留反审核前已生效的订单交期，并约束反审后普通保存。
 * 功能目的：支持无下游的数量修订，阻止普通草稿编辑绕过正式改期。
 * 设计思路：反审核生效前按原单修订固化交期，客户 PO 与批次使用业务编号和稳定键。
 * 实现方法：比较后续草稿与最新反审快照，只锁定日期和日期适用范围。
 * 关键约束：反审和普通保存均持有原单锁，目的地、数量、规格配套等字段不参与有键批次的日期比较。
 * 依赖与引用：sql/公共订单调整_20261219.sql；Docs/规划/专项功能/自产与订单协同/03-订单与生产需求管理.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-19
 * 当前责任人：JY
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261219-公共订单调整，保护反审核前已审交期，兼容旧版分批 PO 快照。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：OrderApprovedScheduleTest、OrderAdjustmentContractTest。
 */
package org.dromara.web.service;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.dromara.web.service.OrderAdjustmentSource.Type;

public final class OrderApprovedSchedule {
    private static final String DELIVERY_KEY = "batchKey";

    private OrderApprovedSchedule() {}

    /** 在订单行锁内生成旧批次稳定键、写已审日期快照；传入文档随反审核一起写回。 */
    public static void captureCustomer(JdbcTemplate jdbc, long orderId, int revision, Map<String,Object> document) {
        var snapshot = new ArrayList<Map<String,Object>>();
        for (var po : OrderAdjustmentSource.maps(document.get("pos"))) {
            var saved = new LinkedHashMap<String,Object>();
            saved.put("number", po.get("number"));
            var batches = new ArrayList<Batch>();
            var used = new HashSet<String>();
            for (var delivery : OrderAdjustmentSource.maps(po.get("deliveries"))) {
                String key = clean(delivery.get(DELIVERY_KEY));
                // 历史批次无稳定键，首次反审时分配；此后即使日期、目的地相同也能按原记录定位。
                if (key.isEmpty() || !used.add(key)) {
                    key = UUID.randomUUID().toString();
                    used.add(key);
                    delivery.put(DELIVERY_KEY, key);
                }
                batches.add(batch(delivery));
            }
            // 订单口径算料使用 PO 默认交期，即使该 PO 已安排分批交付也须固化它。
            saved.put("due", clean(po.get("due")));
            saved.put("deliveries", batches);
            snapshot.add(saved);
        }
        jdbc.update("""
            INSERT INTO biz_order_approved_schedule(source_type,order_id,order_revision,schedule,created_by)
            VALUES ('CUSTOMER_ORDER',?,?,?::jsonb,?)
            ON CONFLICT (source_type,order_id,order_revision) DO NOTHING
            """, orderId, revision, JsonUtils.toJsonString(Map.of("pos", snapshot)), LoginHelper.getUserId());
    }

    /** 直接反审和流程反审均在目标行仍是已审核状态时按修订固化自主订单目标日期。 */
    static void captureSelf(JdbcTemplate jdbc, long id, int revision) {
        jdbc.update("""
            INSERT INTO biz_order_approved_schedule(source_type,order_id,order_revision,schedule,created_by)
            SELECT 'SELF_ORDER',id,revision,jsonb_build_object('targetDate',target_date),?
            FROM biz_self_order WHERE id=? AND revision=? AND status='approved'
            ON CONFLICT (source_type,order_id,order_revision) DO NOTHING
            """, LoginHelper.getUserId(), id, revision);
    }

    /** 已审 PO 和交付范围须保留原承诺日期，批次重排按键识别，不比较数量或其他可编辑内容。 */
    public static void verifyCustomerSave(JdbcTemplate jdbc, long orderId, Map<String,Object> document) {
        var snapshot = latest(jdbc, Type.CUSTOMER_ORDER, orderId);
        if (snapshot == null) return;
        var originalPos = byNumber(snapshot);
        var currentPos = byNumber(document);
        if (!originalPos.keySet().equals(currentPos.keySet())) throw dateLocked("已审 PO 范围");
        // 旧版分批快照未保存默认交期。沿用行锁内原单当前持久化值，防止本次普通保存改写。
        var legacyPos = Map.<String,Map<String,Object>>of();
        if (originalPos.values().stream().anyMatch(po -> !po.containsKey("due"))) {
            String saved = jdbc.queryForObject("SELECT document::text FROM biz_customer_order WHERE id=?", String.class, orderId);
            legacyPos = byNumber(JsonUtils.parseMap(saved));
        }
        for (var entry : originalPos.entrySet()) {
            var originalPo = entry.getValue();
            var currentPo = currentPos.get(entry.getKey());
            var dueSource = originalPo.containsKey("due") ? originalPo : legacyPos.get(entry.getKey());
            if (dueSource == null || !clean(dueSource.get("due")).equals(clean(currentPo.get("due"))))
                throw dateLocked("PO " + originalPo.get("number") + " 的已审默认交期");
            var originals = OrderAdjustmentSource.maps(originalPo.get("deliveries")).stream()
                .map(doc -> new Batch(clean(doc.get("key")), clean(doc.get("date")), clean(doc.get("destination")),
                    clean(doc.get("countryCode")), clean(doc.get("regionId")))).toList();
            var current = OrderAdjustmentSource.maps(currentPo.get("deliveries"));
            if (originals.size() != current.size()) throw dateLocked("PO " + originalPo.get("number") + " 的已审交付批次");
            verifyBatches(originals, current, "PO " + originalPo.get("number") + " 的已审交付批次");
        }
    }

    public static void verifySelfSave(JdbcTemplate jdbc, long id, Object targetDate) {
        var snapshot = latest(jdbc, Type.SELF_ORDER, id);
        if (snapshot != null && !clean(snapshot.get("targetDate")).equals(clean(targetDate))) throw dateLocked("已审目标完工日");
    }

    /** 匹配显式稳定键后，剩余的旧客户端数据可按相同日期和原目的地回配。 */
    private static void verifyBatches(List<Batch> before, List<Map<String,Object>> after, String label) {
        var unmatched = new LinkedHashMap<String,Batch>();
        for (var item : before) unmatched.put(item.key, item);
        var missingKey = new ArrayList<Map<String,Object>>();
        for (var delivery : after) {
            var current = batch(delivery);
            if (current.key.isEmpty()) {
                missingKey.add(delivery);
                continue;
            }
            var approved = unmatched.remove(current.key);
            if (approved == null || !approved.date.equals(current.date)) throw dateLocked(label);
        }
        for (var delivery : missingKey) {
            var current = batch(delivery);
            // 无键时须按实际日期及原目的地定位，而非按数组下标猜测。等价同日同地点批次可互换。
            var approved = unmatched.values().stream()
                .filter(candidate -> candidate.date.equals(current.date)
                    && (before.size() == 1 || candidate.sameDestination(current))).findFirst().orElse(null);
            if (approved == null) throw dateLocked(label);
            unmatched.remove(approved.key);
            delivery.put(DELIVERY_KEY, approved.key);
        }
    }

    private static Map<String,Map<String,Object>> byNumber(Map<String,Object> document) {
        var byNumber = new LinkedHashMap<String,Map<String,Object>>();
        for (var po : OrderAdjustmentSource.maps(document.get("pos"))) {
            String number = clean(po.get("number")).toLowerCase(Locale.ROOT);
            if (number.isEmpty() || byNumber.putIfAbsent(number, po) != null) throw dateLocked("已审 PO 范围");
        }
        return byNumber;
    }

    private static Batch batch(Map<String,Object> delivery) {
        var place = OrderAdjustmentSource.map(delivery.get("destinationRegion"));
        return new Batch(clean(delivery.get(DELIVERY_KEY)), clean(delivery.get("date")), clean(delivery.get("destination")),
            place == null ? "" : clean(place.get("countryCode")), place == null ? "" : clean(place.get("regionId")));
    }

    private record Batch(String key, String date, String destination, String countryCode, String regionId) {
        boolean sameDestination(Batch other) {
            return destination.equals(other.destination) && countryCode.equals(other.countryCode) && regionId.equals(other.regionId);
        }
    }

    private static Map<String,Object> latest(JdbcTemplate jdbc, Type type, long id) {
        var snapshots = jdbc.queryForList("""
            SELECT schedule::text FROM biz_order_approved_schedule
            WHERE source_type=? AND order_id=? ORDER BY order_revision DESC LIMIT 1
            """, String.class, type.name(), id);
        return snapshots.isEmpty() ? null : JsonUtils.parseMap(snapshots.getFirst());
    }

    private static String clean(Object value) {
        return Objects.toString(value, "").strip();
    }

    private static ServiceException dateLocked(String scope) {
        return new ServiceException(scope + "不能通过反审核后的普通保存修改。请保留已审交期并重新审核，改期请发起订单调整单");
    }
}
