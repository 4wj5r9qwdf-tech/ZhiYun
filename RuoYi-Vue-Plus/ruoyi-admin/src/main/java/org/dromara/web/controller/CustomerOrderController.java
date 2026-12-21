/*
 * 修改标记：ZY-ERP-20261221-统一投产，隔离客户与自主订单来源
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件用途：为织云 ERP 的客户订单接口提供服务端 HTTP 接口。
 * 文件版本：1.0.3
 * 功能目的：为织云 ERP 的客户订单接口提供服务端 HTTP 接口。
 * 设计思路：控制器承接请求契约和权限入口，业务流程由服务层承载；写操作维护事务与审计。
 * 实现方法：校验参数和权限范围后调用服务/持久层，并通过项目统一响应返回。
 * 关键约束：接口权限、数据范围、异常和审计须与 API 契约一致。
 * 依赖与引用：Docs/API/API文档.md；Docs/规范/开发规范.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 既有测试记录（2026-11-20）：
 *   测试时间：本次整理未执行功能测试
 *   测试人员：本次整理未执行
 *   测试状态：待功能回归；历史测试记录待追溯
 *   测试范围与记录位置：本次为注释/元信息整理；见 Docs/功能任务/ZY-ERP-20261120-既有功能注释整理.md
 * 既有修改标记：ZY-ERP-20261207-订单反审核只检查仍占承接量的生产计划；ZY-ERP-20261217-PR1修复，订单品牌来源与历史快照。
 * 既有生产计划测试记录：见 Docs/功能任务/ZY-ERP-20261207-生产计划.md。
 * 最近修改人员：Codex（整合）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-套装历史配套，保留服务端套装配套，验证独立 PO、重命名、草稿保存及预算重算。
 * 修改标记：ZY-ERP-20261217-自主订单，保存客户订单规格与款式删除互斥。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex（整合）
 * 测试状态：隔离 PostgreSQL 及 Maven 回归通过。
 * 测试范围与记录位置：OutputDemandBomBasisTest、OrderBudgetDemandBasisTest、StyleOrderSnapshotDeletionTest，Maven Surefire 报告。
 */
/*
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，已审核客户订单反审核前检查公共调整状态及有效下游，固化承诺交期。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：OrderAdjustmentContractTest。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.web.service.OrderAdjustmentImpact;
import org.dromara.web.service.OrderAdjustmentService;
import org.dromara.web.service.OrderAdjustmentSource;
import org.dromara.web.service.OrderApprovedSchedule;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.util.*;

/** 客户订单录入、交付分配和审核快照。 / Customer orders, delivery allocations and review snapshots. */
@RestController
@RequestMapping("/order/customer-orders")
@SaCheckPermission("order:customer-order:list")
@RequiredArgsConstructor
public class CustomerOrderController {
    private final JdbcTemplate jdbc;
    private final org.dromara.web.service.CustomerOrderApprovalService approval;
    private final org.dromara.web.service.BusinessApprovalWorkflowService workflows;
    private final org.dromara.web.service.MaterialDemandPlanService demandPlans;
    private final StyleController styles;
    private final StyleBomController boms;
    private final org.dromara.web.service.OrderMaterialCalculation materialCalculation;

    /** 一行款式或子款的颜色尺码数量及供料/加工单价，key 用于 PO 内关联交付分配。 / One style or set-component color-size line; its UUID links delivery allocations. */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    public record Line(UUID key, Long styleId, Long colorId, Long sizeId, Long setSpecId, Integer quantity, String supply, BigDecimal unitPrice, String brandId) {
        public Line(UUID key, Long styleId, Long colorId, Long sizeId, Long setSpecId, Integer quantity, String supply, BigDecimal unitPrice) {
            this(key,styleId,colorId,sizeId,setSpecId,quantity,supply,unitPrice,null);
        }
    }
    /** 一次分批交付安排；allocations 按订单行 UUID 记录本次交付数量。 / One partial-delivery schedule with quantities keyed by order-line UUID. */
    public record Delivery(LocalDate date, String destination, Map<UUID,Integer> allocations, Place destinationRegion, UUID batchKey) {
        public Delivery(LocalDate date, String destination, Map<UUID,Integer> allocations, Place destinationRegion) {
            this(date, destination, allocations, destinationRegion, null);
        }
    }
    /** 一个 PO 的日期、交期、生产下线日、供料覆盖及款式明细。 / One purchase order with schedule, supply override, and style lines. */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    public record Po(String number, LocalDate date, LocalDate due, LocalDate offlineDate, String destination, String remark, String supply, List<Line> lines, List<Delivery> deliveries, Place destinationRegion) {}
    /** 客户订单主单请求；revision 用于并发保护，sources 保存来源快照。 / Customer-order request; revision protects concurrent edits and sources retain provenance. */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    public record Input(Long id, Integer revision, String orderNo, String suggestedCode, Long customerId, Long companyId,
                        Long salesId, Long followerId, LocalDate date, String reference, String destination, String remark, String supply, List<Po> pos, Map<String,String> sources, Place destinationRegion) {}
    /** 订单目的地的国家、末级行政区及开单时名称快照，ID 以字符串传输。 */
    public record Place(String countryCode, String regionId, String countryName, String regionPath, String snapshotKey) {}
    /** 提交、审核或反审核等订单状态操作的版本与原因。 / Order state action with the expected revision and a business reason. */
    public record Action(int revision, String action, String reason) {}
    /** 反审核申请参数；审核流完成前不会直接撤销已审核状态。 / Reversal request; approval must finish before the approved state is reversed. */
    public record ReverseApprovalRequest(Integer revision, String reason) {}
    /** 重新试算需求计划时携带的版本及是否重算标记。 / Version and recalculation flag for a material-demand-plan refresh. */
    public record DemandRequest(Integer revision, Boolean recalculate) {}

    /** 订单角色可检索基础资料，款式选择继续执行人员分类限制。 / Provide order-entry reference data while keeping style choices within the employee category scope. */
    @GetMapping("/options")
    public R<Map<String,Object>> options() {
        var styleCategories = new LinkedHashMap<>(boms.styleCategories().getData());
        @SuppressWarnings("unchecked") var categoryRows = (List<Map<String,Object>>) styleCategories.get("rows");
        String scheme = Objects.toString(styleCategories.get("schemeId"), "");
        if (Boolean.TRUE.equals(styleCategories.get("invalid"))) categoryRows = List.of();
        else if (!scheme.isEmpty()) categoryRows = categoryRows.stream().filter(row -> scheme.equals(Objects.toString(row.get("schemeId"),""))).toList();
        styleCategories.put("rows",categoryRows);
        var allowedCategories = new HashSet<String>();
        categoryRows.stream().filter(row -> Boolean.TRUE.equals(row.get("selectable"))).forEach(row -> allowedCategories.add(Objects.toString(row.get("id"),"")));
        return R.ok(Map.of("customers",styles.customerOptions().getData(), "specs",styles.specOptions().getData(),
            "styles",boms.styles().getData().stream().filter(s -> !Boolean.TRUE.equals(s.get("setOnly")) && "0".equals(s.get("status")) && (scheme.isEmpty() && !Boolean.TRUE.equals(styleCategories.get("invalid")) || allowedCategories.contains(Objects.toString(s.get("categoryId"),"")))).toList(),
            "categories",styleCategories,
            "companies",jdbc.queryForList("SELECT company_id::text AS value,company_name AS label FROM sys_company WHERE status='0' AND del_flag='0' ORDER BY is_default DESC,company_name"),
            "salesPeople",peopleWithDuty("SALES"), "followers",peopleWithDuty("FOLLOWER"),
            "currentUser",LoginHelper.getUserId().toString(), "offlineLeadDays",offlineLeadDays(),
            "approvalConfigured",approvalConfigured("customer_order")));
    }

    /** 判断审批绑定；事务内的业务操作先持有与绑定维护相同的锁。 */
    private boolean approvalConfigured(String type) {
        return workflows.isBound(type);
    }
    private boolean lockApprovalBinding(String type) {
        return workflows.lockBinding(type);
    }

