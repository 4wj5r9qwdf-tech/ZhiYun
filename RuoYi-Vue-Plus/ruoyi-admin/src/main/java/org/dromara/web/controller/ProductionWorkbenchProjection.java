/*
 * 修改标记：ZY-ERP-20261221-生产工作台分区，按投产范围提供规格与工段依据
 * 文件版本：1.1.0
 * 文件用途：组装生产计划工作台的只读响应。
 * 功能目的：按订单、投产和 PO 核对分项、数量及下一步。
 * 设计思路：使用原单快照，严格投影可展示的字段。
 * 实现方法：按原单明细核对承接额度；以 PO 和批次核对到料、排期与外协。
 * 关键约束：历史投产可追溯；预计与实际分别展示；不累加订单口径和投产口径备料。
 * 依赖与引用：ProductionWorkbenchController；生产流程规划 §3.5–3.6。
 * 初始开发人员：JY
 * 当前责任人：JY
 * 初始开发时间：2026-12-21
 * 最近修改时间：2026-12-21
 * 最近修改人员：JY（Codex 辅助）
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261221-生产计划工作台。
 * 测试人员：待确认（Codex 自动化验证）
 * 最近测试时间：2026-12-21
 * 测试范围与记录位置：ProductionWorkbenchTest。
 * 测试状态：以隔离验证记录为准。
 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.common.json.utils.JsonUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

final class ProductionWorkbenchProjection {
    private ProductionWorkbenchProjection() {}

    private record Scope(String poNumber,Integer deliveryIndex) {
        boolean matches(String po) { return po.isEmpty() || po.equals(poNumber); }
    }
    private record Need(Scope scope,String supply) {}
    private record ArrivalNeed(String planId,String material,Need need) {}
    private record ArrivalScope(String planId,String material,Scope scope) {}
    private record Line(String poNumber,String key) {}
    private record Plan(Map<String,Object> row,Map<String,Object> document,List<Map<String,Object>> groups) {
        String id() { return text(row,"id"); }
        boolean active() { return !"cancelled".equals(row.get("status")); }
        String outputStatus() {
            return "draft".equals(row.get("status")) && !text(document,"outputConfirmedAt").isEmpty()
                ? "confirmed" : text(row,"status");
        }
    }

    static Map<String,Object> project(Map<String,Object> order,List<Map<String,Object>> rawPlans,
                                     List<Map<String,Object>> rawWork,List<Map<String,Object>> rawDemands,
                                     String selectedPlanId,String po,boolean demandVisible) {
        var document = snapshot(order);
        var plans = rawPlans.stream().map(ProductionWorkbenchProjection::plan).toList();
        var visiblePlans = plans.stream().filter(plan -> po.isEmpty()
            || plan.groups().stream().anyMatch(group -> scope(group).matches(po))).toList();
        if (selectedPlanId!=null && visiblePlans.stream().noneMatch(plan -> plan.id().equals(selectedPlanId))) {
            throw new ServiceException("投产计划不存在或不属于当前订单及 PO");
        }
        var selected = visiblePlans.stream()
            .filter(plan -> selectedPlanId==null || plan.id().equals(selectedPlanId)).toList();
        var planById = selected.stream().collect(Collectors.toMap(Plan::id,plan -> plan));
        var planScopes = selectedPlanId==null ? Set.<Scope>of() : selected.getFirst().groups().stream()
            .map(ProductionWorkbenchProjection::scope).collect(Collectors.toSet());
        var orderHeader = order(order,document,plans,po);
        orderHeader.put("planCount",visiblePlans.size());
        boolean canPlan = Boolean.TRUE.equals(orderHeader.get("canPlan"));
        var risks = new ArrayList<Map<String,Object>>();
        if (canPlan && integer(orderHeader,"pendingTotal")>0) {
            risks.add(risk("PENDING_OUTPUT","有订单数量待承接",po,null,null));
        }
        if (!canPlan) risks.add(risk("ORDER_UNAVAILABLE","来源订单当前不可继续承接",po,null,null));
        if (Boolean.TRUE.equals(orderHeader.get("quantityNeedsReview"))) {
            risks.add(risk("SOURCE_QUANTITY_REVIEW","部分历史规格缺少配套依据，请核对原单",po,null,null));
        }
        var demands = demands(rawDemands,selected,po,selectedPlanId!=null,planScopes);
        if (canPlan && selectedPlanId==null) {
            for (var demand : demands) {
                if (demand.get("planId")==null && !"cancelled".equals(demand.get("status"))) {
                    demandRisk(demand,"订单口径",po,null,risks);
                }
            }
        }
        var arrivals = new ArrayList<Map<String,Object>>();
        var schedules = new ArrayList<Map<String,Object>>();
        var outsourcing = new ArrayList<Map<String,Object>>();
        for (var raw : rawWork) {
            String kind = text(raw,"kind");
            var plan = planById.get(text(raw,"planId"));
            boolean orderBased = Boolean.TRUE.equals(raw.get("orderBased"));
            // 订单到料的补关联仅用于追溯，按原单 PO 范围筛选，不随所关联的投产取消。
            if (plan==null && !("arrival".equals(kind) && orderBased)) continue;
            var child = snapshot(raw);
            var result = fields(raw,"id","workNo","planId","orderBased","revision","savedAt");
            // 分项没有单独审批状态。单独返回父计划状态，避免把投产审核说成已实收/已完成。
            result.put("status",!orderBased && plan!=null && !plan.active() ? "cancelled" : "saved");
            result.put("planStatus",plan==null ? null : plan.outputStatus());
            if ("arrival".equals(kind)) {
                if (arrival(raw,result,child,plan,order,po,selectedPlanId!=null,planScopes)) arrivals.add(result);
            } else if ("schedule".equals(kind)) {
                if (schedule(result,child,plan,po)) schedules.add(result);
            } else if ("outsourcing".equals(kind)) {
                if (outsource(result,child,plan,po)) outsourcing.add(result);
            }
        }
        // 预算按全单核对。筛选单张投产时仍保留其他投产已经覆盖的份额。
        if (demandVisible && !ProductionWorkbenchController.SELF.equals(order.get("sourceType"))) {
            // 分类受限时不反推被隐藏需求，也不把部分可见的结果当作全部剩余。
            long visible=rawDemands.stream().filter(d -> !text(d,"planId").isEmpty()).count();
            boolean complete=rawDemands.stream().noneMatch(d -> integer(d,"outputCount")>visible);
            var confirmed=rawDemands.stream().filter(d -> "approved".equals(d.get("status"))
                && "ready".equals(d.get("calculationStatus")) && !Boolean.TRUE.equals(d.get("reversalPending")))
                .map(d -> text(d,"planId")).collect(Collectors.toSet());
            for (var d:demands) if (Boolean.TRUE.equals(d.get("orderBased"))) {
                if (complete) d.put("budgetCoverage",budgetCoverage(document,plans,confirmed,po));
            }
        }
        var currentDueDates = canPlan ? deliveryDates(document) : Map.<Scope,String>of();
        // 自主订单没有 PO，按当前目标日期预警，原投产快照仍保留。
        if (canPlan && ProductionWorkbenchController.SELF.equals(order.get("sourceType")) && !text(order,"targetDate").isBlank()) {
            currentDueDates.put(new Scope("",null),text(order,"targetDate"));
        }
        // 排期与外协都使用当前约定交期，齐料只取本投产同一批次的已核算结果。
        for (var collection:List.of(schedules,outsourcing)) for (var work:collection) {
            var plan=planById.get(text(work,"planId"));
            if (plan==null) continue;
            for (var entry:maps(work.get("groups"))) {
                var key=scope(entry);
                var source=plan.groups().stream().filter(g->scope(g).equals(key)).findFirst().orElse(Map.of());
                entry.put("dueDate",currentDueDates.getOrDefault(key,text(source,"dueDate")));
                entry.put("materialDate",plan.document().get("materialBasis")==null?null:source.get("materialDate"));
            }
        }
        for (var plan : selected) {
            if (plan.active()) planRisks(plan,schedules,outsourcing,demands,currentDueDates,po,risks,demandVisible);
        }
        var coverage = coverage(arrivals);
        var unplanned = coverage.stream().filter(r->decimal(r.get("unplannedQuantity")).signum()>0).toList();
        for (var plan:selected) {
            if (plan.active() && "confirmed".equals(plan.outputStatus()) && arrivals.stream()
                .noneMatch(a -> !Boolean.TRUE.equals(a.get("orderBased")) && plan.id().equals(text(a,"planId")) && !Boolean.TRUE.equals(a.get("sourceChanged")))) {
                risks.add(risk("ARRIVAL_REVIEW","待核对投产到料安排",po,plan.id(),null));
            }
        }
        for (var arrival : arrivals) {
            if ("cancelled".equals(arrival.get("status"))) continue;
            if (Boolean.TRUE.equals(arrival.get("sourceChanged"))) {
                risks.add(risk("ARRIVAL_SOURCE_CHANGED","到料依据已变化，请核对原始安排",po,text(arrival,"planId"),text(arrival,"id")));
            }
        }
        for (var item : unplanned) {
            var risk = scopedRisk("ARRIVAL_UNPLANNED","有物料数量未排到料日期",scope(item),text(item,"planId"),null);
            if (!risks.contains(risk)) risks.add(risk);
        }
        var batches = arrivals.stream().filter(a -> !"cancelled".equals(a.get("status")) && !Boolean.TRUE.equals(a.get("sourceChanged")))
            .flatMap(a -> maps(a.get("batches")).stream())
            .sorted(Comparator.comparing((Map<String,Object> batch) -> blankToNull(text(batch,"expectedDate")),
                Comparator.nullsLast(String::compareTo))).toList();
        var sections=Map.of("demandCount",demands,"arrivalCount",arrivals,"scheduleCount",schedules,"outsourcingCount",outsourcing);
        counts(orderHeader,sections,null);
        orderHeader.put("risks",risks);
        return fieldsOf("order",orderHeader,"plans",visiblePlans.stream().map(plan -> planView(plan,po,sections)).toList(),
            "demands",demands,"arrivals",arrivals,"arrivalBatches",batches,"arrivalUnplanned",unplanned,"arrivalCoverage",coverage,
            "schedules",schedules,"outsourcing",outsourcing,"risks",risks);
    }

    // 同一订单行只核销所属交付批次，按承接量扣减，不能用加裁抵扣其他批次。
    private record BudgetLine(Scope scope,String key) {}
    private static List<Map<String,Object>> budgetCoverage(Map<String,Object> document,List<Plan> plans,
                                                           Set<String> confirmed,String filter) {
        var used=new HashMap<BudgetLine,Long>();
        for (var plan:plans) {
            if (!plan.active() || !"confirmed".equals(plan.outputStatus()) || !confirmed.contains(plan.id())) continue;
            for (var group:plan.groups()) for (var line:maps(group.get("lines"))) {
                used.merge(new BudgetLine(scope(group),text(line,"lineKey")),integer(line,"committed"),Long::sum);
            }
        }
        var rows=new ArrayList<Map<String,Object>>();
        for (var po:maps(document.get("pos"))) {
            String number=text(po,"number");
            if (!filter.isEmpty() && !filter.equals(number)) continue;
            var batches=maps(po.get("deliveries"));
            for (int i=0;i<Math.max(1,batches.size());i++) {
                var target=new Scope(number,batches.isEmpty()?null:i);
                long total=0,covered=0;
                for (var line:maps(po.get("lines"))) {
                    String key=text(line,"key");
                    long qty=batches.isEmpty()?integer(line,"quantity"):
                        batches.get(i).get("allocations") instanceof Map<?,?> allocation ? decimal(allocation.get(key)).longValue():0;
                    total+=qty;
                    covered+=Math.min(qty,used.getOrDefault(new BudgetLine(target,key),0L));
                }
                rows.add(fieldsOf("poNumber",number,"batch",batches.isEmpty()?0:i+1,"covered",covered,"remaining",total-covered));
            }
        }
        return rows;
    }

    private static Plan plan(Map<String,Object> row) {
        var document = snapshot(row);
        var groups = maps(document.get("groups"));
        if (groups.isEmpty() && row.get("poNumber")!=null) {
            // 首版单 PO 计划的数量和工段在根节点，PO、批次以数据库列为准。
            var legacy = new LinkedHashMap<>(document);
            legacy.putAll(fields(row,"poNumber","deliveryIndex"));
            groups = List.of(legacy);
        }
        return new Plan(row,document,groups);
    }

    private static Map<String,Object> order(Map<String,Object> order,Map<String,Object> doc,List<Plan> plans,String po) {
        var result = fields(order,"sourceType","orderNo","status","targetDate","reversalPending","revision");
        result.put("orderId",order.get("id"));
        result.putAll(fields(doc,"customerName","companyName","batch"));
        boolean self = ProductionWorkbenchController.SELF.equals(order.get("sourceType"));
        boolean canPlan = "approved".equals(order.get("status")) && !Boolean.TRUE.equals(order.get("reversalPending"));
        result.put("canPlan",canPlan);
        var pos = maps(doc.get("pos"));
        var poNumbers = new LinkedHashSet<>(poNumbers(pos,"number"));
        for (var plan : plans) poNumbers.addAll(poNumbers(plan.groups(),"poNumber"));
        result.put("poNumbers",List.copyOf(poNumbers));
        var ordered = new HashMap<Line,Long>();
        var componentKeys = new HashMap<Line,Map<String,Long>>();
        boolean quantityNeedsReview = false;
        var dueDates = new ArrayList<String>();
        if (self) {
            dueDates.add(text(order,"targetDate"));
            for (var line : maps(doc.get("lines"))) {
                String style = text(line,"styleId");
                String spec = text(line,"specKey");
                var key = new Line("",style+":"+Objects.toString(line.get("specKey"),text(line,"skuId")));
                ordered.merge(key,integer(line,"quantity"),Long::sum);
                if ("separate".equals(line.get("productionMode"))) {
                    var components = new HashMap<String,Long>();
                    boolean valid = true;
                    for (var child : maps(line.get("configuration"))) {
                        String childId = text(child,"childId");
                        long units = integer(child,"quantity");
                        if (childId.isBlank() || text(child,"colorId").isBlank() || text(child,"sizeId").isBlank()
                            || units<=0 || components.putIfAbsent(key.key()+":child:"+childId,units)!=null) valid=false;
                    }
                    componentKeys.put(key,valid ? components : Map.of());
                    quantityNeedsReview |= !valid || components.isEmpty();
                } else if (!Set.of("single","combined").contains(text(line,"productionMode")) && !spec.startsWith("single:")) {
                    componentKeys.put(key,Map.of());
                    quantityNeedsReview = true;
                }
            }
        } else {
            for (var current : pos) {
                String poNo = text(current,"number");
                if (!po.isEmpty() && !po.equals(poNo)) continue;
                var deliveries = maps(current.get("deliveries"));
                if (deliveries.isEmpty()) dueDates.add(text(current,"due"));
                else deliveries.forEach(batch -> dueDates.add(text(batch,"date")));
                for (var line : maps(current.get("lines"))) {
                    ordered.merge(new Line(poNo,text(line,"key")),integer(line,"quantity"),Long::sum);
                }
            }
        }
        var occupied = new HashMap<Line,Long>();
        long production = 0L;
        long extra = 0L;
        for (var plan : plans) {
            if (!plan.active()) continue;
            for (var group : plan.groups()) {
                var scope = scope(group);
                if (!scope.matches(po)) continue;
                production += groupQuantity(group,"production","productionTotal");
                extra += groupQuantity(group,"production","productionTotal") - groupQuantity(group,"committed","committedTotal");
                for (var line : maps(group.get("lines"))) {
                    occupied.merge(new Line(scope.poNumber(),text(line,"lineKey")),integer(line,"committed"),Long::sum);
                }
            }
        }
        // 套装的已承接套数由最少覆盖的子款决定。加裁和计划投产仍显示实际生产件数。
        long committed = 0L;
        long pending = 0L;
        for (var line : ordered.entrySet()) {
            Line key = line.getKey();
            long available;
            if (componentKeys.containsKey(key)) {
                available = componentKeys.get(key).entrySet().stream()
                    .mapToLong(child -> occupied.getOrDefault(new Line("",child.getKey()),0L) / child.getValue()).min().orElse(0L);
            } else available = occupied.getOrDefault(key,0L);
            committed += Math.min(line.getValue(),available);
            pending += Math.max(0,line.getValue()-available);
        }
        result.put("quantityNeedsReview",quantityNeedsReview);
        result.put("dueDate",firstDate(dueDates));
        result.put("orderedTotal",ordered.values().stream().mapToLong(Long::longValue).sum());
        result.put("committedTotal",committed);
        result.put("pendingTotal",canPlan ? pending : null);
        result.put("extraTotal",extra);
        result.put("productionTotal",production);
        return result;
    }

    static boolean matchesFocus(Map<String,Object> detail,String focus) {
        return maps(detail.get("risks")).stream().map(r->text(r,"code")).anyMatch(code -> switch (focus) {
            case "pending" -> code.equals("PENDING_OUTPUT");
            case "demand" -> code.startsWith("DEMAND_");
            case "arrival" -> code.startsWith("ARRIVAL_") || code.equals("MATERIAL_AFTER_STAGE");
            case "schedule" -> code.startsWith("SCHEDULE_");
            case "late" -> code.endsWith("_AFTER_DUE") || code.endsWith("_LATE") || code.equals("MATERIAL_AFTER_STAGE");
            case "review" -> code.equals("OUTPUT_DRAFT") || code.endsWith("APPROVAL_PENDING");
            case "risk" -> true;
            default -> false;
        });
    }

    private static void counts(Map<String,Object> view,Map<String,List<Map<String,Object>>> sections,String id) {
        sections.forEach((name,rows)->view.put(name,rows.stream().filter(d->!"cancelled".equals(d.get("status"))
            && (id==null || id.equals(text(d,"planId")))).count()));
    }

    private static Map<String,Object> planView(Plan plan,String po,Map<String,List<Map<String,Object>>> sections) {
        var result = fields(plan.row(),"id","planNo","outputNo","revision","orderRevision");
        result.put("status",plan.outputStatus());
        result.put("planStatus",plan.row().get("status"));
        var groups = plan.groups().stream().filter(group -> scope(group).matches(po)).map(group -> {
            var view = fields(group,"poNumber","deliveryIndex","dueDate","scopeKey","materialDate","materialRisks");
            long committed = groupQuantity(group,"committed","committedTotal");
            long production = groupQuantity(group,"production","productionTotal");
            // 限定生产字段，杜绝历史订单的价格、金额或其他扩展字段随明细返回。
            view.put("lines",maps(group.get("lines")).stream().map(line -> {
                var item=fields(line,"styleId","styleCode","styleName","lineKey","committed","extra","production",
                    "productionMode","setSpecColorName","setSpecSizeName","setSpecName","colorName","sizeName","setStyleId");
                item.put("children",maps(line.get("children")).stream()
                    .map(c->fields(c,"styleId","styleName","colorName","sizeName","quantity")).toList());
                return item;
            }).toList());
            view.put("committedTotal",committed);
            view.put("productionTotal",production);
            view.put("extraTotal",production-committed);
            return view;
        }).toList();
        counts(result,sections,plan.id());
        // 按最后一批预计齐料日汇总，缺任意范围的依据时不展示整单齐料。
        if (plan.document().get("materialBasis")!=null && groups.stream().noneMatch(g->text(g,"materialDate").isBlank())) {
            result.put("materialReadyDate",groups.stream().map(g->text(g,"materialDate")).max(String::compareTo).orElse(null));
        }
        result.put("groups",groups);
        result.put("poNumbers",poNumbers(groups,"poNumber"));
        result.put("dueDate",firstDate(groups.stream().map(group -> text(group,"dueDate")).toList()));
        for (String field : List.of("committedTotal","productionTotal","extraTotal")) {
            result.put(field,groups.stream().mapToLong(group -> integer(group,field)).sum());
        }
        return result;
    }

    private static List<Map<String,Object>> demands(List<Map<String,Object>> raw,List<Plan> plans,String po,
                                                     boolean planFiltered,Set<Scope> planScopes) {
        var planIds = plans.stream().map(Plan::id).collect(Collectors.toSet());
        var selectedIds = new LinkedHashSet<String>();
        for (var plan : plans) {
            selectedIds.add(text(plan.row(),"selectedDemandId"));
            selectedIds.add(text(plan.row(),"basisDemandId"));
        }
        var results = new ArrayList<Map<String,Object>>();
        for (var demand : raw) {
            String planId = text(demand,"planId");
            if (!planId.isEmpty() && !planIds.contains(planId)) continue;
            var pos = JsonUtils.parseArray(text(demand,"pos"),String.class);
            if (!po.isEmpty() && !pos.contains(po)) continue;
            if (planFiltered && planId.isEmpty() && !pos.isEmpty()
                && planScopes.stream().noneMatch(scope -> pos.contains(scope.poNumber()))) continue;
            var result = fields(demand,"id","planNo","planId","status","calculationSource","calculationStatus","reversalPending");
            result.put("orderBased",planId.isEmpty());
            result.put("selected",selectedIds.contains(text(demand,"id")));
            result.put("poNumbers",pos.stream().filter(Objects::nonNull).sorted().toList());
            results.add(result);
        }
        return results;
    }

    /** 当前客户交期只按相同 PO 和批次读取；历史计划保留自己的交期快照。 */
    private static Map<Scope,String> deliveryDates(Map<String,Object> document) {
        var result = new HashMap<Scope,String>();
        for (var po : maps(document.get("pos"))) {
            String number = text(po,"number");
            String due = text(po,"due");
            var deliveries = maps(po.get("deliveries"));
            if (deliveries.isEmpty()) result.put(new Scope(number,null),due);
            for (int index=0;index<deliveries.size();index++) {
                String date = text(deliveries.get(index),"date");
                result.put(new Scope(number,index),date.isBlank() ? due : date);
            }
        }
        return result;
    }

    private static boolean arrival(Map<String,Object> raw,Map<String,Object> result,Map<String,Object> child,
                                   Plan plan,Map<String,Object> order,String po,boolean planFiltered,Set<Scope> planScopes) {
        boolean orderBased = Boolean.TRUE.equals(raw.get("orderBased"));
        var document = orderBased ? map(child.get("document")) : child;
        var groups = orderBased ? maps(document.get("groups")) : plan.groups();
        boolean sourceChanged = orderBased && !Objects.equals(child.get("revision"),order.get("revision"));
        boolean restricted = !po.isEmpty() || (planFiltered && orderBased);
        var applicable = groups.stream().map(ProductionWorkbenchProjection::scope).filter(target -> target.matches(po))
            .filter(target -> !(planFiltered && orderBased) || planScopes.contains(target)).collect(Collectors.toSet());
        if (restricted && applicable.isEmpty()) return false;
        result.put("groups",groups.stream().filter(group -> applicable.contains(scope(group)))
            .map(group -> fields(group,"poNumber","deliveryIndex")).toList());
        result.put("poNumbers",poNumbers(maps(result.get("groups")),"poNumber"));
        // 投产到料原单保存人工批次；核算快照由投产主单保留，必须使用同一依据才可引用。
        var archived = map(document.get("materialPlan"));
        var current = orderBased ? Map.<String,Object>of() : map(plan.document().get("materialPlan"));
        String savedBasis = Objects.toString(blankToNull(text(document,"materialBasis")),text(archived,"basis"));
        boolean sameBasis = !orderBased && !savedBasis.isBlank() && savedBasis.equals(text(plan.document(),"materialBasis"));
        if (!orderBased && !savedBasis.isBlank() && !sameBasis) sourceChanged=true;
        result.put("sourceChanged",sourceChanged);
        var rows = materialRows(archived.isEmpty() && sameBasis ? current : archived);
        // 同标识的当前材料可用于补全旧单标签；不同用量依据不能拿来补历史需求量。
        var labels = materialRows(current);
        labels.putAll(materialRows(archived));
        var batches = new ArrayList<Map<String,Object>>();
        var unplanned = new ArrayList<Map<String,Object>>();
        for (var arrangement : maps(document.get("materialArrivals"))) {
            String key = text(arrangement,"key");
            var metadata = materialFields(labels.getOrDefault(key,Map.of()),key);
            // 不使用其他版本 BOM 的推荐工段替代这批料的实际安排。
            String stageKey=text(arrangement,"stageKey");
            if (stageKey.isBlank() && (sameBasis || orderBased)) stageKey=text(labels.getOrDefault(key,Map.of()),"suggestedStage");
            if (!stageKey.isBlank()) {
                String lookup=stageKey;
                metadata.put("stageKey",lookup);
                metadata.put("stageName",maps((orderBased?document:plan.document()).get("stages")).stream()
                    .filter(stage -> lookup.equals(text(stage,"key"))).map(stage -> text(stage,"name"))
                    .filter(name -> !name.isBlank()).findFirst().orElse(lookup));
            }
            var stored = maps(arrangement.get("batches"));
            for (var batch : stored) {
                var allocations = maps(batch.get("allocations"));
                var visible = allocations.stream().filter(a -> applicable.contains(scope(map(a.get("target"))))).toList();
                // 未分配批次只在订单或投产全范围显示，不能算作某个 PO 的预计数量。
                if ((restricted || !allocations.isEmpty()) && visible.isEmpty()) continue;
                var row = batchView(result,metadata,batch);
                var batchQuantity = decimal(batch.get("quantity"));
                var allAllocated = quantitySum(allocations,"quantity");
                if (restricted) row.put("expectedQuantity",quantitySum(visible,"quantity"));
                row.put("unallocatedQuantity",restricted || batch.get("quantity")==null ? null : batchQuantity.subtract(allAllocated).max(BigDecimal.ZERO));
                row.put("allocations",visible.stream().map(a -> {
                    var allocation = fields(map(a.get("target")),"poNumber","deliveryIndex");
                    allocation.put("quantity",a.get("quantity"));
                    return allocation;
                }).toList());
                batches.add(row);
            }
        }
        if (batches.isEmpty() && maps(document.get("materialArrivals")).isEmpty()) {
            // 旧到料单只保存日期和覆盖范围，物料、预计量和实收均无原始数据。
            if (!text(document,"materialDate").isEmpty()) {
                var legacy = batchView(result,Map.of(),fieldsOf("date",document.get("materialDate")));
                legacy.put("allocations",result.get("groups"));
                batches.add(legacy);
            }
            for (var entry : maps(document.get("arrivals"))) {
                var targets = maps(entry.get("targets")).stream().filter(target -> applicable.contains(scope(target))).toList();
                if (targets.isEmpty()) continue;
                var legacy = batchView(result,Map.of(),entry);
                legacy.put("allocations",targets.stream().map(target -> fields(target,"poNumber","deliveryIndex")).toList());
                batches.add(legacy);
            }
        }
        if (!sourceChanged) {
            for (var row : rows.values()) {
                for (var need : maps(row.get("needs"))) {
                    var target = scope(map(need.get("target")));
                    if (!applicable.contains(target)) continue;
                    var detail = materialFields(row,text(row,"key"));
                    detail.putAll(fields(need,"supply","quantity"));
                    detail.put("poNumber",target.poNumber());
                    detail.put("deliveryIndex",target.deliveryIndex());
                    unplanned.add(detail);
                }
            }
        }
        result.put("batches",batches);
        result.put("arrivalNeeds",unplanned);
        return true;
    }

    private static Map<String,Object> materialFields(Map<String,Object> material,String key) {
        return fieldsOf("materialKey",key,"materialName",material.get("material"),"specification",material.get("spec"),
            "colorName",material.get("color"),"stockUnit",material.get("unit"));
    }

    private static Map<String,Map<String,Object>> materialRows(Map<String,Object> snapshot) {
        return maps(snapshot.get("rows")).stream()
            .collect(Collectors.toMap(row -> text(row,"key"),row -> row,(first,second) -> first,LinkedHashMap::new));
    }

    private static Map<String,Object> batchView(Map<String,Object> work,Map<String,Object> material,Map<String,Object> batch) {
        var view = new LinkedHashMap<>(material);
        view.putAll(fields(work,"workNo","planId","orderBased"));
        view.put("workId",work.get("id"));
        view.put("batchKey",batch.get("batchKey"));
        view.put("supply",batch.get("supply"));
        view.put("expectedDate",batch.get("date"));
        view.put("expectedQuantity",batch.get("quantity"));
        view.put("actualQuantity",null);
        view.put("actualDate",null);
        return view;
    }

    /** 多张到料单使用同一个需求口径。批次只扣有日期、库存单位数量及明确分配的部分。 */
    private static List<Map<String,Object>> coverage(List<Map<String,Object>> arrivals) {
        var required = new LinkedHashMap<ArrivalNeed,BigDecimal>();
        var scheduled = new HashMap<ArrivalNeed,BigDecimal>();
        var scopes = new LinkedHashMap<ArrivalScope,Map<String,Object>>();
        for (var work : arrivals) {
            var needs = maps(work.remove("arrivalNeeds"));
            if ("cancelled".equals(work.get("status")) || Boolean.TRUE.equals(work.get("sourceChanged"))) continue;
            String planId = Boolean.TRUE.equals(work.get("orderBased")) ? "" : text(work,"planId");
            for (var row : needs) {
                var target = scope(row);
                String material = text(row,"materialKey");
                scopes.putIfAbsent(new ArrivalScope(planId,material,target),row);
                // 多原单重复快照只取一份对应需求，防止把同一 PO 的需用量叠加。
                required.merge(new ArrivalNeed(planId,material,new Need(target,text(row,"supply"))),
                    decimal(row.get("quantity")),BigDecimal::max);
            }
            for (var batch : maps(work.get("batches"))) {
                if (text(batch,"expectedDate").isBlank() || batch.get("expectedQuantity")==null
                    || text(batch,"supply").isBlank()) continue;
                for (var allocation : maps(batch.get("allocations"))) {
                    var need = new Need(scope(allocation),text(batch,"supply"));
                    scheduled.merge(new ArrivalNeed(planId,text(batch,"materialKey"),need),
                        decimal(allocation.get("quantity")),BigDecimal::add);
                }
            }
        }
        var result = new ArrayList<Map<String,Object>>();
        for (var target : scopes.entrySet()) {
            var key = target.getKey();
            var customerKey = new ArrivalNeed(key.planId(),key.material(),new Need(key.scope(),"customer"));
            var purchaseKey = new ArrivalNeed(key.planId(),key.material(),new Need(key.scope(),"purchase"));
            var mixedKey = new ArrivalNeed(key.planId(),key.material(),new Need(key.scope(),"mixed"));
            var customer = required.getOrDefault(customerKey,BigDecimal.ZERO);
            var purchase = required.getOrDefault(purchaseKey,BigDecimal.ZERO);
            var mixed = required.getOrDefault(mixedKey,BigDecimal.ZERO);
            var datedCustomer = scheduled.getOrDefault(customerKey,BigDecimal.ZERO);
            var datedPurchase = scheduled.getOrDefault(purchaseKey,BigDecimal.ZERO);
            var uncovered = customer.subtract(datedCustomer).max(BigDecimal.ZERO)
                .add(purchase.subtract(datedPurchase).max(BigDecimal.ZERO))
                .add(mixed.subtract(datedCustomer.subtract(customer).max(BigDecimal.ZERO))
                    .subtract(datedPurchase.subtract(purchase).max(BigDecimal.ZERO)).max(BigDecimal.ZERO));

            var summary = fields(target.getValue(),"materialKey","materialName","specification","colorName","stockUnit",
                "poNumber","deliveryIndex");
            summary.put("planId",blankToNull(key.planId()));
            summary.put("orderBased",key.planId().isEmpty());
            summary.put("customerQuantity",customer);
            summary.put("purchaseQuantity",purchase);
            summary.put("mixedQuantity",mixed);
            summary.put("requiredQuantity",customer.add(purchase).add(mixed));
            summary.put("scheduledQuantity",customer.add(purchase).add(mixed).subtract(uncovered));
            summary.put("unplannedQuantity",uncovered);
            result.add(summary);
        }
        return result;
    }

    private static boolean schedule(Map<String,Object> result,Map<String,Object> child,Plan plan,String po) {
        var groups = workGroups(child,plan,po);
        if (!po.isEmpty() && groups.isEmpty()) return false;
        var stages = maps(child.get("stages"));
        var formatted = groups.stream().map(group -> {
            var summary = fields(group,"poNumber","deliveryIndex");
            var overrides = maps(group.get("stageOverrides")).stream()
                .collect(Collectors.toMap(stage -> text(stage,"key"),stage -> stage,(first,second) -> first));
            summary.put("stages",stages.stream().map(stage -> {
                var effective = fields(stage,"key","name","start","end");
                var override = overrides.get(text(stage,"key"));
                if (override!=null) effective.putAll(fields(override,"start","end"));
                return effective;
            }).toList());
            summary.put("shippingDate",group.get("shippingOverride")==null ? child.get("shippingDate") : group.get("shippingOverride"));
            return summary;
        }).toList();
        result.put("groups",formatted);
        result.put("poNumbers",poNumbers(groups,"poNumber"));
        return true;
    }

    private static boolean outsource(Map<String,Object> result,Map<String,Object> child,Plan plan,String po) {
        var groups = workGroups(child,plan,po);
        if (!po.isEmpty() && groups.isEmpty()) return false;
        var formatted = groups.stream().map(group -> {
            var summary = fields(group,"poNumber","deliveryIndex");
            summary.put("outsourcing",maps(group.get("outsourcing")).stream()
                .map(item -> fields(item,"scope","stageKey","operation","lineKey","quantity","dispatchDate","returnDate")).toList());
            return summary;
        }).toList();
        result.put("groups",formatted);
        result.put("poNumbers",poNumbers(groups,"poNumber"));
        result.put("vendor",child.get("vendor"));
        return true;
    }

    private static List<Map<String,Object>> workGroups(Map<String,Object> child,Plan plan,String po) {
        // 老排期曾把统一模板存在分项顶层；明确保存了空范围的历史原单不自动重新挂回。
        var groups = child.containsKey("groups") ? maps(child.get("groups")) : plan.groups();
        var allowed = plan.groups().stream().map(ProductionWorkbenchProjection::scope).collect(Collectors.toSet());
        return groups.stream().filter(group -> scope(group).matches(po) && allowed.contains(scope(group))).toList();
    }

    private static void planRisks(Plan plan,List<Map<String,Object>> schedules,List<Map<String,Object>> outsourcing,
                                  List<Map<String,Object>> demands,Map<Scope,String> currentDueDates,String po,List<Map<String,Object>> risks,
                                  boolean demandVisible) {
        // 草稿也占用订单数量；显示审核待办。取消单只提供历史追溯。
        if ("draft".equals(plan.outputStatus())) risks.add(risk("OUTPUT_DRAFT","投产计划待审核",po,plan.id(),null));

        if (demandVisible) planDemandRisks(plan,demands,po,risks);
        for (var group : plan.groups()) {
            var target = scope(group);
            if (!target.matches(po)) continue;
            var schedule = schedules.stream().filter(work -> plan.id().equals(work.get("planId"))
                && maps(work.get("groups")).stream().anyMatch(batch -> target.equals(scope(batch))))
                .findFirst().orElse(Map.of());
            var dates = maps(schedule.get("groups")).stream().filter(batch -> target.equals(scope(batch))).findFirst().orElse(Map.of());
            String scheduleId = blankToNull(text(schedule,"id"));
            var stages = maps(dates.get("stages"));
            if (scheduleId==null) {
                risks.add(scopedRisk("SCHEDULE_PENDING","待编制工段排期",target,plan.id(),null));
            } else if (stages.isEmpty() || stages.stream().anyMatch(stage -> text(stage,"start").isEmpty() || text(stage,"end").isEmpty())) {
                risks.add(scopedRisk("SCHEDULE_PENDING","工段排期日期未填齐",target,plan.id(),scheduleId));
            }
            String due = currentDueDates.getOrDefault(target,text(group,"dueDate"));
            String ship = text(dates,"shippingDate");
            String finish = stages.stream().map(stage -> text(stage,"end")).max(String::compareTo).orElse("");
            if (after(ship,due)) {
                risks.add(dateRisk("SHIP_AFTER_DUE","预计发货晚于来源交期",target,plan.id(),scheduleId,ship,due));
            } else if (after(finish,due)) {
                risks.add(dateRisk("SCHEDULE_AFTER_DUE","工段计划结束晚于来源交期",target,plan.id(),scheduleId,finish,due));
            }
            // 材料服务已经按物料、工段和实际分给本范围的预计数量计算。沿用原提示，不推断实物到位。
            if (group.get("materialRisks") instanceof List<?> materialRisks) {
                for (Object stored : materialRisks) {
                    if (stored instanceof String message && message.endsWith("晚于开工")) {
                        risks.add(scopedRisk("MATERIAL_AFTER_STAGE",message,target,plan.id(),scheduleId));
                    }
                }
            }
            for (var work : outsourcing) {
                if (!plan.id().equals(work.get("planId"))) continue;
                for (var part : maps(work.get("groups"))) {
                    if (!target.equals(scope(part))) continue;
                    for (var item : maps(part.get("outsourcing"))) {
                        String end = text(item,"returnDate");
                        String next = nextStageStart(stages,text(item,"stageKey"));
                        if (after(end,due) || after(end,ship) || after(end,next)) {
                            String limit = firstDate(List.of(due,ship,next));
                            risks.add(dateRisk("OUTSOURCE_LATE","预计外协回厂晚于后续工段、发货或交期",
                                target,plan.id(),text(work,"id"),end,limit));
                            break;
                        }
                    }
                }
            }
        }
    }

    private static void planDemandRisks(Plan plan,List<Map<String,Object>> demands,String po,List<Map<String,Object>> risks) {
        var formal = demands.stream().filter(demand -> plan.id().equals(demand.get("planId"))
            && !"cancelled".equals(demand.get("status"))).findFirst();
        if (formal.isPresent()) {
            demandRisk(formal.get(),"投产口径",po,plan.id(),risks);
            return;
        }
        var selected = demands.stream().filter(demand -> Objects.equals(plan.row().get("selectedDemandId"),demand.get("id"))
            && !"cancelled".equals(demand.get("status"))).findFirst();
        if (selected.isPresent()) {
            demandRisk(selected.get(),"已关联的",po,plan.id(),risks);
        } else if ("confirmed".equals(plan.outputStatus())) {
            // 当前可见数据没有能核对的依据，仅提示确认关系，避免推断受限的原单状态。
            risks.add(risk("DEMAND_REFERENCE_PENDING","待核对本次投产的物料需求依据",po,plan.id(),null));
        }
    }

    private static void demandRisk(Map<String,Object> demand,String source,String po,String planId,List<Map<String,Object>> risks) {
        String id = text(demand,"id");
        if (Boolean.TRUE.equals(demand.get("reversalPending"))) {
            risks.add(risk("DEMAND_REVERSAL_APPROVAL_PENDING",source+"物料需求反审核中",po,planId,id));
        }
        switch (text(demand,"calculationStatus")) {
            case "pending" -> risks.add(risk("DEMAND_PENDING",source+"物料需求待算料",po,planId,id));
            case "incomplete" -> risks.add(risk("DEMAND_INCOMPLETE",source+"物料需求算料有缺项",po,planId,id));
            case "outdated" -> risks.add(risk("DEMAND_OUTDATED",source+"物料需求依据有变化，待复算",po,planId,id));
            case "ready" -> {
                if (!"approved".equals(demand.get("status"))) {
                    risks.add(risk("DEMAND_APPROVAL_PENDING",source+"物料需求待审核",po,planId,id));
                }
            }
            default -> { /* 历史记录无明确算料状态时，保留原单状态供查询。 */ }
        }
    }

    private static String nextStageStart(List<Map<String,Object>> stages,String stageKey) {
        for (int index=0;index<stages.size()-1;index++) {
            if (stageKey.equals(stages.get(index).get("key"))) return text(stages.get(index+1),"start");
        }
        return "";
    }

    private static boolean after(String first,String second) {
        return !first.isEmpty() && !second.isEmpty() && first.compareTo(second)>0;
    }

    private static Map<String,Object> risk(String code,String message,String po,String plan,String document) {
        return fieldsOf("code",code,"message",message,"poNumber",blankToNull(po),"planId",blankToNull(plan),"documentId",document);
    }

    private static Map<String,Object> scopedRisk(String code,String message,Scope scope,String plan,String document) {
        var result = risk(code,message,scope.poNumber(),plan,document);
        result.put("deliveryIndex",scope.deliveryIndex());
        return result;
    }

    private static Map<String,Object> dateRisk(String code,String message,Scope scope,String plan,String document,
                                               String expectedDate,String comparisonDate) {
        var result = scopedRisk(code,message,scope,plan,document);
        result.put("expectedDate",expectedDate);
        result.put("comparisonDate",comparisonDate);
        return result;
    }

    private static List<String> poNumbers(List<Map<String,Object>> groups,String field) {
        return groups.stream().map(group -> text(group,field)).filter(po -> !po.isBlank()).distinct().toList();
    }

    private static String blankToNull(String text) { return text==null || text.isBlank() ? null : text; }

    private static String firstDate(List<String> dates) {
        return dates.stream().filter(date -> !date.isBlank()).min(String::compareTo).orElse(null);
    }

    private static long groupQuantity(Map<String,Object> group,String lineField,String totalField) {
        if (group.get(totalField)!=null) return integer(group,totalField);
        return maps(group.get("lines")).stream().mapToLong(line -> integer(line,lineField)).sum();
    }

    private static Scope scope(Map<String,Object> group) {
        return new Scope(text(group,"poNumber"),group.get("deliveryIndex") instanceof Number index ? index.intValue() : null);
    }

    private static BigDecimal quantitySum(List<Map<String,Object>> rows,String field) {
        return rows.stream().map(row -> decimal(row.get(field))).reduce(BigDecimal.ZERO,BigDecimal::add);
    }

    private static long integer(Map<String,Object> row,String field) { return decimal(row.get(field)).longValue(); }

    private static BigDecimal decimal(Object quantity) {
        if (quantity==null || quantity.toString().isBlank()) return BigDecimal.ZERO;
        return new BigDecimal(quantity.toString());
    }

    static String text(Map<String,Object> row,String field) { return Objects.toString(row.get(field),""); }

    private static Map<String,Object> snapshot(Map<String,Object> row) {
        var doc = JsonUtils.parseMap(text(row,"document"));
        return doc==null ? Map.of() : doc;
    }

    @SuppressWarnings("unchecked")
    private static Map<String,Object> map(Object raw) {
        return raw instanceof Map<?,?> ? (Map<String,Object>) raw : Map.of();
    }

    private static List<Map<String,Object>> maps(Object raw) {
        return raw instanceof List<?> list ? list.stream().filter(Map.class::isInstance)
            .map(ProductionWorkbenchProjection::map).toList() : List.of();
    }

    private static Map<String,Object> fields(Map<String,Object> from,String... keys) {
        var result = new LinkedHashMap<String,Object>();
        for (String key : keys) result.put(key,from.get(key));
        return result;
    }

    private static Map<String,Object> fieldsOf(Object... entries) {
        var result = new LinkedHashMap<String,Object>();
        for (int i=0;i<entries.length;i+=2) result.put((String)entries[i],entries[i+1]);
        return result;
    }
}
