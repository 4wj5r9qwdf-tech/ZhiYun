/*
 * 修改标记：ZY-ERP-20261221-自主投产物料需求，按确认投产数量和下单配置计算、持久化自主需求。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 测试人员：待确认（Codex 自动化验证）
 * 测试范围与记录位置：Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 测试状态：后端结果见本次统一投产组合验证。
 * 文件用途：按已审核客户订单和有效 BOM 编制可调整、可审批的物料需求，并保留来源修订。
 * 文件版本：1.0.5
 * 功能目的：按已审核客户订单和有效 BOM 编制可调整、可审批的物料需求，并保留来源修订。
 * 设计思路：用来源订单修订号、计划修订号、数据库锁和状态机保护人工调整与审批回调，防止旧数据静默覆盖。
 * 实现方法：订单审核幂等建单。需求单可独立算料，历史草稿仍可同步订单预算；审批回调只更新对应提交版本。
 * 关键约束：人工调整或已提交计划不得被重新算料覆盖；审批回调必须匹配提交修订号。
 * 依赖与引用：Docs/规划/系统与流程/生产流程规划.md；sql/物料需求计划_20261117.sql；sql/订单算料快照历史_20261114.sql
 * 初始开发人员：JY（织云项目自研内容）
 * 初始开发时间：待追溯（不以补录时间代替原始开发时间）
 * 当前责任人：JY（项目维护责任；框架文件仅限项目改造范围）
 * 本次测试记录：2026-12-19，人员待确认（Codex 辅助），参见 Docs/项目记录/2026-12-19-投产算料依据.md。
 * 既有测试记录（2026-11-20）：
 *   测试时间：本次整理未执行功能测试
 *   测试人员：本次整理未执行
 *   测试状态：相关定向测试及开发环境流程验证通过，验收见生产计划任务文档。
 *   测试范围与记录位置：本次为注释/元信息整理；见 Docs/功能任务/ZY-ERP-20261120-既有功能注释整理.md
 * 最近修改人员：待确认
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-套装历史配套，正式需求沿用来源订单快照和投产采用的 BOM 版本。
 * 修改标记：ZY-ERP-20261219-审批实例与套装历史配套，订单预算同步保留独立需求备注，覆盖投产引用删除保护回归。
 * 联合测试记录：Docs/项目记录/2026-12-19-审批实例与套装历史配套.md
 * 最近测试时间：2026-12-19
 * 测试人员：待确认
 * 测试状态：隔离 PostgreSQL 定向回归，见 Surefire 报告。
 * 测试范围与记录位置：OutputDemandBomBasisTest、OrderBudgetDemandBasisTest，Maven Surefire 报告。
 * 修改标记：ZY-ERP-20261221-调整单联动，核对交期、授权与逐单隔离。
 * 修改标记：ZY-ERP-20261221-生产工作台精确查找可用需求来源订单。
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 最近测试时间：2026-12-21
 * 测试人员：Codex
 */
/*
 * 文件版本：1.1.0
 * 最近修改人员：JY
 * AI辅助工具：Codex
 * 最近修改时间：2026-12-19
 * 修改标记：ZY-ERP-20261219-公共订单调整，仅通过计划服务重算符合条件的空白物料草稿。
 * 最近测试时间：待复测
 * 测试人员：JY
 * 测试状态：待隔离回归。
 * 测试范围与记录位置：OrderAdjustmentContractTest。
 * 修改标记：公共订单调整，物料需求审核、退回及取消后执行待办核对。
 */
package org.dromara.web.service;

import cn.hutool.crypto.digest.DigestUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.system.controller.system.BusinessAudit;
import org.dromara.workflow.api.event.ProcessEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** 创建、同步和查询订单派生的物料需求计划。 / Create, synchronize and read material demand plans derived from customer orders. */
@Service
@RequiredArgsConstructor
public class MaterialDemandPlanService {
    private static final TypeReference<List<Map<String,Object>>> MAP_LIST = new TypeReference<>() {};
    private final JdbcTemplate jdbc;
    private final OrderMaterialCalculation materialCalculation;
    private OrderAdjustmentTaskLifecycle adjustmentTasks;

    @Autowired
    void useAdjustmentTaskLifecycle(OrderAdjustmentTaskLifecycle adjustmentTasks) {
        this.adjustmentTasks = adjustmentTasks;
    }

    /** 审批或取消完成后核对调整任务，提审和草稿保存不触发业务生效。 */
    public void reconcileAdjustmentTasks(long planId, String target) {
        if (adjustmentTasks != null) adjustmentTasks.materialDemandReviewed(planId, target);
    }

    /** 整单分类授权。历史明细缺分类时，仅超管可读取以供修复。 */
    public static void assertItemCategories(Map<String,Object> detail,CategoryAccessService categoryAccess) {
        for (Object raw : (List<?>)detail.get("items")) {
            if (!(raw instanceof Map<?,?> item)) continue;
            if (item.get("categoryId")==null) {
                Long userId=LoginHelper.getUserId();
                if (userId==null || !LoginHelper.isSuperAdmin(userId))
                    throw new ServiceException("需求计划存在未保存物料分类的历史明细，无法确认您的数据范围，请联系管理员核对物料档案");
                continue;
            }
            Long categoryId;
            try { categoryId=Long.valueOf(item.get("categoryId").toString()); }
            catch (NumberFormatException error) { throw new ServiceException("需求计划的物料分类快照无效，请联系管理员"); }
            if (!categoryAccess.categoryAllowed(categoryId))
                throw new ServiceException("需求计划包含您无权查看的物料分类，请联系管理员调整人员分类权限");
        }
    }

    /** 审批回调只更新发起时锁定修订号的计划；旧实例不能覆盖后续编辑。 / Apply workflow callbacks only to the submitted revision so stale instances cannot overwrite later edits. */
    @EventListener
    @Transactional(rollbackFor=Exception.class)
    public void onWorkflowResult(ProcessEvent event){
        String target=switch(event.getStatus()==null?"":event.getStatus()){
            case "finish"->"approved";
            case "back","cancel","invalid","termination"->"draft";
            default->null;
        };
        if(target==null)return;
        // 业务键、流程实例和定义三者都匹配且仍在办理中，事件才属于当前需求。
        var links=jdbc.queryForList("""
            SELECT business_id,business_revision FROM sys_approval_business_instance
            WHERE business_key=? AND instance_id=? AND flow_code=? AND business_type='material_demand_plan' AND state='pending'
            """,event.getBusinessId(),event.getInstanceId(),event.getFlowCode());
        if(links.isEmpty())return;
        var link=links.getFirst();long id=((Number)link.get("business_id")).longValue();
        // 退回也要看到最近归并的待办。保持先锁订单，再写需求，最后修改任务。
        lockOrderForDemandApproval(id);
        if ("approved".equals(target)) {
            // 通过回调与投产取消、删除共用来源订单锁，再按原修订号推进需求状态。
            requireCurrentAdjustmentQuantities(id);
            var source = jdbc.queryForList("""
                SELECT order_id,self_order_id,output_plan_id FROM biz_material_demand_plan
                WHERE id=? AND revision=? AND status='submitted' AND deleted_at IS NULL
                """, id, link.get("business_revision"));
            if (!source.isEmpty() && source.getFirst().get("output_plan_id") != null) {
                outputSource(longValue(source.getFirst().get("output_plan_id")),
                    longValue(source.getFirst().get("order_id")), longValue(source.getFirst().get("self_order_id")), true);
            }
        }
        String opinion=event.getParams()==null?"":Objects.toString(event.getParams().get("message"),"");
        // 只有提交时的修订可接收结果。更新不恰好命中一行时回滚，避免审批记录先于需求推进。
        int changed=jdbc.update("""
            UPDATE biz_material_demand_plan SET status=?,revision=revision+1,review_note=?,
                approved_at=CASE WHEN ?='approved' THEN now() ELSE NULL END,updated_at=now()
            WHERE id=? AND revision=? AND status='submitted'
            """,target,opinion,target,id,link.get("business_revision"));
        if(changed!=1)throw new ServiceException("物料需求计划审批版本不一致，请重新加载");
        String linkState="approved".equals(target)?"approved":"back".equals(event.getStatus())?"rejected":"cancelled";
        jdbc.update("UPDATE sys_approval_business_instance SET state=?,update_time=now() WHERE business_key=?",linkState,event.getBusinessId());
        reconcileAdjustmentTasks(id,target);
        BusinessAudit.record("物料需求计划审批结果",id,"计划单号",Map.of("状态","submitted"),Map.of("状态",target,"审批意见",opinion));
    }

    /** 客户订单审核通过后幂等生成草稿；尚无完整算料时保留待算料计划头。 / Idempotently create a draft after order approval and keep a pending header when no complete demand snapshot exists. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long ensureDraftForApprovedOrder(Long orderId) {
        var order = order(orderId, true);
        if (!"approved".equals(order.get("status"))) throw new ServiceException("只有已审核订单可以生成物料需求计划");
        assertOrderNotReversing(orderId);
        var existing = jdbc.queryForList("SELECT id FROM biz_material_demand_plan WHERE order_id=? AND output_plan_id IS NULL AND status<>'cancelled' FOR UPDATE", Long.class, orderId);
        if (!existing.isEmpty()) return existing.getFirst();
        return create(order);
    }

    /** 订单审核后保存新算料快照时同步计划；有人工调整或已流转的计划不允许静默覆盖。 / Synchronize a newly saved order demand snapshot unless the plan was adjusted or progressed. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long synchronizeApprovedOrder(Long orderId) {
        var order = order(orderId, true);
        if (!"approved".equals(order.get("status"))) throw new ServiceException("只有已审核订单可以同步物料需求计划");
        assertOrderNotReversing(orderId);
        var active = jdbc.queryForList("""
            SELECT id,status,plan_no AS "planNo",document->>'calculationSource' AS "calculationSource",
                   document::text AS "currentDocument"
            FROM biz_material_demand_plan WHERE order_id=? AND output_plan_id IS NULL AND status<>'cancelled' FOR UPDATE
            """, orderId);
        if (active.isEmpty()) return create(order);
        var plan = active.getFirst();
        Long planId = ((Number)plan.get("id")).longValue();
        // 需求计划员已经独立算过料时，后来保存的订单预算快照不能替换计划依据。
        if ("plan".equals(plan.get("calculationSource"))) return planId;
        if (!"draft".equals(plan.get("status"))) throw new ServiceException("需求计划已提交或审核，不能被订单重新算料覆盖");
        Boolean adjusted = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM biz_material_demand_plan_adjustment WHERE plan_id=?)", Boolean.class, planId);
        if (Boolean.TRUE.equals(adjusted)) throw new ServiceException("需求计划已有人工作量调整；请先取消旧计划，再重新算料并生成新计划，避免覆盖调整记录");

        var document = snapshot(order);
        preservePlanDocumentFields(JsonUtils.parseMap(plan.get("currentDocument").toString()),document);
        var source = demands(order.get("demand"));
        String calculationStatus = calculationStatus(source);
        String calculationMessage = calculationMessage(source);
        List<Map<String,Object>> items = List.of();
        if ("ready".equals(calculationStatus)) {
            try {
                items = buildItems(source, document);
                calculationMessage = "";
            } catch (ServiceException error) {
                items = List.of();
                calculationStatus = "incomplete";
                calculationMessage = error.getMessage();
            }
        }
        replaceDraftCalculation(planId,Objects.toString(plan.get("planNo")),order,document,items,calculationStatus,calculationMessage,"同步订单预算算料");
        return planId;
    }

    /**
     * 订单调整生效后仅替换仍为初始空白的订单口径物料草稿；失败由调整单生成处理任务。
     * 调用方持有订单锁，和物料计划的既有写入顺序一致。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean refreshAdjustmentDraft(long orderId, long planId) {
        var source = order(orderId, true);
        var draft = jdbc.queryForList("""
            SELECT d.plan_no,d.document::text AS document FROM biz_material_demand_plan d
            WHERE d.id=? AND d.order_id=? AND d.output_plan_id IS NULL AND d.legacy_work_id IS NULL
              AND d.status='draft' AND d.deleted_at IS NULL AND d.revision=1
              AND d.document->>'calculationSource' IS DISTINCT FROM 'plan'
              AND NOT EXISTS (SELECT 1 FROM biz_material_demand_plan_item i WHERE i.plan_id=d.id)
              AND NOT EXISTS (SELECT 1 FROM biz_material_demand_plan_adjustment a WHERE a.plan_id=d.id)
            FOR UPDATE OF d
            """, planId, orderId);
        if (draft.isEmpty() || !"approved".equals(source.get("status"))) return false;
        var demand = demands(source.get("demand"));
        if (!"ready".equals(calculationStatus(demand))) return false;
        var previous = draft.getFirst();
        var document = snapshot(source);
        preservePlanDocumentFields(JsonUtils.parseMap(previous.get("document").toString()), document);
        List<Map<String,Object>> items;
        try {
            items = buildItems(demand, document);
        } catch (ServiceException invalidSource) {
            // 物料换算或套装历史数据不完整时，保留原草稿并交还订单调整处理。
            return false;
        }
        if (items.isEmpty()) return false;
        replaceDraftCalculation(planId, previous.get("plan_no").toString(), source, document, items,
            "ready", "", "订单调整重算空白物料需求草稿");
        return true;
    }

    /** 锁单顺序与订单审批一致。按来源规格和适用 BOM 算料，完整通过后才更换需求明细。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void calculateFromOrder(Long planId,Long orderId,Integer revision) {
        calculateFromOrder(planId,orderId,revision,null);
    }

    /** 首次保存预编制时，确认正式算料的来源版本与逐行结果仍与用户看到的一致。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void calculateFromOrder(Long planId,Long orderId,Integer revision,String calculationBasis) {
        calculate(planId,orderId,revision,calculationBasis,false);
    }

    /** 自主投产的正式需求共用客户需求单据、明细和算料事务。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void calculateFromSelfOutput(Long planId,Long orderId,Integer revision,String calculationBasis) {
        calculate(planId,orderId,revision,calculationBasis,true);
    }

    private void calculate(Long planId,Long orderId,Integer revision,String calculationBasis,boolean self) {
        var source=calculationOrder(orderId,true,self);
        var before=detail(planId,true);
        if (!orderId.toString().equals(Objects.toString(before.get(self?"selfOrderId":"orderId"))))
            throw new ServiceException("来源订单已变化");
        if (revision==null || !revision.equals(before.get("revision"))) throw new ServiceException("需求计划版本已变化，请刷新");
        if (!"draft".equals(before.get("status"))) throw new ServiceException("仅草稿需求计划可重新算料");
        Boolean adjusted=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_material_demand_plan_adjustment WHERE plan_id=?)
            """,Boolean.class,planId);
        if (Boolean.TRUE.equals(adjusted)) throw new ServiceException("需求计划已有人工调整，请先处理旧计划");
        Long outputPlanId=longValue(before.get("outputPlanId"));
        // 订单口径取下单数量，投产口径取已确认的实际色码、PO 批次及加放后的净投产量。
        var output=outputPlanId==null?null:outputSource(outputPlanId,self?null:orderId,self?orderId:null,true);
        var document=calculationSnapshot(source,output,self);
        var items=calculateItems(document,output);
        if (calculationBasis!=null) {
            // 试算行号只有在整份有序明细一致时才可用于定位正式行。校验失败会回滚本次建单。
            applyInventoryPrecision(items);
            assertCalculationBasis(calculationBasis,calculationBasis(source,outputPlanId,output,items));
        }
        document.put("calculationSource","plan");
        if (before.get("document") instanceof Map<?,?> previous) preservePlanDocumentFields(previous,document);
        if(output!=null) {
            if (self) document.remove("pos");
            else retainOutputPos(document,output);
            document.put("outputRevision",output.get("revision"));
            document.remove("legacyDemand");
        }
        replaceDraftCalculation(planId,Objects.toString(before.get("planNo")),source,document,items,"ready","",
            output==null?"按订单重新计算物料需求":"按投产重新计算物料需求");
    }

    /** 只试算并返回算料依据和临时行号，供首次保存时复核；此处不分配单号或写入快照。 */
    public Map<String,Object> previewCalculation(Long orderId,Long outputPlanId) {
        return previewCalculation(orderId,outputPlanId,false);
    }

