/*
 * 文件版本：1.0.0
 * 文件用途：验证生产计划按预计来料反算的业务边界。
 * 功能目的：覆盖共料、供料来源、整数配比和审核复核。
 * 设计思路：用两个 PO 和不同来源构造会重复占用同一份料的反例。
 * 实现方法：直接执行服务端计算，检查建议和缺口，并验证过量不能审核。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：org.dromara.web.service.ProductionPlanCapacity
 * 初始开发人员：待确认
 * 初始开发时间：2026-12-08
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
 * 文件用途：验证生产计划按预计来料反算的业务边界。
 * 文件版本：1.0.0
 * 功能目的：覆盖共料、供料来源、整数配比和审核复核。
 * 设计思路：用两个 PO 和不同来源构造会重复占用同一份料的反例。
 * 实现方法：直接执行服务端计算，检查建议和缺口，并验证过量不能审核。
 * 依赖与引用：org.dromara.web.service.ProductionPlanCapacity
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间、最近修改时间：2026-12-08
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261207-生产双向编制回归测试
 * 最近测试时间、测试人员及结果：见任务文档。
 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import org.dromara.web.controller.ProductionPlanController.SourceKey;
import org.dromara.web.service.ProductionPlanCapacity;
import org.dromara.web.service.ProductionDemandBasisService;
import org.dromara.web.service.ProductionPlanCapacity.Line;
import org.dromara.web.service.ProductionPlanCapacity.Requirement;
import org.dromara.web.service.ProductionPlanCapacity.Supply;
import org.dromara.web.service.ProductionPlanMaterialService.Allocation;
import org.dromara.web.service.ProductionPlanMaterialService.Arrangement;
import org.dromara.web.service.ProductionPlanMaterialService.Batch;
import org.dromara.web.service.ProductionPlanMaterialService.Need;
import org.dromara.web.service.ProductionPlanMaterialService.Row;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ProductionPlanCapacityTest {
    private static final SourceKey FIRST = new SourceKey("000001",null);
    private static final SourceKey SECOND = new SourceKey("000002",0);
    private static final String FABRIC = "10:11:12:13";

    @Test
    void approvedDemandBudgetUsesPlannedQuantityFromSelectedPoAndBatch() {
        // 只用已选 PO 和交付批次的库存单位数量，不能拿未选范围补足缺口。
        var item=Map.<String,Object>of("poNumber","000002","deliveryIndex",0,"materialId","10",
            "materialVariantId","11","materialColorId","12","inventoryUnitId","13",
            "supplyMode","mixed","plannedQuantity",new BigDecimal("8.125"),"originalQuantity",new BigDecimal("7"));
        var otherBatch=new java.util.HashMap<>(item);
        otherBatch.put("deliveryIndex",1);
        var otherPo=new java.util.HashMap<>(item);
        otherPo.put("poNumber","000003");
        var budget=ProductionDemandBasisService.budget(Map.of("items",List.of(item,otherBatch,otherPo)),Set.of(SECOND));
        assertEquals(List.of(new Supply(FABRIC,"0","0","8.125")),budget.byPo().get(SECOND.poNumber()));
        var mixed=ProductionDemandBasisService.estimate(budget,List.of(line(SECOND,10,"mixed","1")),"priority",List.of()).result();
        assertEquals(8,mixed.lines().getFirst().production());
        var customer=ProductionDemandBasisService.estimate(budget,List.of(line(SECOND,10,"customer","1")),"priority",List.of()).result();
        assertEquals(0,customer.lines().getFirst().production());
    }

    @Test
    void poKeepsItsBudgetUntilSameMaterialIsExplicitlyShared() {
        // PO 1 需求 200、备料 150，PO 2 需求 100、备料 60，优先顺序不能隐式借料。
        var first=Map.<String,Object>of("poNumber","000001","materialId","10","materialVariantId","11",
            "materialColorId","12","inventoryUnitId","13","supplyMode","customer","plannedQuantity",150);
        var second=new java.util.HashMap<>(first);
        second.put("poNumber","000002");
        second.put("plannedQuantity",60);
        var budget=ProductionDemandBasisService.budget(Map.of("items",List.of(first,second)),Set.of(FIRST,SECOND));
        var lines=List.of(line(FIRST,200,"customer","1"),line(SECOND,100,"customer","1"));
        for (var strategy:List.of("priority","ratio")) {
            var result=ProductionDemandBasisService.estimate(budget,lines,strategy,List.of()).result();
            assertEquals(List.of(150,60),result.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
        }
        var pooled=ProductionDemandBasisService.estimate(budget,lines,"priority",List.of(FABRIC)).result();
        assertEquals(List.of(200,10),pooled.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
        assertThrows(ServiceException.class,()->ProductionDemandBasisService.estimate(budget,lines,"priority",List.of("99:::13")));
        var third=new SourceKey("000003",null);
        var separateStock=new java.util.HashMap<>(first);
        separateStock.put("poNumber",third.poNumber());
        separateStock.put("materialId","99");
        var threePoBudget=ProductionDemandBasisService.budget(
            Map.of("items",List.of(first,second,separateStock)),Set.of(FIRST,SECOND,third));
        var separateLine=new Line(third,"other","独立物料",100,List.of(new Requirement("99:11:12:13","customer",BigDecimal.ONE)));
        var proportional=ProductionDemandBasisService.estimate(threePoBudget,List.of(lines.getFirst(),lines.getLast(),separateLine),
            "ratio",List.of(FABRIC)).result();
        assertEquals(List.of(140,70,100),proportional.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
    }

    @Test
    void sharedFabricObeysPriorityAndReportsRemainingOrderTarget() {
        // 两个订单批次使用同规格面料，合计只有 920 件的料。
        var lines = List.of(line(FIRST,600,"mixed","1"),line(SECOND,400,"mixed","1"));
        var supplies = List.of(new Supply(FABRIC,"850","70"));
        var result = ProductionPlanCapacity.suggest(lines,supplies,"priority",List.of(FIRST));
        assertEquals(List.of(600,320),result.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
        assertEquals("80",result.shortages().getFirst().mixed());
        var reverse = ProductionPlanCapacity.suggest(lines,supplies,"priority",List.of(SECOND));
        assertEquals(SECOND,reverse.lines().getFirst().target());
        assertEquals(List.of(400,520),reverse.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
    }

    @Test
    void proportionalSuggestionsRoundEachSpecificationDownInExactUnits() {
        var lines = List.of(line(FIRST,600,"customer","0.125"),line(SECOND,400,"customer","0.125"));
        var result = ProductionPlanCapacity.suggest(lines,List.of(new Supply(FABRIC,"115",null)),"ratio",List.of());
        assertEquals(List.of(552,368),result.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
        assertEquals("10",result.shortages().getFirst().customer());
        assertFalse(result.shortages().getFirst().unverified());
        var fractional = ProductionPlanCapacity.suggest(
            List.of(line(FIRST,3,"customer","0.3"),line(SECOND,3,"customer","0.3")),
            List.of(new Supply(FABRIC,"0.91",null)),"ratio",List.of());
        // 假如硬凑第 3 件就会打破相同目标的比例，剩余料可以交给经办人调整。
        assertEquals(List.of(1,1),fractional.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
    }

    @Test
    void unknownDoesNotCoverDemandAndPurchaseDoesNotReplaceCustomer() {
        var lines = List.of(line(FIRST,8,"customer","1"),line(SECOND,4,"mixed","1"));
        var result = ProductionPlanCapacity.suggest(lines,List.of(new Supply(FABRIC,null,"12")),"priority",List.of());
        assertEquals(List.of(0,4),result.lines().stream().map(ProductionPlanCapacity.Suggestion::production).toList());
        assertEquals("8",result.shortages().getFirst().customer());
        assertTrue(result.shortages().getFirst().unverified());
        var confirmedZero = ProductionPlanCapacity.suggest(lines,List.of(new Supply(FABRIC,"0","12")),"priority",List.of());
        assertFalse(confirmedZero.shortages().getFirst().unverified());
    }

    @Test
    void savedProductionIsRecheckedAgainstAllSupplyTypesAndInvalidInputsFail() {
        var row = new Row(FABRIC,"面料","10mm","白","米","面料","cut","10",
            List.of(new Need(FIRST,"customer","6"),new Need(SECOND,"mixed","4")),List.of("100"));
        ProductionPlanCapacity.validateProduction(List.of(row),List.of(),List.of(new Supply(FABRIC,"6","4")));
        assertThrows(ServiceException.class,()->ProductionPlanCapacity.validateProduction(
            List.of(row),List.of(),List.of(new Supply(FABRIC,"5","10"))));
        assertThrows(ServiceException.class,()->ProductionPlanCapacity.validateSupplies(List.of(new Supply(FABRIC,"-1",null))));
        assertThrows(ServiceException.class,()->ProductionPlanCapacity.validateSupplies(List.of(
            new Supply(FABRIC,"1",null),new Supply(FABRIC,"2",null))));
    }

    @Test
    void actualPoAllocationsMustMatchTheSelectedSupplySource() {
        var target = new Row(FABRIC,"面料","","","米","面料","cut","10",
            List.of(new Need(FIRST,"mixed","10")),List.of("100"));
        var plan = List.of(new Supply(FABRIC,"6","4"));
        var day = LocalDate.of(2026,12,8);
        var wrong = new Arrangement(FABRIC,"cut",List.of(new Batch(day,"customer",BigDecimal.TEN,
            List.of(new Allocation(FIRST,BigDecimal.TEN)),null)));
        var error = assertThrows(ServiceException.class,()->ProductionPlanCapacity.validateProduction(List.of(target),List.of(wrong),plan));
        assertTrue(error.getMessage().contains("到料分配超过该供料来源"));
        var correct = new Arrangement(FABRIC,"cut",List.of(
            new Batch(day,"customer",BigDecimal.TEN,List.of(new Allocation(FIRST,new BigDecimal("6"))),null),
            new Batch(day,"purchase",new BigDecimal("4"),List.of(new Allocation(FIRST,new BigDecimal("4"))),null)));
        ProductionPlanCapacity.validateProduction(List.of(target),List.of(correct),plan);
    }

    private static Line line(SourceKey source,int target,String supply,String use) {
        return new Line(source,"line","测试款",target,List.of(new Requirement(FABRIC,supply,new BigDecimal(use))));
    }
}
