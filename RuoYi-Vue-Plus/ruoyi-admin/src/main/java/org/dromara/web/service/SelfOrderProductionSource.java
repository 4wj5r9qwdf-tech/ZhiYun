/*
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 文件版本：1.0.0
 * 文件用途：把自主订单审核快照转换为统一投产承接范围。
 * 功能目的：按原规格及实际生产子款隔离承接数量。
 * 设计思路：使用原订单快照和有效投产占用，禁止按当前配套档案补挂历史配套。
 * 实现方法：提供来源查询和承接候选；写操作由调用事务先锁来源订单再锁计划。
 * 关键约束：承接数不含加放；子款件数与原订单套数分别留痕；不读取价格。
 * 依赖与引用：ProductionPlanController；订单调整自主规格键；生产协同规划第 51 至 53 题。
 * 当前责任人：JY
 * 测试状态：随统一投产隔离回归。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.dromara.web.service.OrderAdjustmentSource.maps;

public final class SelfOrderProductionSource {
    public static final String SCOPE = "self";
    public static final String LIST_PERMISSION = "order:self-order:list";
    private static final String APPROVED = """
        o.status='approved' AND NOT EXISTS (SELECT 1 FROM biz_document_reversal_request r
            WHERE r.business_type='self_order_unapprove' AND r.business_id=o.id AND r.state='pending')
        """;

    private SelfOrderProductionSource() {}

    public record Access(Long userId,boolean all) {}

    public static Access access() {
        StpUtil.checkPermission(LIST_PERMISSION);
        return new Access(LoginHelper.getUserId(), LoginHelper.isSuperAdmin() || StpUtil.hasPermission("order:self-order:review"));
    }

    /** 计划历史仍按原单范围鉴权，取消后的原单状态不影响回读。 */
    public static void requireAccess(JdbcTemplate jdbc,long orderId) {
        var access=access();
        var allowed=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_self_order WHERE id=? AND (created_by=? OR ?))
            """,Boolean.class,orderId,access.userId(),access.all());
        if (!Boolean.TRUE.equals(allowed)) throw new ServiceException("自主订单不存在或不可访问");
    }

    public static Map<String,Object> options(JdbcTemplate jdbc, String keyword, int page) {
        var access=access();
        String from = " FROM biz_self_order o WHERE " + APPROVED + """
            AND (o.created_by=? OR ?)
            AND (o.order_no ILIKE ? OR o.document->>'companyName' ILIKE ? OR o.document->>'batch' ILIKE ?)
            """;
        String match = "%" + keyword.trim() + "%";
        Long total = jdbc.queryForObject("SELECT count(*)" + from, Long.class, access.userId(),access.all(),match,match,match);
        var rows = jdbc.queryForList("""
            SELECT 'SELF_ORDER' AS "sourceType",o.id::text AS "sourceOrderId",o.order_no AS "orderNo",
                   o.document->>'companyName' AS "companyName",o.target_date::text AS "targetDate",
                   o.document->>'batch' AS batch
            """ + from + " ORDER BY o.id DESC LIMIT 15 OFFSET ?", access.userId(),access.all(),match,match,match,(Math.max(page,1)-1L)*15);
        return Map.of("rows", rows, "total", total);
    }

    /** 分开读取在途申请，等待订单锁期间提交的申请也必须阻止承接。 */
    public static Map<String,Object> read(JdbcTemplate jdbc, long orderId, boolean lock) {
        var access=access();
        var rows = jdbc.queryForList("""
            SELECT order_no,revision,status,target_date::text,company_id::text,document::text
            FROM biz_self_order WHERE id=? AND (created_by=? OR ?)
            """ + (lock ? " FOR UPDATE" : ""), orderId,access.userId(),access.all());
        if (rows.isEmpty()) throw new ServiceException("自主订单不存在或不可访问");
        var order = rows.getFirst();
        var valid = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM biz_self_order o WHERE o.id=? AND "
            + APPROVED + ")", Boolean.class, orderId);
        if (!"approved".equals(order.get("status")) || !Boolean.TRUE.equals(valid)) {
            throw new ServiceException("请选择已审核且未处于反审核审批中的自主订单");
        }
        return order;
    }

    /** 撤销旧计划不受订单当前状态限制，否则异常历史不能释放承接。 */
    public static void lock(JdbcTemplate jdbc, long orderId) {
        jdbc.queryForObject("SELECT id FROM biz_self_order WHERE id=? FOR UPDATE", Long.class, orderId);
    }

    /** 自主订单只有订单范围。原单的“生产批次”是文本资料，不能作为承接批次或投产单号。 */
    public static Map<String,Object> group(JdbcTemplate jdbc, long orderId, Long except, Map<String,Object> order) {
        var scheduled = jdbc.queryForList("""
            SELECT g.doc::text AS document FROM biz_production_plan p
            CROSS JOIN LATERAL jsonb_array_elements(p.document->'groups') g(doc)
            WHERE p.self_order_id=? AND p.status<>'cancelled' AND p.deleted_at IS NULL AND p.id<>?
            """, orderId, except==null ? 0L : except);
        var used = new HashMap<String,Long>();
        for (var other : scheduled) {
            for (var line : maps(JsonUtils.parseMap(text(other,"document")).get("lines"))) {
                used.merge(text(line,"lineKey"), quantity(line,"committed"), Long::sum);
            }
        }

        var document = JsonUtils.parseMap(text(order,"document"));
        var lines = new ArrayList<Map<String,Object>>();
        var invalidSpecs = new ArrayList<String>();
        var orderKeys = new HashSet<String>();
        for (var line : maps(document.get("lines"))) {
            String styleId = text(line,"styleId");
            String specKey = text(line,"specKey");
            String originalKey = styleId + ":" + Objects.toString(line.get("specKey"), text(line,"skuId"));
            long ordered = quantity(line,"quantity");
            if (styleId.isBlank() || originalKey.equals(styleId+":") || ordered<=0 || !orderKeys.add(originalKey)) {
                throw new ServiceException("自主订单规格无法唯一识别，请先核对原单");
            }
            int previousCount = lines.size();
            switch (text(line,"productionMode")) {
                case "single", "combined" -> lines.add(wholeLine(line, originalKey, specKey, ordered, used));
                case "separate" -> addComponentLines(lines, line, originalKey, ordered, used);
                // 早期独立规格的键可识别单款。生产方式未知的套装不推断为独立款。
                default -> {
                    if (specKey.startsWith("single:")) lines.add(wholeLine(line, originalKey, specKey, ordered, used));
                }
            }
            // 缺少可信配套的历史行不能算作已全部承接，也不可按今天的档案推测。
            if (lines.size()==previousCount) invalidSpecs.add(originalKey);
        }
        var result = new LinkedHashMap<String,Object>();
        if (!invalidSpecs.isEmpty()) result.put("invalidSpecs",invalidSpecs);
        result.put("sourceType", "SELF_ORDER");
        result.put("sourceOrderId", Long.toString(orderId));
        result.put("orderNo", order.get("order_no"));
        result.put("orderRevision", order.get("revision"));
        result.put("companyId", order.get("company_id"));
        result.put("companyName", text(document,"companyName"));
        result.put("targetDate", text(order,"target_date"));
        result.put("batch", text(document,"batch"));
        result.put("dueDate", text(order,"target_date"));
        result.put("scopeKey", SCOPE);
        result.put("poNumber", null);
        result.put("deliveryIndex", null);
        result.put("supply", "purchase");
        result.put("lines", lines);
        return result;
    }

    private static Map<String,Object> wholeLine(Map<String,Object> line, String key, String specKey, long ordered,
                                                Map<String,Long> used) {
        var result = quantities(key,key,ordered,used);
        for (String field : List.of("styleId","styleCode","styleName","specKey","skuId","skuCode","colorName","sizeName","productionMode")) {
            result.put(field,text(line,field));
        }
        if (specKey.startsWith("set:")) {
            result.put("setSpecId",specKey.substring("set:".length()));
            result.put("setSpecColorName",line.get("colorName"));
            result.put("setSpecSizeName",line.get("sizeName"));
            result.put("children",maps(line.get("configuration")).stream().map(SelfOrderProductionSource::componentSpec).toList());
        } else {
            var parts = specKey.split(":",-1);
            if (parts.length==3) {
                result.put("colorId",parts[1]);
                result.put("sizeId",parts[2]);
            }
            result.put("productionMode","single");
        }
        result.put("productionGroupKey",text(line,"styleId"));
        return result;
    }

    /** 每个子款独立承接，保留套装原规格和每套件数以便后续按实绩汇总配套。 */
    private static void addComponentLines(List<Map<String,Object>> lines, Map<String,Object> set, String key, long ordered,
                                          Map<String,Long> used) {
        var configuration = maps(set.get("configuration"));
        var identifiers = new HashSet<String>();
        for (var child : configuration) {
            if (text(child,"childId").isBlank() || text(child,"colorId").isBlank() || text(child,"sizeId").isBlank()
                || quantity(child,"quantity")<=0 || !identifiers.add(text(child,"childId"))) return;
        }
        for (var child : configuration) {
            String childId = text(child,"childId");
            long units = quantity(child,"quantity");
            var result = quantities(key+":child:"+childId,key,Math.multiplyExact(ordered,units),used);
            result.putAll(componentSpec(child));
            result.remove("quantity");
            result.put("productionMode","single");
            result.put("productionGroupKey",text(set,"styleId")+":child:"+childId);
            result.put("setStyleId",text(set,"styleId"));
            result.put("setStyleName",text(set,"styleName"));
            result.put("setSpecKey",text(set,"specKey"));
            result.put("unitsPerSet",units);
            lines.add(result);
        }
    }

    private static Map<String,Object> quantities(String key, String sourceKey, long ordered, Map<String,Long> used) {
        long available = Math.max(0,ordered-used.getOrDefault(key,0L));
        var result = new LinkedHashMap<String,Object>();
        result.put("lineKey",key);
        result.put("sourceLineKey",sourceKey);
        result.put("ordered",ordered);
        result.put("batchQuantity",ordered);
        result.put("available",available);
        result.put("orderAvailable",available);
        return result;
    }

    private static Map<String,Object> componentSpec(Map<String,Object> child) {
        var result = new LinkedHashMap<String,Object>();
        result.put("styleId",text(child,"childId"));
        result.put("styleCode",text(child,"childCode"));
        result.put("styleName",Objects.toString(child.get("childName"),text(child,"childLabel")));
        for (String field : List.of("colorId","colorName","sizeId","sizeName","quantity")) result.put(field,child.get(field));
        return result;
    }

    /** 候选与回读使用同一个只读查询。拆分子款不能借用父套装 SKU。 */
    public static void supplementSkus(JdbcTemplate jdbc,List<Map<String,Object>> groups) {
        var rows=new ArrayList<Map<String,Object>>();
        var displayLines=new ArrayList<Map<String,Object>>();
        for (var group:groups) {
            for (var line:maps(group.get("lines"))) {
                if (!text(line,"skuId").isBlank() || !text(line,"skuCode").isBlank() || text(line,"specKey").isBlank()
                    || line.containsKey("unitsPerSet")) continue;
                var row=new LinkedHashMap<String,Object>();
                row.put("styleId",line.get("styleId"));
                row.put("specKey",line.get("specKey"));
                row.put("configuration",maps(line.get("children")).stream().map(child -> {
                    var spec=new LinkedHashMap<String,Object>();
                    spec.put("childId",child.get("styleId"));
                    for (String field:List.of("colorId","sizeId","quantity")) spec.put(field,child.get(field));
                    return spec;
                }).toList());
                rows.add(row);
                displayLines.add(line);
            }
        }
        SelfOrderSkuDisplay.supplement(jdbc,new CategoryAccessService(jdbc),rows);
        for (int i=0;i<rows.size();i++) {
            if (rows.get(i).containsKey("supplementedSku")) displayLines.get(i).put("supplementedSku",rows.get(i).get("supplementedSku"));
        }
    }

    private static long quantity(Map<String,Object> row, String field) {
        return row.get(field) instanceof Number value ? value.longValue() : 0;
    }

    private static String text(Map<String,Object> row, String field) {
        return Objects.toString(row.get(field),"");
    }
}