    /** 默认下线提前天数；参数未设置时按交期当天建议，录单时允许人工修改。 / Suggest the offline date from the configured lead days; default to the due date and keep it editable. */
    private int offlineLeadDays() {
        var values=jdbc.queryForList("SELECT config_value FROM sys_config WHERE config_key='order.customer.offlineLeadDays' LIMIT 1",String.class);
        if (values.isEmpty()) return 0;
        try { int days=Integer.parseInt(values.getFirst()); return days>=0 && days<=3650 ? days : 0; }
        catch (NumberFormatException e) { return 0; }
    }

    /** 查询单款和套装的有效规格，通过款式范围校验后，同时返回款式当前关联的品牌。 */
    @GetMapping("/styles/{id}")
    public R<Map<String,Object>> style(@PathVariable Long id) {
        var context = boms.context(id);
        if (context.getData() == null) return context;
        var data = new LinkedHashMap<>(context.getData());
        // 选款时读取最新关联，无需等待列表的品牌筛选候选加载。
        var brands = jdbc.queryForList("""
            SELECT b.id::text AS value,b.name AS label
            FROM rd_style s JOIN biz_brand b ON b.id=s.brand_id
            WHERE s.style_id=?
            """, id);
        data.put("defaultBrand", brands.isEmpty() ? null : brands.getFirst());
        return R.ok(data);
    }

    /** 建议单号可由用户编辑。 / Return an editable order-number suggestion; persistence performs the authoritative uniqueness check. */
    @GetMapping("/next-code")
    @SaCheckPermission({"order:customer-order:list","order:customer-order:add"})
    public R<String> next() { return R.ok(null,nextCode()); }

    /**
     * 生成客户订单号建议；该值可由用户编辑，持久化时仍需执行唯一性校验。
     * Generate an editable customer-order number suggestion; persistence must still enforce uniqueness.
     */
    private String nextCode() {
        String prefix = "ORD" + LocalDate.now(ZoneId.of("Asia/Shanghai")).toString().replace("-","");
        var used = new HashSet<>(jdbc.queryForList("SELECT upper(order_no) FROM biz_customer_order WHERE upper(order_no) LIKE ?",String.class,prefix+"%"));
        for (int n=1; n<Integer.MAX_VALUE; n++) {
            String code = prefix + String.format(Locale.ROOT,"%04d",n);
            if (!used.contains(code)) return code;
        }
        throw new ServiceException("无可用的订单号");
    }

    private static final String SELECT = """
        SELECT id::text AS id,order_no AS "orderNo",customer_id::text AS "customerId",company_id::text AS "companyId",
            sales_id::text AS "salesId",follower_id::text AS "followerId",status,revision,created_at AS "createdAt",
            updated_at AS "updatedAt",document::text AS document,demand::text AS demand,
            status='draft' AND EXISTS (SELECT 1 FROM biz_order_approved_schedule s
                WHERE s.source_type='CUSTOMER_ORDER' AND s.order_id=biz_customer_order.id) AS "approvedScheduleLocked",
            EXISTS (SELECT 1 FROM sys_approval_business_instance a WHERE a.business_type='customer_order'
                AND a.business_id=biz_customer_order.id AND a.business_revision=biz_customer_order.revision
                AND a.state IN ('starting','pending')) AS "workflowManaged",
            EXISTS (SELECT 1 FROM sys_approval_business_instance a WHERE a.business_type='customer_order'
                AND a.business_id=biz_customer_order.id AND a.business_revision=biz_customer_order.revision
                AND a.state='pending') AS "workflowPending",
            EXISTS (SELECT 1 FROM biz_document_reversal_request r WHERE r.business_type='customer_order_unapprove'
                AND r.business_id=biz_customer_order.id AND r.state='pending') AS "reverseApprovalPending",
            (SELECT r.instance_id::text FROM biz_document_reversal_request r WHERE r.business_type='customer_order_unapprove'
                AND r.business_id=biz_customer_order.id AND r.state='pending' ORDER BY r.id DESC LIMIT 1) AS "reverseApprovalInstanceId"
        FROM biz_customer_order
        """;

    /** 查询当前员工参与的订单，订单审核权限允许查看全部订单。 / List orders involving the current employee; reviewers may inspect the full order set. */
    @GetMapping("/list")
    public R<Map<String,Object>> list(@RequestParam(defaultValue="") String keyword,
                                      @RequestParam(defaultValue="") String status,
                                      @RequestParam(defaultValue="1") int pageNum,
                                      @RequestParam(defaultValue="20") int pageSize,
                                      @RequestParam(required=false) String brandId) {
        int size = Math.clamp(pageSize, 1, 100);
        Long user = LoginHelper.getUserId();
        String filter = """
            WHERE (created_by=? OR sales_id=? OR follower_id=? OR ?)
              AND (?::text IS NULL OR document @> jsonb_build_object('pos',jsonb_build_array(
                jsonb_build_object('lines',jsonb_build_array(jsonb_build_object('brandId',?::text))))))
              AND (?='' OR status=?) AND (order_no ILIKE ? OR COALESCE(document->>'customerName','') ILIKE ? OR EXISTS (
                SELECT 1 FROM jsonb_array_elements(COALESCE(document->'pos','[]'::jsonb)) p WHERE COALESCE(p->>'number','') ILIKE ?
              ) OR EXISTS (
                SELECT 1 FROM rd_style s
                WHERE (s.style_name ILIKE ? OR s.internal_code ILIKE ?)
                  AND jsonb_path_exists(document, '$.pos[*].lines[*] ? (@.styleId == $sid || @.styleId == $nid || @.configuration[*].childId == $sid || @.configuration[*].childId == $nid)', jsonb_build_object('sid', s.style_id::text, 'nid', s.style_id))
              ))
            """;
        String pattern = "%" + keyword + "%";
        var brand = BrandReference.id(brandId);
        var brandKey = brand == null ? null : brand.toString();
        Object[] args = {user, user, user, reviewer(), brandKey, brandKey, status, status, pattern, pattern, pattern, pattern, pattern};
        // 总数和当前页复用筛选及人员范围，避免分页器统计不可见订单。
        // Apply identical filters and employee scope to totals and rows so pagination reveals no hidden orders.
        // Apply the same filters and employee scope to the total and the page.
        Long total = jdbc.queryForObject("SELECT count(*) FROM biz_customer_order " + filter, Long.class, args);
        var pageArgs = new ArrayList<>(Arrays.asList(args));
        pageArgs.add(size);
        pageArgs.add((Math.max(1L, pageNum) - 1) * size);
        var rows = jdbc.queryForList(SELECT + filter + " ORDER BY updated_at DESC,id DESC LIMIT ? OFFSET ?", pageArgs.toArray())
            .stream().map(this::decode).toList();
        enrichOrderDisplayNames(rows,false);
        var newest=new HashMap<String,String>();
        for (var bom : jdbc.queryForList("SELECT DISTINCT ON (style_id) style_id::text AS style, id::text AS id FROM rd_style_bom WHERE status='released' ORDER BY style_id, version DESC")) newest.put(bom.get("style").toString(),bom.get("id").toString());
        for (var row : rows) row.put("demandState",demandState(row,newest));
        CustomerOrderPriceAccess.filter(rows);
        return R.ok(Map.of("rows", rows, "total", total));
    }

    /** 比较已保存的 BOM 快照和当前可用版本，状态仅作为提示，不改变已算出的数量。 / Compare the saved BOM snapshot with the current released version for notice only; never rewrite calculated quantities. */
    private String demandState(Map<String,Object> row, Map<String,String> newest) {
        if (!(row.get("demand") instanceof List<?> demand) || demand.isEmpty()) return "unplanned";
        if (!(row.get("document") instanceof Map<?,?> doc) || !(doc.get("pos") instanceof List<?> pos)) return "unknown";
        var stylesByLine=new HashMap<String,String>();
        for (Object po : pos) if (po instanceof Map<?,?> p && p.get("lines") instanceof List<?> lines)
            for (Object line : lines) if (line instanceof Map<?,?> l) stylesByLine.put(Objects.toString(l.get("key"),""),Objects.toString(l.get("styleId"),""));
        boolean unknown=false;
        for (Object item : demand) {
            if (!(item instanceof Map<?,?> plan)) { unknown=true; continue; }
            String style=stylesByLine.get(Objects.toString(plan.get("lineKey"),"")), used=Objects.toString(plan.get("bomId"),"");
            if (style==null || style.isEmpty() || used.isEmpty()) { unknown=true; continue; }
            String latest=newest.get(style);
            if (latest==null) return "unavailable";
            if (!latest.equals(used)) return "outdated";
        }
        return unknown ? "unknown" : "ready";
    }
    /** 按订单主键读取订单及审批、需求快照，供业务页面回显。 / Load an order with its review and demand snapshots for authorized detail views. */

