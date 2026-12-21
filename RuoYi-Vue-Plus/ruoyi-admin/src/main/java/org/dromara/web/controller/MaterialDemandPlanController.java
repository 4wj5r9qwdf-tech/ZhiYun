/*
 * 修改标记：ZY-ERP-20261221-自主投产物料需求，自主投产需求预览、保存及调度引用。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 测试状态：后端结果见本次统一投产组合验证。
 * 文件用途：为织云 ERP 的物料需求计划接口提供服务端 HTTP 接口。
 * 文件版本：1.2.0
 * 功能目的：从客户订单定位现行需求单，提供计划算料、数量调整和审批接口。
 * 设计思路：控制器承接请求契约和权限入口，业务流程由服务层承载；写操作维护事务与审计。
 * 实现方法：通过统一响应返回计划；事务内复核重新算料前后的物料分类权限。
 * 关键约束：接口权限、数据范围、异常和审计须与 API 契约一致。
 * 依赖与引用：Docs/API/API文档.md；Docs/规范/开发规范.md；Docs/项目记录/功能实现状态.md
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 最近修改人员：待确认
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-审批实例与套装历史配套，需求删除同时保护活动投产编制依据及调度引用。
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 投产与调度引用保护、取消和删除释放回归通过。
 * 测试范围与记录位置：Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
 * 修改标记：ZY-ERP-20261219-历史代码首轮审查，投产候选复用独立需求来源校验；旧验证见 Docs/项目记录/2026-12-19-投产算料依据.md。
 * 修改标记：ZY-ERP-20261217-PR1修复，审核前复核投产状态。
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-统一投产第二批，客户正式需求入口拒绝自主投产，防止错误关联。
 * 修改标记：ZY-ERP-20261221-生产工作台预填沿用需求来源候选权限。
 * 最近测试时间：待复测
 * 测试人员：待确认（自动化验证见任务记录）
 * 测试状态：待复测，见 OrderAdjustmentContractTest、MaterialDemandPlanControllerTest。
 */
/*
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，未复核的订单口径需求不能继续提审或通过。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：OrderAdjustmentContractTest。
 * 最近修改人员：JY
 * 最近修改时间：2026-12-21
 * 修改标记：公共订单调整，直接审核和受阻动作核对需求待办。
 * 测试状态：待复测。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.log.annotation.Log;
import org.dromara.common.log.enums.BusinessType;
import org.dromara.common.redis.annotation.RepeatSubmit;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.web.service.BusinessApprovalWorkflowService;
import org.dromara.web.service.CategoryAccessService;
import org.dromara.web.service.MaterialDemandPlanService;
import org.dromara.web.service.SelfOrderProductionSource;
import org.dromara.web.service.ProductionDemandBasisService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

/** 查询和维护客户订单派生的物料需求计划。 / Query and maintain material demand plans derived from customer orders. */
@RestController
@RequestMapping("/order/material-demand-plans")
@SaCheckPermission("order:material-demand-plan:list")
@RequiredArgsConstructor
public class MaterialDemandPlanController {
    private final JdbcTemplate jdbc;
    private final MaterialDemandPlanService plans;
    private final BusinessApprovalWorkflowService workflows;
    private final CategoryAccessService categoryAccess;

    /** 保留 JSON ID 的实际类型，既能区分字符串和数字，也避免依赖特定 Jackson 版本的节点类。 */
    public record QuantityItemRequest(Object itemId,BigDecimal plannedQuantity) {}
    /** 数量变更请求使用修订号防并发；只有提交非空明细时才要求调整原因。 / Guard quantity edits by revision and require a reason only for non-empty changes. */
    public record QuantityRequest(Integer revision,List<QuantityItemRequest> items,String reason) {}
    public record DraftRequest(Integer revision,List<QuantityItemRequest> items,String reason,String remark,Map<String,Object> manualTotalUnits) {}
    public record CreateRemark(String remark) {}
    /** 已有草稿备货与首次保存使用相同的业务参数；修订号独立保护已保存单据。 */
    public record BackupRequest(Integer revision,List<String> groupKeys,String mode,BigDecimal value,String reason,
                                Boolean roundToPurchaseUnit,Map<String,Object> purchaseUnitsByGroup,List<String> roundingGroupKeys) {}
    public record BackupBatchRequest(Integer revision,List<MaterialDemandPlanService.BackupSetting> backups) {}
    /** 需求计划状态流转请求，动作限定在控制器白名单内。 / Lifecycle request whose action is validated against the controller's allowlist. */
    public record Action(Integer revision,String action,String reason) {}
    public record DemandSelection(Integer productionRevision,String demandId) {}

    /** 按单号、来源订单、客户、PO 和单据状态筛选计划。 / Filter plans by plan number, source order, customer, PO and document state. */
    @GetMapping("/list")
    public R<Map<String,Object>> list(@RequestParam(defaultValue="") String keyword,
                                            @RequestParam(defaultValue="") String status,
                                            @RequestParam(defaultValue="") String calculationStatus,
                                            @RequestParam(defaultValue="") String poNumber,
                                            @RequestParam(defaultValue="1") int pageNum,
                                            @RequestParam(defaultValue="20") int pageSize) {
        return listPlans(keyword,status,calculationStatus,poNumber,pageNum,pageSize,false);
    }

    /** 投产选单沿用需求计划的整单物料分类权限，排除投产口径及正在反审核的来源。 */
    @GetMapping("/output-options")
    @SaCheckPermission({"order:material-demand-plan:list","production:plan:list","production:plan:add"})
    public R<Map<String,Object>> outputOptions(@RequestParam(defaultValue="") String keyword,
                                               @RequestParam(defaultValue="1") int pageNum,
                                               @RequestParam(defaultValue="10") int pageSize) {
        return listPlans(keyword,"approved","ready","",pageNum,pageSize,true);
    }

