/*
 * 文件版本：1.1.0
 * 文件用途：校验投产引用的订单口径物料需求单，并提取计划备料量。
 * 功能目的：为色码投产试算提供可追溯的库存单位数量。
 * 设计思路：按物料、规格、颜色、单位及供料方式归集本次选中的 PO／批次。
 * 实现方法：读取已审核需求快照，复用整单分类权限和需求修订号。
 * 关键约束：计划备料量用于估算，不预占库存；投产口径需求不可反向作为来源。
 * 依赖与引用：MaterialDemandPlanService.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待确认；AI 辅助：Codex
 * 初始开发时间：2026-12-12
 * 当前责任人：待确认；AI 辅助：Codex
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-17
 * 修改标记：ZY-ERP-20261217-审查文件头与业务注释，通过 zhiyun-review Skill 复审补齐元信息。
 * 最近测试时间：2026-12-17
 * 测试人员：待确认（Codex 辅助）
 * 测试状态：本次核对文件头和相关引用，运行验证及覆盖边界见复审记录。
 * 测试范围与记录位置：`Docs/项目记录/2026-12-17-文件头与业务注释复审.md`
 * 既有文件头记录（仅供追溯）
 */
/*
 * 文件用途：校验投产引用的订单口径物料需求单，并提取计划备料量。
 * 文件版本：1.1.0
 * 功能目的：为色码投产试算提供可追溯的库存单位数量。
 * 设计思路：按物料、规格、颜色、单位及供料方式归集本次选中的 PO／批次。
 * 实现方法：读取已审核需求快照，复用整单分类权限和需求修订号。
 * 关键约束：计划备料量用于估算，不预占库存；投产口径需求不可反向作为来源。
 * 依赖与引用：MaterialDemandPlanService.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认；AI 辅助：Codex
 * 初始开发时间、最近修改时间：2026-12-12
 * 修改标记：ZY-ERP-20261212-按 PO 隔离计划备料额度，显式选择共用。验证见生产计划任务文档。
 */