    public Map<String,Object> previewSelfCalculation(Long orderId,Long outputPlanId) {
        return previewCalculation(orderId,outputPlanId,true);
    }

    private Map<String,Object> previewCalculation(Long orderId,Long outputPlanId,boolean self) {
        var source=calculationOrder(orderId,false,self);
        var output=outputPlanId==null?null:outputSource(outputPlanId,self?null:orderId,self?orderId:null,true);
        var items=calculateItems(calculationSnapshot(source,output,self),output);
        applyInventoryPrecision(items);
        String basis=calculationBasis(source,outputPlanId,output,items);
        for (var item:items) {
            var required=(BigDecimal)item.get("originalQuantity");
            item.put("itemId","preview-"+item.get("lineNo"));
            item.put("originalRaw",required.stripTrailingZeros().toPlainString());
            item.put("plannedRaw",item.get("originalRaw"));
            item.put("usageRaw",Objects.toString(item.get("perUnitUsage"),""));
            item.put("purchaseUnits",purchaseUnits(JsonUtils.toJsonString(item.get("purchaseUnits")),required));
        }
        return Map.of("items",items,"summary",summarize(items,Map.of(),Map.of(),Map.of()),"calculated",true,"calculationBasis",basis);
    }

    /** 正式算料以审核来源为前提。自主来源的私有订单内容不进入需求单头。 */
    private Map<String,Object> calculationOrder(Long orderId,boolean lock,boolean self) {
        if (self) {
            var source=new LinkedHashMap<>(SelfOrderProductionSource.read(jdbc,orderId,lock));
            source.put("id",orderId);
            return source;
        }
        var source=order(orderId,lock);
        if (!"approved".equals(source.get("status"))) throw new ServiceException("仅已审核客户订单可以计算需求");
        assertOrderNotReversing(orderId);
        return source;
    }

    /** 把确认时保留的生产规格映射到公共算料输入；未产生真实 PO，所以只在计算中使用空分组键。 */
    static Map<String,Object> selfCalculationSnapshot(Map<String,Object> header,List<Map<String,Object>> groups) {
        var result=new LinkedHashMap<>(header);
        var pos=new ArrayList<Map<String,Object>>();
        for (var group:groups) {
            var lines=new ArrayList<Map<String,Object>>();
            for (var line:listOfMaps(group.get("lines"))) {
                var spec=new LinkedHashMap<String,Object>();
                for (String field:List.of("styleId","styleCode","styleName","colorId","colorName","sizeId","sizeName","setSpecId","productionMode"))
                    if (line.get(field)!=null && !line.get(field).toString().isBlank()) spec.put(field,line.get(field));
                spec.put("key",line.get("lineKey"));
                spec.put("quantity",line.get("production"));
                if ("combined".equals(spec.get("productionMode"))) {
                    spec.put("setSpecName",List.of(Objects.toString(line.get("setSpecColorName"),""),
                        Objects.toString(line.get("setSpecSizeName"),"")).stream().filter(value->!value.isBlank())
                        .collect(java.util.stream.Collectors.joining(" / ")));
                    spec.put("configuration",listOfMaps(line.get("children")).stream().map(child->{
                        var component=new LinkedHashMap<>(child);
                        component.put("childId",child.get("styleId"));
                        component.put("childCode",child.get("styleCode"));
                        component.put("childName",child.get("styleName"));
                        return component;
                    }).toList());
                }
                lines.add(spec);
            }
            var po=new LinkedHashMap<String,Object>();
            po.put("number","");
            po.put("due",group.get("dueDate"));
            po.put("supply","purchase");
            po.put("lines",lines);
            pos.add(po);
        }
        result.put("pos",pos);
        return result;
    }

    private Map<String,Object> calculationSnapshot(Map<String,Object> source,Map<String,Object> output,boolean self) {
        if (!self) return snapshot(source);
        if (output==null) throw new ServiceException("请选择已审核的自主订单投产计划");
        var original=JsonUtils.parseMap(Objects.toString(source.get("document"),"{}"));
        var header=new LinkedHashMap<String,Object>();
        header.put("sourceType","SELF_ORDER");
        header.put("sourceOrderId",Objects.toString(source.get("id")));
        header.put("orderNo",source.get("order_no"));
        header.put("orderRevision",source.get("revision"));
        header.put("companyName",original.get("companyName"));
        header.put("batch",original.get("batch"));
        header.put("targetDate",source.get("target_date"));
        header.put("productionTotal",((Map<?,?>)output.get("document")).get("productionTotal"));
        header.put("supply","purchase");
        return selfCalculationSnapshot(header,outputGroups(output));
    }

    /** 单位精度同时影响备货分摊和试算依据。相同库存单位只读取一次。 */
    private void applyInventoryPrecision(List<Map<String,Object>> items) {
        var precisions=new HashMap<Long,Integer>();
        for (var item:items) {
            var unit=longValue(item.get("inventoryUnitId"));
            if (unit!=null) item.put("unitPlaces",precisions.computeIfAbsent(unit,id->
                jdbc.queryForObject("SELECT decimal_places FROM base_unit WHERE unit_id=?",Integer.class,id)));
        }
    }

    // 订单、投产版本以及有序 BOM 明细（含规格和单位）共同约束临时行号。
    private String calculationBasis(Map<String,Object> source,Long outputPlanId,Map<String,Object> output,List<Map<String,Object>> items) {
        return DigestUtil.sha256Hex(JsonUtils.toJsonString(Arrays.asList(source.get("id"),source.get("revision"),
            outputPlanId,output==null?null:output.get("revision"),items)));
    }

    private void assertCalculationBasis(String expected,Object current) {
        if (!Objects.equals(expected,current))
            throw new ServiceException("来源或 BOM 用料已变化，请重新选择来源并核对数量");
    }

    /** 预览和正式算料共用来源数量、BOM 就绪校验和用料明细生成。 */
    private List<Map<String,Object>> calculateItems(Map<String,Object> document,Map<String,Object> output) {
        // 使用和需求行来源一致的订单快照，保留套装原色码和每套子款件数。
        var calculated=output==null ? materialCalculation.calculate(document,false)
            : materialCalculation.calculate(document,false,outputQuantities(output),outputBomVersions(output));
        // 试算返回来源行键；用订单快照中的款式名称补充缺项，不依赖款式管理权限。
        calculated=describeMissingBoms(calculated,document);
        if (!"ready".equals(calculationStatus(calculated))) throw new ServiceException(calculationMessage(calculated));
        var items=buildItems(calculated,document);
        if (items.isEmpty()) throw new ServiceException("已审核 BOM 没有产生物料需求");
        return items;
    }

    /** 按 PO 和来源行定位缺 BOM 的款式；多色码共用同一文案，汇总时自然去重。 */
    static List<Map<String,Object>> describeMissingBoms(List<Map<String,Object>> calculated,Map<String,Object> document) {
        var labels=new HashMap<String,String>();
        for (var po:listOfMaps(document.get("pos"))) {
            String number=Objects.toString(po.get("number"),"");
            for (var line:listOfMaps(po.get("lines"))) {
                String style=Objects.toString(line.get("styleName"),"").trim();
                if (style.isBlank()) style="款式 ID "+Objects.toString(line.get("styleId"),"未知");
                if ("SELF_ORDER".equals(document.get("sourceType"))) {
                    String specification=Objects.toString(line.get("setSpecName"),
                        (Objects.toString(line.get("colorName"),"")+" "+Objects.toString(line.get("sizeName"),"")).trim());
                    if (!specification.isBlank()) style+=" · "+specification;
                }
                labels.put(number+"|"+Objects.toString(line.get("key"),""),style);
            }
        }
        var result=new ArrayList<Map<String,Object>>();
        for (var row:calculated) {
            if (!"缺少已审核 BOM".equals(row.get("issue"))) { result.add(row); continue; }
            String po=Objects.toString(row.get("po"),"");
            String style=labels.getOrDefault(po+"|"+Objects.toString(row.get("lineKey"),""),"来源款式");
            var described=new LinkedHashMap<>(row);
            String scope="SELF_ORDER".equals(document.get("sourceType"))?"":"PO "+po+" · ";
            described.put("issue",scope+style+" 缺少已审核 BOM，请先建立并审核对应款式 BOM");
            result.add(described);
        }
        return result;
    }

    /** 投产草稿可先建立需求单，确认投产后才以正式数量生成需求明细。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long ensureDraftForOutput(Long orderId, Long outputPlanId) {
        var source=order(orderId,true);
        if (!"approved".equals(source.get("status"))) throw new ServiceException("请选择已审核的客户订单");
        assertOrderNotReversing(orderId);
        var output=outputSource(outputPlanId,orderId,false);
        var existing=jdbc.queryForList("""
            SELECT id FROM biz_material_demand_plan WHERE output_plan_id=? AND status<>'cancelled' FOR UPDATE
            """,Long.class,outputPlanId);
        if (!existing.isEmpty()) return existing.getFirst();
        String number=nextNumber();
        Long actor=LoginHelper.getUserId();
        var document=snapshot(source);
        retainOutputPos(document,output);
        Long id=jdbc.queryForObject("""
            INSERT INTO biz_material_demand_plan
                (order_id,output_plan_id,order_revision,plan_no,source_order_no,customer_id,document,created_by,updated_by)
            VALUES (?,?,?,?,?,?,?::jsonb,?,?) RETURNING id
            """,Long.class,orderId,outputPlanId,source.get("revision"),number,source.get("order_no"),source.get("customer_id"),
            JsonUtils.toJsonString(document),actor,actor);
        BusinessAudit.record("生成投产口径物料需求计划",id,"计划单号",Map.of(),Map.of("计划单号",number,"投产来源",outputPlanId));
        return id;
    }

    /** 自主需求仅由正式试算保存建立，已存在的有效单由调用者按版本继续编辑。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Long ensureDraftForSelfOutput(Long orderId,Long outputPlanId) {
        var source=calculationOrder(orderId,true,true);
        var output=outputSource(outputPlanId,null,orderId,true);
        var document=calculationSnapshot(source,output,true);
        document.remove("pos");
        String number=nextNumber();
        Long actor=LoginHelper.getUserId();
        Long id=jdbc.queryForObject("""
            INSERT INTO biz_material_demand_plan
                (self_order_id,output_plan_id,order_revision,plan_no,source_order_no,document,created_by,updated_by)
            VALUES (?,?,?,?,?,?::jsonb,?,?) RETURNING id
            """,Long.class,orderId,outputPlanId,source.get("revision"),number,source.get("order_no"),
            JsonUtils.toJsonString(document),actor,actor);
        BusinessAudit.record("生成投产口径物料需求计划",id,"计划单号",Map.of(),Map.of("计划单号",number,"投产来源",outputPlanId));
        return id;
    }

    /** 来源订单先于需求加锁。审批回调按历史来源加锁，无需调用者具备录单权限。 */
    public void lockOrderForOutputDemand(Long planId) {
        lockDemandOrder(planId,true);
    }