    @GetMapping("/{id}")
    public R<Map<String,Object>> detail(@PathVariable Long id) {
        var result = load(id,false);
        // 详情仅调整返回给页面的名称，订单持久化快照和业务版本保持原样。
        enrichOrderDisplayNames(List.of(result.getData()),true);
        CustomerOrderPriceAccess.filter(result.getData());
        return result;
    }
    /** 判断当前登录人是否有订单审核权限，以确定订单查询范围。 / Determine whether the current user may review orders and view the full order set. */

    private boolean reviewer() { return StpUtil.hasPermission("order:customer-order:review"); }
    /** 将订单行中的 JSONB 快照转换为录入页面使用的结构。 / Decode persisted JSONB snapshots into the order form model. */

    private R<Map<String,Object>> load(Long id, boolean lock) {
        Long user = LoginHelper.getUserId();
        var rows = jdbc.queryForList(SELECT + " WHERE id=? AND (created_by=? OR sales_id=? OR follower_id=? OR ?)"
            + (lock ? " FOR UPDATE" : ""),id,user,user,user,reviewer());
        if (rows.isEmpty()) throw new ServiceException("订单不存在或超出访问范围");
        return R.ok(decode(rows.getFirst()));
    }
    /** 解析数据库订单行并补齐前端所需的快照字段。 / Map a database row and hydrate its persisted business snapshots. */

    private Map<String,Object> decode(Map<String,Object> row) {
        row.put("document",JsonUtils.parseMap(row.get("document").toString()));
        row.put("demand",JsonUtils.parseObject(row.get("demand").toString(),List.class));
        return row;
    }

    /** 批量解析订单显示名称；品牌字段接入前的明细仅在详情中附加当前款式品牌供核对。 */
    private void enrichOrderDisplayNames(List<Map<String,Object>> rows, boolean includeLegacyBrand) {
        var colorIds=new LinkedHashSet<Long>();
        var sizeIds=new LinkedHashSet<Long>();
        var setSpecIds=new LinkedHashSet<Long>();
        var childStyleIds=new LinkedHashSet<Long>();
        for (var row : rows) collectDisplayIds(row.get("document"),colorIds,sizeIds,setSpecIds,childStyleIds);

        var colorNames=displayLabels("SELECT color_id::text AS id,color_name AS label FROM base_color WHERE color_id IN (%s)",colorIds);
        var sizeNames=displayLabels("SELECT id::text AS id,name AS label FROM sys_size WHERE id IN (%s)",sizeIds);
        var childStyles=displayLabels("SELECT style_id::text AS id,internal_code || ' · ' || style_name AS label FROM rd_style WHERE style_id IN (%s)",childStyleIds);
        var setSpecs=new HashMap<String,Map<String,Object>>();
        for (var setSpec : displayRows("SELECT id::text AS id,color_name AS colorName,size_name AS sizeName FROM rd_style_set_spec WHERE id IN (%s)",setSpecIds))
            setSpecs.put(Objects.toString(setSpec.get("id"),""),setSpec);

        var legacyBrandLines=new ArrayList<Map<String,Object>>();
        for (var row : rows) {
            var document=mutableMap(row.get("document"));
            if (document==null || !(document.get("pos") instanceof List<?> posList)) continue;
            for (Object poValue : posList) {
                var po=mutableMap(poValue);
                if (po==null || !(po.get("lines") instanceof List<?> lines)) continue;
                for (Object lineValue : lines) {
                    var line=mutableMap(lineValue);
                    if (line==null) continue;
                    // 兼容此前清除品牌后只清掉 ID 的订单快照，避免列表和详情仍显示旧品牌。
                    if (line.get("brandName")!=null && textId(line.get("brandId")).isBlank()) line.put("brandName",null);
                    // 已保存的空值代表留空，只有从未存过品牌字段的历史行需要当前档案参考。
                    if (includeLegacyBrand && !line.containsKey("brandId")) legacyBrandLines.add(line);
                    replaceStyleDisplayLabel(line,"styleName",childStyles,line.get("styleId"));
                    fillDisplayLabel(line,"colorName",colorNames,line.get("colorId"));
                    fillDisplayLabel(line,"sizeName",sizeNames,line.get("sizeId"));
                    var setSpec=setSpecs.get(textId(line.get("setSpecId")));
                    if (setSpec!=null) {
                        fillDisplayValue(line,"setSpecColorName",setSpec.get("colorName"));
                        fillDisplayValue(line,"setSpecSizeName",setSpec.get("sizeName"));
                    }
                    if (line.get("configuration") instanceof List<?> configuration) for (Object childValue : configuration) {
                        var child=mutableMap(childValue);
                        if (child==null) continue;
                        replaceStyleDisplayLabel(child,"childLabel",childStyles,child.get("childId"));
                        fillDisplayLabel(child,"colorName",colorNames,child.get("colorId"));
                        fillDisplayLabel(child,"sizeName",sizeNames,child.get("sizeId"));
                    }
                }
            }
        }
        var legacyStyleIds=new LinkedHashSet<Long>();
        for (var line : legacyBrandLines) addDisplayId(legacyStyleIds,line.get("styleId"));
        var currentBrands=displayRows("""
            SELECT s.style_id::text AS id,b.id::text AS brand_id,b.name AS label
            FROM rd_style s JOIN biz_brand b ON b.id=s.brand_id
            WHERE s.style_id IN (%s)
            """,legacyStyleIds);
        var currentBrandByStyle=new HashMap<String,Map<String,Object>>();
        for (var brand:currentBrands) currentBrandByStyle.put(textId(brand.get("id")),brand);
        // 展示当前款式品牌的 ID 和名称，供旧订单读取参考。查询结果不写回历史订单快照。
        for (var line : legacyBrandLines) {
            var brand=currentBrandByStyle.get(textId(line.get("styleId")));
            if (brand==null) continue;
            line.put("currentStyleBrandId",textId(brand.get("brand_id")));
            line.put("currentStyleBrandName",Objects.toString(brand.get("label"),""));
        }
    }

    /** 收集一个订单 JSON 中要解析的颜色、尺码、套装规格和子款主键。 / Collect reference IDs from a saved order snapshot for batched label lookup. */
    private void collectDisplayIds(Object documentValue,Set<Long> colorIds,Set<Long> sizeIds,Set<Long> setSpecIds,Set<Long> childStyleIds) {
        var document=mutableMap(documentValue);
        if (document==null || !(document.get("pos") instanceof List<?> posList)) return;
        for (Object poValue : posList) {
            var po=mutableMap(poValue);
            if (po==null || !(po.get("lines") instanceof List<?> lines)) continue;
            for (Object lineValue : lines) {
                var line=mutableMap(lineValue);
                if (line==null) continue;
                addDisplayId(childStyleIds,line.get("styleId"));
                addDisplayId(colorIds,line.get("colorId"));
                addDisplayId(sizeIds,line.get("sizeId"));
                addDisplayId(setSpecIds,line.get("setSpecId"));
                if (line.get("configuration") instanceof List<?> configuration) for (Object childValue : configuration) {
                    var child=mutableMap(childValue);
                    if (child==null) continue;
                    addDisplayId(childStyleIds,child.get("childId"));
                    addDisplayId(colorIds,child.get("colorId"));
                    addDisplayId(sizeIds,child.get("sizeId"));
                }
            }
        }
    }

