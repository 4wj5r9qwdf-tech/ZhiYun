/*
 * 文件版本：1.0.0
 * 文件用途：按订单读取生产计划工作台。
 * 功能目的：汇总承接、用料、到料、排期及外协并定位原单。
 * 设计思路：先按来源及员工权限确定订单，再限制各分项查询。
 * 实现方法：使用同一只读快照分页和查关联单据，以白名单组装响应。
 * 关键约束：两类来源使用各自外键，禁止价格和无凭据的实收进入响应。
 * 依赖与引用：Docs/规划/系统与流程/生产流程规划.md §3.5–3.6；ProductionWorkbenchProjection。
 * 初始开发人员：JY
 * 当前责任人：JY
 * 初始开发时间：2026-12-21
 * 最近修改时间：2026-12-21
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261221-生产计划工作台。
 * 测试人员：待确认（Codex 自动化验证）
 * 最近测试时间：2026-12-21
 * 测试范围与记录位置：ProductionWorkbenchTest；Docs/功能任务/ZY-ERP-20261207-生产计划.md。
 * 测试状态：以隔离验证记录为准。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.core.domain.R;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.SelfOrderProductionSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.dromara.web.controller.ProductionWorkbenchProjection.*;

@RestController
@RequestMapping("/production/workbench")
@SaCheckPermission("production:plan:list")
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
@RequiredArgsConstructor
public class ProductionWorkbenchController {
    static final String CUSTOMER = "CUSTOMER_ORDER";
    static final String SELF = "SELF_ORDER";
    private static final String DEMAND_PERMISSION = "order:material-demand-plan:list";
    private static final String OUTPUT_NO = "CASE WHEN p.plan_no LIKE 'PP%' THEN 'TP'||substr(p.plan_no,3) ELSE 'TP-'||p.plan_no END";
    private static final String PLAN_PO = """
        (p.po_number=? OR EXISTS (
            SELECT 1 FROM jsonb_array_elements(NULLIF(p.document->'groups','null'::jsonb)) g
            WHERE g->>'poNumber'=?))
        """;
    private static final String PLAN = """
        SELECT p.id::text AS id,COALESCE(p.order_id,p.self_order_id)::text AS "orderId",
            CASE WHEN p.self_order_id IS NULL THEN 'CUSTOMER_ORDER' ELSE 'SELF_ORDER' END AS "sourceType",
            p.plan_no AS "planNo",%s AS "outputNo",p.status,p.revision,p.order_revision AS "orderRevision",
            p.selected_demand_id::text AS "selectedDemandId",p.document #>> '{demandBasis,id}' AS "basisDemandId",
            p.po_number AS "poNumber",p.delivery_index AS "deliveryIndex",p.document::text AS document
        FROM biz_production_plan p WHERE p.deleted_at IS NULL AND (
        """.formatted(OUTPUT_NO);
    private final JdbcTemplate jdbc;
    private final CategoryAccessService categoryAccess;

    R<Map<String,Object>> list(String keyword,String sourceType,String poNumber,int page,int size) {
        return list(keyword,sourceType,poNumber,page,size,"");
    }

    @GetMapping
    public R<Map<String,Object>> list(@RequestParam(defaultValue="") String keyword,
                                     @RequestParam(defaultValue="") String sourceType,
                                     @RequestParam(defaultValue="") String poNumber,
                                     @RequestParam(defaultValue="1") int page,
                                     @RequestParam(defaultValue="20") int size,
                                     @RequestParam(defaultValue="") String focus) {
        String source = sourceType.trim();
        checkSource(source,true);
        var args = new ArrayList<Object>();
        var sources = new ArrayList<String>();
        if (!SELF.equals(source)) sources.add(sourceQuery(false,args));
        if (!CUSTOMER.equals(source) && StpUtil.hasPermission(SelfOrderProductionSource.LIST_PERMISSION)) {
            sources.add(sourceQuery(true,args));
        }
        if (sources.isEmpty()) return R.ok(Map.of("rows",List.of(),"total",0));
        String selection = " FROM (" + String.join(" UNION ALL ",sources) + ") o WHERE true\n";
        String po = poNumber.trim();
        if (!po.isEmpty()) {
            // 旧 PO 退出现行订单后，仍能按投产快照检索其历史。
            selection += """
                AND o."sourceType"='CUSTOMER_ORDER' AND (
                    EXISTS (SELECT 1 FROM jsonb_array_elements(NULLIF(o.document::jsonb->'pos','null'::jsonb)) x
                        WHERE x->>'number'=?)
                    OR EXISTS (SELECT 1 FROM biz_production_plan p WHERE p.order_id=o.id::bigint
                        AND p.deleted_at IS NULL AND %s))
                """.formatted(PLAN_PO);
            args.addAll(List.of(po,po,po));
        }
        if (!keyword.isBlank()) {
            String match = "%" + keyword.trim() + "%";
            // 搜索白名单字段，避免通过命中数间接推断订单价格或备注。
            selection += """
                AND (o."orderNo" ILIKE ? OR o.document::jsonb->>'customerName' ILIKE ?
                    OR o.document::jsonb->>'companyName' ILIKE ? OR o.document::jsonb->>'batch' ILIKE ?
                    OR EXISTS (SELECT 1 FROM jsonb_array_elements(NULLIF(o.document::jsonb->'pos','null'::jsonb)) x
                        WHERE x->>'number' ILIKE ?)
                    OR EXISTS (SELECT 1 FROM biz_production_plan p WHERE p.deleted_at IS NULL
                        AND ((o."sourceType"='CUSTOMER_ORDER' AND p.order_id=o.id::bigint)
                            OR (o."sourceType"='SELF_ORDER' AND p.self_order_id=o.id::bigint))
                        AND (p.plan_no ILIKE ? OR %s ILIKE ? OR p.po_number ILIKE ?
                            OR EXISTS (SELECT 1 FROM jsonb_array_elements(NULLIF(p.document->'groups','null'::jsonb)) g
                                WHERE g->>'poNumber' ILIKE ?))))
                """.formatted(OUTPUT_NO);
            args.addAll(java.util.Collections.nCopies(9,match));
        }
        Long total = jdbc.queryForObject("SELECT count(*)" + selection,Long.class,args.toArray());
        int limit = Math.clamp(size,1,100);
        if (!List.of("","pending","demand","arrival","schedule","late","review","risk").contains(focus))
            throw new ServiceException("未知工作台待办类型");
        long offset=(Math.max(page,1)-1L)*limit;
        var result=new ArrayList<Map<String,Object>>();
        boolean demandVisible=StpUtil.hasPermission(DEMAND_PERMISSION);
        // 风险依赖跨单核算和授权范围，按同一只读快照分批过滤后分页，避免只过滤当前页。
        long matches=0;
        int chunk=focus.isEmpty()?limit:100;
        for (long start=focus.isEmpty()?offset:0;start<total;start+=chunk) {
            var params=new ArrayList<>(args);
            params.add(chunk);
            params.add(start);
            var orders=jdbc.queryForList("SELECT o.*"+selection+"""
                 ORDER BY o."updatedAt" DESC,o.id::bigint DESC,o."sourceType" LIMIT ? OFFSET ?
                """,params.toArray());
            var related=related(orders);
            for (var order:orders) {
                var key=key(order);
                var detail=project(order,related.plans().getOrDefault(key,List.of()),
                    related.work().getOrDefault(key,List.of()),related.demands().getOrDefault(key,List.of()),null,po,demandVisible);
                if (!focus.isEmpty() && (!matchesFocus(detail,focus) || matches++<offset)) continue;
                if (result.size()<limit) result.add(detail);
            }
            if (focus.isEmpty()) break;
        }
        return R.ok(Map.of("rows",result.stream().map(item->item.get("order")).toList(),"total",focus.isEmpty()?total:matches));
    }

    @GetMapping("/{sourceType}/{orderId}")
    public R<Map<String,Object>> detail(@PathVariable String sourceType,@PathVariable long orderId,
                                       @RequestParam(required=false) Long planId,
                                       @RequestParam(defaultValue="") String poNumber) {
        checkSource(sourceType,false);
        var args = new ArrayList<Object>();
        String select = sourceQuery(SELF.equals(sourceType),args);
        args.add(orderId);
        var rows = jdbc.queryForList(select + " AND o.id=?",args.toArray());
        if (rows.isEmpty()) throw new ServiceException("来源订单不存在或超出访问范围");
        var order = rows.getFirst();
        var key = key(order);
        var related = related(rows);
        return R.ok(project(order,related.plans().getOrDefault(key,List.of()),related.work().getOrDefault(key,List.of()),
            related.demands().getOrDefault(key,List.of()),planId==null ? null : planId.toString(),poNumber.trim(),
            StpUtil.hasPermission(DEMAND_PERMISSION)));
    }

    private static void checkSource(String source,boolean allowAll) {
        if (CUSTOMER.equals(source) || SELF.equals(source) || (allowAll && source.isEmpty())) return;
        throw new ServiceException("订单来源类型无效");
    }

    /** 客户订单沿用生产计划的裁剪读取权限，自主订单额外执行原单维护人／审核人范围。 */
    private static String sourceQuery(boolean self,List<Object> args) {
        String table = self ? "biz_self_order" : "biz_customer_order";
        String fk = self ? "self_order_id" : "order_id";
        String reversalType = self ? "self_order_unapprove" : "customer_order_unapprove";
        String sourceType = self ? SELF : CUSTOMER;
        String targetDate = self ? "o.target_date::text" : "NULL::text";
        String reversal = """
            EXISTS (SELECT 1 FROM biz_document_reversal_request r
                WHERE r.business_type='%s' AND r.business_id=o.id AND r.state='pending')
            """.formatted(reversalType);
        String sql = """
            SELECT '%s' AS "sourceType",o.id::text AS id,o.order_no AS "orderNo",o.status,o.revision,
                o.updated_at AS "updatedAt",o.document::text AS document,%s AS "targetDate",
                %s AS "reversalPending"
            FROM %s o WHERE ((o.status='approved' AND NOT %s) OR EXISTS (
                SELECT 1 FROM biz_production_plan p WHERE p.%s=o.id AND p.deleted_at IS NULL))
            """.formatted(sourceType,targetDate,reversal,table,reversal,fk);
        if (!self) return sql;
        var access = SelfOrderProductionSource.access();
        args.add(access.userId());
        args.add(access.all());
        return sql + " AND (o.created_by=? OR ?)";
    }

    /** 以当前可见页的来源主键批量读取，所有关联先校验来源，再从原单快照投影。 */
    private Related related(List<Map<String,Object>> orders) {
        var customer = ids(orders,CUSTOMER);
        var self = ids(orders,SELF);
        if (customer.isEmpty() && self.isEmpty()) return new Related(Map.of(),Map.of(),Map.of());
        var bind = new ArrayList<Object>();
        var predicates = new ArrayList<String>();
        if (!customer.isEmpty()) {
            predicates.add("p.order_id IN (" + placeholders(customer.size()) + ")");
            bind.addAll(customer);
        }
        if (!self.isEmpty()) {
            predicates.add("p.self_order_id IN (" + placeholders(self.size()) + ")");
            bind.addAll(self);
        }
        var plans = jdbc.queryForList(PLAN + String.join(" OR ",predicates) + ") ORDER BY p.id DESC",bind.toArray());
        var groupedPlans = new HashMap<Source,List<Map<String,Object>>>();
        for (var plan : plans) groupedPlans.computeIfAbsent(
            new Source(text(plan,"sourceType"),text(plan,"orderId")),ignored -> new ArrayList<>()).add(plan);
        var work=new HashMap<Source,List<Map<String,Object>>>();
        var demands=new HashMap<Source,List<Map<String,Object>>>();
        // 先以原单权限限定 ID，再按来源分组，避免两类订单同号时互相串单。
        for (String type:List.of(CUSTOMER,SELF)) {
            var ids=SELF.equals(type)?self:customer;
            if (ids.isEmpty()) continue;
            String fk=SELF.equals(type)?"self_order_id":"order_id";
            work.putAll(byOrder(work(ids,fk),type));
            if (StpUtil.hasPermission(DEMAND_PERMISSION)) demands.putAll(byOrder(demands(ids,fk),type));
        }
        return new Related(groupedPlans,work,demands);
    }

    private List<Map<String,Object>> work(List<Long> ids,String fk) {
        return jdbc.queryForList("""
            SELECT w.id::text AS id,w.%1$s::text AS "orderId",w.plan_id::text AS "planId",w.work_no AS "workNo",
                   w.kind,w.order_based AS "orderBased",w.revision,w.updated_at AS "savedAt",
                   CASE WHEN w.legacy_material_snapshot IS NOT NULL AND NOT jsonb_exists(w.document,'materialPlan')
                        THEN (w.document || jsonb_build_object('materialPlan',w.legacy_material_snapshot))::text
                        ELSE w.document::text END AS document
            FROM biz_production_work w LEFT JOIN biz_production_plan p
                ON p.id=w.plan_id AND p.%1$s=w.%1$s AND p.deleted_at IS NULL
            WHERE w.%1$s IN (%2$s)
              AND ((w.order_based AND w.kind='arrival' AND w.plan_id IS NULL) OR p.id IS NOT NULL)
            ORDER BY w.id
            """.formatted(fk,placeholders(ids.size())),ids.toArray());
    }

    private List<Map<String,Object>> demands(List<Long> ids,String fk) {
        // 统一需求原单按整单物料分类授权，工作台也不能通过只显示单号绕过分类范围。
        StringBuilder sql = new StringBuilder("""
            SELECT d.id::text AS id,d.%1$s::text AS "orderId",d.plan_no AS "planNo",
                (SELECT count(*) FROM biz_material_demand_plan other WHERE other.%1$s=d.%1$s
                  AND other.deleted_at IS NULL AND other.output_plan_id IS NOT NULL) AS "outputCount",
                d.output_plan_id::text AS "planId",d.status,d.calculation_status AS "calculationStatus",
                EXISTS(SELECT 1 FROM biz_document_reversal_request r WHERE r.business_id=d.id AND r.business_type='material_demand_plan_unapprove' AND r.state='pending') AS "reversalPending",
                COALESCE(d.document->>'calculationSource',CASE WHEN d.output_plan_id IS NULL THEN 'order' ELSE 'plan' END)
                    AS "calculationSource",
                COALESCE(NULLIF((SELECT jsonb_agg(DISTINCT i.po_number) FROM biz_material_demand_plan_item i
                    WHERE i.plan_id=d.id),'[null]'::jsonb),jsonb_path_query_array(d.document,'$.pos[*].number'))::text AS pos
            FROM biz_material_demand_plan d LEFT JOIN biz_production_plan p
                ON p.id=d.output_plan_id AND p.%1$s=d.%1$s AND p.deleted_at IS NULL
            WHERE d.deleted_at IS NULL AND (d.output_plan_id IS NULL OR p.id IS NOT NULL) AND d.%1$s IN (%2$s)
                AND NOT EXISTS (SELECT 1 FROM biz_material_demand_plan_item i WHERE i.plan_id=d.id AND NOT (
                    (i.category_id IS NULL AND ?) OR EXISTS (SELECT 1 FROM base_category c WHERE c.category_id=i.category_id AND
            """.formatted(fk,placeholders(ids.size())));
        var args = new ArrayList<Object>(ids);
        var userId = LoginHelper.getUserId();
        args.add(userId!=null && LoginHelper.isSuperAdmin(userId));
        categoryAccess.appendScope(sql,args,"c.category_id",categoryAccess.scope());
        sql.append("))) ORDER BY d.id DESC");
        return jdbc.queryForList(sql.toString(),args.toArray());
    }

    private static List<Long> ids(List<Map<String,Object>> orders,String sourceType) {
        return orders.stream().filter(order -> sourceType.equals(text(order,"sourceType")))
            .map(order -> Long.valueOf(text(order,"id"))).toList();
    }

    private static String placeholders(int size) {
        return String.join(",",java.util.Collections.nCopies(size,"?"));
    }

    private static Map<Source,List<Map<String,Object>>> byOrder(List<Map<String,Object>> rows,String type) {
        return rows.stream().collect(Collectors.groupingBy(row -> new Source(type,text(row,"orderId"))));
    }

    private static Source key(Map<String,Object> order) {
        return new Source(text(order,"sourceType"),text(order,"id"));
    }

    private record Source(String type,String id) {}
    private record Related(Map<Source,List<Map<String,Object>>> plans,Map<Source,List<Map<String,Object>>> work,
                           Map<Source,List<Map<String,Object>>> demands) {}
}