    public void lockOrderForDemandApproval(long planId) {
        lockDemandOrder(planId,false);
    }

    private void lockDemandOrder(Long planId,boolean outputOnly) {
        var rows = jdbc.queryForList("""
            SELECT order_id,self_order_id FROM biz_material_demand_plan
            WHERE id=? AND deleted_at IS NULL
            """+(outputOnly?" AND output_plan_id IS NOT NULL":""),planId);
        if (rows.isEmpty()) return;
        var source=rows.getFirst();
        Long selfOrderId=longValue(source.get("self_order_id"));
        if (selfOrderId!=null) SelfOrderProductionSource.lock(jdbc,selfOrderId);
        else order(longValue(source.get("order_id")),true);
    }

    /** 只给仍是草稿的旧订单口径算料标记待核实，保持原明细；已提交实例保留原版本供审批退回。 */
    void markAdjustmentDraftOutdated(long orderId, long planId) {
        jdbc.update("""
            UPDATE biz_material_demand_plan SET calculation_status='outdated',
                calculation_message='来源订单已调整数量或 PO 交期，请复核算料或取消旧需求后重新编制',
                revision=revision+1,updated_by=?,updated_at=now()
            WHERE id=? AND order_id=? AND output_plan_id IS NULL AND status='draft'
              AND deleted_at IS NULL AND calculation_status='ready'
            """, LoginHelper.getUserId(), planId, orderId);
    }

