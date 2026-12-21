/*
 * 文件版本：1.1.0
 * 文件用途：验证生产计划分项保存的字段归属。
 * 功能目的：确保分项保存不覆盖其他环节、日期和投产数量。
 * 设计思路：用同一 PO 的两个批次验证服务端合并，以及拒绝越界来源。
 * 实现方法：用同一 PO 的两个批次验证服务端合并，以及拒绝越界来源。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：ProductionPlanController；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：待确认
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
 * 文件用途：验证生产计划分项保存的字段归属。
 * 文件版本：1.1.0
 * 功能目的：确保分项保存不覆盖其他环节、日期和投产数量。
 * 设计及实现：用同一 PO 的两个批次验证服务端合并，以及拒绝越界来源。
 * 依赖与引用：ProductionPlanController；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始及最近修改时间：2026-12-09
 * 责任人：待确认；AI 辅助工具：Codex；测试结果见任务文档。
 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.web.controller.ProductionPlanController.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProductionPlanWorkTest {
    private static final LocalDate DAY=LocalDate.of(2026,12,9);
    private static final List<Quantity> ORIGINAL=List.of(new Quantity("spec",10,2));
    private static final Outsourcing OLD_OUT=new Outsourcing("stage","cut","","spec",3);
    private static final Outsourcing NEW_OUT=new Outsourcing("stage","cut","","spec",4,DAY,DAY.plusDays(1));
    private static final GroupInput FIRST=new GroupInput("PO",0,"2026-12-20",ORIGINAL,
        List.of(new StageDates("cut",DAY,DAY)),DAY.plusDays(3),List.of(OLD_OUT));
    private static final GroupInput SECOND=new GroupInput("PO",1,"2026-12-23",ORIGINAL,List.of(),null,List.of());

    private final OrderInput saved=plan(List.of(FIRST,SECOND),DAY,"original");

    @Test
    void arrivalProjectionMergesBatchesButKeepsEachDocumentIndependent() {
        var first = new org.dromara.web.service.ProductionPlanMaterialService.Batch(DAY,"purchase",java.math.BigDecimal.ONE,List.of(),null);
        var second = new org.dromara.web.service.ProductionPlanMaterialService.Batch(DAY.plusDays(1),"purchase",java.math.BigDecimal.TEN,List.of(),null);
        var a = new org.dromara.web.service.ProductionPlanMaterialService.Arrangement("fabric","cut",List.of(first));
        var b = new org.dromara.web.service.ProductionPlanMaterialService.Arrangement("fabric","cut",List.of(second));
        var rows = new java.util.LinkedHashMap<String,org.dromara.web.service.ProductionPlanMaterialService.Arrangement>();
        var defaults=new java.util.HashSet<String>();
        ProductionPlanController.appendArrangements(rows,List.of(a),defaults);
        ProductionPlanController.appendArrangements(rows,List.of(b),defaults);
        assertEquals(List.of(first,second),rows.get("fabric").batches());
        assertEquals(List.of(first),a.batches());
        assertThrows(ServiceException.class,()->ProductionPlanController.appendArrangements(rows,List.of(a,a),defaults));
        var other = new org.dromara.web.service.ProductionPlanMaterialService.Arrangement("fabric","sew",List.of(first));
        assertThrows(ServiceException.class,()->ProductionPlanController.appendArrangements(rows,List.of(other),defaults));
        var implicit=new org.dromara.web.service.ProductionPlanMaterialService.Arrangement("fabric",null,List.of(second));
        ProductionPlanController.appendArrangements(rows,List.of(implicit),defaults);
        var recommended=new org.dromara.web.service.ProductionPlanMaterialService.Row("fabric","","","","","","cut","",List.of(),List.of());
        ProductionPlanController.checkDefaultStages(defaults,List.copyOf(rows.values()),List.of(recommended));
        assertThrows(ServiceException.class,()->ProductionPlanController.checkDefaultStages(defaults,List.of(other),List.of(recommended)));
    }

    @Test
    void pendingReviewArrivalStillProtectsItsOwnDelivery() {
        var target=new SourceKey("PO",1);
        var removed=Map.of(target,SECOND);
        var selected=java.util.Set.of(new SourceKey("PO",0));
        var allocation=new org.dromara.web.service.ProductionPlanMaterialService.Allocation(target,java.math.BigDecimal.ONE);
        var batch=new org.dromara.web.service.ProductionPlanMaterialService.Batch(DAY,"purchase",java.math.BigDecimal.ONE,List.of(allocation),null);
        var material=new org.dromara.web.service.ProductionPlanMaterialService.Arrangement("old",null,List.of(batch));
        var detail=new OrderInput(1,null,null,null,null,null,null,null,List.of(material),"old",null,null);
        var legacy=new OrderInput(1,null,null,"split",null,List.of(new Arrival(DAY,List.of(target))),null,null,null,null,null,null);
        for (var document:List.of(detail,legacy)) {
            assertThrows(ServiceException.class,()->ProductionPlanController.rejectRemovingArrangedSources(document,removed,selected));
            ProductionPlanController.rejectRemovingArrangedSources(document,removed,java.util.Set.of(target));
        }
    }

    @Test
    void orderArrivalReadsItsSavedStagesAndRetainsTheLegacyFallback() {
        var configured = List.of(new Stage("stage-7","水洗",null,null), new Stage("stage-9","包装",null,null));
        var stored = Map.<String,Object>of("payload",Map.of("document",Map.of("stages",List.of(
            Map.of("key","stage-7","name","水洗"),Map.of("key","stage-9","name","包装")))));
        assertEquals(configured,ProductionPlanController.arrivalStages(stored));
        var empty = Map.<String,Object>of("payload",Map.of("document",Map.of("stages",List.of())));
        assertTrue(ProductionPlanController.arrivalStages(empty).isEmpty());
        assertEquals(List.of("cut","sew","finish"),
            ProductionPlanController.arrivalStages(Map.of()).stream().map(Stage::key).toList());
    }

    @Test
    void scheduleRemarkBelongsToItsOwnWorkDocument() {
        var payload=ProductionPlanController.prepareWorkPayload("schedule",saved,plan(List.of(FIRST),DAY,"测试排期备注"),null,false);
        assertEquals("测试排期备注",payload.get("remark"));
        assertEquals("original",saved.remark());
    }

    @Test
    void scheduleChangesOnlyDateFieldsForTheExactBatch() {
        var request=plan(List.of(change(0)),DAY.plusDays(1),"request");
        var merged=ProductionPlanController.mergeWork("schedule",saved,request);
        var first=merged.groups().getFirst();
        assertEquals(FIRST.dueDate(),first.dueDate());
        assertEquals(ORIGINAL,first.lines());
        assertEquals(FIRST.outsourcing(),first.outsourcing());
        assertEquals(change(0).shippingOverride(),first.shippingOverride());
        assertEquals(SECOND,merged.groups().get(1));
        assertEquals(request.stages(),merged.stages());
        assertEquals(saved.materialDate(),merged.materialDate());
        assertEquals(saved.remark(),merged.remark());
    }

    @Test
    void outsourcingAndArrivalDoNotRewriteOtherWork() {
        var request=plan(List.of(change(0)),DAY.plusDays(1),"request");
        var outsourcing=ProductionPlanController.mergeWork("outsourcing",saved,request);
        assertEquals(List.of(NEW_OUT),outsourcing.groups().getFirst().outsourcing());
        assertEquals(FIRST.stageOverrides(),outsourcing.groups().getFirst().stageOverrides());
        assertEquals(ORIGINAL,outsourcing.groups().getFirst().lines());
        assertEquals(saved.stages(),outsourcing.stages());
        var arrival=ProductionPlanController.mergeWork("arrival",saved,request);
        assertEquals(saved.groups(),arrival.groups());
        assertEquals(request.materialDate(),arrival.materialDate());
        assertEquals(saved.shippingDate(),arrival.shippingDate());
        assertEquals(saved.stages(),arrival.stages());
    }

    @Test
    void rejectsUnrelatedAndDuplicateDeliveryBatches() {
        assertThrows(ServiceException.class,()->ProductionPlanController.mergeWork("schedule",saved,
            plan(List.of(change(2)),DAY,"request")));
        assertThrows(ServiceException.class,()->ProductionPlanController.mergeWork("outsourcing",saved,
            plan(List.of(change(0),change(0)),DAY,"request")));
    }

    @Test
    void projectsDatesPerDeliveryBatchAndPreservesTheOtherSchedule() {
        var controller=new ProductionPlanController(null,null,null);
        var next=DAY.plusDays(10);
        var first=plan(List.of(FIRST),DAY,"");
        var later=plan(List.of(SECOND),next,"");
        var projected=controller.mergeWorkSlices("schedule",saved,3,List.of(first,later));
        assertEquals(DAY,projected.groups().getFirst().stageOverrides().getFirst().start());
        assertEquals(next,projected.groups().get(1).stageOverrides().getFirst().start());
        assertEquals(next,projected.groups().get(1).shippingOverride());
        assertNull(projected.stages().getFirst().start());
        assertEquals(FIRST.outsourcing(),projected.groups().getFirst().outsourcing());
        assertThrows(ServiceException.class,()->controller.mergeWorkSlices("schedule",saved,3,List.of(first,first)));
        var removed=controller.mergeWorkSlices("schedule",saved,3,List.of(later));
        assertTrue(removed.groups().getFirst().stageOverrides().isEmpty());
        assertNull(removed.groups().getFirst().shippingOverride());
    }

    @Test
    void combinesFactoryAllocationsWithoutRewritingScheduleOrQuantities() {
        var controller=new ProductionPlanController(null,null,null);
        var projected=controller.mergeWorkSlices("outsourcing",saved,3,
            List.of(plan(List.of(FIRST),DAY,""),plan(List.of(change(0)),DAY,"")));
        var group=projected.groups().getFirst();
        assertEquals(List.of(OLD_OUT,NEW_OUT),group.outsourcing());
        assertEquals(ORIGINAL,group.lines());
        assertEquals(FIRST.shippingOverride(),group.shippingOverride());
        assertEquals(FIRST.stageOverrides(),group.stageOverrides());
        assertEquals(List.of(),ProductionPlanController.prepareWorkPayload("outsourcing",saved,plan(List.of(),DAY,""),"厂商",true).get("groups"));
        assertThrows(ServiceException.class,()->ProductionPlanController.prepareWorkPayload("outsourcing",saved,
            plan(List.of(FIRST),DAY,"")," ",false));
    }

    private static GroupInput change(int batch) {
        return new GroupInput("PO",batch,"invalid change",List.of(new Quantity("spec",99,0)),
            List.of(),DAY.plusDays(5),List.of(NEW_OUT));
    }

    private static OrderInput plan(List<GroupInput> groups,LocalDate date,String remark) {
        return new OrderInput(2,groups,List.of(new Stage("cut","裁剪",date,date)),"unified",date,List.of(),
            date,remark,null,null,"quantity",List.of());
    }
}
