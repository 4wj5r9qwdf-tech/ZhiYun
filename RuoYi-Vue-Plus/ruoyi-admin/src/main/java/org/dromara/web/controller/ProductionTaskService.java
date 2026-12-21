/*
 * 文件版本：1.0.0
 * 文件用途：生产任务下达及班组执行。
 * 功能目的：按有效投产、排期、规格、可用物料和前序签收核对实际生产。
 * 设计思路：班组执行事件追加写入；计划行锁统一串行化范围额度及实绩。
 * 实现方法：编制投产范围、校验工艺和权限，再以事件记录下达、开报完工及交接。
 * 关键约束：历史任务保持原格式；已执行数量保留；取消仅释放未执行任务。
 * 依赖与引用：ProductionTaskController；ProductionTaskMaterials；生产流程规划 §3.6。
 * 初始开发人员：JY
 * 当前责任人：JY
 * 初始开发时间：2026-12-21
 * 最近修改时间：2026-12-21
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261221-生产任务执行
 * 最近测试时间：待验证
 * 测试人员：待确认（Codex 自动化验证）
 * 测试状态：SQL 隔离升级通过，Java 流程以隔离运行结果为准。
 * 测试范围与记录位置：ProductionTaskTest；tests/integration/order-adjustment-upgrade.sh。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.satoken.utils.LoginHelper;
import org.dromara.web.service.ProductionPlanMaterialService;
import org.dromara.web.service.ProductionPlanMaterialService.ExecutionNeed;
import org.dromara.web.service.SelfOrderProductionSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

import static org.dromara.web.controller.ProductionTaskController.*;

@Service
@RequiredArgsConstructor
public class ProductionTaskService {
    private final JdbcTemplate jdbc;
    private final ProductionPlanMaterialService materialService;
    private final ProductionTaskMaterials stock;

    private static final String TASK_FIELDS = """
        SELECT t.id::text AS id,t.task_no AS "taskNo",t.plan_id::text AS "planId",t.schedule_id::text AS "scheduleId",
            NULLIF(t.po_number,'') AS "poNumber",t.delivery_index AS "deliveryIndex",t.stage_key AS "stageKey",
            t.line_key AS "lineKey",t.group_id::text AS "groupId",t.workshop_id::text AS "workshopId",
            t.quantity,t.reported_quantity AS "reportedQuantity",t.qualified_quantity AS "qualifiedQuantity",
            t.material_issued AS "materialIssued",t.status,t.revision,t.document::text AS snapshot,
            t.created_at AS "createdAt",t.updated_at AS "updatedAt",
            COALESCE((SELECT sum(e.quantity) FROM biz_production_task_event e WHERE e.task_id=t.id AND e.action='transfer'),0) AS "transferredQuantity",
            COALESCE((SELECT sum(e.quantity) FROM biz_production_task_event e WHERE e.task_id=t.id AND e.action='receive'),0) AS "receivedQuantity"
        FROM biz_production_task t WHERE t.plan_id IS NOT NULL
        """;
    private static final String GROUPS = """
        SELECT g.org_id::text AS "groupId",g.org_name AS "groupName",
               w.org_id::text AS "workshopId",w.org_name AS "workshopName"
        FROM sys_org g JOIN LATERAL (
            SELECT o.org_id,o.org_name,o.status,o.del_flag FROM sys_org o
            WHERE o.org_category='车间' AND o.org_id::text=ANY(string_to_array(g.ancestors,','))
            ORDER BY array_position(string_to_array(g.ancestors,','),o.org_id::text) DESC LIMIT 1
        ) w ON w.status='0' AND w.del_flag='0'
        WHERE g.org_category='小组' AND g.status='0' AND g.del_flag='0'
        """;

    record Plan(long id, Long orderId, Long selfOrderId, int orderRevision, boolean confirmed,
                Map<String,Object> document, Map<String,Object> order) {}
    record Scope(String po, Integer delivery, String stage, String line) {}
    private record StageRow(String key,String name,String start,String end) {}
    record Candidate(long scheduleId, String scheduleNo, Scope scope, StageRow stage, String previous, String next,
                     Map<String,Object> line, int planned, List<ExecutionNeed> needs, List<Map<String,Object>> versions) {}
    record Result(Map<String,Object> before,Map<String,Object> after) {}

    @Transactional(readOnly=true)
    public Map<String,Object> list(Long planId,boolean mine) {
        Long group = currentGroup();
        if (mine && group==null) return Map.of("rows",List.of(),"total",0);
        if (!mine) plan(planId,false,false);
        var args = new ArrayList<Object>();
        var sql = new StringBuilder(TASK_FIELDS);
        if (planId!=null) {
            sql.append(" AND t.plan_id=?");
            args.add(planId);
        }
        if (mine) {
            // 交接可以在下一工段下达前签收；收件组按交接记录获得这一条任务的读取权限。
            sql.append("""
                AND (t.group_id=? OR EXISTS (SELECT 1 FROM biz_production_task_event e
                    WHERE e.task_id=t.id AND e.action='transfer' AND e.group_id=?))
                """);
            args.add(group);
            args.add(group);
        }
        var rows=jdbc.queryForList(sql+" ORDER BY t.id DESC",args.toArray());
        rows.forEach(row -> decorate(row,group));
        return Map.of("rows",rows,"total",rows.size());
    }

    public List<Map<String,Object>> groups() {
        return jdbc.queryForList(GROUPS+" ORDER BY w.org_name,g.org_name,g.org_id");
    }

    private Map<String,Object> group(Long groupId) {
        return one(jdbc.queryForList(GROUPS+" AND g.org_id=?",groupId),"请选择有效车间内的班组");
    }

    private Long currentGroup() {
        // 班组归属取员工扩展关联，不能借超级管理员身份代替现场人员。
        return jdbc.query("""
            SELECT o.org_id FROM sys_person_ext e JOIN sys_org o ON o.org_id=e.group_id
            WHERE e.user_id=? AND o.org_category='小组' AND o.status='0' AND o.del_flag='0'
            """,rs -> rs.next()?rs.getLong(1):null,LoginHelper.getUserId());
    }

    @Transactional(readOnly=true)
    public Map<String,Object> detail(Long id) {
        var row=task(id);
        Long myGroup=currentGroup();
        boolean execution=StpUtil.hasPermission(EXECUTE) && myGroup!=null
            && (myGroup.toString().equals(row.get("groupId")) || hasTransfer(id,myGroup));
        if (!execution) {
            if (!StpUtil.hasPermission(LIST) && !StpUtil.hasPermission(MATERIAL)) throw new ServiceException("生产任务不存在或不可访问");
            plan(id(row,"planId"),false,false);
        }
        decorate(row,myGroup);
        // 执行者只能读取本班组经办的交接明细；原执行组及计划人员可核对全单。
        boolean recipientOnly=execution && !myGroup.toString().equals(row.get("groupId"));
        row.put("events",jdbc.queryForList("""
            SELECT e.id::text AS id,e.action,e.quantity,e.group_id::text AS "groupId",e.reason,
                e.actor_id::text AS "actorId",COALESCE(u.nick_name,u.user_name) AS "actorName",e.created_at AS "createdAt"
            FROM biz_production_task_event e LEFT JOIN sys_user u ON u.user_id=e.actor_id
            WHERE e.task_id=? AND (NOT ? OR e.group_id=?) ORDER BY e.id
            """,id,recipientOnly,myGroup==null?0L:myGroup));
        return row;
    }

    private boolean hasTransfer(long taskId,long groupId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_production_task_event WHERE task_id=? AND group_id=? AND action='transfer')
            """,Boolean.class,taskId,groupId));
    }

    private void decorate(Map<String,Object> row,Long myGroup) {
        var snapshot=JsonUtils.parseMap(text(row,"snapshot"));
        row.remove("snapshot");
        for (String key : List.of("styleNo","styleName","colorName","sizeName","stageName","workshopName","groupName",
            "processVersionId","start","end","previousStageKey","nextStageKey")) row.put(key,snapshot.get(key));
        row.put("canExecute",myGroup!=null && myGroup.toString().equals(row.get("groupId")) && StpUtil.hasPermission(EXECUTE));
        int receivable=myGroup==null?0:receivable(id(row,"id"),myGroup);
        row.put("canReceive",receivable>0 && StpUtil.hasPermission(EXECUTE));
        row.put("receivableQuantity",receivable);
        row.put("receiveGroupId",receivable==0?null:myGroup.toString());
        row.put("needsMaterial",!maps(snapshot.get("materials")).isEmpty());
        // 当前任务引用现行排期日期，动作历史仍保留原下达快照。
        var current=jdbc.queryForList("SELECT document::text AS document FROM biz_production_work WHERE id=? AND kind='schedule'",id(row,"scheduleId"));
        if (!current.isEmpty()) {
            var schedule=JsonUtils.parseMap(text(current.getFirst(),"document"));
            var selected=maps(schedule.get("groups")).stream().filter(group -> sameTarget(group,text(row,"poNumber"),(Integer)row.get("deliveryIndex")))
                .findFirst();
            selected.ifPresent(scope -> dates(schedule,scope,text(row,"stageKey")).ifPresent(stage -> {
                row.put("start",stage.start());
                row.put("end",stage.end());
            }));
        }
    }

    @Transactional(readOnly=true)
    public Map<String,Object> options(Long planId) {
        var plan=plan(planId,false,false);
        var scopes=new LinkedHashMap<List<Object>,Map<String,Object>>();
        for (var candidate : candidates(plan)) {
            var scope=candidate.scope();
            var index=Arrays.<Object>asList(candidate.scheduleId(),scope.po(),scope.delivery(),scope.stage());
            var item=scopes.computeIfAbsent(index,ignored -> {
                var section=new LinkedHashMap<String,Object>();
                section.put("scheduleId",Long.toString(candidate.scheduleId()));
                section.put("scheduleNo",candidate.scheduleNo());
                section.put("poNumber",scope.po());
                section.put("deliveryIndex",scope.delivery());
                section.put("stageKey",scope.stage());
                section.put("stageName",candidate.stage().name());
                section.put("start",candidate.stage().start());
                section.put("end",candidate.stage().end());
                section.put("lines",new ArrayList<Map<String,Object>>());
                return section;
            });
            int issued=issued(plan.id(),scope,null);
            Integer previous=candidate.previous()==null?null:received(plan.id(),scope,candidate.previous(),null);
            Integer ready=stock.capacity(plan.id(),scope,candidate.planned(),candidate.needs());
            var line=new LinkedHashMap<String,Object>();
            line.put("lineKey",scope.line());
            copySpec(candidate.line(),line);
            line.put("plannedQuantity",candidate.planned());
            line.put("issuedQuantity",issued);
            line.put("materialQuantity",ready);
            line.put("predecessorQuantity",previous);
            line.put("availableQuantity",plan.confirmed() && !candidate.versions().isEmpty()
                ? available(candidate.planned(),issued,ready,previous) : 0);
            line.put("materials",stock.optionNeeds(plan.id(),scope,candidate.needs()));
            line.put("processVersions",candidate.versions());
            @SuppressWarnings("unchecked")
            var lines=(List<Map<String,Object>>)item.get("lines");
            lines.add(line);
        }
        return Map.of("scopes",List.copyOf(scopes.values()),"groups",groups());
    }

    static int available(int planned,int issued,Integer materials,Integer previous) {
        int limit=previous==null?planned:Math.min(planned,previous);
        return materials==null?0:Math.max(0,Math.min(materials,limit-issued));
    }

    @Transactional
    public Map<String,Object> issue(Issue input) {
        long planId=one(jdbc.queryForList("SELECT plan_id FROM biz_production_work WHERE id=? AND kind='schedule' AND NOT order_based",
            Long.class,input.scheduleId()),"生产排期不存在");
        var plan=plan(planId,true,true);
        var target=new Scope(clean(input.poNumber()),input.deliveryIndex(),clean(input.stageKey()),clean(input.lineKey()));
        var candidate=candidate(plan,target,input.scheduleId());
        var group=group(input.groupId());
        if (!Objects.equals(group.get("workshopId"),Objects.toString(input.workshopId(),""))) throw new ServiceException("班组不属于所选车间");
        var version=selectVersion(candidate,input.processVersionId());
        int quantity=positive(input.quantity());
        int issued=issued(planId,target,null);
        Integer previous=candidate.previous()==null?null:quantityForGroup(planId,candidate,input.groupId());
        Integer materials=stock.capacity(planId,target,candidate.planned(),candidate.needs());
        // 已领数量已经从分配余额扣除；未领下达额度也须保留，不可重复使用同批材料。
        if (quantity>available(candidate.planned(),issued,materials,null) || previous!=null && quantity>previous) {
            throw new ServiceException("下达数量超出工段余量、实际合格材料分配或本班组已接收的前序数量");
        }
        var snapshot=new LinkedHashMap<>(group);
        copySpec(candidate.line(),snapshot);
        snapshot.put("stageName",candidate.stage().name());
        snapshot.put("sourceLineKey",Objects.toString(candidate.line().get("sourceLineKey"),target.line()));
        snapshot.put("start",candidate.stage().start());
        snapshot.put("end",candidate.stage().end());
        snapshot.put("previousStageKey",candidate.previous());
        snapshot.put("nextStageKey",candidate.next());
        snapshot.put("processVersionId",version.get("id"));
        snapshot.put("materials",candidate.needs());
        var taskId=jdbc.queryForObject("""
            INSERT INTO biz_production_task(order_id,self_order_id,order_revision,plan_id,schedule_id,po_number,delivery_index,
                stage_key,line_key,workshop_id,group_id,quantity,task_no,status,document,created_by)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,'issued',?::jsonb,?) RETURNING id
            """,Long.class,plan.orderId(),plan.selfOrderId(),plan.orderRevision(),planId,input.scheduleId(),
            plan.selfOrderId()!=null?null:target.po(),target.delivery(),target.stage(),target.line(),input.workshopId(),input.groupId(),
            quantity,"RW"+LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString().replace("-","")
                +UUID.randomUUID().toString().replace("-","").substring(0,16),JsonUtils.toJsonString(snapshot),LoginHelper.getUserId());
        event(taskId,1,"issue",quantity,input.groupId(),null);
        var after=task(taskId);
        decorate(after,currentGroup());
        return after;
    }

    @Transactional(readOnly=true)
    public Map<String,Object> materials(Long planId) {
        var plan=plan(planId,false,false);
        return stock.read(plan.id(),plan.orderId());
    }

    @Transactional
    public Map<String,Object> receiveMaterial(Receipt input) {
        var plan=plan(input.planId(),true,true);
        boolean valid=candidates(plan).stream().map(Candidate::needs).filter(Objects::nonNull)
            .flatMap(Collection::stream).anyMatch(item -> item.materialKey().equals(input.materialKey())
                && item.supply().equals(input.supply()));
        if (!valid) throw new ServiceException("物料及来源不在本投产的有效工段用料范围");
        return Map.of("id",Long.toString(stock.receive(input)));
    }

    @Transactional
    public Map<String,Object> allocate(Allocation input) {
        var plan=plan(input.planId(),true,true);
        var candidate=candidate(plan,new Scope(clean(input.poNumber()),input.deliveryIndex(),clean(input.stageKey()),clean(input.lineKey())),null);
        return Map.of("id",Long.toString(stock.allocate(input,plan,candidate.needs())));
    }

    @Transactional
    public void release(Long allocationId,String reason) {
        plan(stock.allocationPlan(allocationId),true,true);
        stock.release(allocationId,reason);
    }

    @Transactional
    public void voidReceipt(Long receiptId,String reason) {
        plan(stock.receiptPlan(receiptId),true,false);
        stock.voidReceipt(receiptId,reason);
    }

    private Map<String,Object> selectVersion(Candidate candidate,Long selected) {
        if (selected==null && candidate.versions().size()==1) return candidate.versions().getFirst();
        return candidate.versions().stream().filter(version -> Objects.equals(version.get("id"),Objects.toString(selected,"")))
            .findFirst().orElseThrow(() -> new ServiceException("请选择适用该款和工段的已发布工艺方案"));
    }

    private int quantityForGroup(long planId,Candidate candidate,Long group) {
        return received(planId,candidate.scope(),candidate.previous(),group)-issued(planId,candidate.scope(),group);
    }

    @Transactional
    public Result action(Long id,String action,Action input) {
        var initial=task(id);
        long planId=id(initial,"planId");
        boolean planner=List.of("cancel","issue-material","return-material").contains(action);
        var plan=plan(planId,true,true,planner);
        var before=task(id);
        int revision=number(before,"revision");
        if (!Objects.equals(input.revision(),revision)) throw new ServiceException("任务已变化，请刷新后重试");
        Long myGroup=currentGroup();
        Long target=null;
        Integer eventQuantity=null;
        String reason=input.reason()==null?null:limited(input.reason(),500,"说明",false);
        String status=text(before,"status");
        int reported=number(before,"reportedQuantity");
        int qualified=number(before,"qualifiedQuantity");
        boolean materialIssued=Boolean.TRUE.equals(before.get("materialIssued"));
        var snapshot=JsonUtils.parseMap(text(before,"snapshot"));
        int quantity=number(before,"quantity");
        if (!planner && !"receive".equals(action) && (myGroup==null || !myGroup.toString().equals(before.get("groupId")))) {
            throw new ServiceException("只能办理本人班组的生产任务");
        }
        switch (action) {
            case "start" -> {
                requireState(status,"issued");
                if (!materialIssued && !maps(snapshot.get("materials")).isEmpty()) throw new ServiceException("请先由库管按任务办理实物发料");
                status="started";
                eventQuantity=quantity;
            }
            case "report" -> {
                requireState(status,"started");
                eventQuantity=positive(input.quantity());
                if (eventQuantity>quantity-reported) throw new ServiceException("累计报工不得超过下达数量");
                reported+=eventQuantity;
            }
            case "complete" -> {
                requireState(status,"started");
                qualified=qualifiedToComplete(quantity,reported,input.qualifiedQuantity());
                eventQuantity=qualified;
                status="completed";
            }
            case "transfer" -> {
                requireState(status,"completed");
                if (text(snapshot,"nextStageKey").isEmpty()) throw new ServiceException("末道工段没有后续班组工段可移交");
                target=id(group(input.groupId()),"groupId");
                eventQuantity=positive(input.quantity());
                if (eventQuantity>qualified-number(before,"transferredQuantity")) throw new ServiceException("移交量超过尚未交接的合格量");
            }
            case "receive" -> {
                requireState(status,"completed");
                target=input.groupId();
                if (target==null || !target.equals(myGroup) || !hasTransfer(id,target)) throw new ServiceException("交接未分配给当前班组");
                eventQuantity=positive(input.quantity());
                if (eventQuantity>receivable(id,target)) throw new ServiceException("接收量超过当前班组的在途移交量");
            }
            case "cancel" -> {
                requireState(status,"issued");
                if (materialIssued) throw new ServiceException("请先办理未开工任务实物退料");
                reason=limited(reason,500,"取消原因",true);
                status="cancelled";
            }
            case "issue-material" -> {
                requireState(status,"issued");
                if (materialIssued || maps(snapshot.get("materials")).isEmpty()) throw new ServiceException("本任务无需再次发料");
                materialIssued=true;
            }
            case "return-material" -> {
                requireState(status,"issued");
                if (!materialIssued) throw new ServiceException("本任务没有待退还的领料");
                reason=limited(reason,500,"退料原因",true);
                materialIssued=false;
            }
            default -> throw new ServiceException("未知的生产任务操作");
        }
        long eventId=event(id,revision+1,action,eventQuantity,target,reason);
        if ("issue-material".equals(action)) stock.issue(plan.id(),scope(before),snapshot,quantity,eventId);
        if ("return-material".equals(action)) stock.returnMaterial(id,eventId);
        jdbc.update("""
            UPDATE biz_production_task SET status=?,reported_quantity=?,qualified_quantity=?,material_issued=?,
                revision=revision+1,updated_at=now() WHERE id=?
            """,status,reported,qualified,materialIssued,id);
        var after=task(id);
        decorate(before,myGroup);
        decorate(after,myGroup);
        return new Result(before,after);
    }

    private long event(long taskId,int revision,String action,Integer quantity,Long group,String reason) {
        return jdbc.queryForObject("""
            INSERT INTO biz_production_task_event(task_id,task_revision,action,quantity,group_id,reason,actor_id)
            VALUES (?,?,?,?,?,?,?) RETURNING id
            """,Long.class,taskId,revision,action,quantity,group,reason,LoginHelper.getUserId());
    }

    private int receivable(long taskId,long groupId) {
        return jdbc.queryForObject("""
            SELECT COALESCE(sum(CASE WHEN action='transfer' THEN quantity ELSE -quantity END),0)::int
            FROM biz_production_task_event WHERE task_id=? AND group_id=? AND action IN ('transfer','receive')
            """,Integer.class,taskId,groupId);
    }

    private Integer issued(long planId,Scope scope,Long groupId) {
        return jdbc.queryForObject("""
            SELECT COALESCE(sum(quantity),0)::int FROM biz_production_task
            WHERE plan_id=? AND COALESCE(po_number,'')=? AND delivery_index IS NOT DISTINCT FROM ? AND stage_key=?
                AND line_key=? AND status<>'cancelled' AND (?::bigint IS NULL OR group_id=?)
            """,Integer.class,planId,scope.po(),scope.delivery(),scope.stage(),scope.line(),groupId,groupId);
    }

    private Integer received(long planId,Scope scope,String previous,Long groupId) {
        return jdbc.queryForObject("""
            SELECT COALESCE(sum(e.quantity),0)::int FROM biz_production_task t
            JOIN biz_production_task_event e ON e.task_id=t.id AND e.action='receive'
            WHERE t.plan_id=? AND COALESCE(t.po_number,'')=? AND t.delivery_index IS NOT DISTINCT FROM ? AND t.stage_key=?
                AND t.line_key=? AND t.document->>'nextStageKey'=? AND (?::bigint IS NULL OR e.group_id=?)
            """,Integer.class,planId,scope.po(),scope.delivery(),previous,scope.line(),scope.stage(),groupId,groupId);
    }

    Plan plan(Long planId,boolean lock,boolean confirmed) { return plan(planId,lock,confirmed,true); }

    private Plan plan(Long planId,boolean lock,boolean confirmed,boolean checkScope) {
        var source=one(jdbc.queryForList("SELECT order_id,self_order_id FROM biz_production_plan WHERE id=? AND deleted_at IS NULL",planId),
            "生产计划不存在");
        Long orderId=id(source,"order_id");
        Long selfId=id(source,"self_order_id");
        if (checkScope) {
            StpUtil.checkPermission("production:plan:list");
            if (selfId!=null) SelfOrderProductionSource.requireAccess(jdbc,selfId);
        }
        // 下达、编辑排期、取消及订单调整共用原订单→投产的加锁顺序。
        var order=one(jdbc.queryForList("SELECT status,document::text AS document FROM "
            +(selfId==null?"biz_customer_order":"biz_self_order")+" WHERE id=?"+(lock?" FOR UPDATE":""),
            selfId==null?orderId:selfId),"来源订单不存在");
        if (lock && (!"approved".equals(order.get("status")) || Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM biz_document_reversal_request WHERE business_id=? AND business_type=? AND state='pending')
            """,Boolean.class,selfId==null?orderId:selfId,selfId==null?"customer_order_unapprove":"self_order_unapprove")))) {
            throw new ServiceException("来源订单未审核或正在办理反审核");
        }
        var stored=one(jdbc.queryForList("""
            SELECT status,order_revision,document::text AS document FROM biz_production_plan WHERE id=? AND deleted_at IS NULL
            """+(lock?" FOR UPDATE":""),planId),"生产计划不存在");
        var document=JsonUtils.parseMap(text(stored,"document"));
        boolean active="confirmed".equals(stored.get("status")) || "draft".equals(stored.get("status")) && document.get("outputConfirmedAt")!=null;
        if (confirmed && !active) throw new ServiceException("请从已审核的有效投产计划办理");
        return new Plan(planId,orderId,selfId,number(stored,"order_revision"),active,document,JsonUtils.parseMap(text(order,"document")));
    }

    Candidate candidate(Plan plan,Scope scope,Long scheduleId) {
        return candidates(plan).stream().filter(row -> row.scope().equals(scope)
                && (scheduleId==null || row.scheduleId()==scheduleId))
            .findFirst().orElseThrow(() -> new ServiceException("请选择已排期的有效工段、PO 批次和生产规格"));
    }

    private List<Candidate> candidates(Plan plan) {
        var schedules=jdbc.queryForList("""
            SELECT id,work_no,document::text AS document FROM biz_production_work
            WHERE plan_id=? AND kind='schedule' AND NOT order_based ORDER BY id
            """,plan.id());
        var groups=plan.document().containsKey("groups")?maps(plan.document().get("groups")):List.of(plan.document());
        var assignments=new HashMap<String,String>();
        for (var row : maps(plan.document().get("materialArrivals"))) {
            if (!text(row,"stageKey").isBlank()) assignments.put(text(row,"key"),text(row,"stageKey"));
        }
        var result=new ArrayList<Candidate>();
        for (var scheduleRow : schedules) {
            var schedule=JsonUtils.parseMap(text(scheduleRow,"document"));
            for (var selected : maps(schedule.get("groups"))) {
                String po=text(selected,"poNumber");
                Integer delivery=(Integer)selected.get("deliveryIndex");
                var group=groups.stream().filter(row -> sameTarget(row,po,delivery)).findFirst();
                if (group.isEmpty()) continue;
                var stages=maps(group.get().get("stages"));
                if (stages.isEmpty()) stages=maps(plan.document().get("stages"));
                var keys=stages.stream().map(stage -> text(stage,"key")).toList();
                for (int index=0;index<keys.size();index++) {
                    String key=keys.get(index);
                    var stage=dates(schedule,selected,key);
                    if (stage.isEmpty()) continue;
                    for (var line : maps(group.get().get("lines"))) {
                        String lineKey=text(line,"lineKey");
                        int planned=number(line,"production")-outsourced(group.get(),lineKey,key);
                        if (planned<=0) continue;
                        var needs=materialService.executionNeeds(plan.order(),group.get(),line,key,Set.copyOf(keys),assignments);
                        var versions=versions(id(line,"styleId"),key);
                        result.add(new Candidate(id(scheduleRow,"id"),text(scheduleRow,"work_no"),new Scope(po,delivery,key,lineKey),
                            stage.get(),index==0?null:keys.get(index-1),index+1==keys.size()?null:keys.get(index+1),line,planned,needs,versions));
                    }
                }
            }
        }
        return result;
    }

    /** 已委外整程及整工段数量不再给厂内班组重复下达。指定工序仍占用该工段厂内其他工序。 */
    static int outsourced(Map<String,Object> group,String lineKey,String stage) {
        return maps(group.get("outsourcing")).stream().filter(row -> lineKey.equals(text(row,"lineKey")))
            .filter(row -> "route".equals(row.get("scope"))
                || "stage".equals(row.get("scope")) && stage.equals(row.get("stageKey")))
            .mapToInt(row -> number(row,"quantity")).sum();
    }

    private List<Map<String,Object>> versions(Long styleId,String stageKey) {
        return jdbc.queryForList("""
            SELECT v.id::text AS id,p.plan_no || ' V' || v.version_no AS label
            FROM rd_style_process_plan p JOIN LATERAL (
                SELECT id,version_no FROM rd_style_process_version WHERE plan_id=p.id AND state='published'
                ORDER BY version_no DESC LIMIT 1
            ) v ON true
            WHERE p.style_id=? AND EXISTS (SELECT 1 FROM rd_style_process_node_ref n
                JOIN biz_production_stage s ON s.id=n.stage_id
                WHERE n.version_id=v.id AND COALESCE(s.legacy_key,'stage-' || s.id::text)=?)
            ORDER BY p.id
            """,styleId,stageKey);
    }

    private static Optional<StageRow> dates(Map<String,Object> schedule,Map<String,Object> group,String key) {
        var original=maps(schedule.get("stages")).stream().filter(row -> key.equals(text(row,"key"))).findFirst();
        var override=maps(group.get("stageOverrides")).stream().filter(row -> key.equals(text(row,"key"))).findFirst();
        var dates=override.orElseGet(() -> original.orElse(Map.of()));
        String start=text(dates,"start");
        String end=text(dates,"end");
        if (start.isBlank() || end.isBlank()) return Optional.empty();
        return Optional.of(new StageRow(key,text(original.orElse(Map.of("name",key)),"name"),start,end));
    }

    private Map<String,Object> task(Long id) {
        return one(jdbc.queryForList(TASK_FIELDS+" AND t.id=?",id),"生产任务不存在");
    }

    private static boolean sameTarget(Map<String,Object> row,String po,Integer delivery) {
        return text(row,"poNumber").equals(po) && Objects.equals(row.get("deliveryIndex"),delivery);
    }

    private void copySpec(Map<String,Object> source,Map<String,Object> target) {
        String code=text(source,"styleCode");
        if (code.isEmpty() && id(source,"styleId")!=null) {
            // 旧客户投产行缺少款号展示字段，只回读同一款式的编码，仍保留原规格快照。
            code=jdbc.query("SELECT internal_code FROM rd_style WHERE style_id=?",rs -> rs.next()?rs.getString(1):"",id(source,"styleId"));
        }
        target.put("styleNo",code);
        for (String key : List.of("styleName","colorName","sizeName")) target.put(key,text(source,key));
    }

    private static void requireState(String actual,String expected) {
        if (!expected.equals(actual)) throw new ServiceException("当前任务状态不能办理此操作，请刷新后核对");
    }

    /** 投产取消不能释放已下达任务的计划额度或实物。调用方已持有投产行锁。 */
    static void requireNoExecution(JdbcTemplate jdbc,long planId) {
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM biz_production_task WHERE plan_id=? AND status<>'cancelled')
                OR EXISTS(SELECT 1 FROM biz_production_material_allocation WHERE plan_id=? AND quantity>released_quantity)
            """,Boolean.class,planId,planId))) {
            throw new ServiceException("投产仍有关联任务或实物分配，请先处理未执行部分。已经执行的记录须经调整处理");
        }
    }

    static void preserveSchedule(JdbcTemplate jdbc,long scheduleId,Map<String,Object> proposed) {
        var active=jdbc.queryForList("""
            SELECT COALESCE(po_number,'') AS "poNumber",delivery_index AS "deliveryIndex",stage_key AS "stageKey"
            FROM biz_production_task WHERE schedule_id=? AND status<>'cancelled'
            """,scheduleId);
        var groups=maps(proposed.get("groups"));
        for (var task : active) {
            var group=groups.stream().filter(row -> sameTarget(row,text(task,"poNumber"),(Integer)task.get("deliveryIndex")))
                .findFirst();
            if (group.isEmpty() || dates(proposed,group.get(),text(task,"stageKey")).isEmpty()) {
                throw new ServiceException("已下达任务引用了此排期范围。可改期，不能移除其 PO、批次或工段时间");
            }
        }
    }

    static void preserveOutsourcing(JdbcTemplate jdbc,long planId,Map<String,Object> proposed) {
        var active=jdbc.queryForList("""
            SELECT COALESCE(po_number,'') AS "poNumber",delivery_index AS "deliveryIndex",stage_key AS "stageKey",
                   line_key AS "lineKey",sum(quantity)::int AS quantity
            FROM biz_production_task WHERE plan_id=? AND status<>'cancelled'
            GROUP BY po_number,delivery_index,stage_key,line_key
            """,planId);
        for (var task : active) {
            var target=scope(task);
            var group=maps(proposed.get("groups")).stream().filter(row -> sameTarget(row,target.po(),target.delivery()))
                .findFirst().orElse(Map.of());
            var line=maps(group.get("lines")).stream().filter(row -> target.line().equals(text(row,"lineKey")))
                .findFirst().orElse(Map.of());
            if (number(task,"quantity")>number(line,"production")-outsourced(group,target.line(),target.stage())) {
                throw new ServiceException("外协调整将占用已下达的厂内任务数量，请先办理任务调整");
            }
        }
    }

    static Scope scope(Map<String,Object> row) {
        return new Scope(text(row,"poNumber"),(Integer)row.get("deliveryIndex"),text(row,"stageKey"),text(row,"lineKey"));
    }

    static <T> T one(List<T> rows,String error) {
        if (rows.isEmpty()) throw new ServiceException(error);
        return rows.getFirst();
    }

    static Long id(Map<String,Object> row,String key) {
        return row.get(key)==null?null:Long.valueOf(row.get(key).toString());
    }

    static int number(Map<String,Object> row,String key) {
        return row.get(key) instanceof Number value ? value.intValue() : 0;
    }

    static int qualifiedToComplete(int taskQuantity,int reported,Integer qualified) {
        if (reported!=taskQuantity) throw new ServiceException("请先报满下达数量，再登记合格完工");
        if (qualified==null || qualified<0 || qualified>reported) {
            throw new ServiceException("合格完工数量须在 0 至累计报工数量之间");
        }
        return qualified;
    }

    static int positive(Integer quantity) {
        if (quantity==null || quantity<=0 || quantity>10_000_000) throw new ServiceException("请输入有效的正整数数量");
        return quantity;
    }

    static String text(Map<?,?> row,String key) { return Objects.toString(row.get(key),""); }
    static String clean(String text) { return text==null?"":text.trim(); }

    static String limited(String text,int max,String label,boolean required) {
        String value=clean(text);
        if (required && value.isEmpty()) throw new ServiceException("请填写"+label);
        if (value.length()>max) throw new ServiceException(label+"最多 "+max+" 字");
        return value;
    }

    @SuppressWarnings("unchecked")
    static List<Map<String,Object>> maps(Object value) {
        if (!(value instanceof List<?> rows)) return List.of();
        return rows.stream().filter(Map.class::isInstance).map(row -> (Map<String,Object>)row).toList();
    }
}