    /** 以一次 IN 查询读取一类档案的名称，避免列表悬浮展示产生逐行查询。 / Resolve one label family with a single IN query instead of per-row lookups. */
    private Map<String,String> displayLabels(String sqlTemplate,Set<Long> ids) {
        var result=new HashMap<String,String>();
        for (var row : displayRows(sqlTemplate,ids)) result.put(Objects.toString(row.get("id"),""),Objects.toString(row.get("label"),""));
        return result;
    }

    /** 用参数化 IN 条件批量查询订单悬浮卡片引用的档案行。 / Load referenced display rows with a parameterized IN clause. */
    private List<Map<String,Object>> displayRows(String sqlTemplate,Set<Long> ids) {
        if (ids.isEmpty()) return List.of();
        var result=new ArrayList<Map<String,Object>>();
        var values=new ArrayList<>(ids);
        for (int offset=0;offset<values.size();offset+=500) {
            var chunk=values.subList(offset,Math.min(offset+500,values.size()));
            String placeholders=String.join(",",Collections.nCopies(chunk.size(),"?"));
            result.addAll(jdbc.queryForList(sqlTemplate.formatted(placeholders),chunk.toArray()));
        }
        return result;
    }

    /** 仅在订单快照缺少可读名称时补入当前档案标签，不覆盖已有历史快照。 / Fill missing display labels without replacing historical labels already stored in the snapshot. */
    private void fillDisplayLabel(Map<String,Object> target,String field,Map<String,String> labels,Object id) {
        if (target.get(field)!=null && !target.get(field).toString().isBlank()) return;
        String label=labels.get(textId(id));
        if (label!=null && !label.isBlank()) target.put(field,label);
    }

    /** 补入已批量查询到的套装规格文本。 / Fill set-specification text from the batched lookup result. */
    private void fillDisplayValue(Map<String,Object> target,String field,Object value) {
        if ((target.get(field)==null || target.get(field).toString().isBlank()) && value!=null && !value.toString().isBlank()) target.put(field,value.toString());
    }

    /** 将数值主键安全规范化为查询映射键。 / Normalize numeric identifiers for label-map lookup. */
    private String textId(Object value) { return value==null ? "" : value.toString(); }

    /** 关联款式存在时显示实时名称；档案缺失时保留订单中已有名称以便识别。 */
    static void replaceStyleDisplayLabel(Map<String,Object> target, String field, Map<String,String> labels, Object id) {
        String label = labels.get(id == null ? "" : id.toString());
        if (label != null && !label.isBlank()) target.put(field, label);
    }

    /** 收集有效的数值主键，忽略历史异常值而不影响订单列表。 / Collect valid numeric IDs while tolerating malformed legacy references. */
    private void addDisplayId(Set<Long> ids,Object value) {
        if (value==null) return;
        try { ids.add(Long.valueOf(value.toString())); }
        catch (NumberFormatException ignored) { /* 历史脏值仅无法显示名称，不阻断订单列表。 / Ignore malformed legacy IDs for display only. */ }
    }

    /** 将解析后的 JSON 对象转换为可补充展示字段的映射。 / Cast decoded JSON objects to mutable display maps. */
    @SuppressWarnings("unchecked")
    private Map<String,Object> mutableMap(Object value) {
        return value instanceof Map<?,?> ? (Map<String,Object>)value : null;
    }