package org.dromara.web.service;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.web.controller.ProductionPlanController.SourceKey;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProductionDemandBasisService {
    private final MaterialDemandPlanService plans;
    private final CategoryAccessService categories;

    public record Reference(String id,Integer revision,String planNo) {}

    /** 读取和写入共用来源约束；写入时由调用方在事务中锁定需求版本。 */
    public Map<String,Object> read(String id,boolean lock) {
        StpUtil.checkPermission("order:material-demand-plan:list");
        if (id==null || !id.matches("[0-9]{1,19}")) throw new ServiceException("物料需求计划标识无效");
        long planId;
        try { planId=Long.parseLong(id); }
        catch (NumberFormatException error) { throw new ServiceException("物料需求计划标识无效"); }
        var demand=plans.detail(planId,lock);
        MaterialDemandPlanService.assertItemCategories(demand,categories);
        if (demand.get("outputPlanId")!=null || !"approved".equals(demand.get("status"))
            || !"ready".equals(demand.get("calculationStatus")) || Boolean.TRUE.equals(demand.get("reverseApprovalPending"))) {
            throw new ServiceException("请选择已审核、算料完成且未申请反审核的订单口径物料需求计划");
        }
        return demand;
    }

    public static Reference reference(Map<String,Object> demand) {
        return new Reference(value(demand,"id"),((Number)demand.get("revision")).intValue(),value(demand,"planNo"));
    }

    /** 订单和需求的快照必须匹配，旧订单色码或 PO 不可参与当前投产。 */
    public static void checkOrder(Map<String,Object> demand,Long orderId,Object orderRevision) {
        if (!orderId.toString().equals(value(demand,"orderId"))
            || !Objects.toString(orderRevision,"").equals(value(demand,"orderRevision")))
            throw new ServiceException("物料需求计划与当前订单版本不一致，请先核对订单并更新需求计划");
    }

    public record SharedMaterial(String key,String label,List<String> pos) {}
    public record Budget(Map<String,List<ProductionPlanCapacity.Supply>> byPo,Map<String,String> labels,
                         List<SharedMaterial> shareOptions) {}
    public record Estimate(ProductionPlanCapacity.Result result,Map<String,String> labels) {}

    /** 只取本次范围的计划数量。有批次明细时按批次取，整 PO 的备料只汇总一次。 */
    public static Budget budget(Map<String,Object> demand,Set<SourceKey> scope) {
        var pos=new HashSet<String>();
        scope.forEach(key->pos.add(key.poNumber()));
        var bucketsByPo=new LinkedHashMap<String,Map<String,Map<String,BigDecimal>>>();
        var labels=new LinkedHashMap<String,String>();
        var materialPos=new LinkedHashMap<String,Set<String>>();
        for (Object raw : (List<?>)demand.get("items")) {
            if (!(raw instanceof Map<?,?> item)) continue;
            String po=value(item,"poNumber");
            Integer batch=item.get("deliveryIndex") instanceof Number number?number.intValue():null;
            if (!pos.contains(po) || batch!=null && !scope.contains(new SourceKey(po,batch))) continue;
            String key=String.join(":",value(item,"materialId"),value(item,"materialVariantId"),
                value(item,"materialColorId"),value(item,"inventoryUnitId"));
            String supply=value(item,"supplyMode");
            if (!Set.of("customer","purchase","mixed").contains(supply))
                throw new ServiceException("物料需求计划的供料方式缺失，请核对明细");
            var quantity=new BigDecimal(item.get("plannedQuantity").toString());
            add(bucketsByPo.computeIfAbsent(po,ignored->new LinkedHashMap<>()),key,supply,quantity);
            materialPos.computeIfAbsent(key,ignored->new LinkedHashSet<>()).add(po);
            labels.putIfAbsent(key,String.join(" · ",List.of(value(item,"materialCode"),value(item,"materialName"),
                value(item,"materialSpec"),value(item,"materialColorName"),value(item,"inventoryUnitName"))
                .stream().filter(label->!label.isBlank()).toList()));
        }
        if (bucketsByPo.isEmpty()) throw new ServiceException("此需求单没有覆盖本次选择的 PO 或交付批次");
        var byPo=new LinkedHashMap<String,List<ProductionPlanCapacity.Supply>>();
        bucketsByPo.forEach((po,buckets)->byPo.put(po,buckets.entrySet().stream()
            .map(row->supply(row.getKey(),row.getValue())).toList()));
        var shareOptions=materialPos.entrySet().stream().filter(row->row.getValue().size()>1)
            .map(row->new SharedMaterial(row.getKey(),labels.get(row.getKey()),List.copyOf(row.getValue()))).toList();
        return new Budget(byPo,labels,shareOptions);
    }

    /** 各 PO 使用各自额度；只有经办人明确勾选的物料才汇总其跨 PO 额度。 */
    public static Estimate estimate(Budget budget,List<ProductionPlanCapacity.Line> lines,String strategy,List<String> sharedKeys) {
        var shared=new HashSet<>(sharedKeys==null?List.<String>of():sharedKeys);
        var eligible=new HashSet<String>();
        budget.shareOptions().forEach(option->eligible.add(option.key()));
        if (!eligible.containsAll(shared)) throw new ServiceException("请选择本次范围内可共用的物料后重新试算");
        var balances=new HashMap<String,ProductionPlanCapacity.Supply>();
        var pooled=new HashMap<String,Map<String,BigDecimal>>();
        budget.byPo().forEach((po,rows)->{
            for (var row:rows) {
                if (shared.contains(row.key())) {
                    add(pooled,row.key(),"customer",new BigDecimal(row.customer()));
                    add(pooled,row.key(),"purchase",new BigDecimal(row.purchase()));
                    add(pooled,row.key(),"mixed",new BigDecimal(row.mixed()));
                } else balances.put(scopedKey(po,row.key()),row);
            }
        });
        pooled.forEach((key,amounts)->balances.put(key,supply(key,amounts)));

        var labels=new LinkedHashMap<String,String>();
        var parentPo=new HashMap<String,String>();
        var firstPoBySharedKey=new HashMap<String,String>();
        var scopedLines=lines.stream().map(line->{
            String po=line.target().poNumber();
            parentPo.putIfAbsent(po,po);
            var requirements=line.materials().stream().map(item->{
                boolean isShared=shared.contains(item.key());
                if (isShared) {
                    String first=firstPoBySharedKey.putIfAbsent(item.key(),po);
                    if (first!=null) parentPo.put(rootPo(parentPo,po),rootPo(parentPo,first));
                }
                String key=isShared?item.key():scopedKey(po,item.key());
                String material=budget.labels().getOrDefault(item.key(),"物料 "+item.key());
                labels.putIfAbsent(key,(isShared?"共用 · ":"PO "+po+" · ")+material);
                return new ProductionPlanCapacity.Requirement(key,item.supply(),item.perPiece());
            }).toList();
            return new ProductionPlanCapacity.Line(line.target(),line.lineKey(),line.label(),line.targetQuantity(),requirements);
        }).toList();
        // 只有实际用到同一份共享料的 PO 才联算比例；互不相干的 PO 继续独立计算。
        var byPool=new LinkedHashMap<String,List<ProductionPlanCapacity.Line>>();
        for (var line:scopedLines)
            byPool.computeIfAbsent(rootPo(parentPo,line.target().poNumber()),ignored->new ArrayList<>()).add(line);
        var suggestions=new ArrayList<ProductionPlanCapacity.Suggestion>();
        var shortages=new ArrayList<ProductionPlanCapacity.Shortage>();
        byPool.values().forEach(rows->{
            var result=ProductionPlanCapacity.suggestDemand(rows,balances,strategy);
            suggestions.addAll(result.lines());
            shortages.addAll(result.shortages());
        });
        return new Estimate(new ProductionPlanCapacity.Result(suggestions,shortages),labels);
    }

    private static String rootPo(Map<String,String> parents,String po) {
        String root=po;
        while (!root.equals(parents.get(root))) root=parents.get(root);
        return root;
    }

    private static void add(Map<String,Map<String,BigDecimal>> amounts,String key,String mode,BigDecimal quantity) {
        amounts.computeIfAbsent(key,ignored->new HashMap<>()).merge(mode,quantity,BigDecimal::add);
    }

    private static ProductionPlanCapacity.Supply supply(String key,Map<String,BigDecimal> amounts) {
        return new ProductionPlanCapacity.Supply(key,decimal(amounts.get("customer")),decimal(amounts.get("purchase")),decimal(amounts.get("mixed")));
    }

    private static String scopedKey(String po,String key) {
        // 长度隔离允许 PO 包含分隔符；共享键保留原四段物料标识。
        return "PO"+po.length()+":"+po+":"+key;
    }

    private static String decimal(BigDecimal quantity) {
        return quantity==null?"0":quantity.stripTrailingZeros().toPlainString();
    }

    private static String value(Map<?,?> row,String key) { return Objects.toString(row.get(key),""); }
}
