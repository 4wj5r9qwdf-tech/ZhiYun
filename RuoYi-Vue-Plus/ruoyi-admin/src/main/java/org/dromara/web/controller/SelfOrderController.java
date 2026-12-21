/*
 * 文件版本：1.2.2
 * 文件用途：处理自主生产订单的候选、草稿保存、查询和流转。
 * 功能目的：按有效规格录入生产目标，并复用共享审批。
 * 设计思路：使用款式与规格标识定位明细，由服务端固定品牌、配套及可选 SKU。
 * 实现方法：按订单修订及操作者权限保存和流转，用下单配套和已审核 BOM 只读试算。
 * 关键约束：补码只用于显示可确认同一成品的编码，历史快照保持原样。
 * 依赖与引用：sql/自主订单_20261217.sql；sql/自主订单审批_20261218.sql；Docs/功能任务/ZY-ERP-20261217-自主订单.md
 * 初始开发人员：待追溯
 * 初始开发时间：2026-12-17
 * 当前责任人：JY
 * 最近修改人员：Codex（整合）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261217-自主订单，整合自主订单规格与审批，保存规格与款式删除互斥。
 * 最近测试时间：2026-12-19
 * 测试人员：Codex（整合）
 * 测试状态：隔离 PostgreSQL 及 Maven 回归通过。
 * 测试范围与记录位置：SelfOrderContractTest、SelfOrderApprovalContractTest、StyleOrderSnapshotDeletionTest，见 Maven Surefire 报告。
 */