    /** 订单口径取 PO 默认交期，批次日期单独变动不影响该日期。退回、撤回与取消仍按原规则办理。 */
    public void requireCurrentAdjustmentQuantities(long planId) {
        // 已确认投产保留实绩，数量变动须先核对该投产对应的调整任务，再放行需求。
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (
                SELECT 1 FROM biz_material_demand_plan p
                JOIN biz_order_adjustment_task t ON t.target_type='PRODUCTION_PLAN'
                  AND COALESCE((SELECT r.replacement_id FROM biz_order_adjustment_task_replacement r
                      WHERE r.task_id=t.id AND r.superseded_at IS NULL),t.target_id)=p.output_plan_id
                JOIN biz_order_adjustment a ON a.id=t.adjustment_id
                WHERE p.id=? AND t.status='OPEN' AND a.status='EFFECTIVE'
                  AND ((a.source_type='SELF_ORDER' AND a.order_id=p.self_order_id)
                    OR (a.source_type='CUSTOMER_ORDER' AND a.order_id=p.order_id))
                  AND EXISTS (
                      SELECT 1 FROM jsonb_array_elements(a.impacts) impact
                      CROSS JOIN LATERAL jsonb_array_elements(impact->'targetChanges') change
                      WHERE impact->>'targetType'=t.target_type AND impact->>'targetId'=t.target_id::text
                        AND change->>'afterQuantity' IS NOT NULL
                  )
            )
            """,Boolean.class,planId))) throw new ServiceException("请先核对订单调整关联的投产数量，再提交或审核需求");
        boolean stale = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (
                SELECT 1 FROM biz_material_demand_plan p
                JOIN biz_order_adjustment a ON a.source_type='CUSTOMER_ORDER' AND a.order_id=p.order_id
                WHERE p.id=? AND p.output_plan_id IS NULL AND a.status='EFFECTIVE'
                  AND a.source_revision>=p.order_revision
                  AND EXISTS (SELECT 1 FROM jsonb_array_elements(a.changes) change
                              WHERE change->>'afterQuantity' IS NOT NULL
                                 OR (change->>'afterDate' IS NOT NULL AND change->>'deliveryIndex' IS NULL))
            )
            """, Boolean.class, planId));
        if (stale) throw new ServiceException("来源订单已调整数量或 PO 交期，请退回并复核算料，或取消旧需求后重新编制");
    }

    /** 投产口径的正式需求必须仍引用有效且已审核的来源，订单口径沿用既有规则。 */
    public void requireActiveOutputSource(Map<String,Object> plan) {
        Long outputId = longValue(plan.get("outputPlanId"));
        if (outputId != null) outputSource(outputId,longValue(plan.get("orderId")),longValue(plan.get("selfOrderId")),true);
    }

    private Map<String,Object> outputSource(Long outputPlanId,Long orderId,boolean requireConfirmed) {
        return outputSource(outputPlanId,orderId,null,requireConfirmed);
    }

    private Map<String,Object> outputSource(Long outputPlanId,Long orderId,Long selfOrderId,boolean requireConfirmed) {
        String sourceFilter=selfOrderId==null?"order_id":"self_order_id";
        var rows=jdbc.queryForList("""
            SELECT revision,status,document::text AS document FROM biz_production_plan
            WHERE id=? AND %s=? AND deleted_at IS NULL AND status<>'cancelled'
            """.formatted(sourceFilter),outputPlanId,selfOrderId==null?orderId:selfOrderId);
        if (rows.isEmpty()) throw new ServiceException("请选择同一订单的有效投产计划");
        var output=rows.getFirst();
        var document=JsonUtils.parseMap(output.get("document").toString());
        if (requireConfirmed && !"confirmed".equals(output.get("status")) && document.get("outputConfirmedAt")==null)
            throw new ServiceException("请先审核投产计划，再按该计划算料");
        output.put("document",document);
        return output;
    }

    private List<Map<String,Object>> outputGroups(Map<String,Object> output) {
        var document=(Map<?,?>)output.get("document");
        return document.containsKey("groups")?listOfMaps(document.get("groups")):List.of(JsonUtils.parseMap(JsonUtils.toJsonString(document)));
    }

    /** 已保存的到料用料行汇总了版本主键。按其对应款式恢复采用版本，兼容早于 bomReferences 的快照。 */
    private Map<Long,Long> outputBomVersions(Map<String,Object> output) {
        var document=(Map<?,?>)output.get("document");
        Object basis=document.get("materialBasis");
        // 排期可让到料依据待核对。投产范围未变时，先前采用的独立算料依据仍可用于正式需求。
        if (basis==null) basis=document.get("demandBomBasis");
        Object snapshot=document.get("materialPlan");
        // 旧单及独立投产入口可以没有任何用料记录，首次算料沿用已发布版本选择规则。
        if (basis==null && snapshot==null) return null;
        // 变更投产范围后旧明细仍供对照，只有匹配的依据标记才允许据此生成正式需求。
        if (!(basis instanceof String savedBasis) || savedBasis.isBlank()
            || !(snapshot instanceof Map<?,?> materialPlan) || !savedBasis.equals(materialPlan.get("basis"))) {
            throw new ServiceException("投产用料依据已失效，请从投产计划重新带出用料并保存");
        }
        String incomplete="投产用料依据缺少有效 BOM 版本，请从投产计划重新带出用料并保存";
        if (!(materialPlan.get("rows") instanceof Collection<?> rows) || rows.isEmpty()) {
            throw new ServiceException(incomplete);
        }
        var ids=new LinkedHashSet<Long>();
        for (var row:rows) {
            if (!(row instanceof Map<?,?> material) || !(material.get("bomVersions") instanceof Collection<?> versions)
                || versions.isEmpty()) {
                throw new ServiceException(incomplete);
            }
            for (var value:versions) {
                Long id=longValue(value);
                if (id==null || id<=0) throw new ServiceException(incomplete);
                ids.add(id);
            }
        }
        // 汇总明细可能包括多个款式。版本归属以数据库为准，同一款式的快照只允许一个已发布版本。
        String placeholders=String.join(",", Collections.nCopies(ids.size(),"?"));
        var released=jdbc.queryForList("SELECT id,style_id FROM rd_style_bom WHERE status='released' AND id IN ("
            +placeholders+")", ids.toArray());
        if (released.size()!=ids.size()) throw new ServiceException(incomplete);
        var byStyle=new HashMap<Long,Long>();
        for (var row:released) {
            if (byStyle.putIfAbsent(longValue(row.get("style_id")),longValue(row.get("id")))!=null) {
                throw new ServiceException("投产用料依据包含同一款式的多个 BOM 版本，请从投产计划重新带出用料并保存");
            }
        }
        return byStyle;
    }

    /** 单头只展示本次投产纳入的 PO，先用完整订单快照匹配规格，再缩小展示范围。 */
    private void retainOutputPos(Map<String,Object> document,Map<String,Object> output) {
        var included=new HashSet<>();
        for (var group:outputGroups(output)) included.add(group.get("poNumber"));
        document.put("pos",listOfMaps(document.get("pos")).stream().filter(po->included.contains(po.get("number"))).toList());
    }

    /** 同一 PO 规格出现在多个交付批次时，每一批的实际投产量独立进入需求明细。 */
    private Map<OrderMaterialCalculation.SourceLine,List<OrderMaterialCalculation.DemandQuantity>> outputQuantities(Map<String,Object> output) {
        var quantities=new LinkedHashMap<OrderMaterialCalculation.SourceLine,List<OrderMaterialCalculation.DemandQuantity>>();
        for (var group:outputGroups(output)) {
            String po=Objects.toString(group.get("poNumber"),"");
            Integer batch=group.get("deliveryIndex") instanceof Number index?index.intValue():null;
            var date=dateValue(group.get("dueDate"));
            for (var line:listOfMaps(group.get("lines"))) {
                if (!(line.get("production") instanceof Number production) || production.intValue()<=0) continue;
                var key=new OrderMaterialCalculation.SourceLine(po,Objects.toString(line.get("lineKey"),""));
                var quantity=new OrderMaterialCalculation.DemandQuantity(production.intValue(),batch,date==null?null:date.toLocalDate());
                quantities.computeIfAbsent(key,ignored->new ArrayList<>()).add(quantity);
            }
        }
        if (quantities.isEmpty()) throw new ServiceException("该投产计划没有可计算的投产数量");
        return quantities;
    }

    private void replaceDraftCalculation(Long planId,String planNo,Map<String,Object> order,Map<String,Object> document,
                                         List<Map<String,Object>> items,String calculationStatus,String calculationMessage,String action) {
        int previousLineCount=activeItemsCount(planId);
        replaceItems(planId,items);
        jdbc.update("""
            UPDATE biz_material_demand_plan SET order_revision=?,source_order_no=?,customer_id=?,document=?::jsonb,
                calculation_status=?,calculation_message=?,revision=revision+1,updated_by=?,updated_at=now()
            WHERE id=? AND status='draft'
            """, order.get("revision"), order.get("order_no"), order.get("customer_id"),
            JsonUtils.toJsonString(document), calculationStatus, calculationMessage, LoginHelper.getUserId(), planId);
        // 保留单号供操作日志定位，同时只记录数量和状态的变化。
        BusinessAudit.record(action, planId, "计划单号",
            Map.of("计划单号",planNo,"来源订单",Objects.toString(order.get("order_no"),""),"需求行数",previousLineCount),
            Map.of("计划单号",planNo,"来源订单",Objects.toString(order.get("order_no"),""),"需求行数",items.size(),"算料状态",calculationStatus));
    }

    /** 保存草稿明细的计划量并追加前后值调整历史。 / Save draft planned quantities and append immutable before-and-after adjustment history. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String,Object> saveQuantities(Long planId, int revision, List<QuantityChange> changes, String reason) {
        var before = detail(planId, true);
        return saveQuantities(planId,revision,changes,reason,before,null);
    }

    /** 数量和组设定在同一版本提交。手工改量保留当时的加备比例及取整快照。 */
    private Map<String,Object> saveQuantities(Long planId,int revision,List<QuantityChange> changes,String reason,
                                              Map<String,Object> before,BackupCalculation backup) {
        if (!"draft".equals(before.get("status"))) throw new ServiceException("只有草稿需求计划可以调整数量");
        if (!"ready".equals(before.get("calculationStatus"))) throw new ServiceException("请先在本单按订单算料，再调整需求数量");
        if (!Objects.equals(revision, before.get("revision"))) throw new ServiceException("计划版本已变化，请重新加载后再保存");
        if (changes == null || changes.isEmpty()) return before;
        String cleanReason = reason == null ? "" : reason.trim();
        if (cleanReason.isEmpty() || cleanReason.length() > 500) throw new ServiceException("请填写计划数量调整原因（最多500字）");

        var existing = new LinkedHashMap<Long,Map<String,Object>>();
        for (Map<String,Object> row : listOfMaps(before.get("items"))) {
            existing.put(Long.valueOf(row.get("itemId").toString()),row);
        }
        var seen = new HashSet<Long>();
        var changed = new ArrayList<Map<String,Object>>();
        for (QuantityChange change : changes) {
            if (change == null || change.itemId() == null || change.plannedQuantity() == null || !seen.add(change.itemId()))
                throw new ServiceException("需求计划明细参数重复或不完整，请刷新后重试");
            var row = existing.get(change.itemId());
            if (row == null) throw new ServiceException("需求明细已变化，请重新加载");
            // numeric(24,8) 仅保留 16 位整数；去掉末尾零后校验数值能否无损存储。
            // numeric(24,8) allows 16 integer digits; ignore trailing zeros before checking exact storage.
            BigDecimal next = change.plannedQuantity().stripTrailingZeros();
            long integerDigits = (long) next.precision() - next.scale();
            if (next.signum() < 0 || next.scale() > 8 || integerDigits > 16) {
                throw new ServiceException("计划数量必须为0或正数，整数最多16位，小数最多8位");
            }
            BigDecimal previous = new BigDecimal(row.get("plannedQuantity").toString());
            if (previous.compareTo(next) == 0) continue;
            Long itemId = change.itemId();
            jdbc.update("""
                UPDATE biz_material_demand_plan_item SET planned_quantity=?,adjustment_reason=?,updated_at=now()
                WHERE item_id=? AND plan_id=?
                """, next, cleanReason, itemId, planId);
            jdbc.update("""
                INSERT INTO biz_material_demand_plan_adjustment(plan_id,item_id,previous_quantity,planned_quantity,reason,changed_by)
                VALUES (?,?,?,?,?,?)
                """, planId, itemId, previous, next, cleanReason, LoginHelper.getUserId());
            changed.add(Map.of("明细", itemLabel(row), "原计划量", previous, "新计划量", next, "原因", cleanReason));
        }
        var documentPatch=new LinkedHashMap<String,Object>();
        var auditBefore=new LinkedHashMap<String,Object>();
        var auditAfter=new LinkedHashMap<String,Object>(Map.of("计划单号",before.get("planNo"),"调整明细",changed,"原因",cleanReason));
        if (backup!=null) {
            // 即使数量碰巧一样（例如包装取整后相同），也保存新的设定比例并更新版本。
            recordBackupChange(before,"backupRates","加备比例",backup.rates(),documentPatch,auditBefore,auditAfter);
            recordBackupChange(before,"backupRounding","采购单位取整",backup.rounding(),documentPatch,auditBefore,auditAfter);
            recordBackupChange(before,"backupSettings","物料加备设置",backup.settings(),documentPatch,auditBefore,auditAfter);
        }
        if (changed.isEmpty() && documentPatch.isEmpty()) return before;
        // 只合并发生变化的组设定字段，保留来源和现有历史快照。
        int updated = jdbc.update("""
            UPDATE biz_material_demand_plan SET revision=revision+1,updated_by=?,updated_at=now(),
                document=document || ?::jsonb
            WHERE id=? AND revision=? AND status='draft'
            """,LoginHelper.getUserId(),JsonUtils.toJsonString(documentPatch),planId,revision);
        if (updated != 1) throw new ServiceException("计划版本已变化，请重新加载后再保存");
        var after = detail(planId, false);
        BusinessAudit.record("调整物料需求计划数量",planId,"计划单号",auditBefore,auditAfter);
        return after;
    }

    private void recordBackupChange(Map<String,Object> before,String key,String label,Map<String,Object> value,
                                    Map<String,Object> patch,Map<String,Object> auditBefore,Map<String,Object> auditAfter) {
        var previous=storedBackupSettings(before,key);
        if (value.equals(previous)) return;
        patch.put(key,value);
        auditBefore.put(label,previous);
        auditAfter.put(label,value);
    }

    /** 汇总同值批量、行入口和分别填写比例共同复用组计算和版本校验。 */
    public Map<String,Object> setBackup(Long id,Integer revision,BackupSetting setting) {
        return setBackups(id,revision,List.of(setting));
    }

    /** 一次应用一批共用调整原因的物料组设置，整批使用同一版本。 */
    public Map<String,Object> setBackups(Long id,Integer revision,List<BackupSetting> settings) {
        if (settings==null || settings.isEmpty() || settings.stream().anyMatch(Objects::isNull))
            throw new ServiceException("请选择要设定加备的物料");
        var reason=settings.getFirst().reason();
        if (settings.stream().anyMatch(setting->!Objects.equals(reason,setting.reason())))
            throw new ServiceException("同一批加备设置须填写同一个调整原因");
        var plan=detail(id,true);
        requireReadyDraft(plan,revision);
        var calculation=calculateBackups(plan,settings);
        return saveQuantities(id,revision,calculation.quantities().entrySet().stream()
            .map(entry->new QuantityChange(Long.valueOf(entry.getKey()),entry.getValue())).toList(),reason,plan,calculation);
    }

    private BackupCalculation calculateBackups(Map<String,Object> plan,List<BackupSetting> settings) {
        // 旧单未记录设定比例时保持为空，不能从含取整或手改的实际加备量倒推。
        var result=new BackupCalculation(new LinkedHashMap<>(),storedBackupSettings(plan,"backupRounding"),
            storedBackupSettings(plan,"backupRates"),storedBackupSettings(plan,"backupSettings"));
        if (settings!=null) for (var setting:settings) calculateBackup(plan,setting,result);
        return result;
    }

    /** 试算与保存复用整组备货分摊规则，试算行键无需是已保存的主键。 */
    private void calculateBackup(Map<String,Object> plan,BackupSetting setting,BackupCalculation result) {
        var keys=setting.groupKeys();
        var mode=setting.mode();
        var reason=setting.reason();
        if (keys==null || keys.isEmpty() || keys.stream().anyMatch(Objects::isNull) || new HashSet<>(keys).size()!=keys.size())
            throw new ServiceException("请选择要设定备货的物料");
        // 未勾选时整单只算备货。显式勾选时，取整范围必须属于本次备货范围。
        var roundingKeys=roundingScope(setting);
        if (!"fixed".equals(mode) && !"rate".equals(mode) && !"purchase".equals(mode)) throw new ServiceException("请选择有效的加备方式");
        // 采购单位数量有物料专属换算关系，禁止将同一数值隐式套用到多组。
        if ("purchase".equals(mode) && keys.size()!=1) throw new ServiceException("按采购单位加备请逐种物料设置");
        if (reason==null || reason.trim().isEmpty() || reason.trim().length()>500) throw new ServiceException("请填写计划数量调整原因（最多500字）");
        BigDecimal input=requirePreparationQuantity(setting.value(),"备货数值");
        for (String key:keys) {
            var group=demandGroup(plan,key);
            var lines=listOfMaps(group.get("sources"));
            var base=(BigDecimal)group.get("originalQuantity");
            int scale=unitScale(lines.getFirst().get("unitPlaces"));
            Map<String,Object> purchaseUnit=null;
            BigDecimal backup;
            if ("rate".equals(mode)) backup=base.multiply(input).movePointLeft(2).setScale(scale,RoundingMode.CEILING);
            else if ("purchase".equals(mode)) {
                Object unitId=setting.purchaseUnitsByGroup()==null?null:setting.purchaseUnitsByGroup().get(key);
                if (unitId!=null && !(unitId instanceof String)) throw new ServiceException("采购单位 ID 必须以字符串传递");
                purchaseUnit=selectFixedPurchaseUnit(group,(String)unitId);
                backup=convertPurchaseBackup(input,purchaseUnit,scale);
            } else backup=requireUnitScale(input,scale,"固定备货量");
            // 在包装取整前保留真实加备量；取整差额和后续手工调整不可混为加备比例。
            BigDecimal preparation=backup;
            BigDecimal roundingIncrement=BigDecimal.ZERO;
            // 整组重新设置时取代旧参数。固定加备没有设定比例，包装取整每次由人员选择。
            if ("rate".equals(mode)) result.rates().put(key,input.toPlainString());
            else result.rates().remove(key);
            result.rounding().remove(key);
            if (roundingKeys.contains(key)) {
                var selectedUnitId=setting.purchaseUnitsByGroup()==null?null:setting.purchaseUnitsByGroup().get(key);
                // 单位 ID 按原始 JSON 类型校验，避免长整型经过浏览器数值精度转换。
                if (selectedUnitId!=null && !(selectedUnitId instanceof String))
                    throw new ServiceException("采购单位 ID 必须以字符串传递");
                var rounded=roundBackup(group,base.add(backup),scale,(String)selectedUnitId);
                result.rounding().put(key,rounded);
                roundingIncrement=new BigDecimal(rounded.get("increment"));
                // 按整组计划需用量向上取整，折回库存单位后再分摊，防止每个 PO 都多进一包。
                backup=new BigDecimal(rounded.get("roundedQuantity")).subtract(base);
            }
            if (base.signum()==0 && backup.signum()>0) throw new ServiceException("BOM 用量为零的物料请在来源明细单独调整");
            // 保存加备方式、原始输入及取整结果；后续手工调整不会伪装成该设置的原始计算结果。
            var savedSetting=new LinkedHashMap<String,Object>();
            savedSetting.put("mode",mode);
            savedSetting.put("value",input.toPlainString());
            savedSetting.put("rounded",roundingKeys.contains(key));
            savedSetting.put("baseQuantity",base.stripTrailingZeros().toPlainString());
            savedSetting.put("preparationQuantity",preparation.stripTrailingZeros().toPlainString());
            savedSetting.put("roundingIncrement",roundingIncrement.stripTrailingZeros().toPlainString());
            savedSetting.put("resultQuantity",base.add(backup).stripTrailingZeros().toPlainString());
            if (purchaseUnit!=null) {
                savedSetting.put("purchaseUnitId",purchaseUnit.get("unitId"));
                savedSetting.put("purchaseUnitName",purchaseUnit.get("unitName"));
                savedSetting.put("purchaseFactor",purchaseUnit.get("inventoryFactor"));
            }
            if (result.rounding().get(key) instanceof Map<?,?> rounded) {
                savedSetting.put("unitId",rounded.get("unitId"));
                savedSetting.put("unitName",rounded.get("unitName"));
            }
            result.settings().put(key,savedSetting);
            // 历史 BOM 可能含更细的小数，分摊时保留差额精度，最后一行收齐应分摊总量。
            int allocationScale=Math.max(scale,backup.stripTrailingZeros().scale());
            BigDecimal cumulative=BigDecimal.ZERO, allocated=BigDecimal.ZERO;
            for (var line:lines) {
                var original=(BigDecimal)line.get("originalQuantity");
                cumulative=cumulative.add(original);
                var throughLine=base.signum()==0?BigDecimal.ZERO:backup.multiply(cumulative).divide(base,allocationScale,RoundingMode.DOWN);
                result.quantities().put(line.get("itemId").toString(),
                    requirePreparationQuantity(original.add(throughLine.subtract(allocated)),"计划需用量"));
                allocated=throughLine;
            }
        }
    }

    /** 空取整范围表示全部按普通备货。旧调用省略取整范围时，仍按它明确勾选的整批处理。 */
    static Set<String> roundingScope(BackupSetting setting) {
        if (!Boolean.TRUE.equals(setting.roundToPurchaseUnit())) return Set.of();
        var keys=setting.roundingGroupKeys()==null?setting.groupKeys():setting.roundingGroupKeys();
        var scope=new HashSet<>(keys);
        if (scope.contains(null) || scope.size()!=keys.size() || !new HashSet<>(setting.groupKeys()).containsAll(scope))
            throw new ServiceException("取整范围必须是本次备货选中的物料组");
        return scope;
    }

    /** 取整选项仅对确定的固定换算采购单位开放；多个可选单位时由计划员明确选择。 */
    Map<String,String> roundBackup(Map<String,Object> group,BigDecimal required,int scale,String selectedUnitId) {
        String label=Objects.toString(group.get("materialCode"),"")+" "+Objects.toString(group.get("materialName"),"");
        var unit=selectFixedPurchaseUnit(group,selectedUnitId);
        BigDecimal factor=new BigDecimal(unit.get("inventoryFactor").toString());
        BigDecimal packageQuantity=required.divide(factor,0,RoundingMode.CEILING);
        BigDecimal rounded=packageQuantity.multiply(factor);
        // 如果整包装折回库存量不能无损表示，提示核对单位精度，避免把一包拆出小数差。
        requireUnitScale(rounded,scale,label+" 取整后的库存数量");
        return Map.of("unitId",unit.get("unitId").toString(),"unitName",unit.get("unitName").toString(),
            "purchaseQuantity",packageQuantity.toPlainString(),"roundedQuantity",rounded.stripTrailingZeros().toPlainString(),
            "increment",rounded.subtract(required).stripTrailingZeros().toPlainString());
    }

    /** 同一物料组共用的固定换算单位由服务端核验，不能信任客户端提供的系数。 */
    private Map<String,Object> selectFixedPurchaseUnit(Map<String,Object> group,String selectedUnitId) {
        var candidates=listOfMaps(group.get("roundingUnits"));
        String label=Objects.toString(group.get("materialCode"),"")+" "+Objects.toString(group.get("materialName"),"");
        if (candidates.isEmpty()) throw new ServiceException(label+" 没有固定换算采购单位");
        return selectedUnitId==null && candidates.size()==1?candidates.getFirst():candidates.stream()
            .filter(candidate->Objects.equals(selectedUnitId,candidate.get("unitId"))).findFirst()
            .orElseThrow(()->new ServiceException("请选择 "+label+" 的固定换算采购单位"));
    }

    private int parsePurchaseUnitScale(Object value) {
        if (value==null || value.toString().isBlank()) return 8; // 历史快照未记录单位精度时，仍由库存单位精度校验最终换算值。
        try { return Math.clamp(Integer.parseInt(value.toString()),0,8); }
        catch (NumberFormatException error) { throw new ServiceException("采购单位精度无效，请核对物料档案"); }
    }

    /** 固定换算精确折回库存单位；任一单位精度不足时拒绝，绝不静默取整。 */
    BigDecimal convertPurchaseBackup(BigDecimal input,Map<String,Object> unit,int inventoryScale) {
        requireUnitScale(input,parsePurchaseUnitScale(unit.get("unitPlaces")),"采购单位加备量");
        BigDecimal factor=decimal(unit.get("inventoryFactor"),BigDecimal.ZERO);
        if (factor.signum()<=0) throw new ServiceException("采购单位缺少有效的固定换算关系");
        var result=requirePreparationQuantity(input.multiply(factor),"换算后的加备量");
        return requireUnitScale(result,inventoryScale,"换算后的库存单位加备量");
    }

    private record BackupCalculation(Map<String,BigDecimal> quantities,Map<String,Object> rounding,Map<String,Object> rates,Map<String,Object> settings) {}
    public record BackupSetting(List<String> groupKeys,String mode,BigDecimal value,String reason,
                                Boolean roundToPurchaseUnit,Map<String,Object> purchaseUnitsByGroup,List<String> roundingGroupKeys) {}
    // 预览行号仅用于本次算料，正式主键仍由数据库生成。
    public record PreviewQuantityChange(Integer lineNo,BigDecimal plannedQuantity) {}
    public record Preparation(List<BackupSetting> backups,String calculationBasis,List<PreviewQuantityChange> items,String reason,String remark,Map<String,Object> manualTotalUnits) {}

    /** 仅首次编制允许原因留空；审计用明确的系统说明，不伪装成用户填写。 */
    static String initialReason(String reason,String fallback) {
        return reason==null || reason.isBlank()?fallback:reason.trim();
    }

    private List<BackupSetting> initialBackups(List<BackupSetting> settings) {
        if (settings==null) return List.of();
        return settings.stream().map(setting->new BackupSetting(setting.groupKeys(),setting.mode(),setting.value(),
            initialReason(setting.reason(),"首次编制：设置加备"),setting.roundToPurchaseUnit(),setting.purchaseUnitsByGroup(),setting.roundingGroupKeys())).toList();
    }

    /** 试算仅用内存明细应用组设定，界面反复选择或退出时都不会建单。 */
    public Map<String,Object> previewPreparation(Long orderId,Long outputPlanId,Preparation request) {
        return previewPreparation(previewCalculation(orderId,outputPlanId),request);
    }

    public Map<String,Object> previewSelfPreparation(Long orderId,Long outputPlanId,Preparation request) {
        return previewPreparation(previewSelfCalculation(orderId,outputPlanId),request);
    }

    private Map<String,Object> previewPreparation(Map<String,Object> calculated,Preparation request) {
        var preview=new LinkedHashMap<>(calculated);
        if (request.calculationBasis()!=null)
            assertCalculationBasis(request.calculationBasis(),preview.get("calculationBasis"));
        var calculation=calculateBackups(preview,initialBackups(request.backups()));
        var items=listOfMaps(preview.get("items"));
        for (var item:items) {
            var quantity=calculation.quantities().get(item.get("itemId"));
            if (quantity==null) continue;
            item.put("plannedQuantity",quantity);
            item.put("plannedRaw",quantity.toPlainString());
            item.put("purchaseUnits",purchaseUnits(JsonUtils.toJsonString(item.get("purchaseUnits")),quantity));
        }
        var summary=summarize(items,calculation.rounding(),calculation.rates(),calculation.settings());
        preview.put("items",items);
        preview.put("summary",summary);
        return preview;
    }

    /** 先应用整组备货，再用手工值覆盖指定来源行。沿用草稿的精度校验、修订和逐笔审计。 */
    public Map<String,Object> applyPreparation(Long id,Map<String,Object> plan,Preparation request) {
        if (request.backups()!=null) {
            // 连续同原因的设置一次写入，保留不同原因及重叠设置的原顺序。
            var settings=initialBackups(request.backups());
            int start=0;
            while (start<settings.size()) {
                var setting=settings.get(start);
                int end=start+1;
                if (setting.groupKeys()!=null) {
                    var included=new HashSet<>(setting.groupKeys());
                    while (end<settings.size()) {
                        var next=settings.get(end);
                        if (!Objects.equals(setting.reason(),next.reason()) || next.groupKeys()==null
                            || !Collections.disjoint(included,next.groupKeys())) break;
                        included.addAll(next.groupKeys());
                        end++;
                    }
                }
                plan=setBackups(id,(Integer)plan.get("revision"),settings.subList(start,end));
                start=end;
            }
        }
        if (request.items()!=null && !request.items().isEmpty()) {
            // 算料依据已验证，正式行号此时可安全映射到明细主键。重复主键仍由保存调整统一拒绝。
            var itemIds=new HashMap<Integer,Long>();
            for (var item:listOfMaps(plan.get("items")))
                itemIds.put((Integer)item.get("lineNo"),Long.valueOf(item.get("itemId").toString()));
            var changes=new ArrayList<QuantityChange>();
            for (var change:request.items()) {
                Long itemId=change==null?null:itemIds.get(change.lineNo());
                if (itemId==null) throw new ServiceException("预览的需求明细已变化，请重新选择来源");
                changes.add(new QuantityChange(itemId,change.plannedQuantity()));
            }
            plan=saveQuantities(id,(Integer)plan.get("revision"),changes,initialReason(request.reason(),"首次编制：调整需求数量"));
        }
        return plan;
    }

    /** 需求单备注独立于客户订单备注，按草稿状态、修订号及权限调用边界保存并记录审计。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String,Object> saveRemark(Long id,int revision,String remark) {
        var before=detail(id,true);
        if (!"draft".equals(before.get("status"))) throw new ServiceException("只有草稿需求计划可以修改备注");
        if (!Objects.equals(revision,before.get("revision"))) throw new ServiceException("计划版本已变化，请重新加载后再保存");
        if (remark==null) throw new ServiceException("备注不能为空值，请使用空字符串清空");
        String clean=remark.trim();
        if (clean.length()>500) throw new ServiceException("备注最多500字");
        String old=before.get("document") instanceof Map<?,?> doc ? Objects.toString(doc.get("demandRemark"),"") : "";
        if (old.equals(clean)) return before;
        int updated=jdbc.update("""
            UPDATE biz_material_demand_plan SET document=jsonb_set(document,'{demandRemark}',to_jsonb(?::text),true),
                updated_by=?,updated_at=now(),revision=revision+1 WHERE id=? AND revision=? AND status='draft'
            """,clean,LoginHelper.getUserId(),id,revision);
        if (updated!=1) throw new ServiceException("计划版本已变化，请重新加载后再保存");
        BusinessAudit.record("修改物料需求计划备注",id,"计划单号",Map.of("计划单号",before.get("planNo"),"备注",old),Map.of("计划单号",before.get("planNo"),"备注",clean));
        return detail(id,false);
    }

    /** 按需求物料组保存人员选定的采购单位；只接受当前快照中共同有效的固定换算单位。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String,Object> saveManualTotalUnits(Long id,int revision,Map<String,Object> selections) {
        var before=detail(id,true);
        if (!"draft".equals(before.get("status"))) throw new ServiceException("只有草稿需求计划可以修改采购单位选择");
        if (!Objects.equals(revision,before.get("revision"))) throw new ServiceException("计划版本已变化，请重新加载后再保存");
        if (selections==null) return before;
        var checked=new LinkedHashMap<String,Object>();
        for(var entry:selections.entrySet()) {
            if (!(entry.getValue() instanceof String unitId) || !unitId.matches("[0-9]{1,19}"))
                throw new ServiceException("采购单位 ID 必须以十进制字符串传递");
            var group=demandGroup(before,entry.getKey());
            selectFixedPurchaseUnit(group,unitId);
            checked.put(entry.getKey(),unitId);
        }
        var old=storedBackupSettings(before,"manualTotalUnits");
        if(old.equals(checked)) return before;
        int updated=jdbc.update("""
            UPDATE biz_material_demand_plan SET document=jsonb_set(document,'{manualTotalUnits}',?::jsonb,true),
                updated_by=?,updated_at=now(),revision=revision+1 WHERE id=? AND revision=? AND status='draft'
            """,JsonUtils.toJsonString(checked),LoginHelper.getUserId(),id,revision);
        if(updated!=1) throw new ServiceException("计划版本已变化，请重新加载后再保存");
        BusinessAudit.record("调整物料需求计划采购单位",id,"计划单号",Map.of("计划单号",before.get("planNo"),"单位选择",old),Map.of("计划单号",before.get("planNo"),"单位选择",checked));
        return detail(id,false);
    }

    private Map<String,Object> demandGroup(Map<String,Object> plan,String key) {
        return listOfMaps(plan.get("summary")).stream().filter(group->Objects.equals(key,group.get("key")))
            .findFirst().orElseThrow(()->new ServiceException("需求物料已变化，请刷新后重新选择"));
    }

    private void requireReadyDraft(Map<String,Object> plan,Integer revision) {
        if (revision==null || !revision.equals(plan.get("revision"))) throw new ServiceException("计划版本已变化，请重新加载后再保存");
        if (!"draft".equals(plan.get("status")) || !"ready".equals(plan.get("calculationStatus")))
            throw new ServiceException("仅已算料的草稿可以设置备货量");
    }

    private BigDecimal requirePreparationQuantity(BigDecimal value,String name) {
        if (value==null) throw new ServiceException("请填写"+name);
        var decimal=value.stripTrailingZeros();
        if (decimal.signum()<0 || decimal.scale()>8 || (long)decimal.precision()-decimal.scale()>16)
            throw new ServiceException(name+"必须为非负数，整数最多16位，小数最多8位");
        return decimal;
    }

    private int unitScale(Object value) {
        return value instanceof Number precision?Math.clamp(precision.intValue(),0,8):8;
    }

    private BigDecimal requireUnitScale(BigDecimal value,int scale,String name) {
        if (value.stripTrailingZeros().scale()>scale) throw new ServiceException(name+"最多允许"+scale+"位小数");
        return value;
    }

    /** 替换订单来源快照时保留需求人员独立填写的备注及旧采购安排。 */
    private void preservePlanDocumentFields(Map<?,?> previous,Map<String,Object> document) {
        // 按键是否存在复制，保留已清空的空字符串。订单抬头备注仍随来源快照刷新。
        for (String key:List.of("demandRemark","purchasePreparation","purchaseCalculationRevision"))
            if (previous.containsKey(key)) document.put(key,previous.get(key));
    }

    /** 组设定快照保存在计划原有 JSON 文档中，旧单未设置时按空处理。 */
    private Map<String,Object> storedBackupSettings(Map<String,Object> plan,String key) {
        var copy=new LinkedHashMap<String,Object>();
        if (plan.get("document") instanceof Map<?,?> document && document.get(key) instanceof Map<?,?> saved)
            saved.forEach((group,value)->copy.put(group.toString(),value));
        return copy;
    }

    /** 查询需求计划和其结构化明细，统一回传汇总及调整历史。 / Load a plan with structured lines, grouped totals and quantity adjustment history. */
    public Map<String,Object> detail(Long planId, boolean lock) {
        // 只锁定计划主表；创建人与修改人通过左连接读取，不能锁定可能为空的关联行。
        String lockClause = lock ? " FOR UPDATE OF p" : "";
        var plans = jdbc.queryForList("""
            SELECT p.id::text AS id,p.plan_no AS "planNo",p.order_id::text AS "orderId",p.order_revision AS "orderRevision",
                   p.self_order_id::text AS "selfOrderId",COALESCE(p.self_order_id,p.order_id)::text AS "sourceOrderId",
                   CASE WHEN p.self_order_id IS NULL THEN 'CUSTOMER_ORDER' ELSE 'SELF_ORDER' END AS "sourceType",
                   p.source_order_no AS "sourceOrderNo",p.customer_id::text AS "customerId",p.status,
                   p.output_plan_id::text AS "outputPlanId",CASE WHEN output.plan_no LIKE 'PP%' THEN 'TP'||substr(output.plan_no,3)
                       WHEN output.plan_no IS NOT NULL THEN 'TP-'||output.plan_no END AS "outputNo",
                   p.calculation_status AS "calculationStatus",p.calculation_message AS "calculationMessage",p.revision,p.workflow_instance_id::text AS "workflowInstanceId",
                   p.created_by::text AS "createdBy",COALESCE(creator.nick_name,creator.user_name) AS "createdByName",
                   p.updated_by::text AS "updatedBy",COALESCE(editor.nick_name,editor.user_name) AS "updatedByName",p.submitted_by::text AS "submittedBy",
                   p.approved_by::text AS "approvedBy",p.approved_at AS "approvedAt",p.cancel_reason AS "cancelReason",
                   p.review_note AS "reviewNote",p.created_at AS "createdAt",p.updated_at AS "updatedAt",p.document::text AS document
            FROM biz_material_demand_plan p
            LEFT JOIN biz_production_plan output ON output.id=p.output_plan_id
            LEFT JOIN sys_user creator ON creator.user_id=p.created_by
            LEFT JOIN sys_user editor ON editor.user_id=p.updated_by
            WHERE p.id=? AND p.deleted_at IS NULL
            """ + lockClause, planId);
        if (plans.isEmpty()) throw new ServiceException("物料需求计划不存在");
        var plan = new LinkedHashMap<String,Object>(plans.getFirst());
        var document=new LinkedHashMap<>(JsonUtils.parseMap(Objects.toString(plan.get("document"),"{}")));
        // 历史原始快照保存在数据库。接口只返回已经过分类授权的结构化明细。
        plan.put("legacyImported",document.remove("legacyDemand")!=null);
        plan.put("document",document);
        var itemRows = jdbc.queryForList("""
            SELECT item_id::text AS "itemId",plan_id::text AS "planId",line_no AS "lineNo",po_number AS "poNumber",po_due_date AS "poDueDate",delivery_index AS "deliveryIndex",
                   supply_mode AS "supplyMode",source_line_key AS "sourceLineKey",source_style_id::text AS "sourceStyleId",
                   source_style_code AS "sourceStyleCode",source_style_name AS "sourceStyleName",set_spec_id::text AS "setSpecId",
                   set_spec_name AS "setSpecName",child_style_id::text AS "childStyleId",child_style_code AS "childStyleCode",
                   child_style_name AS "childStyleName",color_id::text AS "colorId",color_name AS "colorName",
                   size_id::text AS "sizeId",size_name AS "sizeName",order_quantity AS "orderQuantity",bom_id::text AS "bomId",
                   bom_version AS "bomVersion",usage_type AS "usageType",part_name AS "partName",material_id::text AS "materialId",
                   material_code AS "materialCode",material_name AS "materialName",category_id::text AS "categoryId",category_name AS "categoryName",
                   material_variant_id::text AS "materialVariantId",material_spec AS "materialSpec",material_color_id::text AS "materialColorId",
                   material_color_name AS "materialColorName",inventory_unit_id::text AS "inventoryUnitId",inventory_unit_name AS "inventoryUnitName",
                   per_unit_usage AS "perUnitUsage",original_quantity AS "originalQuantity",planned_quantity AS "plannedQuantity",
                   trim_scale(per_unit_usage)::text AS "usageRaw",
                   trim_scale(original_quantity)::text AS "originalRaw",trim_scale(planned_quantity)::text AS "plannedRaw",
                   (SELECT decimal_places FROM base_unit WHERE unit_id=inventory_unit_id) AS "unitPlaces",
                   purchase_units::text AS "purchaseUnitsJson",adjustment_reason AS "adjustmentReason",sort_order AS "sortOrder"
            FROM biz_material_demand_plan_item WHERE plan_id=? ORDER BY sort_order,item_id
            """, planId);
        var items = new ArrayList<Map<String,Object>>();
        for (var row : itemRows) {
            var item = new LinkedHashMap<String,Object>(row);
            item.put("purchaseUnits", purchaseUnits(Objects.toString(item.remove("purchaseUnitsJson"),"[]"), new BigDecimal(item.get("plannedQuantity").toString())));
            items.add(item);
        }
        plan.put("items",items);
        plan.put("summary",summarize(items,storedBackupSettings(plan,"backupRounding"),storedBackupSettings(plan,"backupRates"),storedBackupSettings(plan,"backupSettings")));
        var reversalHistory=jdbc.queryForList("""
            SELECT r.instance_id::text AS "instanceId",r.reason,r.state,r.result_message AS "resultMessage",
                   r.requested_by::text AS "requestedBy",COALESCE(u.nick_name,u.user_name) AS "requestedByName",
                   r.created_at AS "requestedAt",r.updated_at AS "updatedAt"
            FROM biz_document_reversal_request r LEFT JOIN sys_user u ON u.user_id=r.requested_by
            WHERE r.business_type='material_demand_plan_unapprove' AND r.business_id=?
            ORDER BY r.created_at DESC,r.id DESC
            """,planId);
        plan.put("reversalHistory",reversalHistory);
        var activeReversal=reversalHistory.stream().filter(row->"pending".equals(row.get("state"))).findFirst().orElse(null);
        plan.put("reverseApprovalPending",activeReversal!=null);
        plan.put("reverseApproval",activeReversal);
        plan.put("adjustments",jdbc.queryForList("""
            SELECT a.adjustment_id::text AS "adjustmentId",a.item_id::text AS "itemId",i.material_code AS "materialCode",
                   i.material_name AS "materialName",i.material_spec AS "materialSpec",i.po_number AS "poNumber",
                   i.color_name AS "colorName",i.size_name AS "sizeName",i.inventory_unit_name AS "inventoryUnitName",
                   a.previous_quantity AS "previousQuantity",a.planned_quantity AS "plannedQuantity",a.reason,
                   a.changed_by::text AS "changedBy",COALESCE(u.nick_name,u.user_name) AS "changedByName",a.changed_at AS "changedAt"
            FROM biz_material_demand_plan_adjustment a JOIN biz_material_demand_plan_item i ON i.item_id=a.item_id
            LEFT JOIN sys_user u ON u.user_id=a.changed_by WHERE a.plan_id=? ORDER BY a.changed_at DESC,a.adjustment_id DESC
            """,planId));
        return plan;
    }

    /** 投产方式在订单选择前检查可用来源，与下一步筛选一致，草稿仍可用于新建需求草稿。 */
    public List<Map<String,Object>> eligibleOrders(String keyword,boolean includeExisting,boolean requireActiveOutput,Long orderId) {
        String query = keyword == null ? "" : keyword.trim();
        // 工作台按来源主键精确预填，仍经过和候选列表相同的审核状态及反审核检查。
        return jdbc.queryForList("""
            SELECT o.id::text AS "orderId",o.order_no AS "orderNo",o.customer_id::text AS "customerId",
                   COALESCE(o.document->>'customerName','') AS "customerName",o.revision,
                   o.document->>'date' AS "orderDate",
                   (SELECT count(*) FROM jsonb_array_elements(COALESCE(o.document->'pos','[]'::jsonb))) AS "poCount"
            FROM biz_customer_order o
            WHERE o.status='approved'
              AND o.id=COALESCE(CAST(? AS bigint),o.id)
              AND (?='' OR o.order_no ILIKE ? OR o.document::text ILIKE ?)
              AND (? OR NOT EXISTS(SELECT 1 FROM biz_material_demand_plan p WHERE p.order_id=o.id AND p.output_plan_id IS NULL AND p.status<>'cancelled'))
              AND (NOT ? OR EXISTS(SELECT 1 FROM biz_production_plan output
                  WHERE output.order_id=o.id AND output.deleted_at IS NULL AND output.status<>'cancelled'))
              AND NOT EXISTS(SELECT 1 FROM biz_document_reversal_request r WHERE r.business_type='customer_order_unapprove'
                  AND r.business_id=o.id AND r.state='pending')
            ORDER BY o.updated_at DESC,o.id DESC LIMIT 200
            """,orderId,query,"%"+query+"%","%"+query+"%",includeExisting,requireActiveOutput);
    }

    /** 从已保存订单快照构造主单，只有完整算料快照会展开为需求明细。 / Build the plan header from the saved order and materialize lines only from a complete saved demand snapshot. */
    private Long create(Map<String,Object> order) {
        var document = snapshot(order);
        var source = demands(order.get("demand"));
        String status = calculationStatus(source);
        String message = calculationMessage(source);
        List<Map<String,Object>> items=List.of();
        if("ready".equals(status)){
            try{items=buildItems(source,document);message="";}
            catch(ServiceException error){
                // 历史订单快照可能未保存套装子款色码；订单审核不得因派生计划无法还原而失败。
                // Older order snapshots may lack set-component color-size data; this derived-plan gap must not fail order approval.
                // Legacy order snapshots may not preserve set-child color-size pairings; keep order approval successful and flag the plan for recalculation.
                status="incomplete";
                message=error.getMessage();
            }
        }
        String number = nextNumber();
        Long planId = jdbc.queryForObject("""
            INSERT INTO biz_material_demand_plan
                (order_id,order_revision,plan_no,status,calculation_status,calculation_message,source_order_no,customer_id,document,created_by,updated_by)
            VALUES (?,?,?,'draft',?,?,?,?,?::jsonb,?,?) RETURNING id
            """,Long.class,order.get("id"),order.get("revision"),number,status,message,order.get("order_no"),order.get("customer_id"),
            JsonUtils.toJsonString(document),LoginHelper.getUserId(),LoginHelper.getUserId());
        replaceItems(planId,items);
        BusinessAudit.record("生成物料需求计划",planId,"计划单号",Map.of(),Map.of("计划单号",number,
            "来源订单",Objects.toString(order.get("order_no"),""),"算料状态",status,"需求行数",items.size()));
        return planId;
    }

    /** 生成具有业务含义且可读的单号，并在事务锁内避免并发重复。 / Generate a readable plan number while serializing same-day allocations. */
    private String nextNumber() {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext(?))",Object.class,"material-demand-plan-number:"+LocalDate.now(ZoneId.of("Asia/Shanghai")));
        String prefix="MRP"+LocalDate.now(ZoneId.of("Asia/Shanghai")).toString().replace("-","");
        var used=new HashSet<>(jdbc.queryForList("SELECT upper(plan_no) FROM biz_material_demand_plan WHERE upper(plan_no) LIKE ?",String.class,prefix+"%"));
        for(int n=1;n<Integer.MAX_VALUE;n++){String candidate=prefix+String.format(Locale.ROOT,"%04d",n);if(!used.contains(candidate))return candidate;}
        throw new ServiceException("无可用的物料需求计划单号");
    }

    /** 锁定来源订单，保留抬头和算料结果的 JSON 文本供生成或同步时分别解析。 */
    private Map<String,Object> order(Long orderId, boolean lock) {
        var rows=jdbc.queryForList("""
            SELECT id,order_no,customer_id,status,revision,created_by,sales_id,follower_id,
                   document::text AS document,demand::text AS demand FROM biz_customer_order WHERE id=?
            """+(lock?" FOR UPDATE":""),orderId);
        if(rows.isEmpty())throw new ServiceException("来源客户订单不存在");
        // 下游按各字段的结构解析一次，避免把 Map 或 List 的 Java 字符串当作 JSON 再解析。
        return rows.getFirst();
    }

    /** 反审核审批期间禁止补建或重新同步需求计划，避免上游撤销请求与下游计划并发。 / Block plan creation or synchronization while its source order reversal is pending. */
    private void assertOrderNotReversing(Long orderId) {
        Boolean pending=jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_document_reversal_request
             WHERE business_type='customer_order_unapprove' AND business_id=? AND state='pending')
            """,Boolean.class,orderId);
        if(Boolean.TRUE.equals(pending))throw new ServiceException("来源订单正在反审核审批，暂不能生成或同步物料需求计划");
    }

    /** 将订单抬头信息保留为只读快照，供列表、审批和历史计划回查。 / Preserve order header and PO data as a read-only snapshot for list, approval and historical review. */
    private Map<String,Object> snapshot(Map<String,Object> order) {
        // 将查询返回的订单抬头 JSON 文本解析为计划快照的基础字段。
        var source = JsonUtils.parseMap(Objects.toString(order.get("document"), "{}"));
        var result=new LinkedHashMap<String,Object>(source);
        result.put("orderId",Objects.toString(order.get("id"),""));
        result.put("orderNo",Objects.toString(order.get("order_no"),""));
        result.put("customerId",Objects.toString(order.get("customer_id"),""));
        result.put("orderRevision",order.get("revision"));
        result.put("sourceOrderStatus",Objects.toString(order.get("status"),""));
        return result;
    }

    /** 解析客户订单已经校验并保存的完整需求快照。 / Parse the complete material demand snapshot already validated and stored on the customer order. */
    private List<Map<String,Object>> demands(Object value) {
        String json=Objects.toString(value,"[]");
        if(json.isBlank()||"null".equals(json))return List.of();
        return JsonUtils.parseObject(json,MAP_LIST);
    }

    /** 只有没有缺项、问题或套装缺料的订单快照才允许生成可提交计划。 / Only a snapshot without issues, missing inputs or set-style gaps can produce a submit-ready plan. */
    private String calculationStatus(List<Map<String,Object>> source) {
        if (source == null || source.isEmpty()) return "pending";
        boolean incomplete = source.stream().anyMatch(row -> row.get("issue")!=null&&!row.get("issue").toString().isBlank()
            || row.get("gaps") instanceof Collection<?> gaps && !gaps.isEmpty()
            || !(row.get("details") instanceof Collection<?> details) || details.isEmpty());
        return incomplete ? "incomplete" : "ready";
    }

    /** 将订单算料的不完整原因压成主单提示，避免计划人员面对只有状态但没有原因的空明细。 / Preserve actionable calculation blockers on the plan header for users who cannot infer why no rows were created. */
    private String calculationMessage(List<Map<String,Object>> source) {
        if (source == null || source.isEmpty()) return "本单还没有算料明细";
        var messages = new LinkedHashSet<String>();
        for (var row : source) {
            Object issue = row.get("issue");
            if (issue != null && !issue.toString().isBlank()) messages.add(issue.toString().trim());
            if (row.get("gaps") instanceof Collection<?> gaps) for (Object gap : gaps)
                if (gap != null && !gap.toString().isBlank()) messages.add(gap.toString().trim());
            if (!(row.get("details") instanceof Collection<?> details) || details.isEmpty())
                messages.add("有订单规格尚未形成物料需求明细");
        }
        if (messages.isEmpty()) return "";
        String result = String.join("；", messages);
        return result.substring(0, Math.min(1000, result.length()));
    }

    /** 按原订单 PO、款式色码及 BOM 明细构造需求行，并补齐生成时的档案文本快照。 / Expand saved demand by PO, style specification and BOM line, preserving the labels available at generation time. */
    private List<Map<String,Object>> buildItems(List<Map<String,Object>> demands,Map<String,Object> orderDocument) {
        var result=new ArrayList<Map<String,Object>>();
        var pos=listOfMaps(orderDocument.get("pos"));
        Map<String,Map<String,Object>> lineByKey=new HashMap<>();
        Map<String,Map<String,Object>> poByNumber=new HashMap<>();
        for(var po:pos){String poNo=Objects.toString(po.get("number"),"");poByNumber.put(poNo,po);for(var line:listOfMaps(po.get("lines")))lineByKey.put(poNo+"|"+Objects.toString(line.get("key"),""),line);}
        var materialCache=new HashMap<String,Map<String,Object>>();
        var colorCache=new HashMap<String,String>();
        var sizeCache=new HashMap<String,String>();
        var childStyleCache=new HashMap<String,Map<String,String>>();
        var setSpecCache=new HashMap<String,String>();
        var bomVersionCache=new HashMap<String,String>();
        int lineNo=0;
        for(var source:demandListSafe(demands)){
            String poNo=Objects.toString(source.get("po"),"");
            String lineKey=Objects.toString(source.get("lineKey"),"");
            var po=poByNumber.getOrDefault(poNo,Map.of());
            var orderLine=lineByKey.getOrDefault(poNo+"|"+lineKey,Map.of());
            var details=listOfMaps(source.get("details"));
            for(var detail:details){
                var row=new LinkedHashMap<String,Object>();
                String styleId=Objects.toString(orderLine.get("styleId"),"");
                String styleLabel=Objects.toString(orderLine.get("styleName"),"");
                boolean self="SELF_ORDER".equals(orderDocument.get("sourceType"));
                String[] sourceStyle=self?new String[]{Objects.toString(orderLine.get("styleCode"),""),styleLabel}:splitStyleLabel(styleLabel);
                row.put("lineNo",++lineNo);row.put("poNumber",poNo);row.put("deliveryIndex",source.get("deliveryIndex"));
                row.put("poDueDate",dateValue(source.getOrDefault("sourceDueDate",po.get("due"))));
                row.put("supplyMode",supply(detail.get("supply"),po,orderDocument));
                row.put("sourceLineKey",lineKey);row.put("sourceStyleId",longValue(styleId));row.put("sourceStyleCode",sourceStyle[0]);row.put("sourceStyleName",sourceStyle[1]);
                row.put("setSpecId",longValue(orderLine.get("setSpecId")));
                row.put("setSpecName",self?Objects.toString(orderLine.get("setSpecName"),""):setSpecName(orderLine,setSpecCache));
                row.put("childStyleId",null);row.put("childStyleCode","");row.put("childStyleName","");
                row.put("colorId",longValue(orderLine.get("colorId")));row.put("colorName",lookupName(colorCache,"color:"+Objects.toString(orderLine.get("colorId"),""),"SELECT color_name FROM base_color WHERE color_id=?",orderLine.get("colorId")));
                row.put("sizeId",longValue(orderLine.get("sizeId")));row.put("sizeName",lookupName(sizeCache,"size:"+Objects.toString(orderLine.get("sizeId"),""),"SELECT name FROM sys_size WHERE id=?",orderLine.get("sizeId")));
                if (self) {
                    row.put("colorName",Objects.toString(orderLine.get("colorName"),""));
                    row.put("sizeName",Objects.toString(orderLine.get("sizeName"),""));
                }
                BigDecimal ordered=decimal(source.getOrDefault("calculationQuantity",orderLine.get("quantity")),BigDecimal.ZERO);
                String part=Objects.toString(detail.get("part"),"");
                if(orderLine.get("configuration") instanceof Collection<?> config){
                    boolean shared="整套共用".equals(part);
                    if(!shared){
                        String sourceChildId=Objects.toString(detail.get("sourceChildStyleId"),"");
                        Object sourceColorId=detail.get("sourceColorId"),sourceSizeId=detail.get("sourceSizeId");
                        var matches=new ArrayList<Map<String,Object>>();
                        for(var child:listOfMaps(config)){
                            String childId=Objects.toString(child.get("childId"),"");
                            var childStyle=childStyleCache.computeIfAbsent(childId,this::styleSnapshot);
                            boolean sameChild=sourceChildId.isBlank()?Objects.equals(Objects.toString(childStyle.get("label"),""),part):Objects.equals(childId,sourceChildId);
                            boolean sameColor=sourceColorId==null||Objects.equals(Objects.toString(child.get("colorId"),""),sourceColorId.toString());
                            boolean sameSize=sourceSizeId==null||Objects.equals(Objects.toString(child.get("sizeId"),""),sourceSizeId.toString());
                            if(sameChild&&sameColor&&sameSize)matches.add(child);
                        }
                        if(matches.size()!=1)throw new ServiceException("套装算料快照无法唯一定位子款配套色码，请从来源订单重新算料");
                        var child=matches.getFirst();
                        String childId=Objects.toString(child.get("childId"),"");
                        var childStyle=childStyleCache.computeIfAbsent(childId,this::styleSnapshot);
                        row.put("childStyleId",longValue(childId));row.put("childStyleCode",Objects.toString(childStyle.get("code"),""));row.put("childStyleName",Objects.toString(childStyle.get("name"),""));
                        Object colorId=sourceColorId==null?child.get("colorId"):sourceColorId;
                        Object sizeId=sourceSizeId==null?child.get("sizeId"):sourceSizeId;
                        row.put("colorId",longValue(colorId));row.put("colorName",lookupName(colorCache,"color:"+Objects.toString(colorId,""),"SELECT color_name FROM base_color WHERE color_id=?",colorId));
                        row.put("sizeId",longValue(sizeId));row.put("sizeName",lookupName(sizeCache,"size:"+Objects.toString(sizeId,""),"SELECT name FROM sys_size WHERE id=?",sizeId));
                        if (self) {
                            row.put("childStyleCode",Objects.toString(child.get("childCode"),""));
                            row.put("childStyleName",Objects.toString(child.get("childName"),""));
                            row.put("colorName",Objects.toString(child.get("colorName"),""));
                            row.put("sizeName",Objects.toString(child.get("sizeName"),""));
                        }
                        Object childCount=detail.get("sourceChildCount");
                        ordered=ordered.multiply(decimal(childCount==null?child.get("quantity"):childCount,BigDecimal.ONE));
                    }
                }
                row.put("orderQuantity",ordered);
                String bomId=Objects.toString(source.get("bomId"),"");
                row.put("bomId",longValue(bomId));
                row.put("bomVersion",lookupName(bomVersionCache,"bom:"+bomId,"SELECT version::text FROM rd_style_bom WHERE id=?",bomId));
                row.put("usageType",Objects.toString(detail.get("usageType"),""));row.put("partName",part);
                String materialId=Objects.toString(detail.get("materialId"),"");
                var material=materialCache.computeIfAbsent(materialId,this::materialSnapshot);
                if(material.isEmpty())throw new ServiceException("需求计划引用的物料档案不存在，请重新算料");
                row.put("materialId",longValue(materialId));row.put("materialCode",Objects.toString(material.get("materialCode"),""));row.put("materialName",Objects.toString(detail.get("material"),Objects.toString(material.get("materialName"),"")));
                row.put("categoryId",material.get("categoryId"));row.put("categoryName",Objects.toString(detail.get("materialCategory"),Objects.toString(material.get("categoryName"),"")));
                row.put("materialVariantId",longValue(detail.get("materialVariantId")));row.put("materialSpec",Objects.toString(detail.get("materialSpec"),""));
                row.put("materialColorId",longValue(detail.get("materialColorId")));row.put("materialColorName",Objects.toString(detail.get("materialColor"),""));
                row.put("inventoryUnitId",longValue(detail.get("unitId")));row.put("inventoryUnitName",Objects.toString(detail.get("unit"),""));
                BigDecimal original=decimal(detail.get("quantity"),BigDecimal.ZERO);
                // 该比率只用于展示每件/每套的来源单耗，按需求数量字段上限取8位；不会反向覆盖原始需求量或计划量。
                // This display reference is capped at eight decimals and never replaces the separate original or planned quantity values.
                row.put("perUnitUsage",ordered.signum()==0?null:original.divide(ordered,8,RoundingMode.HALF_UP));
                row.put("originalQuantity",original);row.put("plannedQuantity",original);
                row.put("purchaseUnits",detail.get("purchaseUnits") instanceof Collection<?> units?units:List.of());
                row.put("sortOrder",lineNo);
                result.add(row);
            }
        }
        return result;
    }

    /** 将可能为空的需求列表归一化为空集合，避免历史快照空值导致遍历失败。 / Normalize an absent demand collection so legacy snapshots remain safe to iterate. */
    private List<Map<String,Object>> demandListSafe(List<Map<String,Object>> source) { return source == null ? List.of() : source; }

    /** 从 JSON 数组中提取对象行并复制为可写 Map，忽略非对象值。 / Copy JSON object entries into mutable maps and ignore unexpected scalar entries. */
    private static List<Map<String,Object>> listOfMaps(Object value) {
        if (!(value instanceof Collection<?> collection)) return List.of();
        var result = new ArrayList<Map<String,Object>>();
        for (Object item : collection) if (item instanceof Map<?,?> raw) {
            var copy = new LinkedHashMap<String,Object>();
            raw.forEach((key, entry) -> copy.put(String.valueOf(key), entry));
            result.add(copy);
        }
        return result;
    }

    /** 安全解析十进制快照值，非法值回退到调用方给定的业务默认值。 / Parse a decimal snapshot safely and use the supplied business fallback for invalid values. */
    private BigDecimal decimal(Object value, BigDecimal fallback) { try { return value == null ? fallback : new BigDecimal(value.toString()); } catch (NumberFormatException error) { return fallback; } }

    /** 把接口和 JSON 中的 bigint 字符串转换为数据库查询参数。 / Convert a JSON bigint string into a database query parameter without routing it through floating point. */
    private Long longValue(Object value) { if (value == null || value.toString().isBlank()) return null; try { return Long.valueOf(value.toString()); } catch (NumberFormatException error) { return null; } }

    /** 解析 PO 日期快照；无效历史日期保留为空而不伪造交期。 / Parse a PO date snapshot and leave invalid legacy dates empty rather than inventing a due date. */
    private java.sql.Date dateValue(Object value) { if (value == null || value.toString().isBlank()) return null; try { return java.sql.Date.valueOf(value.toString()); } catch (IllegalArgumentException error) { return null; } }

    /** 将款号和名称的组合文本拆成两列，格式异常时完整保留原文本。 / Split a combined style label when it follows the saved delimiter, otherwise preserve it as the code. */
    private String[] splitStyleLabel(String label) { String[] values = label.split(" · ", 2); return values.length == 2 ? values : new String[]{label, ""}; }

    /** 查询款式子件的编码/名称快照，供套装需求明细追溯子款。 / Resolve a set component style snapshot for child-specific demand lines. */
    private Map<String,String> styleSnapshot(String childId){if(childId==null||childId.isBlank())return Map.of();var rows=jdbc.queryForList("SELECT internal_code,style_name FROM rd_style WHERE style_id=?",Long.valueOf(childId));if(rows.isEmpty())return Map.of();String code=Objects.toString(rows.getFirst().get("internal_code"),"");String name=Objects.toString(rows.getFirst().get("style_name"),"");return Map.of("code",code,"name",name,"label",code+" · "+name);}

    /** 查询物料编码及分类快照；保留数值型分类主键用于明细写入及人员分类范围检查。 */
    private Map<String,Object> materialSnapshot(String materialId) {
        if (materialId == null || materialId.isBlank()) return Map.of();
        var rows = jdbc.queryForList("""
            SELECT m.material_code AS "materialCode", m.material_name AS "materialName",
                   m.category_id AS "categoryId", c.category_name AS "categoryName"
            FROM inv_material m LEFT JOIN base_category c ON c.category_id=m.category_id
            WHERE m.material_id=? AND m.del_flag='0'
            """, Long.valueOf(materialId));
        return rows.isEmpty() ? Map.of() : rows.getFirst();
    }

    /** 优先保留订单快照的配色和配码显示名。缺少名称的旧行按规格主键回查，并遵循需求快照的 200 字符上限。 */
    private String setSpecName(Map<String,Object> line,Map<String,String> cache) {
        Object specId=line.get("setSpecId");
        if (specId==null) return "";
        String color=Objects.toString(line.get("setSpecColorName"),"");
        String size=Objects.toString(line.get("setSpecSizeName"),"");
        if (color.isBlank() || size.isBlank()) {
            return lookupName(cache,"set:"+specId,
                "SELECT left(color_name || ' / ' || size_name,200) FROM rd_style_set_spec WHERE id=?",specId);
        }
        String label=color+" / "+size;
        return label.codePointCount(0,label.length())<=200 ? label : label.substring(0,label.offsetByCodePoints(0,200));
    }

    /** 从缓存或数据库解析只读名称快照，缓存键按业务 ID 隔离。 / Resolve a display snapshot through an ID-keyed cache to avoid repeated reference queries. */
    private <T> String lookupName(Map<String,String> cache,String key,String query,Object id){if(id==null||id.toString().isBlank())return "";return cache.computeIfAbsent(key,k->{Object parameter=id instanceof Number?id:Long.valueOf(id.toString());var values=jdbc.queryForList(query,String.class,parameter);return values.isEmpty()?"":values.getFirst();});}

    /** 按明细供料、PO 覆盖、订单默认的优先级确定供料快照。 / Resolve supply mode in detail, PO override, then order-default precedence. */
    private String supply(Object value,Map<String,Object> po,Map<String,Object> orderDocument){String mode=Objects.toString(value,"");if(Set.of("customer","purchase","mixed").contains(mode))return mode;mode=Objects.toString(po.get("supply"),"");if(Set.of("customer","purchase","mixed").contains(mode))return mode;mode=Objects.toString(orderDocument.get("supply"),"customer");return Set.of("customer","purchase","mixed").contains(mode)?mode:"customer";}

    /** 写入来源快照行；仅对尚无人工调整的草稿执行整体替换。 / Persist snapshot rows and replace them only on an unadjusted draft. */
    private void replaceItems(Long planId,List<Map<String,Object>> items){jdbc.update("DELETE FROM biz_material_demand_plan_item WHERE plan_id=?",planId);for(var row:items)jdbc.update("""
        INSERT INTO biz_material_demand_plan_item(plan_id,line_no,po_number,po_due_date,supply_mode,source_line_key,
            source_style_id,source_style_code,source_style_name,set_spec_id,set_spec_name,child_style_id,child_style_code,child_style_name,
            color_id,color_name,size_id,size_name,order_quantity,bom_id,bom_version,usage_type,part_name,material_id,material_code,
            material_name,category_id,category_name,material_variant_id,material_spec,material_color_id,material_color_name,
            inventory_unit_id,inventory_unit_name,per_unit_usage,original_quantity,planned_quantity,purchase_units,sort_order,delivery_index)
        VALUES (?,?,?,?,?,?,?,?,?,?, ?,?,?,?,?,?,?,?,?,?, ?,?,?,?,?,?,?,?,?,?, ?,?,?,?,?,?,?, ?::jsonb,?,?)
        """,planId,row.get("lineNo"),row.get("poNumber"),row.get("poDueDate"),row.get("supplyMode"),row.get("sourceLineKey"),
        row.get("sourceStyleId"),row.get("sourceStyleCode"),row.get("sourceStyleName"),row.get("setSpecId"),row.get("setSpecName"),
        row.get("childStyleId"),row.get("childStyleCode"),row.get("childStyleName"),row.get("colorId"),row.get("colorName"),
        row.get("sizeId"),row.get("sizeName"),row.get("orderQuantity"),row.get("bomId"),row.get("bomVersion"),row.get("usageType"),
        row.get("partName"),row.get("materialId"),row.get("materialCode"),row.get("materialName"),row.get("categoryId"),
        row.get("categoryName"),row.get("materialVariantId"),row.get("materialSpec"),row.get("materialColorId"),row.get("materialColorName"),
        row.get("inventoryUnitId"),row.get("inventoryUnitName"),row.get("perUnitUsage"),row.get("originalQuantity"),row.get("plannedQuantity"),
        JsonUtils.toJsonString(row.get("purchaseUnits")),row.get("sortOrder"),row.get("deliveryIndex"));}

    /** 读取同步前的明细行数，用于审计计划重算前后的变化规模。 / Count existing lines before synchronization so the audit records the before-and-after scope. */
    private int activeItemsCount(Long planId){Integer count=jdbc.queryForObject("SELECT count(*) FROM biz_material_demand_plan_item WHERE plan_id=?",Integer.class,planId);return count==null?0:count;}

    /** 按物料档案/规格/颜色/供料方式汇总，同时保留订单 PO 色码来源子行。 / Aggregate by material variant, color, supply mode and unit while retaining each PO and style-color-size source. */
    private List<Map<String,Object>> summarize(List<Map<String,Object>> items,Map<String,Object> rounding,Map<String,Object> rates,Map<String,Object> settings){
        var groups = new LinkedHashMap<String,Map<String,Object>>();
        var sourcesByGroup = new LinkedHashMap<String,List<Map<String,Object>>>();
        for (var item : items) {
            // 供料方式、单位、规格和物料颜色都影响可汇总库存口径；PO 与成衣色码留在来源子行中。
            // Supply mode, unit, variant, and material color define a stock bucket; PO and garment pairs remain source details.
            List<String> dimensions = List.of(
                Objects.toString(item.get("materialId"), ""),
                Objects.toString(item.get("materialVariantId"), ""),
                Objects.toString(item.get("materialSpec"), ""),
                Objects.toString(item.get("materialColorId"), ""),
                Objects.toString(item.get("materialColorName"), ""),
                Objects.toString(item.get("supplyMode"), ""),
                Objects.toString(item.get("inventoryUnitId"), ""));
            String key = compositeKey(dimensions);
            var group = groups.computeIfAbsent(key, ignored -> {
                var value = new LinkedHashMap<String,Object>();
                value.put("key", key);
                value.put("materialId", item.get("materialId"));
                value.put("materialCode", item.get("materialCode"));
                value.put("materialName", item.get("materialName"));
                value.put("categoryName", item.get("categoryName"));
                value.put("materialSpec", item.get("materialSpec"));
                value.put("materialColorName", item.get("materialColorName"));
                value.put("supplyMode", item.get("supplyMode"));
                value.put("inventoryUnitName", item.get("inventoryUnitName"));
                value.put("originalQuantity", BigDecimal.ZERO);
                value.put("plannedQuantity", BigDecimal.ZERO);
                value.put("purchaseUnits", item.get("purchaseUnits"));
                return value;
            });
            group.put("originalQuantity", ((BigDecimal) group.get("originalQuantity"))
                .add(new BigDecimal(item.get("originalQuantity").toString())));
            group.put("plannedQuantity", ((BigDecimal) group.get("plannedQuantity"))
                .add(new BigDecimal(item.get("plannedQuantity").toString())));
            sourcesByGroup.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        groups.forEach((key, group) -> {
            var sources=sourcesByGroup.get(key);
            group.put("sources",sources);
            group.put("roundingUnits",roundingUnits(sources));
            if (rates.get(key) instanceof String rate) group.put("backupRate",rate);
            if (settings.get(key) instanceof Map<?,?> setting) group.put("backupSetting",setting);
            // 手工改量导致整组总量变化时不展示原包装建议，已保存的快照仍可追溯。
            if (rounding.get(key) instanceof Map<?,?> result &&
                decimal(result.get("roundedQuantity"),BigDecimal.valueOf(-1)).compareTo((BigDecimal)group.get("plannedQuantity"))==0)
                group.put("backupRounding",result);
        });
        return new ArrayList<>(groups.values());
    }

    /** 只有每条来源行均配置同一固定换算系数的采购单位，才可给整组使用。 */
    private List<Map<String,String>> roundingUnits(List<Map<String,Object>> sources) {
        var common=new LinkedHashMap<String,Map<String,String>>();
        for (int index=0;index<sources.size();index++) {
            var fixed=new LinkedHashMap<String,Map<String,String>>();
            for (var unit:listOfMaps(sources.get(index).get("purchaseUnits"))) {
                var id=Objects.toString(unit.get("unitId"),"");
                var factor=decimal(unit.get("inventoryFactor"),BigDecimal.ZERO);
                if (!id.isBlank() && "FIXED".equalsIgnoreCase(Objects.toString(unit.get("mode"),"")) && factor.signum()>0)
                    fixed.put(id,Map.of("unitId",id,"unitName",Objects.toString(unit.get("unitName"),id),
                        "inventoryFactor",factor.stripTrailingZeros().toPlainString(),"unitPlaces",Objects.toString(unit.get("unitPlaces"),"")));
            }
            if (index==0) common.putAll(fixed);
            else common.entrySet().removeIf(entry->{
                var unit=fixed.get(entry.getKey());
                return unit==null || !unit.get("inventoryFactor").equals(entry.getValue().get("inventoryFactor")) || !unit.get("unitPlaces").equals(entry.getValue().get("unitPlaces"));
            });
            if (common.isEmpty()) break;
        }
        return List.copyOf(common.values());
    }

    /** 生成无分隔符碰撞的汇总维度键；该键仅供结果展开状态使用，不是业务主键。 / Build a collision-safe grouping key used only for UI expansion, never as a business ID. */
    private String compositeKey(List<String> dimensions) {
        var key = new StringBuilder();
        for (String dimension : dimensions) key.append(dimension.length()).append(':').append(dimension);
        return key.toString();
    }

    /** 按已保存的物料换算规则展示采购单位参考数量；实际换算不推测采购包装数量。 / Calculate fixed-conversion purchase references while leaving variable conversions explicitly uncalculated. */
    private List<Map<String,Object>> purchaseUnits(String json,BigDecimal plannedQuantity) {
        if (json == null || json.isBlank() || "null".equals(json)) return List.of();
        List<Map<String,Object>> stored = JsonUtils.parseObject(json, MAP_LIST);
        if (stored == null || stored.isEmpty()) return List.of();
        var result = new ArrayList<Map<String,Object>>();
        for (var unit : stored) {
            var item = new LinkedHashMap<String,Object>(unit);
            String mode = Objects.toString(unit.get("mode"), "");
            BigDecimal factor = decimal(unit.get("inventoryFactor"), BigDecimal.ZERO);
            if ("FIXED".equalsIgnoreCase(mode) && factor.signum() > 0) {
                // 采购单位换算值最多展示8位参考小数；若乘回系数不等于库存需求量，approximate 会提示该值不可直接作为最终采购量。
                // Keep an eight-place purchase reference and flag any value that cannot convert back exactly.
                BigDecimal converted = plannedQuantity.divide(factor, 8, RoundingMode.HALF_UP);
                item.put("quantity", converted.stripTrailingZeros().toPlainString());
                item.put("approximate", converted.multiply(factor).compareTo(plannedQuantity) != 0);
            } else {
                item.put("quantity", null);
                item.put("approximate", false);
            }
            result.add(item);
        }
        return result;
    }

    /** 生成数量调整历史中的可读业务行标识，不暴露内部数据库 ID。 / Build a human-readable adjustment label without exposing internal database IDs. */
    private String itemLabel(Map<String,Object> row){return String.join(" / ",Objects.toString(row.get("poNumber"),""),Objects.toString(row.get("sourceStyleCode"),""),Objects.toString(row.get("colorName"),""),Objects.toString(row.get("sizeName"),""),Objects.toString(row.get("materialCode"),""),Objects.toString(row.get("materialSpec"),""));}

    /** 单行计划数量修改值；数量单位继承该需求明细的库存单位。 / One planned-quantity change whose unit is inherited from the demand line's inventory unit. */
    public record QuantityChange(Long itemId, BigDecimal plannedQuantity) {}
}