    private R<Map<String,Object>> listPlans(String keyword,String status,String calculationStatus,String poNumber,
                                            int pageNum,int pageSize,boolean forOutput) {
        // HTTP 参数默认值无法覆盖内部 Java 调用传入的 null；所有可选文本筛选在入口统一归一化。
        // HTTP defaults do not protect direct Java callers from null; normalize every optional text filter here.
        String text=optionalFilter(keyword),statusFilter=optionalFilter(status),
            calculationFilter=optionalFilter(calculationStatus),po=optionalFilter(poNumber);
        String projection = """
            SELECT p.id::text AS id,p.plan_no AS "planNo",p.order_id::text AS "orderId",p.source_order_no AS "sourceOrderNo",
                   p.self_order_id::text AS "selfOrderId",COALESCE(p.self_order_id,p.order_id)::text AS "sourceOrderId",
                   CASE WHEN p.self_order_id IS NULL THEN 'CUSTOMER_ORDER' ELSE 'SELF_ORDER' END AS "sourceType",
                   p.document->>'companyName' AS "companyName",
                   p.output_plan_id::text AS "outputPlanId",CASE WHEN output.plan_no LIKE 'PP%' THEN 'TP'||substr(output.plan_no,3)
                       WHEN output.plan_no IS NOT NULL THEN 'TP-'||output.plan_no END AS "outputNo",
                   COALESCE(p.document->>'customerName','') AS "customerName",p.document->>'date' AS "orderDate",
                   p.status,p.calculation_status AS "calculationStatus",p.calculation_message AS "calculationMessage",p.revision,p.created_by::text AS "createdBy",
                   COALESCE(u.nick_name,u.user_name) AS "createdByName",p.created_at AS "createdAt",p.updated_at AS "updatedAt",
                   (SELECT string_agg(DISTINCT i.po_number,'、' ORDER BY i.po_number) FROM biz_material_demand_plan_item i WHERE i.plan_id=p.id) AS "poNumbers",
                   (SELECT count(*) FROM biz_material_demand_plan_item i WHERE i.plan_id=p.id) AS "lineCount",
                   (SELECT count(DISTINCT (i.material_id,i.material_variant_id,i.material_color_id)) FROM biz_material_demand_plan_item i WHERE i.plan_id=p.id) AS "materialCount"
            """;
        StringBuilder from = new StringBuilder("""
            FROM biz_material_demand_plan p LEFT JOIN sys_user u ON u.user_id=p.created_by
            LEFT JOIN biz_production_plan output ON output.id=p.output_plan_id
            WHERE p.deleted_at IS NULL
              AND (?='' OR p.plan_no ILIKE ? OR p.source_order_no ILIKE ? OR COALESCE(p.document->>'customerName','') ILIKE ?
                   OR p.document::text ILIKE ? OR ('TP'||substr(output.plan_no,3)) ILIKE ?)
              AND (?='' OR p.status=?) AND (?='' OR p.calculation_status=?)
              AND (?='' OR EXISTS(SELECT 1 FROM biz_material_demand_plan_item i WHERE i.plan_id=p.id AND i.po_number ILIKE ?))
            """);
        String pattern = "%" + text + "%";
        List<Object> args = new ArrayList<>(List.of(text, pattern, pattern, pattern, pattern, pattern,
            statusFilter, statusFilter, calculationFilter, calculationFilter, po, "%" + po + "%"));
        // 投产候选与保存共用来源修订条件，预算保存后的独立需求仍可查选。
        if (forOutput) from.append("""
            AND p.output_plan_id IS NULL
            AND EXISTS (SELECT 1 FROM biz_customer_order o WHERE o.id=p.order_id AND o.status='approved'
                        AND %s)
            AND NOT EXISTS (SELECT 1 FROM biz_document_reversal_request r WHERE r.state='pending' AND (
                (r.business_type='material_demand_plan_unapprove' AND r.business_id=p.id) OR
                (r.business_type='customer_order_unapprove' AND r.business_id=p.order_id)))
            """.formatted(ProductionDemandBasisService.ORDER_REVISION_MATCH));
        if (!forOutput) appendOrderVisibility(from,args);
        appendVisibility(from,args);
        Long total = jdbc.queryForObject("SELECT count(*) " + from, Long.class, args.toArray());
        int size = Math.clamp(pageSize, 1, 100);
        args.add(size);
        args.add((Math.max(1L, pageNum) - 1) * size);
        var rows = jdbc.queryForList(projection + from + " ORDER BY p.updated_at DESC,p.id DESC LIMIT ? OFFSET ?", args.toArray());
        return R.ok(Map.of("rows", rows, "total", total));
    }

    /** 查询详情并拒绝静默隐藏人员无权查看的物料分类。 / Load details and explicitly reject plans containing materials outside the caller's category scope. */
    @GetMapping("/{id}")
    public R<Map<String,Object>> detail(@PathVariable Long id) {
        return R.ok(visibleDetail(id,false));
    }