/*
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，反审核后保存校验已审目标完工日。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：RuoYi-Vue-Plus/ruoyi-admin/src/test/java/org/dromara/web/controller/SelfOrderApprovalContractTest.java。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.OrderMaterialCalculation;
import org.dromara.web.service.SelfOrderApprovalService;
import org.dromara.web.service.OrderApprovedSchedule;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/order/self-orders")
@SaCheckPermission("order:self-order:list")
@RequiredArgsConstructor
public class SelfOrderController {

    private static final String APPROVAL_FIELDS = """
        status='draft' AND EXISTS (SELECT 1 FROM biz_order_approved_schedule s
            WHERE s.source_type='SELF_ORDER' AND s.order_id=biz_self_order.id) AS "approvedScheduleLocked",
        status,revision,created_by::text AS "createdBy",
        EXISTS (SELECT 1 FROM sys_approval_business_instance a WHERE a.business_type='self_order'
            AND a.business_id=biz_self_order.id AND a.business_revision=biz_self_order.revision
            AND a.state IN ('starting','pending')) AS "workflowManaged",
        EXISTS (SELECT 1 FROM sys_approval_business_instance a WHERE a.business_type='self_order'
            AND a.business_id=biz_self_order.id AND a.business_revision=biz_self_order.revision
            AND a.state='pending') AS "workflowPending",
        EXISTS (SELECT 1 FROM biz_document_reversal_request r WHERE r.business_type='self_order_unapprove'
            AND r.business_id=biz_self_order.id AND r.state='pending') AS "reverseApprovalPending",
        (SELECT r.instance_id::text FROM biz_document_reversal_request r WHERE r.business_type='self_order_unapprove'
            AND r.business_id=biz_self_order.id AND r.state='pending' ORDER BY r.id DESC LIMIT 1) AS "reverseApprovalInstanceId"
        """;
    private static final String SELECT = """
        SELECT id::text AS id,order_no AS "orderNo",company_id::text AS "companyId",
               to_char(target_date,'YYYY-MM-DD') AS "targetDate",
               updated_at AS "updatedAt",document::text AS document,
        """ + APPROVAL_FIELDS + """
        FROM biz_self_order
        """;

    private final JdbcTemplate jdbc;
    private final CategoryAccessService categories;
    private final OrderMaterialCalculation materialCalculation;
    private final SelfOrderApprovalService approval;
    public record Line(Long styleId, String specKey, Long skuId, String skuCode, Integer quantity) {}
    private record OrderSpec(Long styleId, String specKey) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Input(Long id, Integer revision, Long companyId, LocalDate date, LocalDate targetDate,
                        String batch, String remark, List<Line> lines) {}
    public record Page(List<Map<String,Object>> rows, long total) {}
    public record DemandLine(Long styleId,String specKey,Integer quantity) {}
    public record DemandInput(Long id,Integer revision,List<DemandLine> lines) {}
    /** 状态操作须提交调用方读到的最新修订号。 */
    public record Action(Integer revision, String action, String reason) {}
    /** 已审核订单的反审核申请，原因必填。 */
    public record ReverseApprovalRequest(Integer revision, String reason) {}

    /** 查询自主订单审核及反审核绑定，提供页面的操作入口依据。 */
    @GetMapping("/approval-state")
    public R<Map<String,Object>> approvalState() {
        return R.ok(approval.configuration());
    }

    /** 供订单选款弹窗使用，树和款式都遵循人员分类范围及默认分类类型。 */
    @GetMapping("/options")
    public R<Map<String,Object>> options() {
        var query=new StringBuilder("""
            SELECT s.style_id::text AS id,s.internal_code AS "styleCode",s.style_name AS name,
                   s.production_mode AS "productionMode",s.category_id::text AS "categoryId",
                   b.id::text AS "brandId",b.name AS "brandName"
            FROM rd_style s LEFT JOIN biz_brand b ON b.id=s.brand_id WHERE s.status='0'
            """);
        var args=new ArrayList<Object>();
        appendStyleScope(query,args);
        var styleCategories = new LinkedHashMap<>(categories.styleCategoryOptions());
        @SuppressWarnings("unchecked")
        var rows = (List<Map<String,Object>>) styleCategories.get("rows");
        var defaultScheme = Objects.toString(styleCategories.get("schemeId"),"");
        boolean invalid = Boolean.TRUE.equals(styleCategories.get("invalid"));
        if (invalid) rows = List.of();
        else if (!defaultScheme.isEmpty()) rows = rows.stream()
            .filter(row -> defaultScheme.equals(Objects.toString(row.get("schemeId"),""))).toList();
        styleCategories.put("rows",rows);
        var selectable = new HashSet<String>();
        rows.stream().filter(row -> Boolean.TRUE.equals(row.get("selectable")))
            .forEach(row -> selectable.add(Objects.toString(row.get("id"),"")));
        var styles=invalid ? List.<Map<String,Object>>of()
            : jdbc.queryForList(query.append(" ORDER BY s.internal_code,s.style_id").toString(),args.toArray())
                  .stream().filter(style -> defaultScheme.isEmpty() || selectable.contains(style.get("categoryId"))).toList();
        var companies = jdbc.queryForList("""
            SELECT company_id::text AS value,company_name AS label FROM sys_company
            WHERE status='0' AND del_flag='0' ORDER BY is_default DESC,company_name
            """);
        var result = new LinkedHashMap<>(approval.configuration());
        result.put("styles", styles);
        result.put("companies", companies);
        result.put("categories", styleCategories);
        return R.ok(result);
    }

    /** 规格候选与发码共用同一有效规格集合，未发码行可见并由页面标明。 */
    @GetMapping("/styles/{styleId}/specifications")
    public R<List<Map<String,Object>>> specifications(@PathVariable Long styleId) {
        checkStyle(styleId);
        var rows=jdbc.queryForList("""
            SELECT c.spec_key AS "specKey",c.color_name AS "colorName",c.size_name AS "sizeName",
                   h.id::text AS "skuId",h.code AS "skuCode",b.id::text AS "brandId",b.name AS "brandName"
            FROM rd_style_sku_candidate c LEFT JOIN rd_style_sku h USING(style_id,spec_key)
            JOIN rd_style s ON s.style_id=c.style_id LEFT JOIN biz_brand b ON b.id=s.brand_id
            WHERE c.style_id=? ORDER BY c.color_sort,c.size_sort,c.spec_key
            """,styleId);
        // 只向有效套装候选附上对应配套，整款一次取齐。保存仍由服务端重新核实。
        if (!rows.isEmpty() && rows.getFirst().get("specKey").toString().startsWith("set:")) {
            var children=pairings(styleId,null);
            rows.forEach(row->row.put("configuration",children.getOrDefault(row.get("specKey"),List.of())));
        }
        return R.ok(rows);
    }

    /** 候选与新单快照使用相同字段及子款顺序，已保存的旧单继续读取原快照。 */
    private Map<String,List<Map<String,Object>>> pairings(Long styleId,String specKey) {
        var sql="""
                SELECT 'set:'||p.id AS pairing_key,child.style_id::text AS "childId",child.internal_code AS "childCode",child.style_name AS "childName",
                       c.color_id::text AS "colorId",c.color_name AS "colorName",z.id::text AS "sizeId",z.name AS "sizeName",m.quantity
                FROM rd_style_set_spec p JOIN rd_style_set_spec_item i ON i.spec_id=p.id
                JOIN rd_style child ON child.style_id=i.child_id
                JOIN rd_style_member m ON m.style_id=p.style_id AND m.child_id=i.child_id
                JOIN base_color c ON c.color_id=i.color_id JOIN sys_size z ON z.id=i.size_id
                WHERE p.style_id=?
                """ + (specKey==null ? "" : " AND 'set:'||p.id=?") + " ORDER BY m.sort_order,i.child_id";
        var children=specKey==null ? jdbc.queryForList(sql,styleId) : jdbc.queryForList(sql,styleId,specKey);
        var result=new HashMap<String,List<Map<String,Object>>>();
        for (var child:children) {
            result.computeIfAbsent(child.remove("pairing_key").toString(),key->new ArrayList<>()).add(child);
        }
        return result;
    }

    /** 制单人查看本人订单，订单审核人员按客户订单做法可查看全部订单。 */
    @GetMapping
    public R<Page> list(@RequestParam(defaultValue="") String keyword,
                        @RequestParam(defaultValue="") String status,
                        @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        int limit = Math.max(1,Math.min(100,size));
        long offset = (long) (Math.max(1,page)-1)*limit;
        String pattern = "%" + keyword.strip() + "%";
        var restriction = """
            WHERE (created_by=? OR ?) AND (?='' OR status=?) AND
              (order_no ILIKE ? OR document->>'batch' ILIKE ? OR document->>'companyName' ILIKE ?)
            """;
        long user = LoginHelper.getUserId();
        boolean admin = LoginHelper.isSuperAdmin();
        boolean viewAll = admin || reviewer();
        long total = jdbc.queryForObject("SELECT count(*) FROM biz_self_order " + restriction,Long.class,
            user,viewAll,status,status,pattern,pattern,pattern);
        // 先按人员范围、状态和订单分页，再载入本页规格。
        var rows = jdbc.queryForList("""
            SELECT id::text AS id,order_no AS "orderNo",to_char(target_date,'YYYY-MM-DD') AS "targetDate",updated_at AS "updatedAt",
                   document->>'companyName' AS "companyName",document->>'batch' AS batch,
                   document->>'date' AS date,(document->'lines')::text AS lines,
            """ + APPROVAL_FIELDS + """
            FROM biz_self_order
            """ + restriction + " ORDER BY updated_at DESC,id DESC LIMIT ? OFFSET ?",
            user,viewAll,status,status,pattern,pattern,pattern,limit,offset);
        // 弹窗和列表按同一份明细显示，前端分开汇总件数和套数，不混合计量单位。
        var pageLines = new ArrayList<Map<String,Object>>();
        for (var row : rows) {
            markMaintenanceScope(row, user, admin);
            var lines = JsonUtils.parseArrayMap((String)row.get("lines"));
            row.put("lines",lines);
            row.put("lineCount",lines.size());
            pageLines.addAll(lines);
        }
        enrichDisplayLines(pageLines);
        return R.ok(new Page(rows,total));
    }

    @GetMapping("/{id}")
    public R<Map<String,Object>> detail(@PathVariable Long id) {
        return R.ok(withDisplayLines(current(id,false,reviewer())));
    }

    /** 已保存订单可直接试算。提交当前表单规格时，沿用新增或编辑权限。 */
    @PostMapping("/demand/preview")
    @Transactional(readOnly=true)
    public R<List<Map<String,Object>>> previewDemand(@RequestBody DemandInput input) {
        var requested = input.lines();
        if (input.id()==null && requested==null) throw new ServiceException("请先选择规格并填写计划数量");
        if (requested!=null) StpUtil.checkPermission(input.id()==null ? "order:self-order:add" : "order:self-order:edit");
        var saved = input.id()==null ? Map.<String,Object>of() : current(input.id(),false,requested==null && reviewer());
        if (input.id()!=null && (requested!=null || input.revision()!=null) && !Objects.equals(input.revision(),saved.get("revision"))) {
            throw new ServiceException("订单已更新，请重新打开后试算");
        }
        var snapshots = savedLines(saved);
        if (requested==null) requested = snapshots.entrySet().stream().map(entry ->
            new DemandLine(entry.getKey().styleId(),entry.getKey().specKey(),(Integer)entry.getValue().get("quantity"))).toList();
        if (requested.isEmpty() || requested.size()>500) throw new ServiceException("请选择 1 至 500 条规格明细");

        var seen = new HashSet<OrderSpec>();
        var lines = new ArrayList<OrderMaterialCalculation.SelfOrderLine>();
        for (var line : requested) {
            if (line==null || line.styleId()==null || line.specKey()==null || line.specKey().isBlank())
                throw new ServiceException("请选择款式和规格");
            validateQuantity(line.quantity());
            var spec = new OrderSpec(line.styleId(),line.specKey());
            if (!seen.add(spec)) throw new ServiceException("同一款式的同一规格不可重复");
            // 存量明细使用订单原配套；本次新加的规格由服务端重新核对档案并形成临时快照。
            var snapshot = snapshots.get(spec);
            if (snapshot==null) snapshot = newSnapshot(spec,new Line(spec.styleId(),spec.specKey(),null,null,line.quantity()));
            boolean set = !"single".equals(snapshot.get("productionMode"));
            String label = snapshot.get("styleCode")+" · "+snapshot.get("styleName")+" · "+snapshot.get("colorName")+" / "+snapshot.get("sizeName");
            lines.add(new OrderMaterialCalculation.SelfOrderLine(spec.styleId(),spec.styleId()+"/"+spec.specKey(),label,
                line.quantity(),set,trialSelections(spec,snapshot,set)));
        }
        return R.ok(materialCalculation.previewSelfOrder(lines));
    }

    /** 展开有明确主键的订单规格。快照缺项由试算结果提示，不用现行档案配套补齐。 */
    private List<StyleBomController.Selection> trialSelections(OrderSpec spec,Map<String,Object> snapshot,boolean set) {
        if (set) return StyleBomController.readOrderSetSnapshot(spec.styleId(),snapshot.get("configuration"));
        String[] parts = spec.specKey().split(":",-1);
        if (parts.length!=3 || !"single".equals(parts[0])) return List.of();
        try {
            long colorId = Long.parseLong(parts[1]);
            long sizeId = Long.parseLong(parts[2]);
            if (colorId<=0 || sizeId<=0) return List.of();
            return List.of(new StyleBomController.Selection(spec.styleId(),colorId,sizeId,1));
        } catch (NumberFormatException e) {
            return List.of();
        }
    }

    private void validateQuantity(Integer quantity) {
        if (quantity==null || quantity<1 || quantity>10_000_000)
            throw new ServiceException("计划数量须为 1 至 1000 万的整数");
    }

    /** 新增行按有效规格保存快照，成品 SKU 可空；已保存行沿用原快照。 */
    @PostMapping
    @Transactional
    public R<Map<String,Object>> save(@RequestBody Input input) {
        boolean creating = input.id()==null;
        StpUtil.checkPermission(creating ? "order:self-order:add" : "order:self-order:edit");
        if (input.companyId()==null || input.date()==null || input.targetDate()==null || input.targetDate().isBefore(input.date())) {
            throw new ServiceException("请填写归属公司和订单日期，目标完工日期不能早于订单日期");
        }
        if (input.lines()==null || input.lines().isEmpty() || input.lines().size()>500) {
            throw new ServiceException("请填写 1 至 500 条规格明细");
        }
        // 与档案改配、改码和删除互斥，校验到的款式直到订单提交都存在。
        StyleController.lockOrderComposition(jdbc);
        Map<String,Object> before = creating ? Map.of() : current(input.id(),true,false);
        if (!creating && !Objects.equals(input.revision(),before.get("revision"))) {
            throw new ServiceException("订单已更新，请重新打开后编辑");
        }
        if (!creating && !"draft".equals(before.get("status"))) {
            throw new ServiceException("仅草稿自主订单可以编辑");
        }
        // 反审核后仍保留已审目标日期，普通保存可沿用原交期修改数量。
        if (!creating) OrderApprovedSchedule.verifySelfSave(jdbc, input.id(), input.targetDate());
        var company = jdbc.queryForList("SELECT company_name FROM sys_company WHERE company_id=? AND status='0' AND del_flag='0'",String.class,input.companyId());
        if (company.isEmpty()) throw new ServiceException("请选择有效的归属公司");
        var previous = savedLines(before);
        var previousSkuSpecs = new HashMap<Long,OrderSpec>();
        // 兼容只传 SKU 的旧调用，优先从订单快照解析历史规格。
        previous.forEach((spec,snapshot) -> {
            if (snapshot.get("skuId") != null) previousSkuSpecs.put(Long.valueOf(snapshot.get("skuId").toString()),spec);
        });
        var seen = new HashSet<OrderSpec>();
        var lines = new ArrayList<Map<String,Object>>();
        // 同次保存同款只读取一次档案，已有规格沿用原记录，包括未接入品牌的旧单和明确留空的品牌。
        var brands = new HashMap<Long,Map<String,Object>>();
        for (Line line : input.lines()) {
            validateQuantity(line==null ? null : line.quantity());
            var spec = resolveSpec(line,previousSkuSpecs);
            if (!seen.add(spec)) throw new ServiceException("同一款式的同一规格不可重复");
            var snapshot = previous.get(spec);
            var row = new LinkedHashMap<>(snapshot==null ? newSnapshot(spec,line) : snapshot);
            if (snapshot==null) row.putAll(brands.computeIfAbsent(spec.styleId(),this::snapshotBrand));
            row.put("quantity",line.quantity());
            lines.add(row);
        }
        var document = new LinkedHashMap<String,Object>(Map.of("date",input.date().toString(),"companyName",company.getFirst(),
            "batch",trimmed(input.batch(),60,"生产批次"),"remark",trimmed(input.remark(),500,"备注"),"lines",lines));
        if (before.get("document") instanceof Map<?,?> previousDocument && previousDocument.get("reviewNote") != null)
            document.put("reviewNote", previousDocument.get("reviewNote"));
        String json = JsonUtils.toJsonString(document);
        Long id = input.id();
        if (creating) {
            id = jdbc.queryForObject("""
                INSERT INTO biz_self_order(order_no,company_id,target_date,document,created_by)
                SELECT 'SO'||lpad(n,greatest(6,length(n)),'0'),?,?,?::jsonb,?
                FROM (SELECT nextval('biz_self_order_no_seq')::text AS n) number
                RETURNING id
                """,Long.class,input.companyId(),input.targetDate(),json,LoginHelper.getUserId());
        } else {
            jdbc.update("""
                UPDATE biz_self_order SET company_id=?,target_date=?,document=?::jsonb,
                    revision=revision+1,updated_at=now() WHERE id=?
                """,input.companyId(),input.targetDate(),json,id);
        }
        var after = current(id,false,false);
        BusinessAudit.record(creating ? "新增自主订单" : "修改自主订单",id,"orderNo",before,after);
        return R.ok(withDisplayLines(after));
    }

    /** 制单人可提审；审核人员可按权限直接审核或退回。 */
    @PostMapping("/{id}/transition")
    @Transactional(rollbackFor=Exception.class)
    @Log(title="自主订单流转",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> transition(@PathVariable Long id, @RequestBody Action input) {
        boolean reviewerAction = "approve".equals(input.action()) || "return".equals(input.action());
        boolean reviewScope = reviewerAction && reviewer();
        approval.transition(id, input.revision(), input.action(), input.reason(), current(id,true,reviewScope));
        return R.ok(withDisplayLines(current(id,false,reviewScope)));
    }

    /** 直接反审核或申请审批；有流程时由审批结果决定是否退回草稿。 */
    @PostMapping("/{id}/reverse-approval")
    @Transactional(rollbackFor=Exception.class)
    @Log(title="自主订单反审核",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> requestReverseApproval(@PathVariable Long id, @RequestBody ReverseApprovalRequest request) {
        boolean reviewScope = reviewer();
        approval.requestReverseApproval(id, request.revision(), request.reason(), current(id,true,reviewScope));
        return R.ok(withDisplayLines(current(id,false,reviewScope)));
    }

    /** 数据范围由款式分类授权确定，规格处于有效状态后才能作为新订单来源。 */
    private void checkStyle(Long styleId) {
        var query = new StringBuilder("SELECT 1 FROM rd_style s WHERE s.style_id=? AND s.status='0'");
        var args = new ArrayList<Object>();
        args.add(styleId);
        appendStyleScope(query,args);
        if (jdbc.queryForList(query.toString(),args.toArray()).isEmpty()) {
            throw new ServiceException("款式已停用或超出当前分类范围");
        }
    }

    /** 父款和所有子款均须在员工的款式分类范围。 */
    private void appendStyleScope(StringBuilder query,List<Object> args) {
        var scope=categories.scope();
        query.append(" AND (");
        categories.appendScope(query,args,"s.category_id",scope);
        query.append("""
            ) AND NOT EXISTS (
                SELECT 1 FROM rd_style_member m JOIN rd_style child ON child.style_id=m.child_id
                WHERE m.style_id=s.style_id AND NOT (
            """);
        categories.appendScope(query,args,"child.category_id",scope);
        query.append("))");
    }

    /** 新调用直接传款式和规格。旧调用按 SKU 查询归属规格，再执行相同的有效性校验。 */
    private OrderSpec resolveSpec(Line line, Map<Long,OrderSpec> previousSkuSpecs) {
        if (line.styleId()!=null || line.specKey()!=null) {
            if (line.styleId()==null || line.specKey()==null || line.specKey().isBlank()) {
                throw new ServiceException("请选择款式和规格");
            }
            return new OrderSpec(line.styleId(),line.specKey());
        }
        if (line.skuId()==null) throw new ServiceException("请选择款式和规格");
        var previous = previousSkuSpecs.get(line.skuId());
        if (previous!=null) return previous;
        var rows = jdbc.queryForList("""
            SELECT style_id::text AS "styleId",spec_key AS "specKey" FROM rd_style_sku WHERE id=?
            """,line.skuId());
        if (rows.isEmpty()) throw new ServiceException("所选规格已失效，请重新选择");
        return snapshotSpec(rows.getFirst());
    }

    /** 查找有效规格，SKU 按保存时的档案带出；客户端若提交了 SKU，则校验其与规格对应。 */
    private Map<String,Object> newSnapshot(OrderSpec spec, Line line) {
        checkStyle(spec.styleId());
        var rows = jdbc.queryForList("""
            SELECT h.id::text AS "skuId",h.code AS "skuCode",s.style_id::text AS "styleId",
                   s.internal_code AS "styleCode",s.style_name AS "styleName",s.production_mode AS "productionMode",
                   c.spec_key AS "specKey",c.color_name AS "colorName",c.size_name AS "sizeName"
            FROM rd_style_sku_candidate c JOIN rd_style s USING(style_id)
            LEFT JOIN rd_style_sku h USING(style_id,spec_key)
            WHERE c.style_id=? AND c.spec_key=?
            """,spec.styleId(),spec.specKey());
        if (rows.isEmpty()) throw new ServiceException("所选规格已停用或失效，请重新选择");
        var snapshot = rows.getFirst();
        if ((line.skuId()!=null || line.skuCode()!=null) &&
            (!Objects.equals(Objects.toString(line.skuId(),null),snapshot.get("skuId")) ||
                !Objects.equals(line.skuCode(),snapshot.get("skuCode")))) {
            throw new ServiceException("成品 SKU 与当前规格不一致或编码已变化，请重新选择规格");
        }
        if (!"single".equals(snapshot.get("productionMode"))) {
            snapshot.put("configuration",pairings(spec.styleId(),spec.specKey()).getOrDefault(spec.specKey(),List.of()));
        }
        return snapshot;
    }

    /** 仅在保存新规格时锁住款式关联和品牌名称。与客户订单一致，停用品牌仍按款式现有关联记录。 */
    private Map<String,Object> snapshotBrand(Long styleId) {
        var brand = jdbc.queryForMap("""
            SELECT s.brand_id::text AS "brandId",
                   (SELECT b.name FROM biz_brand b WHERE b.id=s.brand_id FOR SHARE) AS "brandName"
            FROM rd_style s WHERE s.style_id=? FOR SHARE OF s
            """,styleId);
        if (brand.get("brandId")!=null && brand.get("brandName")==null) {
            throw new ServiceException("款式关联的品牌不存在，请先检查款式档案");
        }
        return brand;
    }

    private Map<String,Object> current(Long id, boolean lock, boolean reviewScope) {
        long user = LoginHelper.getUserId();
        boolean admin = LoginHelper.isSuperAdmin();
        var rows = jdbc.queryForList(SELECT + " WHERE id=? AND (created_by=? OR ?)" + (lock ? " FOR UPDATE" : ""),
            id,user,admin || reviewScope);
        if (rows.isEmpty()) throw new ServiceException("自主订单不存在或不可访问");
        var row = rows.getFirst();
        markMaintenanceScope(row, user, admin);
        row.put("document",JsonUtils.parseMap(row.get("document").toString()));
        return row;
    }

    private boolean reviewer() {
        return StpUtil.hasPermission("order:self-order:review");
    }

    /** 审核人员的浏览范围不授予代制单人编辑或提审的权限。 */
    private void markMaintenanceScope(Map<String,Object> row, long user, boolean admin) {
        Object creator = row.remove("createdBy");
        row.put("canMaintain", admin || Long.toString(user).equals(creator));
    }

    /** 详情和保存回显复制明细后再附加展示字段，避免改动原始快照及审计内容。 */
    @SuppressWarnings("unchecked")
    private Map<String,Object> withDisplayLines(Map<String,Object> order) {
        var document = (Map<String,Object>) order.get("document");
        var lines = (List<Map<String,Object>>) document.get("lines");
        var viewLines = lines.stream().<Map<String,Object>>map(LinkedHashMap::new).toList();
        enrichDisplayLines(viewLines);
        var viewDocument = new LinkedHashMap<>(document);
        viewDocument.put("lines",viewLines);
        var result = new LinkedHashMap<>(order);
        result.put("document",viewDocument);
        return result;
    }

    /** 按页或按单批量补充档案信息，两类查询都受当前款式及子款分类权限限制。 */
    private void enrichDisplayLines(List<Map<String,Object>> lines) {
        // 仅品牌功能上线前缺少字段的明细可以参考当前档案，明确留空的快照保持原样。
        var legacy = lines.stream().filter(line -> !line.containsKey("brandId")).toList();
        if (!legacy.isEmpty()) {
            var query = new StringBuilder("""
                SELECT s.style_id::text AS "styleId",b.id::text AS "currentStyleBrandId",b.name AS "currentStyleBrandName"
                FROM rd_style s JOIN biz_brand b ON b.id=s.brand_id
                WHERE s.style_id IN (SELECT value::bigint FROM jsonb_array_elements_text(?::jsonb))
                """);
            var args = new ArrayList<Object>();
            args.add(JsonUtils.toJsonString(legacy.stream().map(line -> line.get("styleId")).distinct().toList()));
            appendStyleScope(query,args);
            var brands = new HashMap<Object,Map<String,Object>>();
            for (var brand : jdbc.queryForList(query.toString(),args.toArray())) {
                brands.put(brand.remove("styleId"),brand);
            }
            for (var line : legacy) {
                var brand = brands.get(line.get("styleId"));
                if (brand!=null) line.putAll(brand);
            }
        }
        var missing = lines.stream().filter(line -> line.get("skuId")==null && line.get("skuCode")==null).toList();
        if (missing.isEmpty()) return;

        // SKU 的配套使用数值数组，订单用具名字段。逐项转成相同的文本数组后按子款主键比较。
        var query = new StringBuilder("""
            SELECT line.ordinality AS position,h.id::text AS id,h.code
            FROM ROWS FROM (jsonb_to_recordset(?::jsonb) AS ("styleId" bigint,"specKey" text,configuration jsonb))
                 WITH ORDINALITY AS line
            JOIN rd_style_sku h ON h.style_id=line."styleId" AND h.spec_key=line."specKey"
            JOIN rd_style s ON s.style_id=h.style_id
            WHERE (h.spec_key LIKE 'single:%' OR (
                h.spec_key LIKE 'set:%' AND h.set_items<>'[]'::jsonb
                AND CASE WHEN jsonb_typeof(line.configuration)='array' THEN
                    (SELECT jsonb_agg(jsonb_build_array(item->>'childId',item->>'colorId',item->>'sizeId',item->>'quantity')
                     ORDER BY item->>'childId') FROM jsonb_array_elements(line.configuration) AS item) END
                    = (SELECT jsonb_agg(jsonb_build_array(item->>0,item->>1,item->>2,item->>3)
                        ORDER BY item->>0) FROM jsonb_array_elements(h.set_items) AS item)
            ))
            """);
        var args = new ArrayList<Object>();
        args.add(JsonUtils.toJsonString(missing));
        // 原快照按订单权限显示，新增的档案编码还须遵循当前款式分类范围。
        appendStyleScope(query,args);
        // 同一页多张订单可能有相同规格、不同历史配套。仅凭序号回填通过配套比对的那一行。
        for (var row : jdbc.queryForList(query.toString(),args.toArray())) {
            int index = ((Number)row.get("position")).intValue()-1;
            missing.get(index).put("supplementedSku",Map.of("id",row.get("id"),"code",row.get("code")));
        }
    }

    @SuppressWarnings("unchecked")
    private Map<OrderSpec,Map<String,Object>> savedLines(Map<String,Object> order) {
        var result = new LinkedHashMap<OrderSpec,Map<String,Object>>();
        if (order.get("document") instanceof Map<?,?> doc && doc.get("lines") instanceof List<?> lines) {
            for (Object line : lines) {
                var snapshot = (Map<String,Object>) line;
                result.put(snapshotSpec(snapshot),snapshot);
            }
        }
        return result;
    }

    private OrderSpec snapshotSpec(Map<String,Object> snapshot) {
        return new OrderSpec(Long.valueOf(snapshot.get("styleId").toString()),snapshot.get("specKey").toString());
    }

    private String trimmed(String value, int max, String label) {
        String text = Objects.toString(value,"").strip();
        if (text.length()>max) throw new ServiceException(label + "不能超过 " + max + " 字");
        return text;
    }
}
