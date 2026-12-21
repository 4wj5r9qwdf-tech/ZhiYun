/*
 * 文件版本：1.0.0
 * 文件用途：投产范围内的预排调整影响比较。
 * 功能目的：供经办人在保存前查看工段日期、预计到料、外协回厂及交期的变化。
 * 设计思路：只比较当前排期原单选中和移出的范围，保留其他排期影响隔离。
 * 实现方法：读取拟保存的工段计划、现有外协分项及按现有到料重新计算的预计齐料。
 * 关键约束：这里只核对计划日期和预计数量，实际收货、验收与交接由各自执行单据提供。
 * 依赖与引用：ProductionPlanController；生产流程规划第 3.5、3.6 节。
 * 初始开发人员：JY
 * 初始开发时间：2026-12-21
 * 当前责任人：JY
 * 最近修改人员：JY（Codex 辅助）
 * 最近修改时间：2026-12-21
 * 修改标记：ZY-ERP-20261221-预排调整影响
 * 最近测试时间：待验证
 * 测试人员：待确认（Codex 自动化验证）
 * AI辅助工具：Codex
 * 测试状态：待本地回归。
 * 测试范围与记录位置：ProductionScheduleBomBasisTest。
 */
package org.dromara.web.controller;

import org.dromara.common.json.utils.JsonUtils;
import org.dromara.web.controller.ProductionPlanController.Outsourcing;
import org.dromara.web.controller.ProductionPlanController.SourceKey;
import org.dromara.web.controller.ProductionPlanController.Stage;
import org.dromara.web.service.ProductionPlanMaterialService.Preview;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

final class ProductionScheduleImpact {
    record StageChange(String key,String name,LocalDate beforeStart,LocalDate beforeEnd,
                       LocalDate afterStart,LocalDate afterEnd,boolean changed) {}
    record OutsourcingImpact(String workId,String workNo,String vendor,String stageKey,String operation,String lineKey,
                             Integer quantity,LocalDate returnDate,LocalDate beforeRequiredDate,LocalDate afterRequiredDate) {}
    record GroupImpact(SourceKey target,String scopeKey,LocalDate dueDate,LocalDate beforeShipping,LocalDate afterShipping,
                       LocalDate beforeReady,LocalDate afterReady,List<String> risks,List<StageChange> stages,
                       List<OutsourcingImpact> outsourcing) {}

    private ProductionScheduleImpact() {}

    static List<GroupImpact> compare(Map<String,Object> before,List<Map<String,Object>> after,Map<?,?> existing,
                                     Map<String,Object> proposed,List<Map<String,Object>> work,Preview material) {
        // 旧选区和新选区都纳入比较，让移出一个批次产生的变化也能在保存前看到。
        var affected=new LinkedHashSet<SourceKey>();
        maps(existing.get("groups")).forEach(group->affected.add(key(group)));
        maps(proposed.get("groups")).forEach(group->affected.add(key(group)));
        var result=new ArrayList<GroupImpact>();
        for (var next:after) {
            var target=key(next);
            if (!affected.contains(target)) continue;
            var old=maps(before.get("groups")).stream().filter(group->target.equals(key(group))).findFirst().orElse(Map.of());
            var oldStages=stages(old.get("stages"));
            var nextStages=stages(next.get("stages"));
            var changes=new ArrayList<StageChange>();
            var risks=new LinkedHashSet<String>();
            for (var stage:nextStages) {
                var previous=oldStages.stream().filter(item->item.key().equals(stage.key())).findFirst()
                    .orElse(new Stage(stage.key(),stage.name(),null,null));
                changes.add(new StageChange(stage.key(),stage.name(),previous.start(),previous.end(),stage.start(),stage.end(),
                    !Objects.equals(previous.start(),stage.start()) || !Objects.equals(previous.end(),stage.end())));
                if (stage.start()==null || stage.end()==null) risks.add(stage.name()+"的排期日期未填齐");
            }
            for (int i=1;i<nextStages.size();i++) {
                var predecessor=nextStages.get(i-1);
                var following=nextStages.get(i);
                // 允许分批重叠开工，重叠时只提示需核对前道可交接数量。
                if (later(predecessor.end(),following.start())) {
                    risks.add(following.name()+"开工早于"+predecessor.name()+"的计划完工日，请核对分批交接");
                }
            }
            var readiness=material.schedules().stream().filter(item->target.equals(item.target())).findFirst().orElse(null);
            if (readiness!=null) risks.addAll(readiness.risks());
            material.issues().stream().filter(item->target.equals(item.target())).forEach(item->risks.add(item.message()));
            var due=date(next,"dueDate");
            var shipping=date(next,"shippingDate");
            if (later(shipping,due)) risks.add("预计成品就绪日 "+shipping+" 晚于来源日期 "+due);
            else if (nextStages.stream().anyMatch(stage->later(stage.end(),due))) risks.add("工段预计完工晚于来源日期 "+due);
            var outsourcing=outsourcing(work,target,oldStages,nextStages,date(old,"shippingDate"),shipping,due);
            for (var item:outsourcing) {
                if (later(item.returnDate(),item.afterRequiredDate())) {
                    risks.add(item.workNo()+" 预计回厂 "+item.returnDate()+" 晚于排期所需日期 "+item.afterRequiredDate());
                }
            }
            result.add(new GroupImpact(target,text(next,"scopeKey"),due,date(old,"shippingDate"),shipping,
                date(old,"materialDate"),readiness==null?null:readiness.ready(),List.copyOf(risks),changes,outsourcing));
        }
        return result;
    }

