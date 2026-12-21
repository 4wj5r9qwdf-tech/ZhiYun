/*
 * 修改标记：ZY-ERP-20261221-自主投产分项，按已存来源处理到料、排期与外协
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：本地回归范围和结果见生产计划任务记录
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 文件版本：1.19.0
 * 文件用途：生产计划单的来源查询、草稿保存、确认、取消和删除。
 * 功能目的：从已审核客户和自主订单按来源规格分配投产数量，保存承接范围与计划快照。
 * 设计思路：用来源订单行锁串行处理数量分配，用计划修订号保护并发编辑。
 * 实现方法：规划快照使用订单只读字段和校验后的计划输入；确认前复核来源、数量、日期及外协范围。
 * 关键约束：排除价格字段；负加裁只减少投产量；已取消或已删除计划不占承接量；确认后锁定草稿内容。
 * 依赖与引用：sql/生产计划_20261207.sql；sql/生产计划删除_20261209.sql；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-07
 * 当前责任人：待确认
 * 最近修改人员：JY
 * 最近修改时间：2026-12-21
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，按有效的订单来源版本引用独立需求。
 * 修改标记：ZY-ERP-20261219-投产算料依据，排期保留原 BOM 的需求算料依据。
 * 修改标记：公共订单调整，正式审批后核对关联投产目标。
 * 修改标记：统一投产，区分两类原单外键、承接范围及客户专用旧入口。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：OrderAdjustmentContractTest、OrderBudgetDemandBasisTest、ProductionScheduleBomBasisTest。
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：生产计划单的来源查询、草稿保存、确认、取消和删除。
 * 文件版本：1.16.0
 * 功能目的：从已审核订单按 PO 和交付批次分配色码投产数量，保存工段时间及外协范围。
 * 设计思路：用来源订单行锁串行处理数量分配，用计划修订号保护并发编辑。
 * 实现方法：规划快照使用订单只读字段和校验后的计划输入；确认前复核来源、数量、日期及外协范围。
 * 关键约束：排除价格字段；负加裁只减少投产量；已取消或已删除计划不占承接量；确认后锁定草稿内容。
 * 依赖与引用：sql/生产计划_20261207.sql；sql/生产计划删除_20261209.sql；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间：2026-12-07
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-PR1修复，取消和删除前检查投产口径需求。
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261212-新计划从工段档案生成工段快照。验证见生产计划任务文档。
 * 最近测试时间、测试人员及结果：见任务文档。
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
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.OrderAdjustmentTaskLifecycle;
import org.dromara.web.service.ProductionPlanCapacity;
import org.dromara.web.service.ProductionDemandBasisService;
import org.dromara.web.service.ProductionDemandBasisService.Reference;
import org.dromara.web.service.ProductionPlanMaterialService;
import org.dromara.web.service.ProductionPlanMaterialService.Arrangement;
import org.dromara.web.service.SelfOrderProductionSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
@RequestMapping("/production/plans")
@RequiredArgsConstructor
@SaCheckPermission("production:plan:list")
public class ProductionPlanController {
    private static final int PLAN_LINE_QUANTITY_LIMIT = 10_000_000;
    private static final String CUSTOMER_ORDER = "CUSTOMER_ORDER";
    private static final String SELF_ORDER = "SELF_ORDER";
    private static final String PLAN = """
        SELECT p.id::text AS id,p.plan_no AS "planNo",p.order_id::text AS "orderId",p.order_revision AS "orderRevision",
               CASE WHEN p.self_order_id IS NULL THEN 'CUSTOMER_ORDER' ELSE 'SELF_ORDER' END AS "sourceType",
               COALESCE(p.self_order_id,p.order_id)::text AS "sourceOrderId",
               p.document->>'companyName' AS "companyName",p.document->>'targetDate' AS "targetDate",p.document->>'batch' AS batch,
               p.po_number AS "poNumber",p.delivery_index AS "deliveryIndex",p.status,p.revision,
               p.document->>'orderNo' AS "orderNo",p.document->>'customerName' AS "customerName",
               p.document->>'dueDate' AS "dueDate", (p.document->>'productionTotal')::bigint AS "productionTotal",
               (p.document->>'committedTotal')::bigint AS "committedTotal",p.document->>'outputConfirmedAt' AS "outputConfirmedAt",
               CASE WHEN p.plan_no LIKE 'PP%' THEN 'TP'||substr(p.plan_no,3) ELSE 'TP-'||p.plan_no END AS "outputNo",
               p.created_at AS "createdAt",p.confirmed_at AS "confirmedAt",p.cancel_reason AS "cancelReason",
               p.updated_at AS "updatedAt",p.cancelled_at AS "cancelledAt",
               p.created_by::text AS "createdBy",p.updated_by::text AS "updatedBy",
               p.confirmed_by::text AS "confirmedBy",p.cancelled_by::text AS "cancelledBy"
        """;
    private static final String SOURCE_SELECT = """
        SELECT o.id::text AS "orderId",o.order_no AS "orderNo",o.document->>'customerName' AS "customerName",
               po.doc->>'number' AS "poNumber",(delivery.position-1)::integer AS "deliveryIndex",
               COALESCE(delivery.doc->>'date',po.doc->>'due') AS "dueDate"
        """;
    private static final String SOURCE_FROM = """
        FROM biz_customer_order o
        CROSS JOIN LATERAL jsonb_array_elements(o.document->'pos') AS po(doc)
        LEFT JOIN LATERAL jsonb_array_elements(COALESCE(NULLIF(po.doc->'deliveries','null'::jsonb),'[]'::jsonb))
            WITH ORDINALITY AS delivery(doc,position) ON true
        WHERE o.status='approved' AND NOT EXISTS(
            SELECT 1 FROM biz_document_reversal_request r
            WHERE r.business_type='customer_order_unapprove' AND r.business_id=o.id AND r.state='pending')
        """;
    private static final String SOURCE_ORDER = " ORDER BY o.id DESC,po.doc->>'number',delivery.position";
    // 旧数据无工段快照时沿用其原口径；新单从生产工段档案生成快照。
    private static final List<Stage> LEGACY_STAGES = List.of(new Stage("cut","裁剪",null,null),
        new Stage("sew","缝制",null,null),new Stage("finish","后整包装",null,null));

    private List<Stage> defaultStages() {
        return defaultStages(false);
    }

    /** 写单时锁住即将保存的工段，避免删除检查和快照写入交错。 */
    private List<Stage> defaultStages(boolean lockForSave) {
        return jdbc.query("""
            SELECT COALESCE(legacy_key,'stage-' || id::text) AS stage_key,name
            FROM biz_production_stage WHERE status='0' AND default_schedule
            ORDER BY sort_order,code,id
            """+(lockForSave?" FOR SHARE":""),(row,index)->new Stage(row.getString("stage_key"),row.getString("name"),null,null));
    }

    private final JdbcTemplate jdbc;
    private final ProductionPlanMaterialService materialService;
    private final ProductionDemandBasisService demandBasisService;

    @JsonIgnoreProperties(ignoreUnknown=true)
    public record Quantity(String lineKey, Integer committed, Integer extra) {}
    public record Stage(String key, String name, LocalDate start, LocalDate end) {}
    public record Outsourcing(String scope, String stageKey, String operation, String lineKey, Integer quantity,
                              LocalDate dispatchDate,LocalDate returnDate) {
        public Outsourcing(String scope,String stageKey,String operation,String lineKey,Integer quantity) {
            this(scope,stageKey,operation,lineKey,quantity,null,null);
        }
    }
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record Input(String poNumber, Integer deliveryIndex, Integer revision, List<Quantity> lines,
                        LocalDate materialDate, LocalDate shippingDate, List<Stage> stages, List<Outsourcing> outsourcing, String remark) {}
    public record Action(Integer revision, String reason) {}
    public record SourceKey(String poNumber, Integer deliveryIndex) {
        public SourceKey {
            // 自主投产只有一个无 PO、无批次的范围，null 和空字符串使用同一分配键。
            poNumber=clean(poNumber);
        }
    }
    public record BatchInput(List<SourceKey> sources) {}
    public record StageDates(String key, LocalDate start, LocalDate end) {}
    public record Arrival(LocalDate date,List<SourceKey> targets) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record GroupInput(String poNumber,Integer deliveryIndex,String dueDate,List<Quantity> lines,
                             List<StageDates> stageOverrides,LocalDate shippingOverride,List<Outsourcing> outsourcing) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record OutputGroup(String poNumber,Integer deliveryIndex,String dueDate,List<Quantity> lines,String scopeKey) {
        public OutputGroup(String poNumber,Integer deliveryIndex,String dueDate,List<Quantity> lines) {
            this(poNumber,deliveryIndex,dueDate,lines,null);
        }
    }
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record OutputInput(Integer revision,List<OutputGroup> groups,String planningMethod,
                              List<ProductionPlanCapacity.Supply> estimatedSupplies,Reference demandBasis) {}
    public record WorkSave(Integer workRevision,OrderInput input,String vendor) {}
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record OrderInput(Integer revision,List<GroupInput> groups,List<Stage> stages,String arrivalMode,
                             LocalDate materialDate,List<Arrival> arrivals,LocalDate shippingDate,String remark,
                             List<Arrangement> materialArrivals,String materialBasis,String planningMethod,
                             List<ProductionPlanCapacity.Supply> estimatedSupplies) {}
    public record CapacityInput(OrderInput plan,String strategy,List<SourceKey> priority) {}
    public record DemandCapacityInput(Reference demandBasis,OrderInput plan,String strategy,List<String> sharedMaterialKeys) {}
    private enum MaterialCalculation { SAVE, ARRIVAL_PREVIEW, CAPACITY_PREVIEW, OUTPUT }
    private static final Map<String,String> WORK_TITLES = Map.of(
        "arrival","到料计划","schedule","生产排期","outsourcing","外协安排","demand","投产物料需求");
    private static final Map<String,String> WORK_PREFIXES = Map.of("arrival","DL","schedule","PQ","outsourcing","WX","demand","WL");
    private static final Set<String> MULTI_WORK = Set.of("schedule","outsourcing","arrival");
    private static final String WORK_FIELDS = """
        id::text AS id,work_no AS "workNo",kind,revision,updated_at AS "savedAt",created_at AS "createdAt",
        created_by::text AS "createdBy",updated_by::text AS "updatedBy",
        order_id::text AS "orderId",self_order_id::text AS "selfOrderId",plan_id::text AS "planId",order_based AS "orderBased"
        """;
    public record OrderArrivalInput(Integer revision,Integer workRevision,List<Arrangement> materialArrivals,String materialBasis,Long workId) {}
    public record ArrivalReference(Integer workRevision,Long planId) {}
    private record PlanSource(Long id,boolean self) {}

    /** 选择器按订单分页；通过 PO 搜索时仍显示该订单完整的 PO 概况。 */
    @GetMapping("/order-options")
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<Map<String,Object>> orderOptions(@RequestParam(defaultValue="") String keyword,
                                              @RequestParam(defaultValue="1") int page,
                                              @RequestParam(defaultValue=CUSTOMER_ORDER) String sourceType) {
        if (selfSource(sourceType)) return R.ok(SelfOrderProductionSource.options(jdbc,keyword,page));
        String from="""
            FROM biz_customer_order o WHERE o.status='approved'
              AND NOT EXISTS(SELECT 1 FROM biz_document_reversal_request r WHERE r.business_type='customer_order_unapprove'
                  AND r.business_id=o.id AND r.state='pending')
              AND (o.order_no ILIKE ? OR o.document->>'customerName' ILIKE ? OR EXISTS (
                  SELECT 1 FROM jsonb_array_elements(o.document->'pos') po WHERE po->>'number' ILIKE ?))
            """;
        String match="%"+keyword.trim()+"%";
        Long total=jdbc.queryForObject("SELECT count(*) "+from,Long.class,match,match,match);
        var rows=jdbc.queryForList("""
            SELECT 'CUSTOMER_ORDER' AS "sourceType",o.id::text AS "sourceOrderId",o.id::text AS "orderId",
                o.order_no AS "orderNo",o.document->>'customerName' AS "customerName",
                jsonb_array_length(o.document->'pos') AS "poCount"
            """+from+" ORDER BY o.id DESC LIMIT 15 OFFSET ?",match,match,match,(Math.max(page,1)-1L)*15);
        return R.ok(Map.of("rows",rows,"total",total));
    }

    @GetMapping("/order-options/{orderId}")
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<Map<String,Object>> orderOption(@PathVariable Long orderId,
                                             @RequestParam(defaultValue=CUSTOMER_ORDER) String sourceType) {
        if (selfSource(sourceType)) {
            var source=SelfOrderProductionSource.read(jdbc,orderId,false);
            var group=SelfOrderProductionSource.group(jdbc,orderId,null,source);
            var option=new LinkedHashMap<>(group);
            option.remove("lines");
            option.put("orderId",null);
            var groups=hasAvailableLines(group)?List.of(group):List.<Map<String,Object>>of();
            SelfOrderProductionSource.supplementSkus(jdbc,groups);
            option.put("groups",groups);
            option.put("stages",defaultStages());
            return R.ok(option);
        }
        var source=order(orderId,false);
        var document=JsonUtils.parseMap(source.get("document").toString());
        return R.ok(Map.of("sourceType",CUSTOMER_ORDER,"sourceOrderId",orderId.toString(),"orderId",orderId.toString(),"orderNo",source.get("order_no"),
            "customerName",text(document,"customerName"),
            "supply",ProductionPlanMaterialService.supply(Map.of(),document,Map.of()),
            "groups",availableGroups(orderId,null,source),"stages",defaultStages()));
    }

    /** 仅返回来源标识和同订单的可承接范围，选单时不创建投产计划。 */
    @GetMapping("/output-demand-options/{demandId}")
    @SaCheckPermission({"production:plan:list","production:plan:add","order:material-demand-plan:list"})
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public R<Map<String,Object>> outputDemandOption(@PathVariable String demandId) {
        var demand=demandBasisService.read(demandId,false);
        Long orderId=Long.valueOf(text(demand,"orderId"));
        var source=order(orderId,false);
        demandBasisService.checkOrder(demand,orderId,source.get("revision"));
        var option=new LinkedHashMap<>(orderOption(orderId,CUSTOMER_ORDER).getData());
        option.put("demandBasis",ProductionDemandBasisService.reference(demand));
        return R.ok(option);
    }

    /** 使用当前投产明细试算，新增与编辑沿用各自的权限，预览不写订单或计划。 */
    @PostMapping("/from-order/{orderId}/materials")
    public R<ProductionPlanMaterialService.Preview> previewMaterials(@PathVariable Long orderId,
        @RequestParam(required=false) Long planId,@RequestBody OrderInput input) {
        var source=previewSource(orderId,planId,input);
        return R.ok((ProductionPlanMaterialService.Preview)
            groupedDocument(orderId,planId,source,input,false,MaterialCalculation.ARRIVAL_PREVIEW).get("materialPlan"));
    }

    /** 反算仅给建议；先用现有承接、色码和版本校验，不在试算请求中修改订单或草稿。 */
    @PostMapping("/from-order/{orderId}/capacity")
    @Transactional(readOnly=true)
    public R<ProductionPlanCapacity.Result> previewCapacity(@PathVariable Long orderId,
        @RequestParam(required=false) Long planId,@RequestBody CapacityInput input) {
        var plan=input.plan();
        if (plan==null || !"material".equals(plan.planningMethod())) throw new ServiceException("请选择按物料量算投产");
        var source=previewSource(orderId,planId,plan);
        var snapshot=groupedDocument(orderId,planId,source,plan,false,MaterialCalculation.CAPACITY_PREVIEW);
        return R.ok(materialService.estimateCapacity(JsonUtils.parseMap(source.get("document").toString()),
            objects(snapshot.get("groups")),plan.estimatedSupplies(),input.strategy(),input.priority()));
    }

    /** 按已审核需求快照取计划备料量；客户端提交范围、目标量、分配方式及明确允许共享的物料。 */
    @PostMapping("/from-order/{orderId}/demand-capacity")
    @SaCheckPermission({"production:plan:list","order:material-demand-plan:list"})
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public R<Map<String,Object>> previewDemandCapacity(@PathVariable Long orderId,
        @RequestParam(required=false) Long planId,@RequestBody DemandCapacityInput input) {
        if (input.plan()==null || input.demandBasis()==null) throw new ServiceException("请先选择物料需求计划及承接范围");
        if (planId!=null) {
            StpUtil.checkPermission("production:plan:edit");
            var saved=read(planId,false);
            var reference=object(editableSnapshot(saved).get("demandBasis"));
            if (saved.get("outputConfirmedAt")!=null || !Objects.equals(reference.get("id"),input.demandBasis().id()))
                throw new ServiceException("只能试算当前草稿引用的物料需求计划");
        }
        var source=previewSource(orderId,planId,input.plan());
        // 重新试算可以读取同一需求单的新修订，用户应用结果后才更新草稿引用。
        var demand=demandBasisService.read(input.demandBasis().id(),false);
        demandBasisService.checkOrder(demand,orderId,source.get("revision"));
        var snapshot=groupedDocument(orderId,planId,source,input.plan(),false,MaterialCalculation.CAPACITY_PREVIEW);
        var groups=objects(snapshot.get("groups"));
        var scope=new HashSet<SourceKey>();
        groups.forEach(group->scope.add(groupKey(group)));
        var budget=ProductionDemandBasisService.budget(demand,scope);
        var lines=materialService.capacityLines(JsonUtils.parseMap(source.get("document").toString()),groups,budget.labels());
        var estimate=ProductionDemandBasisService.estimate(budget,lines,input.strategy(),input.sharedMaterialKeys());
        return R.ok(Map.of("lines",estimate.result().lines(),"shortages",estimate.result().shortages(),"materialLabels",estimate.labels(),
            "shareOptions",budget.shareOptions(),"demandBasis",ProductionDemandBasisService.reference(demand)));
    }

    private Map<String,Object> checkedDemandBasis(Reference reference,Long orderId,Map<String,Object> source,boolean lock) {
        var demand=demandBasisService.read(reference.id(),lock);
        demandBasisService.checkOrder(demand,orderId,source.get("revision"));
        if (!Objects.equals(reference.revision(),demand.get("revision")))
            throw new ServiceException("引用的物料需求计划版本已变化，请重新读取需求单并试算");
        return demand;
    }

    /** 新单和旧草稿的试算分别沿用新增、编辑权限，旧草稿必须仍属于路径上的订单。 */
    private Map<String,Object> previewSource(Long orderId,Long planId,OrderInput input) {
        if (planId==null) StpUtil.checkPermission("production:plan:add");
        else StpUtil.checkPermissionOr("production:plan:edit","production:plan:add");
        if (planId!=null) {
            var plan=read(planId,false);
            if (!orderId.toString().equals(plan.get("orderId")) || !"draft".equals(plan.get("status"))) {
                throw new ServiceException("只能试算当前订单的生产计划草稿");
            }
            assertRevision(plan,input.revision());
        }
        return order(orderId,false);
    }

    @GetMapping("/{id}/document")
    public R<Map<String,Object>> orderDetail(@PathVariable Long id) {
        var row=read(id,false);
        rejectSelfForLegacyWork(row);
        return outputDetail(row,id);
    }

    /** 统一投产详情使用计划主键；旧生产计划详情保持客户口径。 */
    @GetMapping("/{id}/output")
    public R<Map<String,Object>> outputDetail(@PathVariable Long id) {
        return outputDetail(read(id,false),id);
    }

    private R<Map<String,Object>> outputDetail(Map<String,Object> row,Long id) {
        boolean self=isSelfPlan(row);
        var document=editableSnapshot(row);
        var displayGroups=new ArrayList<>(objects(document.get("groups")));
        row.put("document",document);
        var work=workRows(id);
        row.put("workDocuments",workDocuments(work));
        var related=new ArrayList<>(work);
        // 订单级到料可以先于投产存在。调度台给出追溯入口，预计齐料仍使用本投产范围的实际分配。
        if (!self) {
            related.addAll(jdbc.queryForList("SELECT "+WORK_FIELDS+" FROM biz_production_work WHERE order_based AND order_id=?",
                Long.valueOf(text(row,"orderId"))));
        }
        row.put("workDocumentsByKind",summarizeWork(related));
        row.put("supply",document.get("supply"));
        if ("draft".equals(row.get("status")) && StpUtil.hasPermission("production:plan:edit")) {
            try {
                var ref=new PlanSource(Long.valueOf(text(row,self?"sourceOrderId":"orderId")),self);
                var available=availableOutputGroups(ref,id,outputOrder(ref,false));
                // 保留已保存的行及数量，另返回同订单当前可新增承接的来源。
                row.put("sourceGroups",available);
                displayGroups.addAll(available);
            } catch (ServiceException error) {
                row.put("sourceProblem",error.getMessage());
            }
        }
        if (self) SelfOrderProductionSource.supplementSkus(jdbc,displayGroups);
        return R.ok(row);
    }

    @PostMapping("/from-order/{orderId}/document")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    @Log(title="新增生产计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> createOrderPlan(@PathVariable Long orderId,@RequestBody OrderInput input) {
        var source=order(orderId,true);
        var document=groupedDocument(orderId,null,source,input,false);
        Long id=insert(orderId,source.get("revision"),null,null,document);
        var after=read(id,false);
        BusinessAudit.record("新增生产计划",id,"planNo",Map.of(),audit(after));
        return orderDetail(id);
    }

    @PutMapping("/{id}/document")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    @Log(title="编辑生产计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> saveOrderPlan(@PathVariable Long id,@RequestBody OrderInput input) {
        Long orderId=orderId(id);
        var source=order(orderId,true);
        var before=draft(id,input.revision());
        rejectLegacyWorkEdit(id);
        var document=groupedDocument(orderId,id,source,input,false);
        preserveOutputConfirmation(before,document);
        carryWorkMetadata(editableSnapshot(before),document);
        updateGrouped(id,source,document,false);
        BusinessAudit.record("编辑生产计划",id,"planNo",audit(before),audit(read(id,false)));
        return orderDetail(id);
    }

    /** 按分项单据 ID 查看；来源及其他环节从关联的最新调度视图带出。 */
    @GetMapping("/work/{work}/{workId}")
    public R<Map<String,Object>> workDetail(@PathVariable String work,@PathVariable Long workId) {
        var stored=readWork(work,workId);
        if (Boolean.TRUE.equals(stored.get("orderBased"))) return R.ok(orderArrivalDetail(stored));
        return workDetail(Long.valueOf(text(stored,"planId")),stored);
    }

    /** 新增只返回订单上下文，已存到料单按独立编号读取。 */
    @GetMapping("/work/arrival/for-order/{orderId}")
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<Map<String,Object>> orderArrivalSource(@PathVariable Long orderId) {
        return R.ok(orderArrivalContext(orderId,order(orderId,false),defaultStages()));
    }

    /** 与投产到料共用一个 BOM/批次核算入口，唯一区别是使用订单交付数量。 */
    @PostMapping("/work/arrival/for-order/{orderId}/preview")
    @Transactional(readOnly=true)
    public R<ProductionPlanMaterialService.Preview> previewOrderArrival(@PathVariable Long orderId,@RequestBody OrderArrivalInput input) {
        StpUtil.checkPermissionOr("production:plan:add","production:plan:edit");
        var source=order(orderId,false);
        assertOrderArrivalRevision(source,input.revision());
        List<Stage> stages;
        if (input.workId()==null) stages=defaultStages();
        else {
            var stored=readWork("arrival",input.workId());
            if (!Boolean.TRUE.equals(stored.get("orderBased")) || !orderId.toString().equals(stored.get("orderId")))
                throw new ServiceException("到料计划不属于当前订单");
            stages=arrivalStages(stored);
        }
        return R.ok(calculateOrderArrival(source,orderArrivalContext(orderId,source,stages),stages,input));
    }

    @PostMapping("/work/arrival/from-customer-order/{orderId}")
    @Transactional
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    @Log(title="按订单新增到料计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> createOrderArrival(@PathVariable Long orderId,@RequestBody OrderArrivalInput input) {
        return R.ok(saveStandaloneArrival(orderId,null,input));
    }

    @PutMapping("/work/arrival/{workId}/order-arrival")
    @Transactional
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    @Log(title="编辑订单到料计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> updateOrderArrival(@PathVariable Long workId,@RequestBody OrderArrivalInput input) {
        var stored=readWork("arrival",workId);
        if (!Boolean.TRUE.equals(stored.get("orderBased"))) throw new ServiceException("请从投产到料入口维护该单");
        return R.ok(saveStandaloneArrival(Long.valueOf(text(stored,"orderId")),workId,input));
    }

    /** 关联仅补充追溯关系。原订单用料与已安排的批次数量继续按原单保存。 */
    @PutMapping("/work/arrival/{workId}/output-reference")
    @Transactional
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    @Log(title="关联到料计划的投产来源",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> linkOrderArrival(@PathVariable Long workId,@RequestBody ArrivalReference input) {
        var initial=readWork("arrival",workId);
        if (!Boolean.TRUE.equals(initial.get("orderBased"))) throw new ServiceException("仅订单级到料计划可补关联");
        Long orderId=Long.valueOf(text(initial,"orderId"));
        order(orderId,true);
        var saved=readWork("arrival",workId);
        if (!Boolean.TRUE.equals(saved.get("orderBased"))) throw new ServiceException("仅订单级到料计划可补关联");
        assertWorkRevision(saved,workId,input.workRevision());
        if (input.planId()!=null) {
            // 同一订单的投产修改已由订单行锁串行化，避免再锁不同订单的投产单。
            var target=read(input.planId(),false);
            if (!orderId.toString().equals(target.get("orderId")) || "cancelled".equals(target.get("status"))) {
                throw new ServiceException("请选择同一客户订单的有效投产计划");
            }
        }
        jdbc.update("""
            UPDATE biz_production_work SET plan_id=?,revision=revision+1,updated_by=?,updated_at=now() WHERE id=?
            """,input.planId(),LoginHelper.getUserId(),workId);
        var result=readWork("arrival",workId);
        BusinessAudit.record("关联到料计划的投产来源",workId,"workNo",arrivalAudit(saved),arrivalAudit(result));
        return R.ok(orderArrivalDetail(result));
    }

    private Map<String,Object> saveStandaloneArrival(Long orderId,Long workId,OrderArrivalInput input) {
        var source=order(orderId,true);
        assertOrderArrivalRevision(source,input.revision());
        var existing=workId==null?Map.<String,Object>of():readWork("arrival",workId);
        assertWorkRevision(existing,workId,input.workRevision());
        if (input.workId()!=null && !input.workId().equals(workId)) throw new ServiceException("到料单号不一致，请重新打开");
        var stages=workId==null?defaultStages(true):arrivalStages(existing);
        var context=orderArrivalContext(orderId,source,stages);
        var preview=calculateOrderArrival(source,context,stages,input);
        if (!preview.basis().equals(input.materialBasis())) throw new ServiceException("订单或 BOM 已变化，请重新带出用料");
        var document=mutableDocument(context);
        document.put("materialArrivals",input.materialArrivals()==null?List.of():input.materialArrivals());
        putMaterialReview(document,preview);
        var storedPlan=text(existing,"planId");
        Long id=persistWork("arrival",new PlanSource(orderId,false),storedPlan.isBlank()?null:Long.valueOf(storedPlan),workId,context,true);
        var saved=readWork("arrival",id);
        BusinessAudit.record("保存订单到料计划",id,"workNo",arrivalAudit(existing),arrivalAudit(saved));
        return orderArrivalDetail(saved);
    }

    private static Map<String,Object> arrivalAudit(Map<String,Object> record) {
        if (record.isEmpty()) return Map.of();
        var audit=new LinkedHashMap<String,Object>();
        audit.put("workNo",record.get("workNo"));
        audit.put("关联投产",record.get("planId"));
        audit.put("修订",record.get("revision"));
        audit.put("到料安排",object(object(record.get("payload")).get("document")).get("materialArrivals"));
        return audit;
    }

    private static void assertOrderArrivalRevision(Map<String,Object> order,Integer revision) {
        if (revision==null || !revision.equals(order.get("revision"))) throw new ServiceException("来源订单已变化，请重新打开");
    }

    private Map<String,Object> orderArrivalContext(Long orderId,Map<String,Object> source,List<Stage> stages) {
        var raw=JsonUtils.parseMap(text(source,"document"));
        var context=new LinkedHashMap<String,Object>();
        context.put("orderId",orderId.toString());
        context.put("orderNo",source.get("order_no"));
        context.put("customerName",text(raw,"customerName"));
        context.put("supply",ProductionPlanMaterialService.supply(Map.of(),raw,Map.of()));
        context.put("revision",source.get("revision"));
        context.put("status","draft");
        context.put("orderBased",true);
        // 直接枚举订单交付范围。已有投产占用不会扣减订单口径的 BOM 数量。
        var groups=new ArrayList<Map<String,Object>>();
        for (var po:objects(raw.get("pos"))) {
            int batches=objects(po.get("deliveries")).size();
            for (int index=0;index<Math.max(batches,1);index++) {
                var group=sourceData(orderId,text(po,"number"),batches==0?null:index,null,source,false);
                var lines=objects(group.get("lines"));
                if (lines.isEmpty()) continue;
                long total=0;
                for (var line:lines) {
                    int quantity=number(line.get("batchQuantity"));
                    line.put("production",quantity);
                    line.put("committed",quantity);
                    total+=quantity;
                }
                group.put("committedTotal",total);
                group.put("productionTotal",total);
                group.put("stages",stages);
                groups.add(group);
            }
        }
        var document=new LinkedHashMap<String,Object>();
        document.put("groups",groups);
        document.put("stages",stages);
        document.put("arrivals",List.of());
        document.put("materialArrivals",List.of());
        context.put("document",document);
        return context;
    }

    @SuppressWarnings("unchecked")
    private static Map<String,Object> mutableDocument(Map<String,Object> context) {
        return (Map<String,Object>)context.get("document");
    }

    /** 到料单保存后继续按本单工段核对，档案停用及改名不改变已有物料安排。 */
    static List<Stage> arrivalStages(Map<String,Object> stored) {
        var document=object(object(stored.get("payload")).get("document"));
        if (document.get("stages")==null) return LEGACY_STAGES;
        // 到料档只引用工段标识和名称，工段日期由排期单维护。
        return objects(document.get("stages")).stream()
            .map(row->new Stage(text(row,"key"),text(row,"name"),null,null)).toList();
    }

    private ProductionPlanMaterialService.Preview calculateOrderArrival(Map<String,Object> order,Map<String,Object> context,
                                                                         List<Stage> stages,OrderArrivalInput input) {
        return materialService.preview(JsonUtils.parseMap(text(order,"document")),objects(mutableDocument(context).get("groups")),
            stages,input.materialArrivals()==null?List.of():input.materialArrivals(),false);
    }

    private Map<String,Object> orderArrivalDetail(Map<String,Object> stored) {
        Map<String,Object> result=new LinkedHashMap<>(JsonUtils.parseMap(JsonUtils.toJsonString(stored.get("payload"))));
        Long orderId=Long.valueOf(text(stored,"orderId"));
        try {
            var source=order(orderId,false);
            if (!Objects.equals(result.get("revision"),source.get("revision"))) {
                // 只刷新订单范围，保留人工安排供核对。保存前必须基于新订单版本重新算料。
                var revised=orderArrivalContext(orderId,source,arrivalStages(stored));
                var document=mutableDocument(revised);
                var previous=mutableDocument(result);
                document.put("materialArrivals",previous.get("materialArrivals"));
                document.put("materialPlan",previous.get("materialPlan"));
                result=revised;
            }
        } catch (ServiceException error) {
            result.put("sourceProblem",error.getMessage());
        }
        var header=new LinkedHashMap<>(stored);
        header.remove("payload");
        result.put("workRecord",header);
        var planId=text(stored,"planId");
        if (!planId.isBlank()) {
            var linked=read(Long.valueOf(planId),false);
            result.put("referencePlanId",planId);
            result.put("outputNo",linked.get("outputNo"));
        }
        return result;
    }

    /** 新开分项使用已存投产的来源与生产范围，分项地址无需提供客户订单号或自主订单号。 */
    @GetMapping("/work/{work}/from-output/{id}")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<Map<String,Object>> workSource(@PathVariable String work,@PathVariable Long id) {
        requireWritableWork(work);
        var row=read(id,false);
        assertWorkingPlan(row);
        var result=outputDetail(row,id);
        result.getData().put("sourceGroups",objects(object(result.getData().get("document")).get("groups")));
        return result;
    }

    /** 只核对当前到料单的批次。其他分项及本次投产范围均从当前已保存的快照取得。 */
    @PostMapping("/work/arrival/from-output/{id}/preview")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public R<ProductionPlanMaterialService.Preview> previewOutputArrival(@PathVariable Long id,
            @RequestParam(required=false) Long workId,@RequestBody OrderInput input) {
        checkPreviewWorkPermission(workId);
        if (workId!=null && !id.equals(workPlanId("arrival",workId))) throw new ServiceException("到料计划不属于当前投产");
        var ref=planSource(id);
        var before=workPlan(id,input.revision(),false);
        var source=outputOrder(ref,false);
        var saved=snapshotInput(editableSnapshot(before));
        var merged=mergeWork("arrival",saved,input);
        return R.ok((ProductionPlanMaterialService.Preview) workDocument(ref,id,source,merged,before,
            MaterialCalculation.ARRIVAL_PREVIEW).get("materialPlan"));
    }

    @PostMapping("/work/schedule/from-output/{id}/preview")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<Map<String,Object>> previewNewSchedule(@PathVariable Long id,@RequestBody WorkSave request) {
        return R.ok(previewSchedule(id,null,request));
    }

    @PostMapping("/work/schedule/{workId}/preview")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    public R<Map<String,Object>> previewSavedSchedule(@PathVariable Long workId,@RequestBody WorkSave request) {
        return R.ok(previewSchedule(workPlanId("schedule",workId),workId,request));
    }

    private Map<String,Object> previewSchedule(Long id,Long workId,WorkSave request) {
        var input=request.input();
        if (input==null) throw new ServiceException("请填写拟调整的排期明细");
        var ref=planSource(id);
        var before=workPlan(id,input.revision(),false);
        var source=outputOrder(ref,false);
        var stored=workRows(id);
        var existing=existingWork("schedule",workId,stored);
        assertWorkRevision(existing,workId,request.workRevision());
        var snapshot=editableSnapshot(before);
        var saved=snapshotInput(snapshot);
        var proposed=prepareWorkPayload("schedule",saved,input,request.vendor(),workId!=null);
        var merged=projectWork("schedule",saved,input.revision(),stored,workId,proposed);
        var after=workDocument(ref,id,source,merged,before,MaterialCalculation.OUTPUT);
        // 重新核算预计齐料；BOM 或范围失效时按当期需求展示缺料，保留原到料数据供经办人核对。
        var groups=objects(after.get("groups"));
        var order=JsonUtils.parseMap(text(source,"document"));
        var materials=previewScheduleMaterials(order,groups,merged);
        return Map.of("groups",ProductionScheduleImpact.compare(snapshot,groups,object(existing.get("payload")),proposed,stored,materials));
    }

    private ProductionPlanMaterialService.Preview previewScheduleMaterials(Map<?,?> order,List<Map<String,Object>> groups,OrderInput input) {
        if (input.materialBasis()!=null && input.materialArrivals()!=null) {
            try {
                var result=materialService.preview(order,groups,input.stages(),input.materialArrivals(),false);
                if (input.materialBasis().equals(result.basis())) return result;
            } catch (ServiceException stale) {
                // 旧批次的物料、来源或单位失效。当前预计齐料不计入该批次。
            }
        }
        return materialService.preview(order,groups,input.stages(),List.of(),false);
    }

    @PostMapping("/work/{work}/from-output/{id}")
    @Transactional
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    @Log(title="新增生产分项单据",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> createWork(@PathVariable String work,@PathVariable Long id,@RequestBody WorkSave request) {
        return saveWorkDocument(work,id,null,request);
    }

    @PutMapping("/work/{work}/{workId}")
    @Transactional
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    @Log(title="编辑生产分项单据",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> updateWork(@PathVariable String work,@PathVariable Long workId,@RequestBody WorkSave request) {
        return saveWorkDocument(work,workPlanId(work,workId),workId,request);
    }

    private R<Map<String,Object>> saveWorkDocument(String work,Long id,Long workId,WorkSave request) {
        requireWritableWork(work);
        if (request.input()==null) throw new ServiceException("请填写分项单据明细");
        var ref=planSource(id);
        var source=outputOrder(ref,true);
        var input=request.input();
        var before=workPlan(id,input.revision(),true);
        var stored=workRows(id);
        var existing=existingWork(work,workId,stored);
        assertWorkRevision(existing,workId,request.workRevision());
        var snapshot=editableSnapshot(before);
        var saved=snapshotInput(snapshot);
        boolean arrival="arrival".equals(work);
        // 本单只存本次安排。锁定投产后用其余单据和本单的新值重建汇总，避免编辑时重复累加。
        Map<String,Object> ownPayload=arrival?workPayload(work,JsonUtils.parseMap(JsonUtils.toJsonString(input)))
            :prepareWorkPayload(work,saved,input,request.vendor(),workId!=null);
        if (ref.self()) {
            if (arrival && input.materialArrivals()==null) throw new ServiceException("自主投产到料须按物料登记预计批次");
            ownPayload.put("scopeKey",SelfOrderProductionSource.SCOPE);
            for (var group:objects(ownPayload.get("groups"))) group.put("scopeKey",SelfOrderProductionSource.SCOPE);
        }
        var defaults=new HashSet<String>();
        var merged=arrival?projectArrivals(saved,input,stored,workId,defaults)
            :projectWork(work,saved,input.revision(),stored,workId,ownPayload);
        var document=workDocument(ref,id,source,merged,before,arrival?MaterialCalculation.SAVE:MaterialCalculation.OUTPUT);
        if (!arrival) preserveWorkMaterials(work,source,snapshot,document);
        else if (document.get("materialPlan") instanceof ProductionPlanMaterialService.Preview preview) {
            // 同物料既有默认又有手选时，以本次服务端 BOM 核算出的推荐工段为准。
            checkDefaultStages(defaults,merged.materialArrivals(),preview.rows());
            ownPayload.put("materialPlan",Map.of("rows",preview.rows(),"basis",preview.basis()));
        }
        // 分项保存不修改投产时的约定日期。
        var originalDates=new HashMap<SourceKey,Object>();
        for (var g:objects(snapshot.get("groups"))) originalDates.put(groupKey(g),g.get("dueDate"));
        for (var g:objects(document.get("groups"))) g.put("dueDate",originalDates.get(groupKey(g)));
        document.put("dueDate",snapshot.get("dueDate"));
        preserveOutputConfirmation(before,document);
        markWork(work,snapshot,document);
        // 独立单据是该分项的保存记录。调度快照在同一事务中更新，供其他环节计算及旧单回读。
        if ("schedule".equals(work) && workId!=null) ProductionTaskService.preserveSchedule(jdbc,workId,ownPayload);
        if ("outsourcing".equals(work)) ProductionTaskService.preserveOutsourcing(jdbc,id,document);
        Long savedWorkId=persistWork(work,ref,id,workId,ownPayload,false);
        updateGrouped(id,source,document,false);
        var updated=readWork(work,savedWorkId);
        BusinessAudit.record("保存"+WORK_TITLES.get(work),Long.valueOf(text(updated,"id")),"workNo",
            existing.isEmpty()?Map.of():namedWorkAudit(existing,before,work),namedWorkAudit(updated,read(id,false),work));
        return workDetail(id,updated);
    }

    private R<Map<String,Object>> workDetail(Long planId,Map<String,Object> stored) {
        var result=outputDetail(planId);
        // 分项已经按编号读取，调度汇总生成后直接附上本单，不重复查全套分项。
        if ("arrival".equals(stored.get("kind"))) {
            // 排期使用主单汇总，按单号打开到料计划则只回填该单。避免第二次保存复制别单的批次。
            var document=mutableDocument(result.getData());
            var payload=object(stored.get("payload"));
            if (!Objects.equals(document.get("materialBasis"),payload.get("materialBasis"))) document.remove("materialBasis");
            for (var field:List.of("arrivalMode","materialDate","arrivals","materialArrivals")) {
                if (payload.containsKey(field)) document.put(field,payload.get(field));
                else document.remove(field);
            }
        }
        result.getData().put("workRecord",stored);
        return result;
    }

    private List<Map<String,Object>> workRows(Long planId) {
        var rows=jdbc.queryForList("SELECT "+WORK_FIELDS+",document::text AS payload FROM biz_production_work WHERE plan_id=? AND NOT order_based ORDER BY id",planId);
        for (var row:rows) row.put("payload",JsonUtils.parseMap(text(row,"payload")));
        return rows;
    }

    private Map<String,Object> readWork(String work,Long workId) {
        validateWork(work);
        var rows=jdbc.queryForList("SELECT "+WORK_FIELDS+",document::text AS payload FROM biz_production_work WHERE id=? AND kind=?",workId,work);
        if (rows.isEmpty()) throw new ServiceException("分项单据不存在");
        var row=rows.getFirst();
        if (row.get("selfOrderId")!=null) SelfOrderProductionSource.requireAccess(jdbc,Long.valueOf(text(row,"selfOrderId")));
        row.put("payload",JsonUtils.parseMap(text(row,"payload")));
        return row;
    }

    private static Map<String,List<Map<String,Object>>> summarizeWork(List<Map<String,Object>> rows) {
        var result=new LinkedHashMap<String,List<Map<String,Object>>>();
        for (var row:rows) {
            var summary=new LinkedHashMap<>(row);
            var payload=object(summary.remove("payload"));
            summary.put("vendor",payload.get("vendor"));
            summary.put("targets",objects(payload.get("groups")).stream().map(ProductionPlanController::groupKey).toList());
            result.computeIfAbsent(text(row,"kind"),key->new ArrayList<>()).add(summary);
        }
        return result;
    }

    /** 仅保存本单选中的 PO。工段定义从投产计划带入，日期按本单维护。 */
    static Map<String,Object> prepareWorkPayload(String work,OrderInput saved,OrderInput input,String vendor,boolean existing) {
        var payload=new LinkedHashMap<String,Object>();
        var available=new HashSet<SourceKey>();
        for (var group:saved.groups()) available.add(sourceKey(group.poNumber(),group.deliveryIndex()));
        var selected=new HashSet<SourceKey>();
        var own=new ArrayList<Map<String,Object>>();
        boolean schedule="schedule".equals(work);
        if (!schedule) {
            String name=limited(vendor,120,"外协厂家");
            if (name.isEmpty()) throw new ServiceException("请填写外协厂家");
            payload.put("vendor",name);
        } else {
            payload.put("stages",input.stages());
            payload.put("shippingDate",input.shippingDate());
            // 排期备注属于独立分项，保存在本单载荷中。
            payload.put("remark",limited(input.remark(),500,"排期备注"));
        }
        for (var group:input.groups()==null?List.<GroupInput>of():input.groups()) {
            if (group==null) throw new ServiceException("请选择有效的 PO 或交付批次");
            var key=sourceKey(group.poNumber(),group.deliveryIndex());
            if (!available.contains(key) || !selected.add(key)) throw new ServiceException("PO 或交付批次不属于本投产计划，或重复选入");
            if (!schedule && (group.outsourcing()==null || group.outsourcing().isEmpty())) continue;
            var row=new LinkedHashMap<String,Object>();
            row.put("poNumber",key.poNumber());
            row.put("deliveryIndex",key.deliveryIndex());
            if (schedule) {
                row.put("stageOverrides",group.stageOverrides());
                row.put("shippingOverride",group.shippingOverride());
            } else row.put("outsourcing",group.outsourcing());
            own.add(row);
        }
        // 已有单可移出最后一个范围，释放排期与外协额度，同时保留编号和历史审计。
        if (own.isEmpty() && !existing) throw new ServiceException(schedule?"请至少选择一个本次排期的 PO 或交付批次":"请至少填写一行外协安排");
        payload.put("groups",own);
        return payload;
    }

    /** 用本类型的所有原单重建汇总；只有被编辑的原单用本次内容替换。 */
    private OrderInput projectWork(String work,OrderInput saved,Integer revision,List<Map<String,Object>> stored,
                                   Long replaced,Map<String,Object> proposed) {
        var records=new ArrayList<OrderInput>();
        for (var row:stored) {
            if (!work.equals(row.get("kind")) || Objects.equals(text(row,"id"),Objects.toString(replaced,""))) continue;
            records.add(JsonUtils.parseObject(JsonUtils.toJsonString(row.get("payload")),OrderInput.class));
        }
        records.add(JsonUtils.parseObject(JsonUtils.toJsonString(proposed),OrderInput.class));
        return mergeWorkSlices(work,saved,revision,records);
    }

    OrderInput mergeWorkSlices(String work,OrderInput saved,Integer revision,List<OrderInput> records) {
        boolean schedule="schedule".equals(work);
        var slots=new HashMap<SourceKey,GroupInput>();
        var orders=new HashMap<SourceKey,List<Outsourcing>>();
        var expectedStages=(saved.stages()==null?LEGACY_STAGES:saved.stages()).stream()
            .map(stage->new Stage(stage.key(),stage.name(),null,null)).toList();
        var stageKeys=new LinkedHashSet<String>();
        for (var stage:expectedStages) stageKeys.add(stage.key());
        for (var record:records) {
            var ownStages=schedule?stages(new Input(null,null,null,null,null,null,record.stages(),null,null),false):List.<Stage>of();
            if (schedule && !ownStages.stream().map(Stage::key).allMatch(stageKeys::contains)) {
                throw new ServiceException("排期工段须来自投产计划");
            }
            if (record.groups()==null) continue;
            for (var group:record.groups()) {
                var key=sourceKey(group.poNumber(),group.deliveryIndex());
                if (schedule) {
                    var dates=applyStageOverrides(ownStages,group.stageOverrides()==null?List.of():group.stageOverrides());
                    var overrides=dates.stream().filter(stage->stage.start()!=null || stage.end()!=null)
                        .map(stage->new StageDates(stage.key(),stage.start(),stage.end())).toList();
                    var shipping=group.shippingOverride()!=null?group.shippingOverride():record.shippingDate();
                    if (slots.putIfAbsent(key,new GroupInput(key.poNumber(),key.deliveryIndex(),null,null,overrides,shipping,null))!=null) {
                        throw new ServiceException(key.poNumber()+" 的该交付范围已在其他排期单，请从原单调整");
                    }
                } else if (group.outsourcing()!=null) {
                    // 同规格、工段或工序的厂商配额合并后，交给原投产上限校验。
                    orders.computeIfAbsent(key,k->new ArrayList<>()).addAll(group.outsourcing());
                }
            }
        }
        var groups=new ArrayList<GroupInput>();
        for (var group:saved.groups()) {
            var key=sourceKey(group.poNumber(),group.deliveryIndex());
            var slot=slots.remove(key);
            var allocations=orders.remove(key);
            groups.add(new GroupInput(group.poNumber(),group.deliveryIndex(),group.dueDate(),group.lines(),
                schedule?(slot==null?List.of():slot.stageOverrides()):group.stageOverrides(),
                schedule?(slot==null?null:slot.shippingOverride()):group.shippingOverride(),
                schedule?group.outsourcing():allocations));
        }
        if (!slots.isEmpty() || !orders.isEmpty()) throw new ServiceException("已有分项引用了不在本次投产的 PO 或交付批次");
        return new OrderInput(revision,groups,schedule?expectedStages:saved.stages(),saved.arrivalMode(),saved.materialDate(),
            saved.arrivals(),schedule?null:saved.shippingDate(),saved.remark(),saved.materialArrivals(),saved.materialBasis(),
            saved.planningMethod(),saved.estimatedSupplies());
    }

    private static void validateWork(String work) {
        if (work==null || !WORK_TITLES.containsKey(work)) throw new ServiceException("生产计划环节无效");
    }

    private static void requireWritableWork(String work) {
        validateWork(work);
        if ("demand".equals(work)) throw new ServiceException("投产算料已并入物料需求计划，请从统一入口保存");
    }

    private static void checkPreviewWorkPermission(Long workId) {
        StpUtil.checkPermission(workId==null?"production:plan:add":"production:plan:edit");
    }

    private static Map<String,Object> existingWork(String work,Long workId,List<Map<String,Object>> rows) {
        if (workId==null) return Map.of();
        return rows.stream().filter(row->work.equals(row.get("kind")) && workId.toString().equals(row.get("id")))
            .findFirst().orElse(Map.of());
    }

    private static OrderInput snapshotInput(Map<String,Object> document) {
        return JsonUtils.parseObject(JsonUtils.toJsonString(document),OrderInput.class);
    }

    private Long workPlanId(String work,Long workId) {
        var stored=readWork(work,workId);
        if (Boolean.TRUE.equals(stored.get("orderBased"))) throw new ServiceException("请在订单到料入口维护该单");
        return Long.valueOf(text(stored,"planId"));
    }

    /** 订单级到料另供调度追溯。这里仅取按本次投产量维护的分项。 */
    private static Map<String,Object> workDocuments(List<Map<String,Object>> rows) {
        var result=new LinkedHashMap<String,Object>();
        for (var row:rows) {
            var header=new LinkedHashMap<>(row);
            header.remove("payload");
            result.put(text(row,"kind"),header);
        }
        return result;
    }

    private static void assertWorkRevision(Map<?,?> existing,Long workId,Integer revision) {
        if (workId==null) {
            if (!existing.isEmpty()) throw new ServiceException("该投产计划已有此类单据，请打开原单维护");
        } else if (!workId.toString().equals(existing.get("id")) || revision==null || !revision.equals(existing.get("revision"))) {
            throw new ServiceException("分项单据已变化，请刷新后重试");
        }
    }

    private Long persistWork(String work,PlanSource source,Long planId,Long workId,Map<String,Object> payload,boolean orderBased) {
        Long actor=LoginHelper.getUserId();
        Long customer=source.self()?null:source.id();
        Long self=source.self()?source.id():null;
        // 投产级和订单级分别由投产行锁及订单行锁保护写入，两个外键始终与既存来源对应。
        if (workId==null) {
            var prefix=WORK_PREFIXES.get(work)+LocalDate.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.BASIC_ISO_DATE)+"-";
            return jdbc.queryForObject("""
                WITH n AS (SELECT nextval(pg_get_serial_sequence('biz_production_work','id')) AS id)
                INSERT INTO biz_production_work(id,work_no,order_id,self_order_id,plan_id,kind,order_based,document,created_by,updated_by)
                SELECT n.id,?||n.id::text,?,?,?,?,?,?::jsonb,?,? FROM n RETURNING id
                """,Long.class,prefix,customer,self,planId,work,orderBased,JsonUtils.toJsonString(payload),actor,actor);
        }
        int changed=jdbc.update("""
            UPDATE biz_production_work SET document=?::jsonb,revision=revision+1,updated_by=?,updated_at=now()
            WHERE id=? AND order_id IS NOT DISTINCT FROM ?::bigint AND self_order_id IS NOT DISTINCT FROM ?::bigint
              AND plan_id IS NOT DISTINCT FROM ?::bigint AND kind=? AND order_based=?
            """,JsonUtils.toJsonString(payload),actor,workId,customer,self,planId,work,orderBased);
        if (changed!=1) throw new ServiceException("分项来源已变化，请刷新后重试");
        return workId;
    }

    private void rejectLegacyWorkEdit(Long id) {
        var linked=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM biz_production_work WHERE plan_id=?)",Boolean.class,id);
        if (Boolean.TRUE.equals(linked)) throw new ServiceException("已有独立分项单据，请从调度概览打开原单维护");
    }

    private static Map<String,Object> workPayload(String work,Map<String,Object> document) {
        var result=new LinkedHashMap<String,Object>();
        var fields=switch (work) {
            case "arrival" -> List.of("arrivalMode","materialDate","arrivals","materialArrivals","materialBasis");
            case "schedule" -> List.of("stages","shippingDate");
            case "demand" -> List.of("materialDemand");
            default -> List.<String>of();
        };
        for (var field:fields) if (document.containsKey(field)) result.put(field,document.get(field));
        if ("schedule".equals(work) || "outsourcing".equals(work)) {
            result.put("groups",objects(document.get("groups")).stream().map(group->{
                var row=new LinkedHashMap<String,Object>();
                row.put("poNumber",group.get("poNumber"));
                row.put("deliveryIndex",group.get("deliveryIndex"));
                if ("schedule".equals(work)) {
                    row.put("stageOverrides",group.get("stageOverrides"));
                    row.put("shippingOverride",group.get("shippingOverride"));
                } else row.put("outsourcing",group.get("outsourcing"));
                return row;
            }).toList());
        }
        return result;
    }

    private Map<String,Object> namedWorkAudit(Map<?,?> workRow,Map<String,Object> plan,String work) {
        var result=workAudit(work,plan);
        result.put("workNo",workRow.get("workNo"));
        result.put("分项版本",workRow.get("revision"));
        if (workRow.containsKey("payload")) result.put("本单内容",workRow.get("payload"));
        return result;
    }

    static OrderInput projectArrivals(OrderInput saved,OrderInput input,List<Map<String,Object>> stored,Long workId,Set<String> defaults) {
        var all=new LinkedHashMap<String,Arrangement>();
        for (var row:stored) {
            if (!"arrival".equals(row.get("kind")) || Objects.equals(text(row,"id"),Objects.toString(workId,""))) continue;
            var previous=JsonUtils.parseObject(JsonUtils.toJsonString(row.get("payload")),OrderInput.class);
            if (previous.materialArrivals()==null || input.materialArrivals()==null)
                throw new ServiceException("旧版整单到料需先改为按物料安排，再增加其他到料单");
            // 旧依据的其他单据保留原状并单列待复核，避免两张旧单互相阻塞换料。
            // 当前提交的依据稍后由 groupedDocument 与实际 BOM 比对，不能自行指定版本绕过校验。
            if (!Objects.equals(previous.materialBasis(),input.materialBasis())) continue;
            appendArrangements(all,previous.materialArrivals(),defaults);
        }
        if (input.materialArrivals()==null) return mergeWork("arrival",saved,input);
        appendArrangements(all,input.materialArrivals(),defaults);
        var merged=new OrderInput(input.revision(),null,null,input.arrivalMode(),input.materialDate(),
            input.arrivals(),null,null,List.copyOf(all.values()),input.materialBasis(),null,null);
        return mergeWork("arrival",saved,merged);
    }

    static void checkDefaultStages(Set<String> defaults,List<Arrangement> arrangements,List<ProductionPlanMaterialService.Row> materials) {
        if (defaults.isEmpty()) return;
        var recommended=new HashMap<String,String>();
        for (var material:materials) recommended.put(material.key(),material.suggestedStage());
        for (var row:arrangements) {
            if (defaults.contains(row.key()) && row.stageKey()!=null && !row.stageKey().equals(recommended.get(row.key())))
                throw new ServiceException("同一物料的到料单引用了不同工段，请先核对");
        }
    }

    static void appendArrangements(Map<String,Arrangement> all,List<Arrangement> rows,Set<String> defaults) {
        var keys=new HashSet<String>();
        for (var row:rows) {
            if (row==null || row.key()==null || !keys.add(row.key())) throw new ServiceException("单内物料重复或缺失");
            if (row.batches()==null || row.batches().isEmpty()) {
                all.putIfAbsent(row.key(),row);
                continue;
            }
            if (row.stageKey()==null) defaults.add(row.key());
            var previous=all.get(row.key());
            if (previous==null || previous.batches()==null || previous.batches().isEmpty()) all.put(row.key(),row);
            else {
                if (previous.stageKey()!=null && row.stageKey()!=null && !previous.stageKey().equals(row.stageKey()))
                    throw new ServiceException("同一物料的到料单引用了不同工段，请先核对");
                var batches=new ArrayList<>(previous.batches());
                batches.addAll(row.batches());
                all.put(row.key(),new Arrangement(row.key(),row.stageKey()==null?previous.stageKey():row.stageKey(),batches));
            }
        }
    }

    static OrderInput mergeWork(String work,OrderInput saved,OrderInput request) {
        boolean arrival="arrival".equals(work);
        boolean schedule="schedule".equals(work);
        var changes=new HashMap<SourceKey,GroupInput>();
        if (!arrival) {
            for (var change:request.groups()==null?List.<GroupInput>of():request.groups()) {
                if (change==null || changes.putIfAbsent(sourceKey(change.poNumber(),change.deliveryIndex()),change)!=null) {
                    throw new ServiceException("PO 或交付批次不能重复");
                }
            }
        }
        var groups=new ArrayList<GroupInput>();
        for (var original:saved.groups()) {
            var change=changes.remove(sourceKey(original.poNumber(),original.deliveryIndex()));
            groups.add(change==null?original:new GroupInput(original.poNumber(),original.deliveryIndex(),original.dueDate(),
                original.lines(),schedule?change.stageOverrides():original.stageOverrides(),
                schedule?change.shippingOverride():original.shippingOverride(),
                schedule?original.outsourcing():change.outsourcing()));
        }
        if (!changes.isEmpty()) throw new ServiceException("不能维护未纳入本单的 PO 或交付批次");
        return new OrderInput(request.revision(),groups,schedule?request.stages():saved.stages(),
            arrival?request.arrivalMode():saved.arrivalMode(),arrival?request.materialDate():saved.materialDate(),
            arrival?request.arrivals():saved.arrivals(),schedule?request.shippingDate():saved.shippingDate(),saved.remark(),
            arrival?request.materialArrivals():saved.materialArrivals(),arrival?request.materialBasis():saved.materialBasis(),
            saved.planningMethod(),saved.estimatedSupplies());
    }

    /** 排期可在缺料时先保存。仅在已有核对且依据仍匹配时刷新预计齐料和风险。 */
    private void preserveWorkMaterials(String work,Map<String,Object> order,Map<String,Object> saved,Map<String,Object> next) {
        if (saved.containsKey("materialPlan")) {
            next.put("materialPlan",saved.get("materialPlan"));
            // 排期与外协只调整所负责的分项；原投产范围仍可用其采用的 BOM 展开需求。
            if (outputQuantities(saved).equals(outputQuantities(next))) preserveDemandBomBasis(saved,next);
        }
        if ("outsourcing".equals(work)) {
            if (saved.containsKey("materialBasis")) next.put("materialBasis",saved.get("materialBasis"));
            copyMaterialDates(saved,next);
            return;
        }
        // 排期与到料分开保存。工段仍被到料引用时，撤销工段须先调整引用。
        var input=JsonUtils.parseObject(JsonUtils.toJsonString(next),OrderInput.class);
        var stages=input.stages().stream().map(Stage::key).toList();
        if (input.materialArrivals()==null) return;
        if (input.materialArrivals().stream().anyMatch(row->row.stageKey()!=null && !stages.contains(row.stageKey()))) {
            throw new ServiceException("该工段已有首次用料安排，请先在到料计划调整引用");
        }
        if (saved.get("materialBasis")==null) return;
        try {
            var materials=materialService.preview(JsonUtils.parseMap(order.get("document").toString()),
                objects(next.get("groups")),input.stages(),input.materialArrivals(),false);
            if (materials.basis().equals(saved.get("materialBasis"))) putMaterialReview(next,materials);
        } catch (ServiceException stale) {
            // 旧到料安排与当前 BOM 不再匹配时保留填报，标记待核对，不阻断排期草稿。
        }
    }

    @GetMapping("/{id}/work/demand/preview")
    @Transactional(readOnly=true)
    public R<ProductionPlanMaterialService.Preview> previewWorkDemand(@PathVariable Long id,@RequestParam Integer revision) {
        var row=read(id,false);
        rejectSelfForLegacyWork(row);
        assertRevision(row,revision);
        return R.ok(calculateWorkDemand(row,order(Long.valueOf(text(row,"orderId")),false)));
    }

    /** 旧生产入口保留明确的迁移提示，避免旧页面或收藏地址继续创建另一套需求单。 */
    @PostMapping("/{id}/work/demand")
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    public R<Map<String,Object>> saveWorkDemand(@PathVariable Long id) {
        throw new ServiceException("投产算料已并入物料需求计划，请从统一入口保存");
    }

    private ProductionPlanMaterialService.Preview calculateWorkDemand(Map<String,Object> row,Map<String,Object> order) {
        var snapshot=editableSnapshot(row);
        // 正式用量不因工段的增减和改名改变。统一传标准工段，避免派生工段提示改变算料依据。
        return materialService.preview(JsonUtils.parseMap(order.get("document").toString()),
            objects(snapshot.get("groups")),LEGACY_STAGES,List.of(),false);
    }

    private static void carryWorkMetadata(Map<String,Object> saved,Map<String,Object> next) {
        for (var key:List.of("workProgress","materialDemand","demandBasis")) if (saved.containsKey(key)) next.putIfAbsent(key,saved.get(key));
    }

    private static void markWork(String work,Map<String,Object> saved,Map<String,Object> next) {
        carryWorkMetadata(saved,next);
        var progress=new LinkedHashMap<Object,Object>(object(saved.get("workProgress")));
        progress.put(work,Map.of("savedAt",java.time.Instant.now().toString(),"savedBy",LoginHelper.getUserId().toString()));
        next.put("workProgress",progress);
    }

    private Map<String,Object> workAudit(String work,Map<String,Object> row) {
        var result=audit(row);
        var document=object(row.get("document"));
        switch (work) {
            case "arrival" -> {
                result.put("预计到料日",document.get("materialDate"));
                result.put("到料批次",document.get("arrivals"));
                result.put("物料安排",document.get("materialArrivals"));
            }
            case "schedule" -> {
                result.put("统一排期",document.get("stages"));
                result.put("预计可发货日",document.get("shippingDate"));
                result.put("分批排期",objects(document.get("groups")).stream()
                    .map(group->Arrays.asList(groupKey(group),group.get("stageOverrides"),group.get("shippingOverride"))).toList());
            }
            case "outsourcing" -> result.put("外协范围",objects(document.get("groups")).stream()
                .map(group->Arrays.asList(groupKey(group),group.get("outsourcing"))).toList());
            case "demand" -> result.put("用料依据",object(document.get("materialDemand")).get("basis"));
            default -> throw new IllegalArgumentException(work);
        }
        result.put("环节保存",object(document.get("workProgress")).get(work));
        return result;
    }

    /** 独立投产入口使用原计划单号和同一份占用，保存时只处理来源与数量。 */
    @PostMapping("/from-order/{orderId}/output")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    @Log(title="新增投产计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> createOutput(@PathVariable Long orderId,@RequestBody OutputInput input) {
        return createOutput(new PlanSource(orderId,false),input);
    }

    /** 自主来源使用专用入口，原客户入口的裸订单 ID 始终只解释为客户订单。 */
    @PostMapping("/from-self-order/{orderId}/output")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    @Log(title="新增投产计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> createSelfOutput(@PathVariable Long orderId,@RequestBody OutputInput input) {
        return createOutput(new PlanSource(orderId,true),input);
    }

    private R<Map<String,Object>> createOutput(PlanSource ref,OutputInput input) {
        var source=outputOrder(ref,true);
        var document=outputDocument(ref,null,source,input,Map.of("stages",defaultStages(true)));
        if (!ref.self()) {
            String style=singleOutputStyle(document);
            if (style==null) throw new ServiceException("每张投产计划只能承接一个款式，可选择该款式的多个 PO 或批次");
            document.put("productionStyleId",style);
            document.put("productionStyleMode",productionStyleMode(document));
        }
        Long id=ref.self()?insertSelfOutput(ref.id(),source.get("revision"),document)
            :insert(ref.id(),source.get("revision"),null,null,document);
        BusinessAudit.record("新增投产计划",id,"planNo",Map.of(),outputAudit(read(id,false)));
        return outputDetail(id);
    }

    @PutMapping("/{id}/output")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    @Log(title="编辑投产计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> saveOutput(@PathVariable Long id,@RequestBody OutputInput input) {
        return writeOutput(id,input.revision(),input);
    }

    /** 直接审核投产单并锁定承接及加裁；沿用确认接口与权限，整单确认仍负责后续校验。 */
    @PostMapping("/{id}/output/confirm")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:confirm"})
    @Log(title="审核投产计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> confirmOutput(@PathVariable Long id,@RequestBody Action action) {
        return writeOutput(id,action.revision(),null);
    }

    private R<Map<String,Object>> writeOutput(Long id,Integer revision,OutputInput input) {
        var ref=planSource(id);
        var source=outputOrder(ref,true);
        var before=draft(id,revision);
        if (before.get("outputConfirmedAt")!=null) throw new ServiceException("投产计划已审核");
        var saved=editableSnapshot(before);
        boolean confirming=input==null;
        if (confirming) {
            // 确认只使用已保存的投产范围，确认请求不能同时改数量。
            input=JsonUtils.parseObject(JsonUtils.toJsonString(saved),OutputInput.class);
        }
        var document=outputDocument(ref,id,source,input,saved);
        if (confirming) {
            if (((Number)document.get("productionTotal")).longValue()<=0) throw new ServiceException("审核投产计划前，投产合计须大于 0");
            document.put("outputConfirmedAt",java.time.Instant.now().toString());
            document.put("outputConfirmedBy",LoginHelper.getUserId().toString());
        }
        updateGrouped(id,source,document,false);
        if (confirming) OrderAdjustmentTaskLifecycle.productionPlanApproved(jdbc,id);
        BusinessAudit.record(confirming?"审核投产计划":"编辑投产计划",id,"planNo",outputAudit(before),outputAudit(read(id,false)));
        return outputDetail(id);
    }

    /** 生产权限允许读取经过裁剪的来源字段；列表、详情均不返回订单价格。 */
    @GetMapping
    public R<Map<String,Object>> list(@RequestParam(defaultValue="") String keyword, @RequestParam(defaultValue="") String status,
                                      @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size,
                                      @RequestParam(defaultValue="") String sort,
                                      @RequestParam(defaultValue="false") boolean outputView,
                                      @RequestParam(defaultValue="") String work,@RequestParam(defaultValue="") String availableFor,
                                      @RequestParam(required=false) Long sourceOrderId,
                                      @RequestParam(defaultValue="") String sourceType,
                                      @RequestParam(defaultValue="false") boolean activeOnly) {
        boolean selfFilter=!sourceType.isEmpty() && selfSource(sourceType);
        if (!work.isEmpty()) validateWork(work);
        if (!availableFor.isEmpty()) {
            validateWork(availableFor);
            StpUtil.checkPermission("production:plan:add");
        }
        if ("arrival".equals(work)) return R.ok(arrivalList(keyword,status,page,size,sourceOrderId,sourceType,selfFilter,activeOnly));
        boolean scoped=!work.isEmpty();
        // 投产视图区分已确认投产与待确认。原生产计划状态仍用于调度视图。
        String statusExpression=outputView || scoped
            ?"CASE WHEN p.status='draft' AND p.document->>'outputConfirmedAt' IS NOT NULL THEN 'confirmed' ELSE p.status END"
            :"p.status";
        String from = " FROM biz_production_plan p " +(scoped?"JOIN biz_production_work w ON w.plan_id=p.id AND w.kind=? ":"")+"""
            WHERE p.deleted_at IS NULL AND (?='' OR %s=?)
              AND (p.plan_no ILIKE ? OR 'TP'||substr(p.plan_no,3) ILIKE ? OR p.po_number ILIKE ?
                  OR p.document->>'orderNo' ILIKE ? OR p.document->>'customerName' ILIKE ?
                  OR p.document->>'companyName' ILIKE ? OR p.document->>'batch' ILIKE ?
                  OR EXISTS (SELECT 1 FROM jsonb_array_elements(p.document->'groups') g WHERE g->>'poNumber' ILIKE ?))
            """.formatted(statusExpression);
        String match = "%" + keyword.trim() + "%";
        var params=new ArrayList<Object>();
        if (scoped) {
            params.add(work);
            from=from.replace("OR p.po_number ILIKE ?", "OR p.po_number ILIKE ? OR w.work_no ILIKE ? OR w.document->>'vendor' ILIKE ?");
        }
        params.addAll(List.of(status,status,match,match,match,match,match,match,match,match));
        if (scoped) params.addAll(List.of(match,match));
        if (!sourceType.isEmpty()) from+=selfFilter?" AND p.self_order_id IS NOT NULL":" AND p.order_id IS NOT NULL";
        if (sourceOrderId!=null) {
            // 旧调用只传原单主键时仍按客户过滤，避免请求歧义泄漏同号自主计划。
            from+=selfFilter?" AND p.self_order_id=?":" AND p.order_id=?";
            params.add(sourceOrderId);
        }
        if (!outputView && !scoped && availableFor.isEmpty()) {
            from+=" AND p.order_id IS NOT NULL";
        } else from+=selfOrderFilter("p",sourceType,selfFilter,params);
        if (activeOnly) from+=" AND p.status<>'cancelled'";
        if (!availableFor.isEmpty()) {
            // 产量计划未取消且尚无同类单据；选择后仍在事务内复核。
            from+=" AND (p.status='draft' OR (?='demand' AND p.status='confirmed'))";
            params.add(availableFor);
            if (!MULTI_WORK.contains(availableFor)) {
                from+=" AND NOT EXISTS (SELECT 1 FROM biz_production_work x WHERE x.plan_id=p.id AND x.kind=? AND NOT x.order_based)";
                params.add(availableFor);
            } else if ("schedule".equals(availableFor)) {
                from+="""
                     AND EXISTS (
                       SELECT 1 FROM jsonb_array_elements(COALESCE(p.document->'groups',
                         jsonb_build_array(jsonb_build_object('poNumber',p.po_number,'deliveryIndex',p.delivery_index)))) g
                       WHERE NOT EXISTS (
                         SELECT 1 FROM biz_production_work x
                         CROSS JOIN LATERAL jsonb_array_elements(COALESCE(NULLIF(x.document->'groups','null'::jsonb),'[]'::jsonb)) h
                         WHERE x.plan_id=p.id AND x.kind='schedule' AND COALESCE(h->>'poNumber','')=COALESCE(g->>'poNumber','')
                           AND h->>'deliveryIndex' IS NOT DISTINCT FROM g->>'deliveryIndex'))
                     """;
            }
        }
        Long total = jdbc.queryForObject("SELECT count(*) " + from, Long.class, params.toArray());
        int limit = Math.clamp(size, 1, 100);
        // 日期使用 YYYY-MM-DD 快照；排序值限定为固定 SQL，空交期始终排在最后。
        String orderBy=switch(sort) {
            case "dueAsc" -> "NULLIF(p.document->>'dueDate','') ASC NULLS LAST,";
            case "dueDesc" -> "NULLIF(p.document->>'dueDate','') DESC NULLS LAST,";
            default -> "";
        };
        params.add(limit);
        params.add((Math.max(page,1)-1L)*limit);
        String workSelect=scoped?",w.id::text AS \"workId\",w.work_no AS \"workNo\",w.updated_at AS \"workSavedAt\","
            +"w.document->>'vendor' AS vendor,w.document::text AS \"workPayload\"":"";
        var rows = jdbc.queryForList(PLAN+workSelect+",p.document::text AS document "+from+" ORDER BY "+orderBy
            +(scoped?"w.updated_at DESC,w.id DESC":"p.updated_at DESC,p.id DESC")+" LIMIT ? OFFSET ?",params.toArray());
        addListSummaries(rows);
        return R.ok(Map.of("rows",rows,"total",total));
    }

    /** 在统计与分页前应用自主订单范围。客户订单仍按生产模块既有授权读取。 */
    private static String selfOrderFilter(String alias,String sourceType,boolean selfFilter,List<Object> params) {
        if (CUSTOMER_ORDER.equals(sourceType)) return "";
        if (!selfFilter && !StpUtil.hasPermission(SelfOrderProductionSource.LIST_PERMISSION)) {
            return " AND "+alias+".self_order_id IS NULL";
        }
        var access=SelfOrderProductionSource.access();
        if (access.all()) return "";
        params.add(access.userId());
        return " AND ("+alias+".self_order_id IS NULL OR EXISTS (SELECT 1 FROM biz_self_order permitted WHERE permitted.id="
            +alias+".self_order_id AND permitted.created_by=?))";
    }

    /** 订单级客户到料可暂不关联投产；自主到料始终关联同一来源的投产。 */
    private Map<String,Object> arrivalList(String keyword,String status,int page,int size,Long sourceOrderId,
                                           String sourceType,boolean selfFilter,boolean activeOnly) {
        String from="""
            FROM biz_production_work w LEFT JOIN biz_customer_order o ON o.id=w.order_id
            LEFT JOIN biz_self_order s ON s.id=w.self_order_id
            LEFT JOIN biz_production_plan p ON p.id=w.plan_id
            WHERE w.kind='arrival' AND (p.id IS NULL OR p.deleted_at IS NULL)
              AND (?='' OR (CASE WHEN w.order_based THEN 'draft'
                   WHEN p.document->>'outputConfirmedAt' IS NOT NULL AND p.status='draft' THEN 'confirmed' ELSE p.status END)=?)
              AND (w.work_no ILIKE ? OR COALESCE(o.order_no,s.order_no) ILIKE ? OR ('TP'||substr(p.plan_no,3)) ILIKE ?
                   OR o.document->>'customerName' ILIKE ? OR s.document->>'companyName' ILIKE ? OR s.document->>'batch' ILIKE ? OR EXISTS (
                       SELECT 1 FROM jsonb_array_elements(o.document->'pos') po WHERE po->>'number' ILIKE ?))
            """;
        String match="%"+keyword.trim()+"%";
        var args=new ArrayList<Object>(List.of(status,status,match,match,match,match,match,match,match));
        if (!sourceType.isEmpty()) from+=selfFilter?" AND w.self_order_id IS NOT NULL":" AND w.order_id IS NOT NULL";
        if (sourceOrderId!=null) {
            from+=selfFilter?" AND w.self_order_id=?":" AND w.order_id=?";
            args.add(sourceOrderId);
        }
        if (activeOnly) from+=" AND (w.order_based OR p.status<>'cancelled')";
        from+=selfOrderFilter("w",sourceType,selfFilter,args);
        Long total=jdbc.queryForObject("SELECT count(*) "+from,Long.class,args.toArray());
        int limit=Math.clamp(size,1,100);
        args.add(limit);
        args.add((Math.max(page,1)-1L)*limit);
        var rows=jdbc.queryForList("""
            SELECT p.id::text AS id,w.id::text AS "workId",w.work_no AS "workNo",w.updated_at AS "workSavedAt",
                   CASE WHEN w.self_order_id IS NULL THEN 'CUSTOMER_ORDER' ELSE 'SELF_ORDER' END AS "sourceType",
                   COALESCE(w.self_order_id,w.order_id)::text AS "sourceOrderId",
                   w.order_based AS "orderBased",o.id::text AS "orderId",COALESCE(o.order_no,s.order_no) AS "orderNo",
                   o.document->>'customerName' AS "customerName",s.document->>'companyName' AS "companyName",
                   s.document->>'batch' AS batch,p.plan_no AS "planNo",
                   CASE WHEN p.plan_no LIKE 'PP%' THEN 'TP'||substr(p.plan_no,3) WHEN p.id IS NOT NULL THEN 'TP-'||p.plan_no END AS "outputNo",
                   CASE WHEN w.order_based THEN 'draft' ELSE p.status END AS status,
                   CASE WHEN NOT w.order_based THEN p.document->>'outputConfirmedAt' END AS "outputConfirmedAt",
                   CASE WHEN w.order_based THEN w.document->'document' ELSE p.document END::text AS document
            """+from+" ORDER BY w.updated_at DESC,w.id DESC LIMIT ? OFFSET ?",args.toArray());
        addListSummaries(rows);
        return Map.of("rows",rows,"total",total);
    }

    /** 每个可选来源对应一个 PO 或其中一个分批交付；此处仅供有新增权限的计划员使用。 */
    @GetMapping("/sources")
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<Map<String,Object>> sources(@RequestParam(defaultValue="") String keyword,
                                         @RequestParam(defaultValue="1") int page) {
        String from = SOURCE_FROM + """
            AND (o.order_no ILIKE ? OR po.doc->>'number' ILIKE ? OR o.document->>'customerName' ILIKE ?)
            """;
        String match="%"+keyword.trim()+"%";
        Long total=jdbc.queryForObject("SELECT count(*) "+from,Long.class,match,match,match);
        var rows=jdbc.queryForList(SOURCE_SELECT+from+SOURCE_ORDER+" LIMIT 15 OFFSET ?",
            match,match,match,(Math.max(1,page)-1L)*15);
        return R.ok(Map.of("rows",rows,"total",total));
    }

    /** 整单全选返回该订单下的所有 PO 和批次，范围与弹窗搜索及当前分页无关。 */
    @GetMapping("/sources/{orderId}/batches")
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<List<Map<String,Object>>> sourceBatches(@PathVariable Long orderId) {
        order(orderId,false);
        return R.ok(jdbc.queryForList(SOURCE_SELECT+SOURCE_FROM+" AND o.id=?"+SOURCE_ORDER,orderId));
    }

    @GetMapping("/sources/{orderId}")
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    public R<Map<String,Object>> source(@PathVariable Long orderId, @RequestParam String poNumber,
                                         @RequestParam(required=false) Integer deliveryIndex) {
        var source=sourceData(orderId,poNumber,deliveryIndex,null,order(orderId,false));
        source.put("stages",defaultStages());
        return R.ok(source);
    }

    @GetMapping("/{id}")
    public R<Map<String,Object>> detail(@PathVariable Long id) {
        var plan = read(id,false);
        rejectSelfForLegacyWork(plan);
        if ("draft".equals(plan.get("status")) && plan.get("poNumber")!=null) {
            // 编辑草稿时重新查询可承接量，本单占用应从其他计划的合计中扣除。
            Long orderId=Long.valueOf((String)plan.get("orderId"));
            try {
                var source=sourceData(orderId,(String)plan.get("poNumber"),(Integer)plan.get("deliveryIndex"),id,order(orderId,false));
                assertSameDelivery(plan,source);
                plan.put("sourceLines",source.get("lines"));
            } catch (ServiceException error) {
                // 来源失效时仍允许查看保存的快照或取消草稿。
                plan.put("sourceProblem",error.getMessage());
            }
        }
        return R.ok(plan);
    }

    @PostMapping("/from-order/{orderId}")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    @Log(title="新增生产计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> create(@PathVariable Long orderId,@RequestBody Input input) {
        var source=sourceData(orderId,input.poNumber(),input.deliveryIndex(),null,order(orderId,true));
        Long id=insertDraft(orderId,source,input);
        var after=read(id,false);
        BusinessAudit.record("新增生产计划",id,"planNo",Map.of(),audit(after));
        return detail(id);
    }

    /** 在一笔事务内承接同一订单的所选批次，按当前余量各建一张草稿。 */
    @PostMapping("/from-order/{orderId}/batch")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:add"})
    @Log(title="批量新增生产计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> createBatch(@PathVariable Long orderId,@RequestBody BatchInput input) {
        if (input.sources()==null || input.sources().isEmpty()) throw new ServiceException("请至少选择一个 PO 或交付批次");
        var keys=new LinkedHashSet<SourceKey>();
        for (var source:input.sources()) {
            if (source==null || clean(source.poNumber()).isEmpty()) throw new ServiceException("请选择有效的 PO 或交付批次");
            // 同一来源的重复勾选只处理一次，统一按去除首尾空格后的 PO 号核对。
            keys.add(new SourceKey(clean(source.poNumber()),source.deliveryIndex()));
        }
        var order=order(orderId,true);
        var created=new ArrayList<Map<String,Object>>();
        var skipped=new ArrayList<SourceKey>();
        var stages=defaultStages(true);
        for (var key:keys) {
            var source=sourceData(orderId,key.poNumber(),key.deliveryIndex(),null,order);
            var quantities=new ArrayList<Quantity>();
            for (var line:objects(source.get("lines"))) {
                int available=number(line.get("available"));
                if (available>0) quantities.add(new Quantity(text(line,"lineKey"),available,0));
            }
            if (quantities.isEmpty()) {
                // 已完全承接时无需新建。并发请求或重复提交也按相同规则返回该项未创建。
                skipped.add(key);
                continue;
            }
            var draft=new Input(key.poNumber(),key.deliveryIndex(),null,quantities,null,null,stages,List.of(),"");
            var row=read(insertDraft(orderId,source,draft),false);
            created.add(Map.of("id",row.get("id"),"planNo",row.get("planNo"),"poNumber",row.get("poNumber")));
        }
        if (!created.isEmpty()) {
            BusinessAudit.record("批量新增生产计划",orderId,"orderNo",Map.of(),
                Map.of("orderNo",order.get("order_no"),"生成计划",created,"已无可承接量的来源",skipped));
        }
        return R.ok(Map.of("created",created,"skipped",skipped));
    }

    private Long insertDraft(Long orderId,Map<String,Object> source,Input input) {
        var document=document(source,input,false);
        return insert(orderId,source.get("orderRevision"),(String)source.get("poNumber"),input.deliveryIndex(),document);
    }

    private Long insert(Long orderId,Object orderRevision,String po,Integer batch,Map<String,Object> document) {
        String prefix="PP"+LocalDate.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.BASIC_ISO_DATE)+"-";
        Long userId=LoginHelper.getUserId();
        return jdbc.queryForObject("""
            WITH n AS (SELECT nextval(pg_get_serial_sequence('biz_production_plan','id')) AS id)
            INSERT INTO biz_production_plan (id,plan_no,order_id,order_revision,po_number,delivery_index,document,created_by,updated_by)
            SELECT n.id,? || n.id::text,?,?,?,?,?::jsonb,?,? FROM n RETURNING id
            """,Long.class,prefix,orderId,orderRevision,po,batch,
            JsonUtils.toJsonString(document),userId,userId);
    }

    private Long insertSelfOutput(Long orderId,Object orderRevision,Map<String,Object> document) {
        String prefix="PP"+LocalDate.now(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.BASIC_ISO_DATE)+"-";
        Long userId=LoginHelper.getUserId();
        // 自主订单仅写自主外键。投产单号仍共用原计划序列。
        return jdbc.queryForObject("""
            WITH n AS (SELECT nextval(pg_get_serial_sequence('biz_production_plan','id')) AS id)
            INSERT INTO biz_production_plan (id,plan_no,self_order_id,order_revision,document,created_by,updated_by)
            SELECT n.id,? || n.id::text,?,?,?::jsonb,?,? FROM n RETURNING id
            """,Long.class,prefix,orderId,orderRevision,JsonUtils.toJsonString(document),userId,userId);
    }

    @PutMapping("/{id}")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:edit"})
    @Log(title="编辑生产计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> save(@PathVariable Long id,@RequestBody Input input) {
        // 所有写入口先锁来源订单，再锁计划，确保拆分计划同时保存时核对的是最新承接量。
        Long orderId=orderId(id);
        var order=order(orderId,true);
        var before=draft(id,input.revision());
        rejectLegacyWorkEdit(id);
        if (before.get("poNumber")==null) throw new ServiceException("请使用生产计划的多 PO 编辑入口");
        var source=sourceData(orderId,(String)before.get("poNumber"),(Integer)before.get("deliveryIndex"),id,order);
        assertSameDelivery(before,source);
        update(id,source,document(source,input,false),false);
        var after=read(id,false);
        BusinessAudit.record("编辑生产计划",id,"planNo",audit(before),audit(after));
        return detail(id);
    }

    @PostMapping("/{id}/confirm")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:confirm"})
    @Log(title="确认生产计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> confirm(@PathVariable Long id,@RequestBody Action action) {
        Long orderId=orderId(id);
        var order=order(orderId,true);
        var before=draft(id,action.revision());
        var snapshot=editableSnapshot(before);
        if (object(before.get("document")).containsKey("groups")) {
            // 按已保存、带版本的排期重新计算有效日期；确认请求本身不能修改计划字段。
            var saved=JsonUtils.parseObject(JsonUtils.toJsonString(snapshot),OrderInput.class);
            var document=groupedDocument(orderId,id,order,saved,true);
            preserveOutputConfirmation(before,document);
            carryWorkMetadata(snapshot,document);
            updateGrouped(id,order,document,true);
            OrderAdjustmentTaskLifecycle.productionPlanApproved(jdbc,id);
            var after=read(id,false);
            BusinessAudit.record("确认生产计划",id,"planNo",audit(before),audit(after));
            return R.ok(after);
        }
        var source=sourceData(orderId,(String)before.get("poNumber"),(Integer)before.get("deliveryIndex"),id,order);
        assertSameDelivery(before,source);
        // 确认以已保存内容为准，确认权限无法用请求体修改投产或排期。
        var saved=JsonUtils.parseObject(JsonUtils.toJsonString(before.get("document")),Input.class);
        update(id,source,document(source,saved,true),true);
        OrderAdjustmentTaskLifecycle.productionPlanApproved(jdbc,id);
        var after=read(id,false);
        BusinessAudit.record("确认生产计划",id,"planNo",audit(before),audit(after));
        return R.ok(after);
    }

    /** 取消后不再占用订单承接量，保留计划状态及原因供追溯。
     * 先串行检查下游需求，再写入取消状态和当前办理人。
     */
    @PostMapping("/{id}/cancel")
    @Transactional
    @RepeatSubmit
    @SaCheckPermission({"production:plan:list","production:plan:cancel"})
    @Log(title="取消生产计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> cancel(@PathVariable Long id,@RequestBody Action action) {
        // 先锁订单再锁投产。需求建单也先锁订单，因此不能在下游检查通过后插入新需求。
        lockOutputOrder(planSource(id));
        var before=read(id,true);
        // 过期页面或已取消计划不得覆盖最新状态和历史原因。
        assertRevision(before,action.revision());
        if ("cancelled".equals(before.get("status"))) throw new ServiceException("该计划已取消");
        String reason=limited(action.reason(),500,"取消原因");
        if (reason.isEmpty()) throw new ServiceException("请填写取消原因");
        requireNoActiveOutputDemand(id);
        ProductionTaskService.requireNoExecution(jdbc,id);
        // 状态、修订和审计时间同事务保存，后续查询按新状态释放承接量。
        jdbc.update("""
            UPDATE biz_production_plan SET status='cancelled',revision=revision+1,cancel_reason=?,updated_by=?,
                cancelled_by=?,cancelled_at=now(),updated_at=now() WHERE id=?
            """,reason,LoginHelper.getUserId(),LoginHelper.getUserId(),id);
        var after=read(id,false);
        BusinessAudit.record("取消生产计划",id,"planNo",audit(before),audit(after));
        return R.ok(after);
    }

    /** 删除与保存、确认、取消共用订单行锁，承接量在同一事务释放，计划快照留作追溯。 */
    @DeleteMapping("/{id}")
    @Transactional
    @SaCheckPermission({"production:plan:list","production:plan:delete"})
    @Log(title="删除生产计划",businessType=BusinessType.DELETE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Void> delete(@PathVariable Long id,@RequestParam Integer revision) {
        lockOutputOrder(planSource(id));
        var before=read(id,true);
        assertRevision(before,revision);
        // 有分项时须走分项维护入口。已完成投产审核的旧草稿也不能直接删除。
        rejectLegacyWorkEdit(id);
        if (!List.of("draft","cancelled").contains(before.get("status"))
            || "draft".equals(before.get("status")) && before.get("outputConfirmedAt")!=null) {
            throw new ServiceException("仅草稿和已取消的生产计划可删除");
        }
        requireNoActiveOutputDemand(id);
        ProductionTaskService.requireNoExecution(jdbc,id);
        // 保留确认及取消记录，只标记本次删除并推进修订号。
        Long actor=LoginHelper.getUserId();
        jdbc.update("""
            UPDATE biz_production_plan SET deleted_at=now(),deleted_by=?,updated_at=now(),updated_by=?,revision=revision+1
            WHERE id=?
            """,actor,actor,id);
        var beforeAudit=audit(before);
        beforeAudit.put("已删除",false);
        var afterAudit=new LinkedHashMap<>(beforeAudit);
        afterAudit.put("已删除",true);
        afterAudit.put("revision",revision+1);
        BusinessAudit.record("删除生产计划",id,"planNo",beforeAudit,afterAudit);
        return R.ok();
    }

    /** 在来源订单行锁内检查下游。需求新建也取同一把锁，避免检查后并发补建。 */
    private void requireNoActiveOutputDemand(Long productionId) {
        Boolean linked = jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_material_demand_plan
                WHERE output_plan_id=? AND deleted_at IS NULL AND status<>'cancelled')
            """, Boolean.class, productionId);
        if (Boolean.TRUE.equals(linked)) {
            throw new ServiceException("请先取消关联的投产口径物料需求计划。审批中的需求须先撤回，已审核的需求须先反审核");
        }
    }

    private Long orderId(Long id) {
        var ref=planSource(id);
        if (ref.self()) throw new ServiceException("自主订单投产计划请使用独立投产入口");
        return ref.id();
    }

    /** 计划来源由存储的外键确定，编辑、取消和旧入口均不接收请求指定的来源。 */
    private PlanSource planSource(Long id) {
        var matches=jdbc.queryForList("SELECT order_id FROM biz_production_plan WHERE id=? AND deleted_at IS NULL",Long.class,id);
        if (matches.isEmpty()) throw new ServiceException("生产计划不存在");
        Long customer=matches.getFirst();
        if (customer!=null) return new PlanSource(customer,false);
        Long self=jdbc.queryForObject("SELECT self_order_id FROM biz_production_plan WHERE id=?",Long.class,id);
        return new PlanSource(self,true);
    }

    private void lockOutputOrder(PlanSource ref) {
        if (ref.self()) {
            SelfOrderProductionSource.requireAccess(jdbc,ref.id());
            SelfOrderProductionSource.lock(jdbc,ref.id());
        } else jdbc.queryForObject("SELECT id FROM biz_customer_order WHERE id=? FOR UPDATE",Long.class,ref.id());
    }

    private Map<String,Object> outputOrder(PlanSource ref,boolean lock) {
        return ref.self()?SelfOrderProductionSource.read(jdbc,ref.id(),lock):order(ref.id(),lock);
    }

    private static boolean selfSource(String sourceType) {
        if (SELF_ORDER.equals(sourceType)) return true;
        if (CUSTOMER_ORDER.equals(sourceType)) return false;
        throw new ServiceException("请选择有效的订单来源");
    }

    private static boolean isSelfPlan(Map<String,Object> row) {
        return SELF_ORDER.equals(row.get("sourceType"));
    }

    private static void rejectSelfForLegacyWork(Map<String,Object> row) {
        if (isSelfPlan(row)) throw new ServiceException("自主订单投产计划暂不支持旧分项单据，无法在此办理");
    }

    private Map<String,Object> order(Long id,boolean lock) {
        var matches=jdbc.queryForList("""
            SELECT order_no,revision,status,document::text AS document FROM biz_customer_order WHERE id=?
            """+(lock?" FOR UPDATE":""),id);
        if (matches.isEmpty()) throw new ServiceException("来源订单不存在");
        var order=matches.getFirst();
        // 获取订单行锁后另起一条查询，再检查等待锁期间可能刚提交的反审核申请。
        Boolean reversing=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_document_reversal_request
                WHERE business_type='customer_order_unapprove' AND business_id=? AND state='pending')
            """,Boolean.class,id);
        if (!"approved".equals(order.get("status")) || Boolean.TRUE.equals(reversing)) {
            throw new ServiceException("请选择已审核且未处于反审核审批中的客户订单");
        }
        return order;
    }

    /** 只复制排产需要的规格显示字段；两道上限分别保护跨批次总量和某一交付批次的分配。 */
    private Map<String,Object> sourceData(Long orderId,String poNumber,Integer batch,Long except,Map<String,Object> order) {
        return sourceData(orderId,poNumber,batch,except,order,true);
    }

    private Map<String,Object> sourceData(Long orderId,String poNumber,Integer batch,Long except,Map<String,Object> order,boolean countCommitments) {
        var orderDocument=JsonUtils.parseMap(order.get("document").toString());
        var po=objects(orderDocument.get("pos")).stream()
            .filter(row -> clean(poNumber).equals(text(row,"number"))).findFirst()
            .orElseThrow(() -> new ServiceException("来源 PO 不存在，请重新选择"));
        // 分配核对与落库均使用来源 PO 号，空格等输入差异不产生额外承接额度。
        String canonicalPo=text(po,"number");
        var deliveries=objects(po.get("deliveries"));
        if ((deliveries.isEmpty() && batch!=null) || (!deliveries.isEmpty() && (batch==null || batch<0 || batch>=deliveries.size()))) {
            throw new ServiceException("来源交付批次已变化，请重新选择");
        }
        Map<?,?> allocation=batch==null?Map.of():object(deliveries.get(batch).get("allocations"));
        String due=batch==null?text(po,"due"):text(deliveries.get(batch),"date");
        var scheduled=countCommitments?jdbc.queryForList("""
            SELECT g.doc::text AS document FROM biz_production_plan p
            CROSS JOIN LATERAL jsonb_array_elements(COALESCE(p.document->'groups',jsonb_build_array(p.document || jsonb_build_object('poNumber',p.po_number,'deliveryIndex',p.delivery_index)))) g(doc)
            WHERE p.order_id=? AND g.doc->>'poNumber'=? AND p.status<>'cancelled' AND p.deleted_at IS NULL AND p.id<>?
            """,orderId,canonicalPo,except==null?0L:except):List.<Map<String,Object>>of();
        Map<String,Long> orderUse=new HashMap<>();
        Map<String,Long> batchUse=new HashMap<>();
        for (var other:scheduled) {
            var snapshot=JsonUtils.parseMap(other.get("document").toString());
            for (var line:objects(snapshot.get("lines"))) {
                String key=text(line,"lineKey");
                long quantity=number(line.get("committed"));
                orderUse.merge(key,quantity,Long::sum);
                if (Objects.equals(batch,batchIndex(snapshot))) batchUse.merge(key,quantity,Long::sum);
            }
        }
        var lines=new ArrayList<Map<String,Object>>();
        var referenceNames=new HashMap<List<String>,String>();
        for (var line:objects(po.get("lines"))) {
            String key=text(line,"key");
            if (key.isEmpty()) continue;
            int ordered=number(line.get("quantity"));
            int batchQuantity=batch==null?ordered:number(allocation.get(key));
            if (batchQuantity<=0) continue;
            long orderAvailable=Math.max(0,ordered-orderUse.getOrDefault(key,0L));
            long available=Math.max(0,Math.min(orderAvailable,batchQuantity-batchUse.getOrDefault(key,0L)));
            var row=new LinkedHashMap<String,Object>();
            row.put("lineKey",key);
            // 字段白名单避免将客户订单单价、金额等数据复制到计划或外协来源。
            for (String field:List.of("styleId","styleName","colorId","colorName","sizeId","sizeName","setSpecId",
                "setSpecColorName","setSpecSizeName","productionMode")) row.put(field,text(line,field));
            // 旧订单只保存规格主键时补齐显示名称；相同颜色、尺码和子款在同次查询内只查一次。
            row.put("colorName",name(line,"colorName","colorId","SELECT color_name FROM base_color WHERE color_id=?",referenceNames));
            row.put("sizeName",name(line,"sizeName","sizeId","SELECT name FROM sys_size WHERE id=?",referenceNames));
            row.put("setSpecColorName",name(line,"setSpecColorName","setSpecId","SELECT color_name FROM rd_style_set_spec WHERE id=?",referenceNames));
            row.put("setSpecSizeName",name(line,"setSpecSizeName","setSpecId","SELECT size_name FROM rd_style_set_spec WHERE id=?",referenceNames));
            row.put("children",objects(line.get("configuration")).stream().map(child -> Map.of(
                "styleId",text(child,"childId"),"styleName",name(child,"childLabel","childId",
                    "SELECT internal_code || ' · ' || style_name FROM rd_style WHERE style_id=?",referenceNames),
                "colorId",text(child,"colorId"),"colorName",name(child,"colorName","colorId",
                    "SELECT color_name FROM base_color WHERE color_id=?",referenceNames),
                "sizeId",text(child,"sizeId"),"sizeName",name(child,"sizeName","sizeId",
                    "SELECT name FROM sys_size WHERE id=?",referenceNames),"quantity",number(child.get("quantity")))).toList());
            row.put("ordered",ordered);
            row.put("batchQuantity",batchQuantity);
            row.put("available",available);
            row.put("orderAvailable",orderAvailable);
            lines.add(row);
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("orderId",orderId.toString());
        result.put("orderNo",order.get("order_no"));
        result.put("orderRevision",order.get("revision"));
        result.put("customerName",text(orderDocument,"customerName"));
        result.put("poNumber",canonicalPo);
        result.put("supply",ProductionPlanMaterialService.supply(po,orderDocument,Map.of()));
        result.put("deliveryIndex",batch);
        result.put("dueDate",due);
        result.put("lines",lines);
        return result;
    }

    private String name(Map<String,Object> snapshot,String label,String idField,String sql,Map<List<String>,String> cache) {
        String current=text(snapshot,label),id=text(snapshot,idField);
        if (!current.isBlank() || id.isBlank()) return current;
        return cache.computeIfAbsent(List.of(sql,id),key -> jdbc.queryForList(sql,String.class,Long.valueOf(id)).stream()
            .filter(Objects::nonNull).findFirst().orElse(id));
    }

    private Map<String,Object> document(Map<String,Object> source,Input input,boolean confirm) {
        return document(source,input,confirm,false);
    }

    private Map<String,Object> document(Map<String,Object> source,Input input,boolean confirm,boolean useStageMaterials) {
        Map<String,Map<String,Object>> byKey=new LinkedHashMap<>();
        for (var line:objects(source.get("lines"))) byKey.put(text(line,"lineKey"),line);
        var lines=new ArrayList<Map<String,Object>>();
        var production=new HashMap<String,Integer>();
        long committedTotal=0,productionTotal=0;
        if (input.lines()==null || input.lines().size()>byKey.size()) throw new ServiceException("请选择本次承接的订单规格");
        for (var selected:input.lines()) {
            if (selected==null || selected.committed()==null || selected.extra()==null) throw new ServiceException("请填完整色码数量");
            int committed=selected.committed(), extra=selected.extra();
            var sourceLine=byKey.get(selected.lineKey());
            // 承接量决定来源订单的占用，减产只影响本行实际计划投产数量。
            if (sourceLine==null || committed<=0 || committed>PLAN_LINE_QUANTITY_LIMIT
                || committed>longQuantity(sourceLine.get("available"))) {
                throw new ServiceException("色码已失效或承接量超出可分配范围，请重新核对");
            }
            // 使用长整数先校验求和，避免接口传入极端数值时溢出；减至 0 的明细仍保留承接记录。
            long productionQuantity=(long)committed+extra;
            if (productionQuantity<0 || productionQuantity>PLAN_LINE_QUANTITY_LIMIT) {
                throw new ServiceException("投产量须在 0 到 1000 万之间，请核对承接量和加裁量");
            }
            if (production.putIfAbsent(selected.lineKey(),(int)productionQuantity)!=null) throw new ServiceException("同一订单规格不能重复分配");
            var line=new LinkedHashMap<>(sourceLine);
            line.remove("available");
            line.remove("orderAvailable");
            line.put("committed",committed);
            line.put("extra",extra);
            line.put("production",(int)productionQuantity);
            committedTotal+=committed;
            productionTotal+=productionQuantity;
            lines.add(line);
        }
        if (lines.isEmpty()) throw new ServiceException("至少填写一行承接数量");
        var stages=stages(input,confirm,useStageMaterials);
        var outsourcing=outsourcing(input,stages,production);
        var result=new LinkedHashMap<>(source);
        result.put("lines",lines);
        result.put("committedTotal",committedTotal);
        result.put("productionTotal",productionTotal);
        result.put("materialDate",input.materialDate());
        result.put("shippingDate",input.shippingDate());
        result.put("stages",stages);
        result.put("outsourcing",outsourcing);
        result.put("remark",limited(input.remark(),500,"计划备注"));
        return result;
    }

    /** 草稿可逐步补日期；确认时适用工段日期齐全，允许接续工段分批交接重叠。 */
    private List<Stage> stages(Input input,boolean confirm) {
        return stages(input,confirm,false);
    }

    private List<Stage> stages(Input input,boolean confirm,boolean useStageMaterials) {
        var stages=new ArrayList<Stage>();
        var keys=new HashSet<String>();
        var names=new HashSet<String>();
        List<Stage> submitted=input.stages()==null?List.of():input.stages();
        if (submitted.size()>30) throw new ServiceException("工段最多填写 30 行");
        if (confirm && (submitted.isEmpty() || !useStageMaterials && input.materialDate()==null || input.shippingDate()==null)) {
            throw new ServiceException("确认前请填写物料最晚到齐日、成品最晚可发货日和工段排期");
        }
        LocalDate earliest=input.materialDate();
        for (var stage:submitted) {
            if (stage==null) throw new ServiceException("工段信息不能为空");
            String key=limited(stage.key(),64,"工段标识"), name=limited(stage.name(),80,"工段名称");
            if (key.isEmpty() || name.isEmpty() || !keys.add(key) || !names.add(name)) throw new ServiceException("工段名称不能为空或重复");
            LocalDate start=stage.start(),end=stage.end();
            if (confirm && (start==null || end==null)) throw new ServiceException("请填写"+name+"的预计开始和完成日期");
            if (start!=null && end!=null && end.isBefore(start)) throw new ServiceException(name+"预计完成日不能早于开始日");
            if (start!=null && earliest!=null && start.isBefore(earliest)) {
                throw new ServiceException(name+"预计开始日不能早于物料到齐日或上一工段开始日");
            }
            if (end!=null && input.shippingDate()!=null && end.isAfter(input.shippingDate())) {
                throw new ServiceException(name+"预计完成日不能晚于成品最晚可发货日");
            }
            if (start!=null) earliest=start;
            stages.add(new Stage(key,name,start,end));
        }
        return stages;
    }

    /** 整条路线占该规格的每个工段；整工段占该段的每道指定工序，单独工序允许承接不同数量。 */
    private List<Outsourcing> outsourcing(Input input,List<Stage> stages,Map<String,Integer> production) {
        var result=new ArrayList<Outsourcing>();
        var totals=new HashMap<List<String>,Long>();
        var stageKeys=new HashSet<String>();
        for (var stage:stages) stageKeys.add(stage.key());
        List<Outsourcing> submitted=input.outsourcing()==null?List.of():input.outsourcing();
        if (submitted.size()>500) throw new ServiceException("外协安排最多填写 500 行");
        for (var row:submitted) {
            if (row==null) throw new ServiceException("外协安排不能为空");
            String scope=clean(row.scope());
            String stage="route".equals(scope)?"":clean(row.stageKey());
            String operation="operation".equals(scope)?limited(row.operation(),100,"工序名称"):"";
            int quantity=row.quantity()==null?0:row.quantity();
            if (!Set.of("route","stage","operation").contains(scope) || (!"route".equals(scope) && !stageKeys.contains(stage))
                || ("operation".equals(scope) && operation.isEmpty()) || !production.containsKey(row.lineKey()) || quantity<=0) {
                throw new ServiceException("请填写正确的外协范围、投产规格和数量");
            }
            if (row.dispatchDate()!=null && row.returnDate()!=null && row.returnDate().isBefore(row.dispatchDate())) {
                throw new ServiceException("外协预计回厂日不能早于预计发出日");
            }
            totals.merge(List.of(row.lineKey(),stage,operation.toLowerCase(Locale.ROOT)),(long)quantity,Long::sum);
            result.add(new Outsourcing(scope,stage,operation,row.lineKey(),quantity,row.dispatchDate(),row.returnDate()));
        }
        for (var entry:totals.entrySet()) {
            var key=entry.getKey();
            String line=key.get(0),stage=key.get(1),operation=key.get(2);
            long used=entry.getValue();
            if (!stage.isEmpty()) used+=totals.getOrDefault(List.of(line,"",""),0L);
            if (!operation.isEmpty()) used+=totals.getOrDefault(List.of(line,stage,""),0L);
            if (used>production.get(line)) throw new ServiceException("同一规格、工段或工序的外协量超过投产量");
        }
        return result;
    }

    /** 读取整张订单的可选来源。已占满的批次仍可通过计划历史查看。 */
    private List<Map<String,Object>> availableGroups(Long orderId,Long except,Map<String,Object> order) {
        var candidates=jdbc.queryForList(SOURCE_SELECT+SOURCE_FROM+" AND o.id=?"+SOURCE_ORDER,orderId);
        var groups=new ArrayList<Map<String,Object>>();
        for (var candidate:candidates) {
            var detail=sourceData(orderId,text(candidate,"poNumber"),batchIndex(candidate),except,order);
            if (hasAvailableLines(detail)) groups.add(detail);
        }
        return groups;
    }

    private List<Map<String,Object>> availableOutputGroups(PlanSource ref,Long except,Map<String,Object> order) {
        if (!ref.self()) return availableGroups(ref.id(),except,order);
        var group=SelfOrderProductionSource.group(jdbc,ref.id(),except,order);
        return hasAvailableLines(group)?List.of(group):List.of();
    }

    private static boolean hasAvailableLines(Map<String,Object> group) {
        return objects(group.get("lines")).stream().anyMatch(line -> longQuantity(line.get("available"))>0);
    }

    /** 历史单 PO 快照按同样的表单结构回读，兼容读取时不变更数据库。 */
    private Map<String,Object> editableSnapshot(Map<String,Object> row) {
        var snapshot=JsonUtils.parseMap(JsonUtils.toJsonString(row.get("document")));
        if (snapshot.containsKey("groups")) return snapshot;
        var group=new LinkedHashMap<String,Object>(snapshot);
        group.put("poNumber",row.get("poNumber"));
        group.put("deliveryIndex",row.get("deliveryIndex"));
        group.put("stageOverrides",List.of());
        snapshot.put("groups",List.of(group));
        snapshot.put("arrivalMode","unified");
        snapshot.put("arrivals",List.of());
        return snapshot;
    }

    private Map<String,Object> outputDocument(PlanSource ref,Long id,Map<String,Object> source,OutputInput input,
                                              Map<String,Object> saved) {
        if (input.groups()==null || input.groups().isEmpty()) throw new ServiceException("请至少纳入一个投产范围");
        if (ref.self() && (input.groups().size()!=1 || input.demandBasis()!=null
            || input.planningMethod()!=null && !"quantity".equals(input.planningMethod())
            || input.estimatedSupplies()!=null && !input.estimatedSupplies().isEmpty())) {
            throw new ServiceException("自主订单仅支持按投产量编制一个承接范围");
        }
        var previous=JsonUtils.parseObject(JsonUtils.toJsonString(saved),OrderInput.class);
        var savedGroups=new HashMap<SourceKey,GroupInput>();
        if (previous.groups()!=null) {
            for (var group:previous.groups()) savedGroups.put(sourceKey(group.poNumber(),group.deliveryIndex()),group);
        }
        var selected=new HashSet<SourceKey>();
        var groups=new ArrayList<GroupInput>();
        for (var group:input.groups()) {
            if (group==null) throw new ServiceException("投产范围不能为空");
            // 自主订单的范围是原单，客户 PO 和批次不能借此路由带入同号计划。
            if (ref.self() && (!SelfOrderProductionSource.SCOPE.equals(group.scopeKey())
                || !clean(group.poNumber()).isEmpty() || group.deliveryIndex()!=null)
                || !ref.self() && SelfOrderProductionSource.SCOPE.equals(group.scopeKey())) {
                throw new ServiceException("投产范围与订单来源不一致");
            }
            var key=sourceKey(group.poNumber(),group.deliveryIndex());
            selected.add(key);
            var original=savedGroups.get(key);
            // 投产入口只接收来源和数量，已录的独立排期与外协从锁定的旧快照继承。
            groups.add(new GroupInput(key.poNumber(),key.deliveryIndex(),group.dueDate(),group.lines(),
                original==null?null:original.stageOverrides(),original==null?null:original.shippingOverride(),
                original==null?null:original.outsourcing()));
        }
        rejectRemovingArrangedSources(previous,savedGroups,selected);
        if (id!=null) {
            // 即使排期单尚未填日期，已选入的交付批次也不能从投产计划直接移除。
            for (var row:workRows(id)) {
                if (!MULTI_WORK.contains(text(row,"kind"))) continue;
                if ("arrival".equals(row.get("kind"))) {
                    // 变更依据后，待复核原单不再参与齐料，但其历史 PO 引用依然有效。
                    var own=JsonUtils.parseObject(JsonUtils.toJsonString(row.get("payload")),OrderInput.class);
                    rejectRemovingArrangedSources(own,savedGroups,selected);
                    continue;
                }
                var references=objects(object(row.get("payload")).get("groups"));
                if (references.stream().anyMatch(group->!selected.contains(groupKey(group)))) {
                    throw new ServiceException("请先在分项单 "+text(row,"workNo")+" 调整被移除的 PO 或交付批次");
                }
            }
        }
        var materials=id==null?List.<Arrangement>of():previous.materialArrivals();
        String method=input.planningMethod()==null?previous.planningMethod():input.planningMethod();
        var supplies=input.planningMethod()==null?previous.estimatedSupplies():input.estimatedSupplies();
        var request=new OrderInput(input.revision(),groups,previous.stages(),previous.arrivalMode(),
            previous.materialDate(),previous.arrivals(),previous.shippingDate(),previous.remark(),materials,null,
            method,supplies);
        var document=groupedDocument(ref,id,source,request,false,MaterialCalculation.OUTPUT);
        if (ref.self()) {
            String previousGroup=text(saved,"productionGroupKey");
            if (!previousGroup.isEmpty() && !previousGroup.equals(text(document,"productionGroupKey"))) {
                throw new ServiceException("已保存的自主订单投产计划不能更换生产款式或用途");
            }
        } else preserveOutputStyle(saved,document);
        // 引用作为投产编制依据随本单保存。已保存单据只能更新同一需求单的有效修订。
        var savedBasis=object(saved.get("demandBasis"));
        var reference=input.demandBasis();
        if (reference==null && !savedBasis.isEmpty())
            reference=JsonUtils.parseObject(JsonUtils.toJsonString(savedBasis),Reference.class);
        if (reference!=null) {
            if (id!=null && !Objects.equals(savedBasis.get("id"),reference.id()))
                throw new ServiceException("已保存投产计划不能更换物料需求来源");
            var demand=checkedDemandBasis(reference,ref.id(),source,true);
            document.put("demandBasis",ProductionDemandBasisService.reference(demand));
        }
        if (saved.containsKey("materialPlan")) {
            // 保留原物料明细用于核对和续填。投产范围变化后必须重新算料，旧依据不能提交整单。
            document.put("materialPlan",saved.get("materialPlan"));
            if (outputQuantities(saved).equals(outputQuantities(document))) {
                document.put("materialBasis",saved.get("materialBasis"));
                preserveDemandBomBasis(saved,document);
                copyMaterialDates(saved,document);
            }
        }
        carryWorkMetadata(saved,document);
        return document;
    }

    /** 单据仍用旧用料明细时，只复制可与该快照核对的需求依据，不恢复到料已核对状态。 */
    private static void preserveDemandBomBasis(Map<String,Object> saved,Map<String,Object> next) {
        Object basis=saved.get("materialBasis");
        if (basis==null) basis=saved.get("demandBomBasis");
        if (basis instanceof String value && !value.isBlank() && value.equals(object(saved.get("materialPlan")).get("basis"))) {
            next.put("demandBomBasis",value);
        }
    }

    private static void copyMaterialDates(Map<String,Object> before,Map<String,Object> after) {
        var dates=new HashMap<SourceKey,Map<String,Object>>();
        for (var group:objects(before.get("groups"))) dates.put(groupKey(group),group);
        for (var group:objects(after.get("groups"))) {
            var saved=dates.get(groupKey(group));
            if (saved!=null) {
                group.put("materialDate",saved.get("materialDate"));
                group.put("materialRisks",saved.get("materialRisks"));
            }
        }
    }

    static void rejectRemovingArrangedSources(OrderInput previous, Map<SourceKey,GroupInput> savedGroups,
                                                Set<SourceKey> selected) {
        var removed=new HashSet<>(savedGroups.keySet());
        removed.removeAll(selected);
        if (removed.isEmpty()) return;
        boolean arranged=removed.stream().map(savedGroups::get).anyMatch(group->group.shippingOverride()!=null
            || group.stageOverrides()!=null && !group.stageOverrides().isEmpty()
            || group.outsourcing()!=null && !group.outsourcing().isEmpty());
        boolean legacyArrival=previous.arrivals()!=null && previous.arrivals().stream().filter(batch->batch.targets()!=null).flatMap(batch->batch.targets().stream())
            .anyMatch(target->removed.contains(sourceKey(target.poNumber(),target.deliveryIndex())));
        boolean detailedArrival=previous.materialArrivals()!=null && previous.materialArrivals().stream()
            // 历史草稿可留空批次及分配字段。只有实际关联到 PO 或交付批次的记录影响移除。
            .filter(row->row.batches()!=null).flatMap(row->row.batches().stream())
            .filter(batch->batch.allocations()!=null).flatMap(batch->batch.allocations().stream())
            .filter(item->item.target()!=null)
            .anyMatch(item->removed.contains(sourceKey(item.target().poNumber(),item.target().deliveryIndex())));
        if (arranged || legacyArrival || detailedArrival) {
            throw new ServiceException("待移除的 PO 或交付批次已有到料、排期或外协安排，请先在对应分项原单中处理");
        }
    }

    private static SourceKey groupKey(Map<String,Object> row) {
        return sourceKey(text(row,"poNumber"),batchIndex(row));
    }

    /** 比较实际承接及加裁，忽略提交顺序和行的显示字段。 */
    private static Map<SourceKey,Map<String,List<Integer>>> outputQuantities(Map<?,?> document) {
        var totals=new HashMap<SourceKey,Map<String,List<Integer>>>();
        for (var group:objects(document.get("groups"))) {
            var lines=new HashMap<String,List<Integer>>();
            for (var line:objects(group.get("lines"))) {
                lines.put(text(line,"lineKey"),List.of(number(line.get("committed")),number(line.get("extra"))));
            }
            totals.put(groupKey(group),lines);
        }
        return totals;
    }

    private static void preserveOutputConfirmation(Map<String,Object> before,Map<String,Object> document) {
        var saved=object(before.get("document"));
        preserveOutputStyle(saved,document);
        if (saved.get("outputConfirmedAt")==null) return;
        if (!outputQuantities(saved).equals(outputQuantities(document))) {
            throw new ServiceException("投产计划已审核，不能直接修改承接范围或加裁量");
        }
        document.put("outputConfirmedAt",saved.get("outputConfirmedAt"));
        document.put("outputConfirmedBy",saved.get("outputConfirmedBy"));
    }

    private static String singleOutputStyle(Map<?,?> document) {
        var styles=new HashSet<String>();
        for (var group:objects(document.get("groups"))) {
            for (var line:objects(group.get("lines"))) styles.add(text(line,"styleId"));
        }
        return styles.size()==1 && !styles.contains("")?styles.iterator().next():null;
    }

    // 同款不同 PO 可能保留不同套装生产方式，不能将两种生产任务按款号合并。
    static String productionStyleMode(Map<?,?> document) {
        var modes=new HashSet<String>();
        for (var group:objects(document.get("groups"))) {
            for (var line:objects(group.get("lines"))) {
                String mode=text(line,"productionMode");
                modes.add(mode.isEmpty() && text(line,"setSpecId").isEmpty()?"single":mode);
            }
        }
        if (modes.size()!=1) throw new ServiceException("不同生产方式请分开投产");
        return modes.iterator().next();
    }

    private static void preserveOutputStyle(Map<?,?> saved,Map<String,Object> document) {
        // 仅统一入口新建的客户计划保存款式锁，历史多款计划继续沿用既有承接规则。
        String style=text(saved,"productionStyleId");
        if (style.isEmpty()) return;
        if (!style.equals(singleOutputStyle(document))) throw new ServiceException("已保存的客户订单投产计划不能更换或混入其他款式");
        String mode=productionStyleMode(document);
        if (!mode.equals(text(saved,"productionStyleMode"))) throw new ServiceException("投产计划不能更换生产方式");
        document.put("productionStyleMode",mode);
        document.put("productionStyleId",style);
    }

    private Map<String,Object> outputAudit(Map<String,Object> row) {
        var audit=audit(row);
        var saved=editableSnapshot(row);
        audit.put("投产审核时间",saved.get("outputConfirmedAt"));
        audit.put("物料需求依据",saved.get("demandBasis"));
        audit.put("投产明细",objects(saved.get("groups")).stream().map(group->{
            var scope=new LinkedHashMap<String,Object>();
            scope.put("poNumber",group.get("poNumber"));
            scope.put("deliveryIndex",group.get("deliveryIndex"));
            if (isSelfPlan(row)) scope.put("scopeKey",group.get("scopeKey"));
            scope.put("lines",objects(group.get("lines")).stream().map(line->Map.of(
                "lineKey",text(line,"lineKey"),"committed",number(line.get("committed")),"extra",number(line.get("extra")))).toList());
            return scope;
        }).toList());
        return audit;
    }

    /** 全单统一排期只提供默认值；每个来源保存实际生效的日期和独立设置。 */
    private Map<String,Object> groupedDocument(Long orderId,Long except,Map<String,Object> order,OrderInput input,boolean confirm) {
        return groupedDocument(orderId,except,order,input,confirm,MaterialCalculation.SAVE);
    }

    private Map<String,Object> groupedDocument(Long orderId,Long except,Map<String,Object> order,OrderInput input,
                                               boolean confirm,MaterialCalculation calculation) {
        return groupedDocument(new PlanSource(orderId,false),except,order,input,confirm,calculation);
    }

    private Map<String,Object> groupedDocument(PlanSource ref,Long except,Map<String,Object> order,OrderInput input,
                                               boolean confirm,MaterialCalculation calculation) {
        return buildGrouped(ref,except,order,input,confirm,calculation,null);
    }

    private Map<String,Object> workDocument(PlanSource ref,Long except,Map<String,Object> order,OrderInput input,
                                            Map<String,Object> before,MaterialCalculation calculation) {
        return buildGrouped(ref,except,order,input,false,calculation,editableSnapshot(before));
    }

    private Map<String,Object> buildGrouped(PlanSource ref,Long except,Map<String,Object> order,OrderInput input,
                                            boolean confirm,MaterialCalculation calculation,Map<String,Object> original) {
        boolean workOnly=original!=null;
        boolean locked=workOnly && original.get("outputConfirmedAt")!=null;
        if (input.groups()==null || input.groups().isEmpty()) throw new ServiceException("请至少纳入一个 PO 或交付批次");
        Set<SourceKey> selected=new LinkedHashSet<>();
        for (var group:input.groups()) {
            if (group==null || !selected.add(sourceKey(group.poNumber(),group.deliveryIndex()))) {
                throw new ServiceException("同一 PO 或交付批次不能重复纳入");
            }
        }
        // 新表单按物料明细识别。保留原快照的方式字段以兼容已保存的历史计划。
        boolean useStageMaterials=input.materialArrivals()!=null;
        String method=input.planningMethod()==null?"quantity":input.planningMethod();
        if (!Set.of("quantity","material").contains(method) || "material".equals(method) && !useStageMaterials) {
            throw new ServiceException("生产计划编制方式无效");
        }
        // 物料编制口径随单保存。历史快照省略方式时仍按投产量处理。
        List<ProductionPlanCapacity.Supply> supplies="material".equals(method)
            ?ProductionPlanCapacity.validateSupplies(input.estimatedSupplies()):List.of();
        String mode=useStageMaterials?"split":clean(input.arrivalMode());
        if (!Set.of("unified","split").contains(mode)) throw new ServiceException("请选择到料安排方式");
        List<Arrival> arrivals="split".equals(mode) && !useStageMaterials
            && (calculation==MaterialCalculation.SAVE || calculation==MaterialCalculation.OUTPUT) && input.arrivals()!=null
            ?input.arrivals():List.of();
        var readyDates=new HashMap<SourceKey,LocalDate>();
        var incomplete=new HashSet<SourceKey>();
        for (var arrival:arrivals) {
            if (arrival==null || arrival.targets()==null || arrival.targets().isEmpty()) {
                throw new ServiceException("每批到料至少应覆盖一个本单 PO 或交付批次");
            }
            if (confirm && arrival.date()==null) throw new ServiceException("请填写每批预计到料日");
            for (var target:arrival.targets()) {
                if (target==null || !selected.contains(sourceKey(target.poNumber(),target.deliveryIndex()))) {
                    throw new ServiceException("到料批次引用了未纳入本单的来源");
                }
                SourceKey key=sourceKey(target.poNumber(),target.deliveryIndex());
                if (arrival.date()==null) incomplete.add(key);
                else readyDates.merge(key,arrival.date(),(left,right)->left.isAfter(right)?left:right);
            }
        }
        // 工段模板可以暂留日期，实际开始先后和齐料校验按每个 PO 批次的有效排期执行。
        var template=stages(new Input(null,null,null,null,null,null,input.stages(),null,null),false);
        var groups=new ArrayList<Map<String,Object>>();
        var plannedUse=new HashMap<List<String>,Long>();
        long committed=0,production=0;
        for (var request:input.groups()) {
            SourceKey key=sourceKey(request.poNumber(),request.deliveryIndex());
            var source=ref.self()?SelfOrderProductionSource.group(jdbc,ref.id(),except,order)
                :sourceData(ref.id(),key.poNumber(),key.deliveryIndex(),except,order);
            String groupLabel=ref.self()?"自主订单":key.poNumber()+(key.deliveryIndex()==null?"":" 第 "+(key.deliveryIndex()+1)+" 批");
            // 分项由服务端合并，按当前交期评估风险。投产编制仍严格校验来源日期。
            if (!workOnly && !clean(request.dueDate()).equals(text(source,"dueDate"))) {
                throw new ServiceException(groupLabel+" 的来源日期已变化，请重新读取订单");
            }
            // 审核后分项只维护日期及分配。原单减量不直接改写已投产范围，数量差异交调整任务处理。
            if (locked) {
                var old=objects(original.get("groups")).stream().filter(g -> groupKey(g).equals(key)).findFirst().orElseThrow();
                var frozen=new LinkedHashMap<>(source);
                frozen.put("lines",objects(old.get("lines")).stream().map(line -> {
                    var copy=new LinkedHashMap<>(line);
                    copy.put("available",line.get("committed"));
                    return copy;
                }).toList());
                source=frozen;
            }
            LocalDate ready="unified".equals(mode)?input.materialDate():incomplete.contains(key)?null:readyDates.get(key);
            LocalDate shipping=request.shippingOverride()!=null?request.shippingOverride():input.shippingDate();
            var overrides=request.stageOverrides()==null?List.<StageDates>of():request.stageOverrides();
            var effective=applyStageOverrides(template,overrides);
            // 草稿允许先录排期并查看缺料风险，确认时必须补齐到料并通过开工校验。
            var lineInput=new Input(key.poNumber(),key.deliveryIndex(),input.revision(),request.lines(),
                confirm?ready:null,shipping,effective,request.outsourcing(),"");
            Map<String,Object> group;
            try {
                group=document(source,lineInput,confirm,useStageMaterials);
            } catch (ServiceException error) {
                throw new ServiceException(groupLabel+"："+error.getMessage());
            }
            if (ref.self()) recordSelfProductionGroup(group);
            group.put("materialDate",ready);
            group.put("stageOverrides",overrides);
            group.put("shippingOverride",request.shippingOverride());
            var available=new HashMap<String,Long>();
            for (var row:objects(source.get("lines"))) available.put(text(row,"lineKey"),longQuantity(row.get("orderAvailable")));
            for (var row:objects(group.get("lines"))) {
                String lineKey=text(row,"lineKey");
                long total=plannedUse.merge(List.of(key.poNumber(),lineKey),(long)number(row.get("committed")),Long::sum);
                if (!locked && total>available.get(lineKey)) throw new ServiceException(key.poNumber()+" 各批承接合计超过订单规格剩余数量");
            }
            committed+=((Number)group.get("committedTotal")).longValue();
            production+=((Number)group.get("productionTotal")).longValue();
            groups.add(group);
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("orderId",ref.self()?null:ref.id().toString());
        result.put("orderNo",order.get("order_no"));
        result.put("orderRevision",order.get("revision"));
        var orderSnapshot=JsonUtils.parseMap(order.get("document").toString());
        result.put("supply",ProductionPlanMaterialService.supply(Map.of(),orderSnapshot,Map.of()));
        result.put("customerName",groups.getFirst().get("customerName"));
        if (ref.self()) {
            // 保存原范围和子款实际承接的标识，后续汇总不得将子款承接量误认为套数。
            for (String field:List.of("sourceType","sourceOrderId","companyId","companyName","targetDate","batch","scopeKey",
                "productionGroupKey","productionMode","supply")) result.put(field,groups.getFirst().get(field));
        }
        if (locked && !outputQuantities(original).equals(outputQuantities(Map.of("groups",groups)))) {
            throw new ServiceException("分项办理不能修改已审核的投产数量");
        }
        result.put("dueDate",groups.stream().map(group->text(group,"dueDate")).filter(date->!date.isBlank()).min(String::compareTo).orElse(""));
        result.put("groups",groups);
        result.put("stages",template);
        result.put("arrivalMode",mode);
        result.put("planningMethod",method);
        if ("material".equals(method)) result.put("estimatedSupplies",supplies);
        result.put("materialDate","unified".equals(mode)?input.materialDate():null);
        result.put("arrivals",arrivals);
        // 反算接口由专门的单件展开处理，省去此处重复展开 BOM 和校验到料。
        if (calculation==MaterialCalculation.ARRIVAL_PREVIEW || calculation==MaterialCalculation.SAVE && useStageMaterials) {
            var materialArrivals=input.materialArrivals()==null?List.<Arrangement>of():input.materialArrivals();
            var materials=materialService.preview(orderSnapshot,groups,template,materialArrivals,confirm);
            if (calculation==MaterialCalculation.SAVE && !materials.basis().equals(input.materialBasis())) {
                throw new ServiceException("投产或 BOM 已变化，请重新带出用料并核对到料安排");
            }
            // 反算预览及草稿可待补供料，确认必须覆盖真实保存的投产量，绕过页面也无法超量。
            if (confirm && "material".equals(method)) ProductionPlanCapacity.validateProduction(materials.rows(),materialArrivals,supplies);
            // 各工段按所需物料校验，整单齐料只用作汇总日期。
            result.put("materialArrivals",materialArrivals);
            putMaterialReview(result,materials);
        } else if (calculation==MaterialCalculation.OUTPUT && useStageMaterials) {
            // 单独保存或确认投产时保留已录到料，物料核对留给生产计划的到料步骤。
            result.put("materialArrivals",input.materialArrivals());
        }
        result.put("shippingDate",input.shippingDate());
        result.put("committedTotal",committed);
        result.put("productionTotal",production);
        result.put("remark",limited(input.remark(),500,"计划备注"));
        return result;
    }

    private static void recordSelfProductionGroup(Map<String,Object> group) {
        var lines=objects(group.get("lines"));
        var first=lines.getFirst();
        String key=text(first,"productionGroupKey");
        if (lines.stream().anyMatch(line->!key.equals(text(line,"productionGroupKey")))) {
            throw new ServiceException("自主订单每张投产计划只能承接同一款式及生产用途");
        }
        group.put("productionGroupKey",key);
        group.put("productionMode",first.containsKey("unitsPerSet")?"separate":first.get("productionMode"));
    }

    private static void putMaterialReview(Map<String,Object> document,ProductionPlanMaterialService.Preview materials) {
        var schedules=new HashMap<SourceKey,ProductionPlanMaterialService.Schedule>();
        for (var schedule:materials.schedules()) schedules.put(schedule.target(),schedule);
        for (var group:objects(document.get("groups"))) {
            var schedule=schedules.get(groupKey(group));
            if (schedule!=null) {
                group.put("materialDate",schedule.ready());
                group.put("materialRisks",schedule.risks());
            }
        }
        document.put("materialPlan",materials);
        document.put("materialBasis",materials.basis());
    }

    private List<Stage> applyStageOverrides(List<Stage> template,List<StageDates> overrides) {
        Map<String,StageDates> byKey=new HashMap<>();
        for (var dates:overrides) {
            if (dates==null || template.stream().noneMatch(stage->stage.key().equals(dates.key())) || byKey.putIfAbsent(dates.key(),dates)!=null) {
                throw new ServiceException("单独排期引用的工段已失效或重复");
            }
        }
        return template.stream().map(stage->{
            var dates=byKey.get(stage.key());
            return dates==null?stage:new Stage(stage.key(),stage.name(),dates.start(),dates.end());
        }).toList();
    }

    private void updateGrouped(Long id,Map<String,Object> source,Map<String,Object> document,boolean confirm) {
        // 编辑旧草稿时只转换当前单据的表示方式，保留编号、创建信息及历史日志。
        update(id,Map.of("orderRevision",source.get("revision")),document,confirm);
        jdbc.update("UPDATE biz_production_plan SET po_number=NULL,delivery_index=NULL WHERE id=? AND po_number IS NOT NULL",id);
    }

    /** 列表仅返回 PO 和时间概况，色码与外协细目留在详情。人员名称按本页一次读取。 */
    private void addListSummaries(List<Map<String,Object>> rows) {
        var actorFields=List.of("createdBy","updatedBy","confirmedBy","cancelledBy");
        var actors=new LinkedHashSet<Long>();
        for (var row:rows) for (String field:actorFields) {
            String id=text(row,field);
            if (!id.isEmpty()) actors.add(Long.valueOf(id));
        }
        var names=new HashMap<String,String>();
        if (!actors.isEmpty()) {
            String params=String.join(",",Collections.nCopies(actors.size(),"?"));
            for (var user:jdbc.queryForList("SELECT user_id::text AS id,COALESCE(NULLIF(nick_name,''),user_name) AS name FROM sys_user WHERE user_id IN ("+params+")",actors.toArray())) {
                names.put(text(user,"id"),text(user,"name"));
            }
        }
        for (var row:rows) {
            for (String field:actorFields) row.put(field+"Name",names.getOrDefault(text(row,field),""));
            var snapshot=JsonUtils.parseMap(row.remove("document").toString());
            row.put("workProgress",object(snapshot.get("workProgress")));
            var groups=snapshot.containsKey("groups")?objects(snapshot.get("groups")):List.<Map<String,Object>>of(snapshot);
            var workPayload=row.remove("workPayload");
            if (workPayload!=null) {
                var work=JsonUtils.parseMap(workPayload.toString());
                if (work.containsKey("groups")) {
                    var selected=new HashSet<>(objects(work.get("groups")).stream().map(ProductionPlanController::groupKey).toList());
                    groups=groups.stream().filter(group->selected.contains(groupKey(group))).toList();
                }
            }
            row.put("sourceSummary",groups.stream().map(group->{
                var summary=new LinkedHashMap<String,Object>();
                for (String field:List.of("poNumber","deliveryIndex","scopeKey","dueDate","committedTotal","productionTotal",
                    "stages","materialDate","shippingDate")) summary.put(field,group.get(field));
                return summary;
            }).toList());
        }
    }

    private static SourceKey sourceKey(String poNumber,Integer index) { return new SourceKey(clean(poNumber),index); }
    private static Integer batchIndex(Map<?,?> row) { return row.get("deliveryIndex") instanceof Number value?value.intValue():null; }

    private Map<String,Object> read(Long id,boolean lock) {
        var rows=jdbc.queryForList(PLAN+",p.document::text AS document FROM biz_production_plan p WHERE p.id=? AND p.deleted_at IS NULL"
            +(lock?" FOR UPDATE OF p":""),id);
        if (rows.isEmpty()) throw new ServiceException("生产计划不存在");
        var row=rows.getFirst();
        if (isSelfPlan(row)) SelfOrderProductionSource.requireAccess(jdbc,Long.parseLong(text(row,"sourceOrderId")));
        row.put("document",JsonUtils.parseMap(row.get("document").toString()));
        return row;
    }

    private Map<String,Object> draft(Long id,Integer revision) {
        var row=read(id,true);
        assertRevision(row,revision);
        if (!"draft".equals(row.get("status"))) throw new ServiceException("只有草稿可以保存或确认");
        return row;
    }

    private Map<String,Object> workPlan(Long id,Integer revision,boolean lock) {
        var row=read(id,lock);
        assertRevision(row,revision);
        assertWorkingPlan(row);
        return row;
    }

    private static void assertWorkingPlan(Map<String,Object> row) {
        if (!"draft".equals(row.get("status"))) throw new ServiceException("仅有效的生产计划草稿可办理生产分项");
    }

    private void assertRevision(Map<String,Object> row,Integer revision) {
        if (revision==null || !revision.equals(row.get("revision"))) throw new ServiceException("计划版本已变化，请刷新后重试");
    }

    private void assertSameDelivery(Map<String,Object> plan,Map<String,Object> source) {
        if (!Objects.equals(plan.get("dueDate"),source.get("dueDate"))) {
            throw new ServiceException("来源交付日期已变化，请取消草稿后按当前批次重建");
        }
    }

    private void update(Long id,Map<String,Object> source,Map<String,Object> document,boolean confirm) {
        Long userId=LoginHelper.getUserId();
        jdbc.update("""
            UPDATE biz_production_plan SET order_revision=?,document=?::jsonb,status=?,revision=revision+1,
                updated_by=?,updated_at=now(),confirmed_at=CASE WHEN ? THEN now() ELSE NULL END,
                confirmed_by=CASE WHEN ? THEN ? ELSE NULL END WHERE id=?
            """,source.get("orderRevision"),JsonUtils.toJsonString(document),confirm?"confirmed":"draft",userId,confirm,confirm,userId,id);
    }

    private Map<String,Object> audit(Map<String,Object> row) {
        var audit=new LinkedHashMap<String,Object>();
        for (String field:List.of("planNo","status","revision","productionTotal","cancelReason")) audit.put(field,row.get(field));
        if (isSelfPlan(row)) {
            audit.put("订单来源",row.get("sourceType"));
            audit.put("原单主键",row.get("sourceOrderId"));
        }
        var document=object(row.get("document"));
        // 记下编制依据，审计可以查到预计客供、自采的前后值。
        audit.put("计划编制方式","material".equals(document.get("planningMethod"))?"按物料量算投产":"按投产量算料");
        if (document.containsKey("estimatedSupplies")) audit.put("预计可用供料",document.get("estimatedSupplies"));
        return audit;
    }

    private static String clean(String value) { return value==null?"":value.trim(); }
    private static String limited(String value,int limit,String label) {
        String clean=clean(value);
        if (clean.length()>limit) throw new ServiceException(label+"最多 "+limit+" 字");
        return clean;
    }
    private static String text(Map<?,?> row,String field) { return Objects.toString(row.get(field),""); }
    private static int number(Object value) { return value instanceof Number n?n.intValue():0; }
    private static long longQuantity(Object value) { return value instanceof Number n?n.longValue():0L; }
    private static Map<?,?> object(Object value) { return value instanceof Map<?,?> map?map:Map.of(); }

    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> objects(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream().filter(Map.class::isInstance).map(row -> (Map<String,Object>)row).toList();
    }
}