    /** 已取消的需求单可以从业务列表移除，原快照、明细及审计仍保留。 */
    @DeleteMapping("/{id}")
    @Transactional(rollbackFor=Exception.class)
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:delete"})
    @Log(title="删除物料需求计划",businessType=BusinessType.DELETE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Void> delete(@PathVariable Long id,@RequestParam Integer revision) {
        // 与取消、编辑及调度台选单共用需求单行锁；删除校验使用最新状态和分类范围。
        var before=plans.detail(id,true);
        assertCategories(before);
        if (!Objects.equals(revision,before.get("revision"))) throw new ServiceException("计划版本已变化，请刷新后重试");
        if (!"cancelled".equals(before.get("status"))) throw new ServiceException("只有已取消的物料需求计划可以删除");
        // 活动计划可以在调度台另选需求，也可以直接保存投产编制所用的需求依据。
        // 两种引用均必须保护；已取消或删除的计划保留快照供回查，已释放业务引用。
        Boolean referenced=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_production_plan
              WHERE deleted_at IS NULL AND status<>'cancelled'
                AND (selected_demand_id=? OR document #>> '{demandBasis,id}'=?))
            """,Boolean.class,id,id.toString());
        if (Boolean.TRUE.equals(referenced))
            throw new ServiceException("此需求计划仍被生产计划引用，请先解除调度引用或取消关联的投产计划");

        Long actor=LoginHelper.getUserId();
        // 只标记删除人和时间，保留取消状态、单号及用料数据，最后修改信息随修订一起更新。
        int changed=jdbc.update("""
            UPDATE biz_material_demand_plan
            SET deleted_at=now(),deleted_by=?,updated_at=now(),updated_by=?,revision=revision+1
            WHERE id=? AND revision=? AND deleted_at IS NULL AND status='cancelled'
            """,actor,actor,id,revision);
        if (changed!=1) throw new ServiceException("计划状态已变化，请刷新后重试");
        String planNo=Objects.toString(before.get("planNo"),"");
        BusinessAudit.record("删除物料需求计划",id,"计划单号",
            Map.of("计划单号",planNo,"已删除",false,"修订号",revision),
            Map.of("计划单号",planNo,"已删除",true,"修订号",revision+1));
        return R.ok();
    }

    /** 按算料方式查询来源订单，投产方式只返回存在有效投产计划的订单。 */
    @GetMapping("/eligible-orders")
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add"})
    public R<List<Map<String,Object>>> eligibleOrders(@RequestParam(defaultValue="") String keyword,
                                                       @RequestParam(defaultValue="false") boolean includeExisting,
                                                       @RequestParam(defaultValue="false") boolean requireActiveOutput,
                                                       @RequestParam(required=false) Long orderId) {
        if (requireActiveOutput) StpUtil.checkPermission("production:plan:list");
        return R.ok(plans.eligibleOrders(keyword,includeExisting,requireActiveOutput,orderId));
    }

    /** 仅从已审核客户订单幂等补生成计划，不允许凭空创建无来源需求。 / Idempotently backfill a plan from an approved order; never create demand without an order source. */
    @PostMapping("/generate/{orderId}")
    @Transactional(rollbackFor=Exception.class)
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add"})
    @RepeatSubmit
    @Log(title="补生成物料需求计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> generate(@PathVariable Long orderId,@RequestBody(required=false) CreateRemark request) {
        guardInitialRemark(orderId,null,request);
        Long id=plans.ensureDraftForApprovedOrder(orderId);
        saveInitialRemark(id,request);
        return R.ok(visibleDetail(id,false));
    }

    /** 初次建单备注不得覆盖并发出现的已有需求单；与创建过程共用来源订单锁。 */
    private void guardInitialRemark(Long orderId,Long outputPlanId,CreateRemark request) {
        if (request==null || request.remark()==null || request.remark().isBlank()) return;
        if (jdbc.queryForList("SELECT id FROM biz_customer_order WHERE id=? FOR UPDATE",Long.class,orderId).isEmpty())
            throw new ServiceException("来源客户订单不存在");
        if (activeDemandId(orderId,outputPlanId)!=null) throw new ServiceException("该来源已有需求计划，请打开原单编辑备注");
    }

    private void saveInitialRemark(Long id,CreateRemark request) {
        if (request==null || request.remark()==null || request.remark().isBlank()) return;
        StpUtil.checkPermission("order:material-demand-plan:edit");
        var before=plans.detail(id,true);
        assertCategories(before);
        plans.saveRemark(id,(Integer)before.get("revision"),request.remark());
    }

    /** 查看客户订单现行需求单，继续应用原有物料分类范围。 */
    @GetMapping("/by-order/{orderId}")
    public R<Map<String,Object>> byOrder(@PathVariable Long orderId) {
        Long id=activeDemandId(orderId,null);
        return id==null?R.ok():R.ok(visibleDetail(id,false));
    }

    /** 已有明细展示当前需求单；待算料或新来源返回可预编制的试算，始终复核整单分类权限。 */
    @GetMapping("/source-preview/{orderId}")
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add"})
    @Transactional(readOnly=true)
    public R<Map<String,Object>> previewSource(@PathVariable Long orderId,@RequestParam(required=false) Long outputPlanId) {
        if (outputPlanId!=null) StpUtil.checkPermission("production:plan:list");
        return previewSource(orderId,outputPlanId,false);
    }

    /** 自主来源由投产主键及订单范围共同授权，不接受可与客户订单碰撞的裸订单主键。 */
    @GetMapping("/self-output/{outputPlanId}/preview")
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add","production:plan:list"})
    @Transactional(readOnly=true)
    public R<Map<String,Object>> previewSelfSource(@PathVariable Long outputPlanId) {
        return previewSource(selfOutputOrder(outputPlanId),outputPlanId,true);
    }

    private R<Map<String,Object>> previewSource(Long orderId,Long outputPlanId,boolean self) {
        Long id=activeDemandId(orderId,outputPlanId,self);
        var preview=new LinkedHashMap<String,Object>();
        if (id!=null) {
            var existing=plans.detail(id,false);
            assertCategories(existing);
            preview.put("existingPlanId",existing.get("id"));
            preview.put("existingPlanNo",existing.get("planNo"));
            preview.put("existingRevision",existing.get("revision"));
            preview.put("existingStatus",existing.get("status"));
            if (!((List<?>)existing.get("items")).isEmpty() || !"draft".equals(existing.get("status"))) {
                preview.put("items",existing.get("items"));
                preview.put("summary",existing.get("summary"));
                preview.put("calculated",false);
                return R.ok(preview);
            }
        }
        Map<String,Object> calculated;
        try {
            calculated=self?plans.previewSelfCalculation(orderId,outputPlanId):plans.previewCalculation(orderId,outputPlanId);
        } catch (ServiceException error) {
            // 缺 BOM 或投产尚未确认时，当前只读结果返回可操作的业务提示。
            preview.put("calculationMessage",error.getMessage());
            return R.ok(preview);
        }
        assertCategories(calculated);
        preview.putAll(calculated);
        return R.ok(preview);
    }

    /** 试算备货，只回传本次调整后的用量预览。 */
    @PostMapping("/source-preview/{orderId}/backup")
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add","order:material-demand-plan:edit"})
    @Transactional(readOnly=true)
    public R<Map<String,Object>> previewPreparation(@PathVariable Long orderId,@RequestParam(required=false) Long outputPlanId,
                                                     @RequestBody MaterialDemandPlanService.Preparation request) {
        if (outputPlanId!=null) StpUtil.checkPermission("production:plan:list");
        return previewPreparation(orderId,outputPlanId,request,false);
    }

    @PostMapping("/self-output/{outputPlanId}/preview/backup")
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add","order:material-demand-plan:edit","production:plan:list"})
    @Transactional(readOnly=true)
    public R<Map<String,Object>> previewSelfPreparation(@PathVariable Long outputPlanId,
                                                         @RequestBody MaterialDemandPlanService.Preparation request) {
        return previewPreparation(selfOutputOrder(outputPlanId),outputPlanId,request,true);
    }

    private R<Map<String,Object>> previewPreparation(Long orderId,Long outputPlanId,
                                                      MaterialDemandPlanService.Preparation request,boolean self) {
        if (request==null || request.backups()==null || request.backups().isEmpty())
            throw new ServiceException("请先设置备货量");
        validatePreparation(request);
        var result=self?plans.previewSelfPreparation(orderId,outputPlanId,request):plans.previewPreparation(orderId,outputPlanId,request);
        assertCategories(result);
        return R.ok(result);
    }

    /** 首次保存统一建立草稿、算料和写入数量调整，并兼容原来的仅备货调用。 */
    @PostMapping({"/generate/{orderId}/prepared","/generate/{orderId}/with-backup"})
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add","order:material-demand-plan:edit"})
    @Transactional(rollbackFor=Exception.class)
    @RepeatSubmit
    @Log(title="保存预编制物料需求计划",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> generatePrepared(@PathVariable Long orderId,@RequestParam(required=false) Long outputPlanId,
                                                    @RequestParam(required=false) Long existingPlanId,@RequestParam(required=false) Integer existingRevision,
                                                    @RequestBody MaterialDemandPlanService.Preparation request) {
        if (outputPlanId!=null) StpUtil.checkPermission("production:plan:list");
        return generatePrepared(orderId,outputPlanId,existingPlanId,existingRevision,request,false);
    }

    /** 只有已确认的自主投产且复算一致时保存正式需求草稿，取消后仍可重新编制。 */
    @PostMapping("/self-output/{outputPlanId}/prepared")
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add","order:material-demand-plan:edit","production:plan:list"})
    @Transactional(rollbackFor=Exception.class)
    @RepeatSubmit
    @Log(title="保存自主投产物料需求计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> generateSelfPrepared(@PathVariable Long outputPlanId,
                                                       @RequestParam(required=false) Long existingPlanId,
                                                       @RequestParam(required=false) Integer existingRevision,
                                                       @RequestBody MaterialDemandPlanService.Preparation request) {
        return generatePrepared(selfOutputOrder(outputPlanId),outputPlanId,existingPlanId,existingRevision,request,true);
    }

    private R<Map<String,Object>> generatePrepared(Long orderId,Long outputPlanId,Long existingPlanId,
                                                    Integer existingRevision,MaterialDemandPlanService.Preparation request,boolean self) {
        validatePreparation(request);
        if (self && (request.calculationBasis()==null || request.calculationBasis().isBlank()))
            throw new ServiceException("缺少算料预览依据，请重新选择来源");
        // 与来源反审核、投产取消和重复建单共用订单行锁。锁后重新检查当前需求单。
        if (self) SelfOrderProductionSource.read(jdbc,orderId,true);
        else if (jdbc.queryForList("SELECT id FROM biz_customer_order WHERE id=? FOR UPDATE",Long.class,orderId).isEmpty())
            throw new ServiceException("来源客户订单不存在");
        if (!Objects.equals(activeDemandId(orderId,outputPlanId,self),existingPlanId))
            throw new ServiceException("该来源的需求计划已变化，请重新选择来源");
        Long id=self?(existingPlanId==null?plans.ensureDraftForSelfOutput(orderId,outputPlanId):existingPlanId)
            :outputPlanId==null?plans.ensureDraftForApprovedOrder(orderId):plans.ensureDraftForOutput(orderId,outputPlanId);
        var before=plans.detail(id,true);
        assertCategories(before);
        if (existingPlanId!=null && (!Objects.equals(existingRevision,before.get("revision")) || !((List<?>)before.get("items")).isEmpty()))
            throw new ServiceException("已有需求计划已被更新，请打开原单继续处理");
        if (self) plans.calculateFromSelfOutput(id,orderId,(Integer)before.get("revision"),request.calculationBasis());
        else plans.calculateFromOrder(id,orderId,(Integer)before.get("revision"),request.calculationBasis());
        var calculated=plans.detail(id,false);
        assertCategories(calculated);
        var saved=plans.applyPreparation(id,calculated,request);
        if (request.remark()!=null) saved=plans.saveRemark(id,(Integer)saved.get("revision"),request.remark());
        if (request.manualTotalUnits()!=null) saved=plans.saveManualTotalUnits(id,(Integer)saved.get("revision"),request.manualTotalUnits());
        return R.ok(withApprovalSettings(saved));
    }

    private void validatePreparation(MaterialDemandPlanService.Preparation request) {
        if (request==null) throw new ServiceException("请求体不能为空");
        boolean hasBackup=request.backups()!=null && !request.backups().isEmpty();
        boolean hasChanges=request.items()!=null && !request.items().isEmpty();
        // 旧的仅备货调用使用稳定物料组键。直接保存算料或映射临时行号时必须核对试算依据。
        if ((!hasBackup || hasChanges) && (request.calculationBasis()==null || request.calculationBasis().isBlank()))
            throw new ServiceException("缺少算料预览依据，请重新选择来源");
        if (hasBackup && request.backups().stream().anyMatch(Objects::isNull))
            throw new ServiceException("备货参数不完整");
    }

    private Long activeDemandId(Long orderId,Long outputPlanId) {
        return activeDemandId(orderId,outputPlanId,false);
    }

    private Long activeDemandId(Long orderId,Long outputPlanId,boolean self) {
        String orderColumn=self?"self_order_id":"order_id";
        var existing=jdbc.queryForList("""
            SELECT id FROM biz_material_demand_plan
            WHERE %s=? AND output_plan_id IS NOT DISTINCT FROM ? AND status<>'cancelled' AND deleted_at IS NULL
            """.formatted(orderColumn),Long.class,orderId,outputPlanId);
        return existing.isEmpty()?null:existing.getFirst();
    }

    /** 旧链接按迁移前的分项 ID 定位原单，仍走物料类别范围校验。 */
    @GetMapping("/by-legacy-work/{workId}")
    public R<Map<String,Object>> byLegacyWork(@PathVariable Long workId) {
        var ids=jdbc.queryForList("SELECT id FROM biz_material_demand_plan WHERE legacy_work_id=? AND deleted_at IS NULL",Long.class,workId);
        if (ids.isEmpty()) throw new ServiceException("原需求计划不存在");
        return R.ok(visibleDetail(ids.getFirst(),false));
    }

    @PostMapping("/generate/{orderId}/from-output/{outputPlanId}")
    @Transactional
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:add","production:plan:list"})
    @Log(title="生成物料需求计划",businessType=BusinessType.INSERT,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> generateFromOutput(@PathVariable Long orderId,@PathVariable Long outputPlanId,@RequestBody(required=false) CreateRemark request) {
        guardInitialRemark(orderId,outputPlanId,request);
        Long id=plans.ensureDraftForOutput(orderId,outputPlanId);
        saveInitialRemark(id,request);
        return R.ok(visibleDetail(id,false));
    }

    /** 调度台只可调用同订单的订单口径，或正好由本投产范围生成的需求。 */
    @GetMapping("/for-production/{productionId}")
    @SaCheckPermission({"order:material-demand-plan:list","production:plan:list"})
    public R<Map<String,Object>> forProduction(@PathVariable Long productionId) {
        return R.ok(demandChoices(productionId,productionSource(productionId,false)));
    }

    @PutMapping("/for-production/{productionId}/selection")
    @Transactional
    @SaCheckPermission({"order:material-demand-plan:list","production:plan:list","production:plan:edit"})
    @Log(title="选择生产计划的物料需求",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> selectForProduction(@PathVariable Long productionId,@RequestBody DemandSelection selection) {
        var source=productionSource(productionId,true);
        if (!Objects.equals(source.get("revision"),selection.productionRevision()))
            throw new ServiceException("生产计划版本已变化，请重新加载");
        if ("cancelled".equals(source.get("status"))) throw new ServiceException("已取消的生产计划不能调整关联");
        Long demandId=null;
        if (selection.demandId()!=null) {
            try { demandId=Long.valueOf(selection.demandId()); }
            catch (NumberFormatException e) { throw new ServiceException("需求计划编号无效"); }
            // 与需求取消及明细编辑串行；分类权限仍按整单检查。
            var demand=visibleDetail(demandId,true);
            if (!isSelectableDemand(productionId,source,demand))
                throw new ServiceException("请选择适用本生产计划范围且已审核、算料完成的需求单");
        }
        jdbc.update("""
            UPDATE biz_production_plan SET selected_demand_id=?,revision=revision+1,updated_by=?,updated_at=now() WHERE id=?
            """,demandId,LoginHelper.getUserId(),productionId);
        BusinessAudit.record("选择生产计划的物料需求",productionId,"单号",
            Map.of("单号",source.get("planNo"),"需求计划",Objects.toString(source.get("selectedDemandId"),"")),
            Map.of("单号",source.get("planNo"),"需求计划",Objects.toString(demandId,"")));
        return R.ok(demandChoices(productionId,productionSource(productionId,false)));
    }

    /** 调度引用只接收已审核且算料完成的同订单需求；投产口径还必须匹配具体投产计划。 */
    static boolean isSelectableDemand(Long productionId,Map<String,Object> source,Map<String,Object> demand) {
        boolean self=source.get("selfOrderId")!=null;
        String orderKey=self?"selfOrderId":"orderId";
        return source.get(orderKey)!=null && Objects.equals(source.get(orderKey),demand.get(orderKey))
            && (!self || productionId.toString().equals(demand.get("outputPlanId")))
            && "approved".equals(demand.get("status"))
            && "ready".equals(demand.get("calculationStatus")) && !Boolean.TRUE.equals(demand.get("reverseApprovalPending"))
            && (demand.get("outputPlanId")==null || productionId.toString().equals(demand.get("outputPlanId")));
    }

    private Map<String,Object> productionSource(Long id,boolean lock) {
        var rows=jdbc.queryForList("""
            SELECT order_id::text AS "orderId",self_order_id::text AS "selfOrderId",plan_no AS "planNo",
                   selected_demand_id::text AS "selectedDemandId",revision,status
            FROM biz_production_plan WHERE id=? AND deleted_at IS NULL
            """+(lock?" FOR UPDATE":""),id);
        if (rows.isEmpty()) throw new ServiceException("生产计划不存在");
        var source = rows.getFirst();
        if (source.get("selfOrderId")!=null)
            SelfOrderProductionSource.requireAccess(jdbc,Long.parseLong(source.get("selfOrderId").toString()));
        return source;
    }

    private Long selfOutputOrder(Long outputPlanId) {
        var source=productionSource(outputPlanId,false);
        if (source.get("selfOrderId")==null || "cancelled".equals(source.get("status")))
            throw new ServiceException("请选择有效的自主订单投产计划");
        return Long.valueOf(source.get("selfOrderId").toString());
    }

    private Map<String,Object> demandChoices(Long productionId,Map<String,Object> source) {
        boolean self=source.get("selfOrderId")!=null;
        String scope=self?"p.self_order_id=? AND p.output_plan_id=?":"p.order_id=? AND (p.output_plan_id IS NULL OR p.output_plan_id=?)";
        StringBuilder sql=new StringBuilder("""
            SELECT p.id::text AS id,p.plan_no AS "planNo",p.status,p.calculation_status AS "calculationStatus",
                   p.output_plan_id::text AS "outputPlanId",
                   EXISTS(SELECT 1 FROM biz_document_reversal_request reversal
                     WHERE reversal.business_type='material_demand_plan_unapprove' AND reversal.business_id=p.id AND reversal.state='pending') AS "reverseApprovalPending"
            FROM biz_material_demand_plan p
            WHERE p.deleted_at IS NULL AND %s
              AND ((p.status='approved' AND p.calculation_status='ready' AND NOT EXISTS(
                    SELECT 1 FROM biz_document_reversal_request reversal
                    WHERE reversal.business_type='material_demand_plan_unapprove' AND reversal.business_id=p.id AND reversal.state='pending')) OR p.id=?)
            """.formatted(scope));
        var args=new ArrayList<Object>();
        args.add(Long.valueOf(source.get(self?"selfOrderId":"orderId").toString()));
        args.add(productionId);
        args.add(source.get("selectedDemandId")==null?null:Long.valueOf(source.get("selectedDemandId").toString()));
        appendVisibility(sql,args);
        var choices=jdbc.queryForList(sql+" ORDER BY p.output_plan_id NULLS LAST,p.id DESC",args.toArray());
        var result=new LinkedHashMap<String,Object>();
        result.put("revision",source.get("revision"));
        result.put("choices",choices);
        result.put("selected",choices.stream().filter(row->Objects.equals(row.get("id"),source.get("selectedDemandId"))).findFirst().orElse(null));
        return result;
    }

    /** 自主需求继承订单归属，只有原单创建人或有审核范围的人员可见。 */
    private void appendOrderVisibility(StringBuilder sql,List<Object> args) {
        if (!StpUtil.hasPermission(SelfOrderProductionSource.LIST_PERMISSION)) {
            sql.append(" AND p.self_order_id IS NULL");
            return;
        }
        var access=SelfOrderProductionSource.access();
        sql.append("""
             AND (p.self_order_id IS NULL OR EXISTS(SELECT 1 FROM biz_self_order o
                 WHERE o.id=p.self_order_id AND (o.created_by=? OR ?)))
            """);
        args.add(access.userId());
        args.add(access.all());
    }

    /** 跨入口共用整单分类权限，防止调度选单绕过原列表的可见范围。 */
    private void appendVisibility(StringBuilder sql,List<Object> args) {
        Long userId=LoginHelper.getUserId();
        args.add(userId!=null && LoginHelper.isSuperAdmin(userId));
        sql.append("""
            AND NOT EXISTS (SELECT 1 FROM biz_material_demand_plan_item i
              WHERE i.plan_id=p.id AND NOT (
                (i.category_id IS NULL AND ?) OR EXISTS (
                  SELECT 1 FROM base_category c WHERE c.category_id=i.category_id AND
            """);
        categoryAccess.appendScope(sql,args,"c.category_id",categoryAccess.scope());
        sql.append(")))");
    }

    @PostMapping("/{id}/calculate")
    @Transactional
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:edit"})
    @Log(title="按订单重新计算物料需求",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> calculate(@PathVariable Long id,@RequestParam Integer revision) {
        var before=visibleDetail(id,false);
        if (before.get("selfOrderId")!=null) {
            StpUtil.checkPermission("production:plan:list");
            plans.calculateFromSelfOutput(id,Long.valueOf(before.get("selfOrderId").toString()),revision,null);
        } else plans.calculateFromOrder(id,Long.valueOf(Objects.toString(before.get("orderId"))),revision);
        // 新 BOM 可能引入当前人员无权访问的物料。二次校验失败时整笔事务回滚。
        return R.ok(visibleDetail(id,false));
    }

    /** 保存草稿计划量；服务层逐行校验来源、并发版本和调整原因并保留历史。 / Save draft planned quantities with server-side source, concurrency and reason checks. */
    @PutMapping("/{id}/quantities")
    @Transactional(rollbackFor=Exception.class)
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:edit"})
    @RepeatSubmit
    @Log(title="调整物料需求计划数量",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> saveQuantities(@PathVariable Long id,@RequestBody QuantityRequest request) {
        if(request==null)throw new ServiceException("请求体不能为空");
        if(request.revision()==null)throw new ServiceException("缺少计划版本，请刷新后重试");
        var before=plans.detail(id,true);
        assertCategories(before);
        var saved=plans.saveQuantities(id,request.revision(),quantityChanges(request.items()),request.reason());
        assertCategories(saved);
        return R.ok(withApprovalSettings(saved));
    }

    /** 数量与备注在同一事务提交；仅备注变化不要求数量调整原因。 */
    @PutMapping("/{id}/draft")
    @Transactional(rollbackFor=Exception.class)
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:edit"})
    @RepeatSubmit
    @Log(title="保存物料需求计划草稿",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> saveDraft(@PathVariable Long id,@RequestBody DraftRequest request) {
        if (request==null || request.revision()==null) throw new ServiceException("缺少计划版本，请刷新后重试");
        if (request.remark()==null) throw new ServiceException("备注不能为空值，请使用空字符串清空");
        var before=plans.detail(id,true);
        assertCategories(before);
        var changes=quantityChanges(request.items());
        var saved=changes==null || changes.isEmpty()?before:plans.saveQuantities(id,request.revision(),changes,request.reason());
        // 仅改备注时也以客户端提交的修订号校验，不能用刚读到的版本覆盖并发修改。
        saved=plans.saveRemark(id,changes==null || changes.isEmpty()?request.revision():(Integer)saved.get("revision"),request.remark());
        // 单位选择与数量和备注同事务保存，失效的换算单位不能写入快照。
        if (request.manualTotalUnits()!=null) saved=plans.saveManualTotalUnits(id,(Integer)saved.get("revision"),request.manualTotalUnits());
        assertCategories(saved);
        return R.ok(withApprovalSettings(saved));
    }

    /** 按物料汇总批量设置额外备货，继续使用已有数量调整记录。 */
    @PutMapping("/{id}/backup")
    @Transactional(rollbackFor=Exception.class)
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:edit"})
    @Log(title="设置物料需求计划备货",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> setBackup(@PathVariable Long id,@RequestBody BackupRequest request) {
        assertCategories(plans.detail(id,true));
        var setting=new MaterialDemandPlanService.BackupSetting(request.groupKeys(),request.mode(),request.value(),
            request.reason(),request.roundToPurchaseUnit(),request.purchaseUnitsByGroup(),request.roundingGroupKeys());
        return R.ok(withApprovalSettings(plans.setBackup(id,request.revision(),setting)));
    }

    /** 一次保存汇总中分别填写的多组比例，沿用原编辑权限与整单物料分类范围。 */
    @PutMapping("/{id}/backup/batch")
    @Transactional(rollbackFor=Exception.class)
    @SaCheckPermission({"order:material-demand-plan:list","order:material-demand-plan:edit"})
    @RepeatSubmit
    @Log(title="批量设置物料需求计划加备",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> setBackupBatch(@PathVariable Long id,@RequestBody BackupBatchRequest request) {
        assertCategories(plans.detail(id,true));
        return R.ok(withApprovalSettings(plans.setBackups(id,request.revision(),request.backups())));
    }

    /** 提交、撤回、审核、退回或取消计划；已绑定流程的审批结果只能由 Warm-Flow 回调更新。 / Submit, withdraw, review, return or cancel a plan; bound workflow results are changed only by engine callbacks. */
    @PostMapping("/{id}/transition")
    @Transactional(rollbackFor=Exception.class)
    @RepeatSubmit
    @Log(title="物料需求计划流转",businessType=BusinessType.UPDATE,isSaveRequestData=false,isSaveResponseData=false)
    public R<Map<String,Object>> transition(@PathVariable Long id,@RequestBody Action request) {
        if(request==null)throw new ServiceException("请求体不能为空");
        if(request.revision()==null)throw new ServiceException("缺少计划版本，请刷新后重试");
        String action=Objects.toString(request.action(),"");
        // 仅提审和通过依赖有效来源。遗留失效单据仍可撤回、退回或取消，以便清理。
        boolean advancing = Set.of("submit", "approve").contains(action);
        boolean reconcileAdjustment = Set.of("approve", "return", "cancel").contains(action);
        // 调整核对与提审沿用先锁来源订单、再写计划的顺序。
        if (advancing || reconcileAdjustment) plans.lockOrderForDemandApproval(id);
        var before=plans.detail(id,true);
        assertCategories(before);
        if(!Objects.equals(request.revision(),before.get("revision")))throw new ServiceException("计划版本已变化，请重新加载");
        String state=Objects.toString(before.get("status"),"");
        String reason=request.reason()==null?"":request.reason().trim();
        if(Set.of("return","cancel").contains(action)&&reason.isEmpty())throw new ServiceException("请填写操作原因");
        if(reason.length()>500)throw new ServiceException("操作原因最多500字");
        if("request_unapprove".equals(action))return requestReverseApproval(id,before,reason);

        // 流程绑定决定草稿走提审还是直接审核。只有完整算料的草稿可进入正式审核。
        // 退回、撤回和取消分别走现有权限与状态检查，便于清理来源已经失效的旧需求。
        String target;
        switch(action){
            case "submit" -> {
                StpUtil.checkPermission("order:material-demand-plan:submit");
                if(!lockBinding("material_demand_plan"))throw new ServiceException("当前未配置审批流程，请直接审核");
                if(!"draft".equals(state))throw new ServiceException("只有草稿计划可以提交");
                if(!"ready".equals(before.get("calculationStatus"))||((List<?>)before.get("items")).isEmpty())
                    throw new ServiceException("当前计划尚无完整算料明细，请按本单的来源算料");
                target="submitted";
            }
            case "unsubmit" -> {
                StpUtil.checkPermission("order:material-demand-plan:submit");
                if(!"submitted".equals(state))throw new ServiceException("只有审批中的计划可以撤回");
                if(hasPendingWorkflow(id))throw new ServiceException("该计划已进入审批流程，请在审批流程中撤回");
                target="draft";
            }
            case "approve","return" -> {
                StpUtil.checkPermission("order:material-demand-plan:review");
                if("approve".equals(action) && "draft".equals(state)) {
                    if(lockBinding("material_demand_plan"))throw new ServiceException("当前已配置审批流程，请先提审");
                    if(!"ready".equals(before.get("calculationStatus")) || ((List<?>)before.get("items")).isEmpty())
                        throw new ServiceException("当前计划尚无完整算料明细，请按本单的来源算料");
                } else if(!"submitted".equals(state))throw new ServiceException("计划已不在待审核状态");
                if(hasPendingWorkflow(id))throw new ServiceException("该计划由审批流程管理，请在我的待办中办理");
                target="approve".equals(action)?"approved":"draft";
            }
            case "cancel" -> {
                StpUtil.checkPermission("order:material-demand-plan:cancel");
                if(!"draft".equals(state))throw new ServiceException("只有草稿计划可以取消");
                target="cancelled";
            }
            default -> throw new ServiceException("未知的需求计划操作");
        }

        // 有效来源在订单锁内检查。失效时在更新需求和创建工作流实例之前停止。
        if (advancing) {
            plans.requireActiveOutputSource(before);
            plans.requireCurrentAdjustmentQuantities(id);
        }
        int nextRevision=request.revision()+1;
        // 同一动作多次判断时复用命名参数，避免状态、操作人和原因错位。状态和修订号仍用于并发校验。
        var parameters=new MapSqlParameterSource()
            .addValue("target",target).addValue("nextRevision",nextRevision)
            .addValue("operator",LoginHelper.getUserId()).addValue("action",action).addValue("reason",reason)
            .addValue("id",id).addValue("revision",request.revision()).addValue("state",state);
        int changed=new NamedParameterJdbcTemplate(jdbc).update("""
            UPDATE biz_material_demand_plan SET status=:target,revision=:nextRevision,updated_by=:operator,updated_at=now(),
                submitted_by=CASE WHEN :action='submit' THEN :operator ELSE submitted_by END,
                approved_by=CASE WHEN :action='approve' THEN :operator WHEN :action IN ('return','unsubmit') THEN NULL ELSE approved_by END,
                approved_at=CASE WHEN :action='approve' THEN now() WHEN :action IN ('return','unsubmit') THEN NULL ELSE approved_at END,
                workflow_instance_id=CASE WHEN :action='submit' THEN NULL ELSE workflow_instance_id END,
                cancel_reason=CASE WHEN :action='cancel' THEN :reason ELSE cancel_reason END,
                review_note=CASE WHEN :action IN ('return','approve') THEN :reason ELSE review_note END
            WHERE id=:id AND revision=:revision AND status=:state
            """,parameters);
        if(changed!=1)throw new ServiceException("计划状态已被其他人更新，请重新加载");
        if (reconcileAdjustment) plans.reconcileAdjustmentTasks(id,target);

        if("submit".equals(action)){
            Long instance=workflows.submit("material_demand_plan",id,nextRevision,Objects.toString(before.get("planNo"),""));
            if(instance!=null)jdbc.update("UPDATE biz_material_demand_plan SET workflow_instance_id=? WHERE id=? AND revision=?",instance,id,nextRevision);
        }
        var after=plans.detail(id,false);
        String planNo=Objects.toString(after.get("planNo"),"");
        BusinessAudit.record(switch(action){case "submit"->"提交物料需求计划";case "unsubmit"->"撤回物料需求计划";case "approve"->"审核通过物料需求计划";case "return"->"退回物料需求计划";default->"取消物料需求计划";},
            id,"计划单号",Map.of("计划单号",planNo,"状态",state,"修订号",request.revision()),
            Map.of("计划单号",planNo,"状态",target,"修订号",nextRevision,"原因",reason));
        return R.ok(withApprovalSettings(after));
    }

    /** 已审核计划的反审核必须另起 Warm-Flow 流程；流程通过后计划转为已取消并保留明细。 / Route approved-plan reversals through a separate workflow and retain the cancelled plan history. */
    private R<Map<String,Object>> requestReverseApproval(Long id,Map<String,Object> before,String reason) {
        StpUtil.checkPermission("order:material-demand-plan:unapprove");
        if(!"approved".equals(before.get("status")))throw new ServiceException("只有已审核计划可以申请反审核");
        if(reason.isEmpty())throw new ServiceException("请填写反审核原因");
        if(reason.length()>500)throw new ServiceException("反审核原因最多500字");
        Boolean pending=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_document_reversal_request
             WHERE business_type='material_demand_plan_unapprove' AND business_id=? AND state='pending')
            """,Boolean.class,id);
        if(Boolean.TRUE.equals(pending))throw new ServiceException("该计划已有反审核申请正在审批");
        // 无反审核流程时直接退回草稿，保留明细及原因；绑定变更与状态流转串行。
        if (!lockBinding("material_demand_plan_unapprove")) {
            int changed=jdbc.update("""
                UPDATE biz_material_demand_plan SET status='draft',cancel_reason=NULL,review_note=?,
                  approved_by=NULL,approved_at=NULL,workflow_instance_id=NULL,revision=revision+1,updated_by=?,updated_at=now()
                WHERE id=? AND status='approved' AND revision=?
                """,reason,LoginHelper.getUserId(),id,before.get("revision"));
            if(changed!=1)throw new ServiceException("计划状态已变化，请刷新后重试");
            BusinessAudit.record("物料需求计划反审核",id,"计划单号",Map.of("状态","approved"),Map.of("状态","draft","反审核原因",reason));
            return R.ok(visibleDetail(id,false));
        }
        Long instance=workflows.submitRequired("material_demand_plan_unapprove",id,
            ((Number)before.get("revision")).intValue(),Objects.toString(before.get("planNo"),""));
        var sourceSnapshot=Map.of("planNo",Objects.toString(before.get("planNo"),""),"status",Objects.toString(before.get("status"),""),"revision",before.get("revision"));
        jdbc.update("""
            INSERT INTO biz_document_reversal_request(business_type,business_id,business_revision,instance_id,requested_by,reason,source_snapshot)
            VALUES('material_demand_plan_unapprove',?,?,?,?,?,?::jsonb)
            """,id,before.get("revision"),instance,LoginHelper.getUserId(),reason,JsonUtils.toJsonString(sourceSnapshot));
        BusinessAudit.record("发起物料需求计划反审核审批",id,"计划单号",
            Map.of("计划单号",before.get("planNo"),"状态",before.get("status")),
            Map.of("计划单号",before.get("planNo"),"反审核原因",reason,"审批实例",instance));
        return R.ok(visibleDetail(id,false));
    }

    /** 检查此需求计划是否仍由一个审批实例办理。 / Check whether an active workflow instance currently owns the review decision. */
    private boolean hasPendingWorkflow(Long id){Boolean exists=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_approval_business_instance WHERE business_type='material_demand_plan' AND business_id=? AND state IN ('starting','pending'))",Boolean.class,id);return Boolean.TRUE.equals(exists);}

    /** 分类范围采用全有或全无，避免把权限不足误显示为空计划或不完整汇总。 / Apply all-or-nothing category access so restricted rows are never mistaken for an empty or incomplete plan. */
    /** 加载计划详情并在返回前执行完整的物料分类范围检查。 / Load a plan and enforce full material-category visibility before returning it. */
    private Map<String,Object> visibleDetail(Long id,boolean lock){var detail=plans.detail(id,lock);assertCategories(detail);return withApprovalSettings(detail);}
    private void assertCategories(Map<String,Object> detail) {
        if (detail.get("selfOrderId")!=null)
            SelfOrderProductionSource.requireAccess(jdbc,Long.parseLong(detail.get("selfOrderId").toString()));
        MaterialDemandPlanService.assertItemCategories(detail,categoryAccess);
    }
    private Map<String,Object> withApprovalSettings(Map<String,Object> detail) {
        // 旧采购安排保留在历史快照，需求单对外只提供本身的计划字段。
        if (detail.get("document") instanceof Map<?,?> document) {
            document.remove("purchasePreparation");
            document.remove("purchaseCalculationRevision");
        }
        detail.put("approvalConfigured",bindingConfigured("material_demand_plan"));
        detail.put("reverseApprovalConfigured",bindingConfigured("material_demand_plan_unapprove"));
        return detail;
    }
    private boolean bindingConfigured(String type) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM sys_approval_binding WHERE business_type=?)",Boolean.class,type));
    }
    private boolean lockBinding(String type) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))",Object.class,"approval-binding:"+type);
        return bindingConfigured(type);
    }


    /** 将缺失或空白的可选筛选值统一为无筛选状态。 / Treat absent or blank optional filters as no filter. */
    private static String optionalFilter(String value) {
        return value == null ? "" : value.trim();
    }

    /** 严格要求计划明细主键为 JSON 字符串，再转成服务层 long，防止客户端把 bigint 当数值丢精度。 / Require JSON string item IDs before converting them for the service layer. */
    static List<MaterialDemandPlanService.QuantityChange> quantityChanges(List<QuantityItemRequest> items) {
        if(items==null)return null;
        List<MaterialDemandPlanService.QuantityChange> changes=new ArrayList<>(items.size());
        for(QuantityItemRequest item:items){
            if(item==null||!(item.itemId() instanceof String rawId))
                throw new ServiceException("需求明细itemId必须以十进制字符串传递");
            if(!rawId.matches("[0-9]{1,19}"))
                throw new ServiceException("需求明细itemId必须是有效的正十进制字符串");
            Long itemId;
            try{
                itemId=Long.valueOf(rawId);
            }catch(NumberFormatException error){
                throw new ServiceException("需求明细itemId必须是有效的正十进制字符串");
            }
            if(itemId<=0)throw new ServiceException("需求明细itemId必须大于0");
            if(item.plannedQuantity()==null)throw new ServiceException("计划需求量plannedQuantity不能为空");
            changes.add(new MaterialDemandPlanService.QuantityChange(itemId,item.plannedQuantity()));
        }
        return changes;
    }
}