    private static List<OutsourcingImpact> outsourcing(List<Map<String,Object>> work,SourceKey target,List<Stage> before,
                                                        List<Stage> after,LocalDate previousShipping,LocalDate shipping,LocalDate due) {
        var result=new ArrayList<OutsourcingImpact>();
        for (var row:work) {
            if (!"outsourcing".equals(row.get("kind")) || !(row.get("payload") instanceof Map<?,?> payload)) continue;
            for (var group:maps(payload.get("groups"))) {
                if (!target.equals(key(group)) || group.get("outsourcing")==null) continue;
                var entries=JsonUtils.parseArray(JsonUtils.toJsonString(group.get("outsourcing")),Outsourcing.class);
                for (var entry:entries) {
                    var previousRequired=requiredReturn(entry,before,previousShipping,due);
                    var required=requiredReturn(entry,after,shipping,due);
                    result.add(new OutsourcingImpact(text(row,"id"),text(row,"workNo"),text(payload,"vendor"),
                        entry.stageKey(),entry.operation(),entry.lineKey(),entry.quantity(),entry.returnDate(),previousRequired,required));
                }
            }
        }
        return result;
    }

    /** 回厂不能晚于已安排的下一工段、预计成品就绪日及来源日期中最早的一项。 */
    private static LocalDate requiredReturn(Outsourcing entry,List<Stage> stages,LocalDate shipping,LocalDate due) {
        LocalDate nextStart=null;
        for (int i=0;i+1<stages.size();i++) {
            if (stages.get(i).key().equals(entry.stageKey())) {
                nextStart=stages.get(i+1).start();
                break;
            }
        }
        return Stream.of(nextStart,shipping,due).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
    }

    private static List<Stage> stages(Object value) {
        return value==null?List.of():JsonUtils.parseArray(JsonUtils.toJsonString(value),Stage.class);
    }

    private static boolean later(LocalDate first,LocalDate second) {
        return first!=null && second!=null && first.isAfter(second);
    }

    private static LocalDate date(Map<?,?> row,String field) {
        String value=text(row,field);
        return value.isBlank()?null:LocalDate.parse(value);
    }

    private static SourceKey key(Map<?,?> group) {
        return new SourceKey(text(group,"poNumber"),group.get("deliveryIndex") instanceof Number number?number.intValue():null);
    }

    private static String text(Map<?,?> row,String field) {
        return Objects.toString(row.get(field),"");
    }

    private static List<Map<?,?>> maps(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        var result=new ArrayList<Map<?,?>>();
        for (Object item:list) if (item instanceof Map<?,?> row) result.add(row);
        return result;
    }
}