    /** 保存草稿及客户、款式名称快照；并发修改必须重新加载。 / Save the draft with customer and style labels as snapshots; reject stale concurrent edits. */
    @PostMapping
    @Transactional
    @SaCheckPermission("order:customer-order:list")
    @org.dromara.common.log.annotation.Log(title="客户订单",businessType=org.dromara.common.log.enums.BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> save(@RequestBody Input input) {
        // 新建和修改分别授权，避免新增权限允许修改已有订单。
        StpUtil.checkPermission(input.id()==null ? "order:customer-order:add" : "order:customer-order:edit");
        jdbc.execute("SELECT pg_advisory_xact_lock(1763100000000000100)");
        Map<String,Object> before = input.id()==null ? Map.of() : load(input.id(),true).getData();
        if (!before.isEmpty() && (!"draft".equals(before.get("status")) || !Objects.equals(input.revision(),before.get("revision"))))
            throw new ServiceException("订单状态或版本已变化，请重新加载");
        if (!before.isEmpty() && !Objects.equals(input.companyId(),Long.valueOf(before.get("companyId").toString())))
            throw new ServiceException("归属公司在首次保存后锁定");
        if (input.date()==null) throw new ServiceException("请填写订单日期");
        var customer = label("SELECT customer_name FROM customer_master WHERE customer_id=? AND status='0'",input.customerId(),"客户");
        var company = label("SELECT company_name FROM sys_company WHERE company_id=? AND status='0' AND del_flag='0'",input.companyId(),"归属公司");
        var sales = person(input.salesId(), "SALES", before.get("salesId"));
        var follower = input.followerId()==null ? "" : person(input.followerId(), "FOLLOWER", before.get("followerId"));
        var document = new LinkedHashMap<String,Object>();
        document.put("date",input.date().toString());
        document.put("customerName",customer);
        document.put("companyName",company);
        document.put("salesName",sales);
        document.put("followerName",follower);
        document.put("reference",clean(input.reference()));
        document.put("destination",clean(input.destination()));
        // 仅在保存时解析新地区；已选择且未更换的地区沿用原单名称快照。
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(1765012201)",Object.class);
        Map<String,Object> oldDocument=before.isEmpty()?Map.of():JsonUtils.parseMap(JsonUtils.toJsonString(before.get("document")));
        document.put("destinationRegion",resolveDestination(input.destinationRegion(),oldDocument.get("destinationRegion")));
        document.put("remark",clean(input.remark()));
        document.put("supply",org.dromara.web.service.OrderMaterialCalculation.supplyMode(input.supply()));
        var pos = input.pos()==null ? List.<Po>of() : input.pos();
        document.put("sources",input.sources()==null?Map.of():input.sources());
        // 基础资料编辑仅保留旧单价；价格增删改必须拥有专门权限。
        var savedPos=validate(CustomerOrderPriceAccess.preserve(pos,before,StpUtil.hasPermission(CustomerOrderPriceAccess.EDIT) && StpUtil.hasPermission(CustomerOrderPriceAccess.VIEW)),input.customerId(),input.id(),false,before);
        applyDestinationSnapshots(savedPos,oldDocument);
        document.put("pos",savedPos);
        // 反审核只开放普通数量等编辑，已审核交期按实际 PO 和交付批次保留。
        if (input.id()!=null) OrderApprovedSchedule.verifyCustomerSave(jdbc, input.id(), document);
        String number = clean(input.orderNo());
        if (number.isEmpty() || (input.id()==null && number.equals(input.suggestedCode()))) number=nextCode();
        if (number.length()>60 || Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_customer_order WHERE lower(order_no)=lower(?) AND id<>?)
            """,Boolean.class,number,input.id()==null?0L:input.id()))) throw new ServiceException("订单号重复或超过 60 字符");
        String json = JsonUtils.toJsonString(document);
        Long id = input.id();
        if (id==null) {
            id=jdbc.queryForObject("""
                INSERT INTO biz_customer_order(order_no,customer_id,company_id,sales_id,follower_id,created_by,document)
                VALUES(?,?,?,?,?,?,?::jsonb) RETURNING id
                """,Long.class,number,input.customerId(),input.companyId(),input.salesId(),input.followerId(),LoginHelper.getUserId(),json);
        } else {
            jdbc.update("""
                UPDATE biz_customer_order SET order_no=?,customer_id=?,sales_id=?,follower_id=?,document=?::jsonb,
                revision=revision+1,updated_at=now() WHERE id=?
                """,number,input.customerId(),input.salesId(),input.followerId(),json,id);
        }
        var after = decode(jdbc.queryForMap(SELECT+" WHERE id=?",id));
        BusinessAudit.record(input.id()==null?"新增客户订单":"修改客户订单",id,"orderNo",before,after);
        CustomerOrderPriceAccess.filter(after);
        return R.ok(after);
    }

    /** 老客户端未提交地区时保留旧值；空国家是显式清除。 */
    private Map<String,Object> resolveDestination(Place input,Object previous) {
        Map<?,?> old=previous instanceof Map<?,?> map ? map : Map.of();
        if(input==null) return old.isEmpty()?null:new LinkedHashMap<>((Map<String,Object>)old);
        String country=clean(input.countryCode()), region=clean(input.regionId());
        if(country.isEmpty()) return null;
        if(country.equals(Objects.toString(old.get("countryCode"),"")) && region.equals(Objects.toString(old.get("regionId"),""))) return new LinkedHashMap<>((Map<String,Object>)old);
        var countries=jdbc.queryForList("SELECT name_zh FROM sys_country_region WHERE country_code=? AND status='0' AND del_flag='0' FOR SHARE",country);
        if(countries.isEmpty()) throw new ServiceException("目的地国家不存在或已停用");
        String path="";
        if(!region.isEmpty()) {
            if(!region.matches("[1-9][0-9]{0,18}")) throw new ServiceException("目的地行政区编号无效");
            long regionId; try { regionId=Long.parseLong(region); } catch(NumberFormatException e) { throw new ServiceException("目的地行政区编号无效"); }
            var rows=jdbc.queryForList("""
                WITH RECURSIVE path AS (SELECT region_id,parent_id,country_code,region_name,status,0 AS depth FROM sys_administrative_region WHERE region_id=?
                UNION ALL SELECT p.region_id,p.parent_id,p.country_code,p.region_name,p.status,c.depth+1 FROM sys_administrative_region p JOIN path c ON p.region_id=c.parent_id)
                SELECT string_agg(region_name,' / ' ORDER BY depth DESC) AS path, bool_and(status='0' AND country_code=?) AS valid FROM path
                """,regionId,country);
            if(rows.isEmpty() || !Boolean.TRUE.equals(rows.getFirst().get("valid"))) throw new ServiceException("目的地行政区不存在、已停用或不属于该国家");
            path=Objects.toString(rows.getFirst().get("path"),"");
        }
        return Map.of("countryCode",country,"regionId",region,"countryName",Objects.toString(countries.getFirst().get("name_zh"),""),"regionPath",path,"snapshotKey",UUID.randomUUID().toString());
    }

    private Place destinationFromMap(Object value) {
        if(!(value instanceof Map<?,?> map)) return null;
        return new Place(Objects.toString(map.get("countryCode"),""),Objects.toString(map.get("regionId"),""),Objects.toString(map.get("countryName"),""),Objects.toString(map.get("regionPath"),""),Objects.toString(map.get("snapshotKey"),""));
    }

    /** PO 按编号匹配旧快照，交付批次按现有顺序匹配；不改变原有目的地文本。 */
    @SuppressWarnings("unchecked")
    private void applyDestinationSnapshots(List<Map<String,Object>> saved,Map<String,Object> oldDocument) {
        Map<String,Map<String,Object>> oldPos=new HashMap<>();
        Map<String,Object> oldSnapshots=new HashMap<>();
        if(oldDocument.get("pos") instanceof List<?> list) for(Object item:list) if(item instanceof Map<?,?> m) {
            oldPos.put(Objects.toString(m.get("number"),""),(Map<String,Object>)m);
            if(m.get("destinationRegion") instanceof Map<?,?> region && region.get("snapshotKey")!=null) oldSnapshots.put(region.get("snapshotKey").toString(),region);
            if(m.get("deliveries") instanceof List<?> ds) for(Object d:ds) if(d instanceof Map<?,?> dm && dm.get("destinationRegion") instanceof Map<?,?> region && region.get("snapshotKey")!=null) oldSnapshots.put(region.get("snapshotKey").toString(),region);
        }
        for(var po:saved) {
            var old=oldPos.getOrDefault(Objects.toString(po.get("number"),""),Map.of());
            Place place=destinationFromMap(po.get("destinationRegion"));
            Object oldPlace=place!=null && place.snapshotKey()!=null ? oldSnapshots.getOrDefault(place.snapshotKey(),old.get("destinationRegion")) : old.get("destinationRegion");
            po.put("destinationRegion",resolveDestination(place,oldPlace));
            if(po.get("deliveries") instanceof List<?> deliveries) {
                var prior=old.get("deliveries") instanceof List<?> list?list:List.of();
                var previousByBatch = new HashMap<String,Map<?,?>>();
                for (var existing : prior) {
                    if (existing instanceof Map<?,?> batch && batch.get("batchKey") != null)
                        previousByBatch.put(batch.get("batchKey").toString(), batch);
                }
                for(int i=0;i<deliveries.size();i++) if(deliveries.get(i) instanceof Map<?,?> raw) {
                    var delivery=(Map<String,Object>)raw;
                    // 有稳定键的批次重排后仍继承原地区快照；没有键的录单保持旧客户端兼容方式。
                    var matched = previousByBatch.get(Objects.toString(delivery.get("batchKey"), ""));
                    Object previous=matched != null ? matched.get("destinationRegion")
                        : i<prior.size() && prior.get(i) instanceof Map<?,?> m ? m.get("destinationRegion") : null;
                    Place selection=destinationFromMap(delivery.get("destinationRegion"));
                    if(selection!=null && selection.snapshotKey()!=null) previous=oldSnapshots.getOrDefault(selection.snapshotKey(),previous);
                    delivery.put("destinationRegion",resolveDestination(selection,previous));
                }
            }
        }
    }

    /** 单据人员身份决定候选资格，不授予该模块的新增、审核或取消权限。 / Business-duty labels determine selectable people only and grant no create, review or cancellation permission. */
    private List<Map<String,Object>> peopleWithDuty(String duty) {
        return jdbc.queryForList("SELECT u.user_id::text AS value,COALESCE(NULLIF(u.nick_name,''),u.user_name) AS label FROM sys_user u JOIN sys_user_business_duty d ON d.user_id=u.user_id WHERE d.duty_code=? AND u.status='0' AND u.del_flag='0' AND u.user_name<>'admin' ORDER BY label", duty);
    }

    /**
     * 校验订单责任人具备对应业务职责，同时允许原负责人职责变更后继续编辑旧单。
     * Validate the assignee's business duty while allowing an unchanged historical assignee to remain on an existing order.
     */
    private String person(Long id, String duty, Object previousId) {
        if (id == null) throw new ServiceException("请选择有效人员");
        // 兼容已保存的历史关联：职责后来被撤销时，允许未变更该责任人继续编辑其他订单字段。
        // Preserve an existing owner after their duty is revoked, but do not allow assigning them to another order.
        if (previousId != null && id.toString().equals(previousId.toString())) {
            return label("SELECT COALESCE(NULLIF(nick_name,''),user_name) FROM sys_user WHERE user_id=? AND del_flag='0'",id,"人员");
        }
        var names = jdbc.queryForList("SELECT COALESCE(NULLIF(u.nick_name,''),u.user_name) FROM sys_user u JOIN sys_user_business_duty d ON d.user_id=u.user_id AND d.duty_code=? WHERE u.user_id=? AND u.status='0' AND u.del_flag='0'",String.class,duty,id);
        if (names.isEmpty()) throw new ServiceException("请选择具有对应业务职责的在职人员");
        return names.getFirst();
    }
    /** 统一读取订单快照中的显示文本并处理空值。 / Read display text consistently from the order snapshot and handle missing values. */

    private String label(String query, Long id, String field) {
        var rows = id==null ? List.<String>of() : jdbc.queryForList(query,String.class,id);
        if (rows.isEmpty()) throw new ServiceException("请选择有效的"+field);
        return rows.getFirst();
    }
    /** 规范化用户输入，避免空白文本进入订单快照。 / Normalize user-entered text before it is stored in an order snapshot. */

    private String clean(String value) { return value==null ? "" : value.trim(); }

    /** 同一 PO 的明细键和款式共同识别原行，订单配套另核对套装规格。 */
    private record OrderLineKey(String key,String styleId) {
        static OrderLineKey from(Object key,Object styleId) {
            return new OrderLineKey(Objects.toString(key,""),Objects.toString(styleId,""));
        }
    }

    /** 为品牌和套装配套查找保存过的原明细；PO 改名只在旧行与新行能唯一对应时继承。 */
    private Map<String,Map<OrderLineKey,Map<String,Object>>> matchSavedLines(List<Po> pos,Map<String,Object> before) {
        var savedByPo = new HashMap<String,Map<OrderLineKey,Map<String,Object>>>();
        if (!(before.get("document") instanceof Map<?,?> oldDocument) || !(oldDocument.get("pos") instanceof List<?> oldPos)) {
            return savedByPo;
        }
        for (Object value : oldPos) {
            if (!(value instanceof Map<?,?> oldPo) || !(oldPo.get("lines") instanceof List<?> lines)) continue;
            String number = clean(Objects.toString(oldPo.get("number"),"")).toLowerCase(Locale.ROOT);
            var savedLines = savedByPo.computeIfAbsent(number,ignored -> new HashMap<>());
            for (Object row : lines) {
                var saved = mutableMap(row);
                if (saved == null || saved.get("key")==null) continue;
                savedLines.put(OrderLineKey.from(saved.get("key"),saved.get("styleId")),saved);
            }
        }
        // 保留名称的 PO 只匹配本 PO 原行。将从本次保存移出的 PO 作为改名候选。
        var incomingPoNumbers = new HashSet<String>();
        var occurrences = new HashMap<OrderLineKey,Integer>();
        for (var po : pos) {
            String number = clean(po.number()).toLowerCase(Locale.ROOT);
            incomingPoNumbers.add(number);
            if (savedByPo.containsKey(number) || po.lines()==null) continue;
            for (var line : po.lines()) occurrences.merge(OrderLineKey.from(line.key(),line.styleId()),1,Integer::sum);
        }
        var removed = new HashMap<OrderLineKey,List<Map<String,Object>>>();
        savedByPo.forEach((number,lines) -> {
            if (incomingPoNumbers.contains(number)) return;
            lines.forEach((key,snapshot) -> removed.computeIfAbsent(key,ignored -> new ArrayList<>()).add(snapshot));
        });
        for (var po : pos) {
            String number = clean(po.number()).toLowerCase(Locale.ROOT);
            if (savedByPo.containsKey(number) || po.lines()==null) continue;
            var matches = new HashMap<OrderLineKey,Map<String,Object>>();
            for (var line : po.lines()) {
                var key = OrderLineKey.from(line.key(),line.styleId());
                var candidates = removed.get(key);
                if (candidates==null) continue;
                if (candidates.size()!=1 || occurrences.getOrDefault(key,0)!=1) {
                    throw new ServiceException("PO "+po.number()+" 无法唯一对应原订单明细，请核对 PO 与款式规格");
                }
                matches.put(key,candidates.getFirst());
            }
            savedByPo.put(number,matches);
        }
        return savedByPo;
    }

    /** 校验 PO 去重、规格有效性及交付分配，按 PO 保留款式和套装配套快照。 / Validate PO uniqueness, specifications and delivery allocations while preserving each PO pairing snapshot. */
    private List<Map<String,Object>> validate(List<Po> pos,Long customer,Long order,boolean submit,Map<String,Object> before) {
        // 保存、提审和直接审核均在事务中固定款式配套，避免写入前删除历史子款。
        StyleController.lockOrderComposition(jdbc);
        var savedByPo = matchSavedLines(pos,before);
        if (submit && pos.isEmpty()) throw new ServiceException("至少需要一个客户 PO");
        var numbers = new HashSet<String>();
        var result = new ArrayList<Map<String,Object>>();
        for (var po : pos) {
            String no = clean(po.number());
            if (no.isEmpty() || no.length()>100 || !numbers.add(no.toLowerCase(Locale.ROOT)))
                throw new ServiceException("请填写有效且不重复的客户 PO 号");
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM biz_customer_order o CROSS JOIN LATERAL jsonb_array_elements(o.document->'pos') p
                  WHERE o.customer_id=? AND o.id<>? AND o.status<>'cancelled' AND lower(p->>'number')=lower(?))
                """,Boolean.class,customer,order==null?0L:order,no))) throw new ServiceException("客户 PO 已被使用："+no);
            var savedLines = savedByPo.getOrDefault(no.toLowerCase(Locale.ROOT),Map.of());
            var lines = new ArrayList<Map<String,Object>>();
            var quantities = new HashMap<UUID,Integer>();
            var combinations = new HashSet<List<String>>();
            for (var line : po.lines()==null?List.<Line>of():po.lines()) {
                if (line.key()==null || line.styleId()==null || line.quantity()==null || line.quantity()<1 || line.quantity()>10000000
                    || quantities.putIfAbsent(line.key(),line.quantity())!=null)
                    throw new ServiceException("PO "+no+" 的款式或数量无效");
                if (!combinations.add(List.of(line.styleId().toString(),Objects.toString(line.colorId(),""),Objects.toString(line.sizeId(),""),Objects.toString(line.setSpecId(),""))))
                    throw new ServiceException("PO "+no+" 存在重复款式规格，请合并数量");
                // 锁住款式关联直至订单提交，保证新增明细品牌快照一致。
                var sources = jdbc.queryForList("SELECT s.internal_code,s.style_name,s.production_mode,s.status,s.brand_id,s.set_only FROM rd_style s WHERE s.style_id=? FOR SHARE",line.styleId());
                if (sources.isEmpty()) throw new ServiceException("PO "+no+" 的款式已删除，请重新选择");
                var source = sources.getFirst();
                if (!"0".equals(source.get("status"))) throw new ServiceException("PO "+no+" 选用了停用款式");
                var old = savedLines.getOrDefault(OrderLineKey.from(line.key(),line.styleId()),Map.of());
                // 只限制独立新增。历史行允许继续维护，但不能借旧行标识换成受限的新规格。
                if (Boolean.TRUE.equals(source.get("set_only")) && (old.isEmpty()
                    || !Objects.equals(Objects.toString(old.get("colorId"),""),Objects.toString(line.colorId(),""))
                    || !Objects.equals(Objects.toString(old.get("sizeId"),""),Objects.toString(line.sizeId(),""))
                    || line.setSpecId()!=null)) {
                    throw new ServiceException("PO "+no+" 的款式仅限套装使用："+source.get("internal_code"));
                }
                var snapshot = JsonUtils.parseMap(JsonUtils.toJsonString(line));
                if (line.unitPrice()!=null && (line.unitPrice().signum()<0 || line.unitPrice().scale()>2 || line.unitPrice().compareTo(new BigDecimal("99999999.99"))>0))
                    throw new ServiceException("PO "+no+" 的加工单价须为 0 至 99999999.99，最多两位小数");
                // 数量已校验为正整数、单价最多两位小数，因此乘积可精确落到分；按行固化两位金额供总额汇总。
                // Integer quantity and a two-decimal price make this product exact to cents; persist the row amount at that scale.
                snapshot.put("processingAmount",line.unitPrice()==null ? null : line.unitPrice().multiply(BigDecimal.valueOf(line.quantity())).setScale(2));
                // 新明细品牌由款式决定；同一 PO 的原行（含唯一对应的改名）保留品牌快照。
                if (!old.isEmpty() && !old.containsKey("brandId")) {
                    // 品牌接入之前的历史明细保持原始状态，不能把展示参考写成历史快照。
                    snapshot.remove("brandId");
                    snapshot.remove("brandName");
                } else if (!old.isEmpty()) {
                    snapshot.put("brandId",old.get("brandId"));
                    snapshot.put("brandName",old.get("brandName"));
                } else {
                    // 停用品牌仍是款式已有的关联，订单必须如实记录；锁住品牌直至快照完成。
                    Long brandId = BrandReference.id(source.get("brand_id"));
                    if (brandId == null) {
                        snapshot.put("brandId",null);
                        snapshot.put("brandName",null);
                    } else {
                        var brands = jdbc.queryForList("SELECT id::text AS \"brandId\",name AS \"brandName\" FROM biz_brand WHERE id=? FOR SHARE",brandId);
                        if (brands.isEmpty()) throw new ServiceException("款式关联的品牌不存在，请先检查款式档案");
                        snapshot.putAll(brands.getFirst());
                    }
                }
                snapshot.put("styleName",source.get("internal_code")+" · "+source.get("style_name"));
                boolean sameSet = !old.isEmpty() && StyleBomController.isOrderSet(line.setSpecId(),old.get("productionMode"))
                    && Objects.toString(line.setSpecId(),"").equals(Objects.toString(old.get("setSpecId"),""));
                if (sameSet) {
                    // 重存旧草稿保留缺项；正式提交须有完整原配套，选了新规格的行则按当前档案创建快照。
                    var configuration = old.get("configuration");
                    boolean available = boms.checkOrderSnapshotAccess(line.styleId(),configuration);
                    if (submit && (!available || line.setSpecId()==null)) {
                        throw new ServiceException("PO "+no+" · "+StyleBomController.INCOMPLETE_ORDER_SET);
                    }
                    if (old.containsKey("configuration")) snapshot.put("configuration",configuration);
                    if (old.containsKey("productionMode")) snapshot.put("productionMode",old.get("productionMode"));
                } else {
                    snapshot.put("productionMode",source.get("production_mode"));
                    snapshot.put("configuration",boms.orderSelection(line.styleId(),line.setSpecId(),line.colorId(),line.sizeId()));
                }
                lines.add(snapshot);
            }
            var deliveries = po.deliveries()==null ? List.<Delivery>of() : po.deliveries();
            var remaining = new HashMap<>(quantities);
            if (submit && (po.date()==null || lines.isEmpty() || (deliveries.isEmpty() && po.due()==null)))
                throw new ServiceException("PO "+no+" 需填写日期、款式数量及交期");
            for (var delivery : deliveries) {
                if (submit && delivery.date()==null) throw new ServiceException("PO "+no+" 存在未填写交期的批次");
                if (delivery.allocations()==null) continue;
                delivery.allocations().forEach((key,qty)->{
                    if (!remaining.containsKey(key) || qty==null || qty<0 || qty>remaining.get(key))
                        throw new ServiceException("PO "+no+" 的交付数量超过订购量或引用了已移除的规格");
                    remaining.computeIfPresent(key,(k,left)->left-qty);
                });
            }
            if (submit && !deliveries.isEmpty() && remaining.values().stream().anyMatch(q->q!=0))
                throw new ServiceException("PO "+no+" 还有未分配的交付数量");
            var saved = JsonUtils.parseMap(JsonUtils.toJsonString(po));
            saved.put("number",no);
            saved.put("supply",org.dromara.web.service.OrderMaterialCalculation.supplyMode(po.supply()));
            saved.put("lines",lines);
            result.add(saved);
        }
        return result;
    }

    /** 读取已保存订单并转换为校验及更新所需的输入对象。 / Rebuild the validated input model from an existing saved order. */

    private Input storedInput(Map<String,Object> row) {
        return JsonUtils.parseObject(JsonUtils.toJsonString(row.get("document")),Input.class);
    }
    /** 算料需要已经由服务端保存的配套字段，录单请求模型不接收这些字段。 */
    @SuppressWarnings("unchecked")
    private Map<String,Object> orderDocument(Map<String,Object> row) {
        return (Map<String,Object>) row.get("document");
    }

    /** 基于当前订单规格和已审核 BOM 试算用料，不产生库存流水。 / Preview demand from the order and released BOM without posting inventory transactions. */

    @GetMapping("/{id}/demand")
    public R<List<Map<String,Object>>> preview(@PathVariable Long id) {
        var row = load(id,false).getData();
        if (!"draft".equals(row.get("status"))) return R.ok(JsonUtils.parseObject(JsonUtils.toJsonString(row.get("demand")),
            new tools.jackson.core.type.TypeReference<List<Map<String,Object>>>() {}));
        return R.ok(materialCalculation.calculate(orderDocument(row),false));
    }

    /** 已审核订单可在 BOM 就绪后算料；不完整结果仅预览，不覆盖既有快照。 / Allow recalculation after approval when BOM is ready; incomplete results are previews and never replace saved snapshots. */
    @PostMapping("/{id}/demand/calculate")
    @Transactional
    @SaCheckPermission({"order:customer-order:list","order:customer-order:edit"})
    @org.dromara.common.log.annotation.Log(title="订单审核后算料",businessType=org.dromara.common.log.enums.BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> calculateApprovedDemand(@PathVariable Long id,@RequestBody DemandRequest request) {
        var before=load(id,true).getData();
        if (!"approved".equals(before.get("status"))) throw new ServiceException("仅已审核订单可在审核后算料");
        if (Boolean.TRUE.equals(before.get("reverseApprovalPending"))) throw new ServiceException("订单反审核审批中，暂不能重新算料");
        if (!Objects.equals(request.revision(),before.get("revision"))) throw new ServiceException("订单版本已变化，请重新加载");
        Object previousDemand=before.get("demand");
        boolean hasExisting=previousDemand instanceof Collection<?> existing && !existing.isEmpty();
        if (hasExisting && !Boolean.TRUE.equals(request.recalculate())) throw new ServiceException("该订单已有用料快照，请明确选择重新算料");
        // 只有依赖订单快照的历史需求单需要检查覆盖边界，独立算料的计划保留自身结果。
        var linkedPlans=jdbc.queryForList("""
            SELECT id,status FROM biz_material_demand_plan WHERE order_id=? AND output_plan_id IS NULL AND status<>'cancelled'
              AND document->>'calculationSource' IS DISTINCT FROM 'plan' FOR UPDATE
            """,id);
        for(var plan:linkedPlans){
            if(!"draft".equals(plan.get("status")))throw new ServiceException("订单已关联已提交或已审核的需求计划，请先处理该计划");
            Boolean adjusted=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM biz_material_demand_plan_adjustment WHERE plan_id=?)",Boolean.class,plan.get("id"));
            if(Boolean.TRUE.equals(adjusted))throw new ServiceException("需求计划已有人工调整，请先取消旧计划，再重新算料并生成新计划");
        }
        var result=materialCalculation.calculate(orderDocument(before),false);
        boolean incomplete=result.isEmpty() || result.stream().anyMatch(item -> item.containsKey("issue") || item.get("gaps") instanceof Collection<?> gaps && !gaps.isEmpty());
        if (incomplete) return R.ok(Map.of("saved",false,"plans",result));
        // 首次保存也保留替换前的空快照。预算历史和订单修订在同一事务提交，供投产区分预算保存与订单变更。
        jdbc.update("""
            INSERT INTO biz_order_demand_history(order_id,order_revision,demand,replaced_by)
            VALUES (?,?,?::jsonb,?)
            """,id,before.get("revision"),JsonUtils.toJsonString(hasExisting?previousDemand:List.of()),LoginHelper.getUserId());
        jdbc.update("UPDATE biz_customer_order SET demand=?::jsonb,revision=revision+1,updated_at=now() WHERE id=?",JsonUtils.toJsonString(result),id);
        demandPlans.synchronizeApprovedOrder(id);
        var after=load(id,false).getData();
        BusinessAudit.record(hasExisting?"客户订单重新算料":"客户订单审核后算料",id,"orderNo",before,after);
        CustomerOrderPriceAccess.filter(after);
        return R.ok(Map.of("saved",true,"plans",result,"order",after));
    }

    /** 发起客户订单反审核流程；原订单保持已审核，流程通过后才退回草稿。 / Start a reversal workflow and keep the order approved until the workflow passes. */
    @PostMapping("/{id}/reverse-approval")
    @Transactional(rollbackFor=Exception.class)
    @SaCheckPermission("order:customer-order:unapprove")
    @org.dromara.common.log.annotation.Log(title="发起客户订单反审核审批",businessType=org.dromara.common.log.enums.BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> requestReverseApproval(@PathVariable Long id,@RequestBody ReverseApprovalRequest request) {
        var before=load(id,true).getData();
        if(request.revision()==null || !Objects.equals(request.revision(),before.get("revision")))
            throw new ServiceException("订单版本已变化，请重新加载");
        if(!"approved".equals(before.get("status")))throw new ServiceException("只有已审核订单可以申请反审核");
        String reason=clean(request.reason());
        if(reason.isEmpty()||reason.length()>500)throw new ServiceException("请填写反审核原因（最多500字）");
        if(Boolean.TRUE.equals(before.get("reverseApprovalPending")))throw new ServiceException("该订单已有反审核申请正在审批");
        // 与公共调整共用原单行锁，阻止在途调整和反审核互相覆盖。
        OrderAdjustmentService.assertNoPendingAdjustment(jdbc, OrderAdjustmentSource.Type.CUSTOMER_ORDER, id);

        // 在订单锁内检查仍占承接量的计划；已删除草稿和已取消计划不阻止反审核。
        if(OrderAdjustmentImpact.hasCustomerProduction(jdbc,id))
            throw new ServiceException("原订单仍有关联的生产计划、任务或分项，请通过订单调整单办理");

        var linkedPlans=jdbc.queryForList("""
            SELECT plan_no AS "planNo",status FROM biz_material_demand_plan WHERE order_id=? AND status<>'cancelled' FOR UPDATE
            """,id);
        if(!linkedPlans.isEmpty()){
            String plans=linkedPlans.stream().map(plan->Objects.toString(plan.get("planNo"),"")+"（"+Objects.toString(plan.get("status"),"")+")").reduce((left,right)->left+"、"+right).orElse("");
            throw new ServiceException("请先处理关联的物料需求计划后再申请订单反审核："+plans+"。已审核计划需先申请反审核，草稿计划可取消");
        }

        // 无反审核流程时，由反审核权限直接执行；有绑定时通过流程处理。
        if (!lockApprovalBinding("customer_order_unapprove")) {
            var document=JsonUtils.parseMap(JsonUtils.toJsonString(before.get("document")));
            OrderApprovedSchedule.captureCustomer(jdbc, id, request.revision(), document);
            document.put("reviewNote",reason);
            jdbc.update("UPDATE biz_customer_order SET status='draft',document=?::jsonb,demand='[]'::jsonb,revision=revision+1,updated_at=now() WHERE id=?",JsonUtils.toJsonString(document),id);
            BusinessAudit.record("客户订单反审核",id,"订单编号",Map.of("订单号",before.get("orderNo"),"状态","approved"),Map.of("状态","draft","反审核原因",reason));
            var response=load(id,false);
            CustomerOrderPriceAccess.filter(response.getData());
            return response;
        }
        Long instance=workflows.submitRequired("customer_order_unapprove",id,((Number)before.get("revision")).intValue(),Objects.toString(before.get("orderNo"),""));
        var sourceSnapshot=Map.of("orderNo",Objects.toString(before.get("orderNo"),""),"status",Objects.toString(before.get("status"),""),"demand",before.get("demand"));
        jdbc.update("""
            INSERT INTO biz_document_reversal_request(business_type,business_id,business_revision,instance_id,requested_by,reason,source_snapshot)
            VALUES('customer_order_unapprove',?,?,?,?,?,?::jsonb)
            """,id,before.get("revision"),instance,LoginHelper.getUserId(),reason,JsonUtils.toJsonString(sourceSnapshot));
        BusinessAudit.record("发起客户订单反审核审批",id,"订单编号",
            Map.of("订单号",before.get("orderNo"),"状态",before.get("status")),
            Map.of("订单号",before.get("orderNo"),"反审核原因",reason,"审批实例",instance));
        var response=load(id,false);
        CustomerOrderPriceAccess.filter(response.getData());
        return response;
    }

    /** 流转在行锁内检查权限与版本，退回和取消保留执行原因。 / Check permission and revision under a row lock; retain the reason for returns and cancellations. */
    @PostMapping("/{id}/transition")
    @Transactional
    @org.dromara.common.log.annotation.Log(title="客户订单流转",businessType=org.dromara.common.log.enums.BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> transition(@PathVariable Long id,@RequestBody Action input) {
        var before = load(id,true).getData();
        if (!Objects.equals(input.revision(),before.get("revision"))) throw new ServiceException("订单版本已变化，请重新加载");
        String state = before.get("status").toString();
        if (!"submit".equals(input.action()) && !"draft".equals(state)) {
            Boolean managed = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM sys_approval_business_instance
                WHERE business_type='customer_order' AND business_id=? AND business_revision=? AND state IN ('starting','pending'))
                """, Boolean.class, id,before.get("revision"));
            if (Boolean.TRUE.equals(managed)) throw new ServiceException("该订单由审批流程管理，请在审批模块处理");
        }

        String target;
        Object demand = before.get("demand");
        var doc = JsonUtils.parseMap(JsonUtils.toJsonString(before.get("document")));
        switch (input.action()) {
            case "submit" -> {
                StpUtil.checkPermission("order:customer-order:submit");
                if (!state.equals("draft")) throw new ServiceException("仅草稿可提交");
                if (!lockApprovalBinding("customer_order")) throw new ServiceException("当前未配置审批流程，请直接审核");
                var saved = storedInput(before);
                if (before.get("followerId")==null) throw new ServiceException("请指定跟单员");
                doc.put("pos",validate(saved.pos(),Long.valueOf(before.get("customerId").toString()),id,true,before));
                // 订单审核不依赖 BOM；已审核后再保存完整用料快照。
                // Order submission is independent of BOM readiness; material planning can follow approval.
                demand=List.of();
                target="submitted";
            }
            case "approve", "return" -> {
                StpUtil.checkPermission("order:customer-order:review");
                if ("approve".equals(input.action()) && state.equals("draft")) {
                    // 直接审核复用提审的完整性校验，并防止绕过已配置流程。
                    if (lockApprovalBinding("customer_order")) throw new ServiceException("当前已配置审批流程，请先提审");
                    var saved=storedInput(before);
                    if (before.get("followerId")==null) throw new ServiceException("请指定跟单员");
                    doc.put("pos",validate(saved.pos(),Long.valueOf(before.get("customerId").toString()),id,true,before));
                    demand=List.of();
                } else if (!state.equals("submitted")) throw new ServiceException("订单已不在待审核状态");
                target=input.action().equals("approve")?"approved":"draft";
                if (target.equals("draft")) demand=List.of();
            }
            case "unsubmit" -> {
                StpUtil.checkPermission("order:customer-order:submit");
                if (!state.equals("submitted")) throw new ServiceException("仅待审核订单可以反提交");
        // 草稿允许修改，旧需求快照不再代表当前订单；再次提交时重新计算。
        // Editing a draft invalidates its old demand snapshot; submission recalculates from the edited order.
                // The draft may change, so rebuild its demand snapshot on the next submission.
                target="draft";
                demand=List.of();
            }
            case "cancel" -> {
                StpUtil.checkPermission("order:customer-order:cancel");
                if (!state.equals("draft") && !state.equals("submitted")) throw new ServiceException("已审核订单需通过订单变更处理");
                target="cancelled";
            }
            default -> throw new ServiceException("未知的订单操作");
        }
        String reason = clean(input.reason());
        if ((input.action().equals("return") || input.action().equals("cancel")) && reason.isEmpty())
            throw new ServiceException("请填写操作原因");
        doc.put("reviewNote",reason);
        jdbc.update("UPDATE biz_customer_order SET status=?,document=?::jsonb,demand=?::jsonb,revision=revision+1,updated_at=now() WHERE id=?",
            target,JsonUtils.toJsonString(doc),JsonUtils.toJsonString(demand),id);
        if ("submit".equals(input.action())) approval.submit(id, input.revision()+1, before.get("orderNo").toString());
        if ("approve".equals(input.action())) demandPlans.ensureDraftForApprovedOrder(id);
        var after = load(id,false).getData();
        BusinessAudit.record(switch(input.action()) {
            case "submit" -> "提交客户订单";
            case "approve" -> "审核通过客户订单";
            case "return" -> "退回客户订单";
            case "unsubmit" -> "反提交客户订单";
            default -> "取消客户订单";
        },id,"orderNo",before,after);
        CustomerOrderPriceAccess.filter(after);
        return R.ok(after);
    }
}
