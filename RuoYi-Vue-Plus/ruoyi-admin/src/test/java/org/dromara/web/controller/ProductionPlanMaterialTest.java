/*
 * 文件版本：1.2.0
 * 修改标记：ZY-ERP-20261221-自主投产按审核配套和自采核对预计齐料
 * 文件用途：回归核对生产计划单内物料、分批到料与工段校验。
 * 功能目的：验证投产量、供料来源及跨 PO 分配对预计齐料日期的影响。
 * 设计思路：模拟 BOM 明细与数据库结果，执行正式物料算料及核对逻辑。
 * 实现方法：使用两个 PO、三个工段用料需求及不同到货日期断言分配和排期。
 * 关键约束：无数据库、订单或仓库状态变化。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/ProductionPlanMaterialService.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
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
 * 文件用途：回归核对生产计划单内物料、分批到料与工段校验。
 * 文件版本：1.1.0
 * 功能目的：验证投产量、供料来源及跨 PO 分配对预计齐料日期的影响。
 * 设计思路：模拟 BOM 明细与数据库结果，执行正式物料算料及核对逻辑。
 * 实现方法：使用两个 PO、三个工段用料需求及不同到货日期断言分配和排期。
 * 关键约束：无数据库、订单或仓库状态变化。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/ProductionPlanMaterialService.java；Docs/功能任务/ZY-ERP-20261207-生产计划.md
 * 初始开发人员、当前责任人、最近修改人员：待确认
 * 初始开发时间、最近修改时间：2026-12-08
 * AI辅助工具：Codex
 * 修改标记：ZY-ERP-20261207-预计到料支持采购及辅助单位
 * 最近测试时间、测试人员及结果：见任务文档。
 */
package org.dromara.web.controller;

import org.dromara.common.core.domain.R;
import org.dromara.common.core.exception.ServiceException;
import org.dromara.web.controller.ProductionPlanController.SourceKey;
import org.dromara.web.controller.ProductionPlanController.Stage;
import org.dromara.web.service.ProductionPlanCapacity.Supply;
import org.dromara.web.service.ProductionPlanMaterialService;
import org.dromara.web.service.ProductionPlanMaterialService.Allocation;
import org.dromara.web.service.ProductionPlanMaterialService.ArrivalUnit;
import org.dromara.web.service.ProductionPlanMaterialService.Arrangement;
import org.dromara.web.service.ProductionPlanMaterialService.Batch;
import org.dromara.web.service.ProductionPlanMaterialService.BatchEntry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.mockito.ArgumentMatchers;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionPlanMaterialTest {
    private static final SourceKey PO_A=new SourceKey("P1",null);
    private static final SourceKey PO_B=new SourceKey("P2",0);
    private static final LocalDate EARLY=LocalDate.of(2026,12,10);
    private static final LocalDate MID=EARLY.plusDays(2);
    private static final LocalDate LATE=EARLY.plusDays(6);
    private static final String FABRIC="1:::10", PACKAGING="2:::10";
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final StyleBomController boms=mock(StyleBomController.class);
    private final ProductionPlanMaterialService service=new ProductionPlanMaterialService(jdbc,boms,JsonMapper.builder().build());
    private final List<Stage> stages=List.of(new Stage("cut","裁剪",MID,MID),new Stage("finish","后整包装",LATE,LATE));
    private final Map<String,Object> order=Map.of("supply","mixed","pos",List.of(
        Map.of("number","P1"),Map.of("number","P2","supply","customer")));

    @Test
    void selfOrderMaterialUsesSavedSetConfigurationAndPurchaseAllocations() {
        when(boms.latestReleasedBom(20L)).thenReturn(Optional.of(21L));
        var child=Map.of("styleId","30","colorId","7","sizeId","9","quantity",2);
        var savedSelection=List.of(Map.of("childId","30","colorId","7","sizeId","9","quantity",2));
        when(boms.previewFromOrderSetSnapshot(21L,20L,6,savedSelection)).thenReturn(Map.of("details",List.of(
            Map.of("materialId","1","material","面布","unitId","10","usageType","面布","quantity","12")),"gaps",List.of()));
        var selfGroup=group(new SourceKey(null,null),6);
        selfGroup.put("poNumber",null);
        selfGroup.put("sourceType","SELF_ORDER");
        selfGroup.put("lines",List.of(Map.of("production",6,"styleId","20","lineKey","self","setSpecId","50",
            "productionMode","combined","children",List.of(child))));
        var scope=new SourceKey(null,null);
        var batches=new Arrangement(FABRIC,null,List.of(batch(EARLY,"purchase","6",allocation(scope,"6")),
            batch(LATE,"purchase","6",allocation(scope,"6"))));
        var preview=service.preview(Map.of("supply","customer"),List.of(selfGroup),stages,List.of(batches),false);

        assertEquals("12",preview.rows().getFirst().required());
        assertEquals("purchase",preview.rows().getFirst().needs().getFirst().supply());
        assertEquals(LATE,preview.schedules().getFirst().ready());
        assertTrue(preview.schedules().getFirst().risks().getFirst().contains("晚于开工"));
        verify(boms).previewFromOrderSetSnapshot(21L,20L,6,savedSelection);
        var wrong=new Arrangement(FABRIC,null,List.of(batch(EARLY,"purchase","12",allocation(PO_A,"12"))));
        assertThrows(ServiceException.class,()->service.preview(Map.of(),List.of(selfGroup),stages,List.of(wrong),false));
    }

    @Test
    void materialPreviewReturnsActualBomVersionWithoutChangingBasisOrIds() {
        mockBom();
        when(jdbc.queryForList(contains("FROM rd_style_bom b"),eq(21L))).thenReturn(List.of(
            Map.of("id","21","version","3","styleCode","STYLE-1","styleName","测试款")));
        var preview=service.preview(order,groups(),stages,List.of(),false);
        assertEquals(List.of("21"),preview.rows().getFirst().bomVersions());
        assertEquals("3",preview.bomReferences().get("21").version());
        assertEquals("STYLE-1",preview.bomReferences().get("21").styleCode());
        when(jdbc.queryForList(contains("FROM rd_style_bom b"),eq(21L))).thenReturn(List.of());
        assertEquals(preview.basis(),service.preview(order,groups(),stages,List.of(),false).basis());
    }

    @Test
    void materialBatchesAreAllocatedBySourceAndCheckedAgainstOnlyTheirStage() {
        mockBom();
        var fabric=new Arrangement(FABRIC,null,List.of(
            batch(EARLY,"customer","6",allocation(PO_A,"2"),allocation(PO_B,"4")),
            batch(MID,"purchase","4",allocation(PO_A,"4"))));
        var packaging=new Arrangement(PACKAGING,null,List.of(
            batch(LATE,"customer","10",allocation(PO_A,"6"),allocation(PO_B,"4"))));
        var preview=service.preview(order,groups(),stages,List.of(fabric,packaging),true);
        assertEquals("10",preview.rows().getFirst().required());
        assertEquals(List.of("mixed","customer"),preview.rows().getFirst().needs().stream().map(need->need.supply()).toList());
        assertEquals(List.of("21"),preview.rows().getFirst().bomVersions());
        assertEquals(MID,preview.materialReady().get(FABRIC));
        assertEquals(LATE,preview.materialReady().get(PACKAGING));
        assertEquals(List.of(LATE,LATE),preview.schedules().stream().map(item->item.ready()).toList());
        assertTrue(preview.schedules().stream().allMatch(item->item.risks().isEmpty()));
        verify(boms).preview(21L,6,null,7L,9L);
        verify(boms).preview(21L,4,null,7L,9L);
        assertEquals(preview.basis(),service.preview(order,groups(),stages,List.of(),false).basis());
    }

    @Test
    void excessiveBatchAllocationAndIncorrectSupplyAreRejected() {
        mockBom();
        var overAllocated=new Arrangement(FABRIC,null,List.of(
            batch(EARLY,"customer","5",allocation(PO_A,"2"),allocation(PO_B,"4"))));
        assertTrue(assertThrows(ServiceException.class,()->service.preview(order,groups(),stages,List.of(overAllocated),false))
            .getMessage().contains("超过本批预计到料量"));
        var wrongSupply=new Arrangement(FABRIC,null,List.of(batch(EARLY,"purchase","4",allocation(PO_B,"4"))));
        assertTrue(assertThrows(ServiceException.class,()->service.preview(order,groups(),stages,List.of(wrongSupply),false))
            .getMessage().contains("供料来源不符合"));
    }

    @Test
    void partialOrLateMaterialsStayVisibleAndCannotConfirm() {
        mockBom();
        var fabric=new Arrangement(FABRIC,null,List.of(
            batch(EARLY,"customer","4",allocation(PO_B,"4")),
            batch(LATE,"purchase","6",allocation(PO_A,"6"))));
        var preview=service.preview(order,groups(),stages,List.of(fabric),false);
        assertEquals(LATE,preview.materialReady().get(FABRIC));
        assertNull(preview.schedules().getFirst().ready());
        assertTrue(preview.schedules().getFirst().risks().stream().anyMatch(risk->risk.contains("晚于开工")));
        assertTrue(preview.schedules().getFirst().risks().stream().anyMatch(risk->risk.contains("包装") && risk.contains("待安排")));
        assertThrows(ServiceException.class,()->service.preview(order,groups(),stages,List.of(fabric),true));
    }

    @Test
    void anOrderWithoutSavedDemandStillReportsMissingBomPerSource() {
        when(boms.latestReleasedBom(20L)).thenReturn(Optional.empty());
        var preview=service.preview(order,groups(),stages,List.of(),false);
        assertEquals(2,preview.issues().size());
        assertEquals(PO_A,preview.issues().getFirst().target());
        assertTrue(preview.issues().getFirst().message().contains("缺少已审核 BOM"));
        verify(boms).latestReleasedBom(20L);
        verifyNoMoreInteractions(boms);
    }

    @Test
    void fixedPurchaseUnitIsCheckedAgainstInventoryQuantity() {
        mockBom();
        mockUnits(new ArrivalUnit("11","盒","FIXED","2.5",true,false));
        var entry=new BatchEntry("11",new BigDecimal("4"),null);
        var fabric=new Arrangement(FABRIC,null,List.of(
            new Batch(EARLY,"customer",BigDecimal.TEN,List.of(allocation(PO_A,"6"),allocation(PO_B,"4")),entry)));
        var preview=service.preview(order,groups(),stages,List.of(fabric),false);
        assertEquals("盒",preview.units().get(FABRIC).getFirst().name());
        assertEquals(EARLY,preview.materialReady().get(FABRIC));
        assertEquals(preview.basis(),service.preview(order,groups(),stages,List.of(),false).basis());
        var wrong=new Arrangement(FABRIC,null,List.of(new Batch(EARLY,"customer",new BigDecimal("12"),List.of(),entry)));
        assertTrue(assertThrows(ServiceException.class,()->service.preview(order,groups(),stages,List.of(wrong),false))
            .getMessage().contains("折合库存量与单位录入不一致"));
    }

    @Test
    void variableAuxiliaryUnitNeedsAnInventoryEstimateBeforeAllocation() {
        mockBom();
        mockUnits(new ArrivalUnit("12","卷","VARIABLE",null,false,true));
        var pending=new BatchEntry("12",BigDecimal.ONE,null);
        var draft=new Arrangement(FABRIC,null,List.of(new Batch(EARLY,"customer",null,List.of(),pending)));
        assertFalse(service.preview(order,groups(),stages,List.of(draft),false).materialReady().containsKey(FABRIC));
        var invalid=new Arrangement(FABRIC,null,List.of(new Batch(EARLY,"customer",null,List.of(allocation(PO_A,"6")),pending)));
        assertTrue(assertThrows(ServiceException.class,()->service.preview(order,groups(),stages,List.of(invalid),false))
            .getMessage().contains("先填写预计折合库存量"));
        var estimate=new BatchEntry("12",BigDecimal.ONE,BigDecimal.TEN);
        var dated=new Arrangement(FABRIC,null,List.of(new Batch(EARLY,"customer",BigDecimal.TEN,
            List.of(allocation(PO_A,"6"),allocation(PO_B,"4")),estimate)));
        assertEquals(EARLY,service.preview(order,groups(),stages,List.of(dated),false).materialReady().get(FABRIC));
        var unavailable=new Arrangement(FABRIC,null,List.of(new Batch(EARLY,"customer",BigDecimal.TEN,List.of(),
            new BatchEntry("99",BigDecimal.ONE,BigDecimal.TEN))));
        assertTrue(assertThrows(ServiceException.class,()->service.preview(order,groups(),stages,List.of(unavailable),false))
            .getMessage().contains("录入单位已变更"));
    }

    @Test
    void productColorAndSizeKeepBomMaterialVariantsSeparateInDemandArrivalAndCapacity() {
        // 同款三条色码使用同一个物料档案。分别验证只变物料颜色及只变物料规格的两种情况。
        when(boms.latestReleasedBom(20L)).thenReturn(Optional.of(21L));
        mockColoredMaterial(7L,9L,"11","31","100cm","蓝色","1.2");
        mockColoredMaterial(8L,9L,"11","32","100cm","绿色","1.2");
        mockColoredMaterial(7L,10L,"12","31","120cm","蓝色","1.5");
        var bothColors = group(PO_A,6);
        bothColors.put("lines",List.of(productSpec("red-m","7","9",6),productSpec("white-m","8","9",4)));
        var largerSize = group(PO_B,3);
        largerSize.put("lines",List.of(productSpec("red-l","7","10",3)));
        var groups=List.of(bothColors,largerSize);
        String blueNarrow = "1:11:31:10", greenNarrow = "1:11:32:10", blueWide = "1:12:31:10";
        var material = service.preview(order,groups,stages,List.of(new Arrangement(blueNarrow,null,List.of(
            batch(EARLY,"customer","30",allocation(PO_A,"7.2"))))),false);
        var rows = new java.util.LinkedHashMap<String,String>();
        material.rows().forEach(row->rows.put(row.key(),row.required()));
        assertEquals(Map.of(blueNarrow,"7.2",greenNarrow,"4.8",blueWide,"4.5"),rows);
        assertEquals(Map.of(blueNarrow,EARLY),material.materialReady());
        assertNull(material.schedules().getFirst().ready());
        assertNull(material.schedules().getLast().ready());
        var capacity = service.estimateCapacity(order,groups,List.of(new Supply(blueNarrow,"30",null)),"priority",List.of());
        assertEquals(List.of(6,0,0),capacity.lines().stream().map(line->line.production()).toList());
        assertEquals(List.of(greenNarrow,blueWide),capacity.shortages().stream().map(row->row.key()).toList());
        // 更换一个成衣尺码的投产量，只改变该尺码对应的物料需求。
        largerSize.put("lines",List.of(productSpec("red-l","7","10",2)));
        var changed = service.preview(order,groups,stages,List.of(),false);
        assertEquals(List.of("7.2","4.8","3"),changed.rows().stream().map(row->row.required()).toList());
        assertNotEquals(material.basis(),changed.basis());
    }

    @Test
    void sharedArrivalBatchValidatesMaterialDateAndSupplyWithoutJoiningInventoryAmounts() {
        when(boms.latestReleasedBom(20L)).thenReturn(Optional.of(21L));
        mockColoredMaterial(7L,9L,"11","31","100cm","蓝色","1");
        mockColoredMaterial(8L,9L,"11","32","100cm","绿色","1");
        var mixedColors=group(PO_A,5);
        mixedColors.put("lines",List.of(productSpec("blue","7","9",5),productSpec("green","8","9",3)));
        String sharedKey="0123456789abcdef0123456789abcdef";
        var blue=new Arrangement("1:11:31:10",null,List.of(new Batch(EARLY,"customer",new BigDecimal("5"),
            List.of(allocation(PO_A,"5")),null,sharedKey)));
        var green=new Arrangement("1:11:32:10",null,List.of(new Batch(EARLY,"customer",new BigDecimal("3"),
            List.of(allocation(PO_A,"3")),null,sharedKey)));
        var preview=service.preview(order,List.of(mixedColors),stages,List.of(blue,green),false);
        assertEquals(List.of("5","3"),preview.rows().stream().map(row->row.required()).toList());
        assertEquals(2,preview.materialReady().size());
        var sameBatchOtherDate=new Arrangement(green.key(),null,List.of(new Batch(MID,"customer",BigDecimal.TEN,
            List.of(allocation(PO_A,"3")),null,sharedKey)));
        assertTrue(assertThrows(ServiceException.class,()->service.preview(order,List.of(mixedColors),stages,
            List.of(blue,sameBatchOtherDate),false)).getMessage().contains("同一到料批次"));
        var duplicate=new Arrangement(blue.key(),null,List.of(blue.batches().getFirst(),blue.batches().getFirst()));
        assertTrue(assertThrows(ServiceException.class,()->service.preview(order,List.of(mixedColors),stages,
            List.of(duplicate),false)).getMessage().contains("重复或无效"));
    }

    private void mockColoredMaterial(Long color,Long size,String variant,String materialColor,String spec,String colorName,String use) {
        when(boms.preview(eq(21L),anyInt(),isNull(),eq(color),eq(size))).thenAnswer(call->{
            // 试算用量按对应色码出数，成衣颜色改配后，物料颜色以 BOM 返回为准。
            var quantity = new BigDecimal(use).multiply(BigDecimal.valueOf(call.<Integer>getArgument(1)));
            return R.ok(Map.of("details",List.of(Map.of("materialId","1","material","同一面料","unitId","10","unit","米",
                "materialVariantId",variant,"materialColorId",materialColor,"materialSpec",spec,"materialColor",colorName,
                "usageType","面布","quantity",quantity.toPlainString())),"gaps",List.of()));
        });
    }

    private static Map<String,Object> productSpec(String lineKey,String color,String size,int production) {
        return Map.of("production",production,"styleId","20","styleName","色码验证款","colorId",color,"sizeId",size,"lineKey",lineKey);
    }

    private List<Map<String,Object>> groups() {
        return List.of(group(PO_A,6),group(PO_B,4));
    }

    private Map<String,Object> group(SourceKey source,int production) {
        var group=new java.util.LinkedHashMap<String,Object>();
        group.put("poNumber",source.poNumber());
        group.put("deliveryIndex",source.deliveryIndex());
        group.put("stages",stages);
        group.put("lines",List.of(Map.of("production",production,"styleId","20","styleName","测试款",
            "colorId","7","sizeId","9","lineKey","test")));
        return group;
    }

    private void mockBom() {
        when(boms.latestReleasedBom(20L)).thenReturn(Optional.of(21L));
        when(boms.preview(eq(21L),anyInt(),isNull(),eq(7L),eq(9L))).thenAnswer(call->{
            String qty=call.getArgument(1).toString();
            return R.ok(Map.of("details",List.of(
                Map.of("materialId","1","material","黑面布","unitId","10","unit","米","usageType","面布","quantity",qty),
                Map.of("materialId","2","material","包装袋","unitId","10","unit","个","usageType","包装","quantity",qty)),"gaps",List.of()));
        });
    }

    private static Allocation allocation(SourceKey target,String quantity) { return new Allocation(target,new BigDecimal(quantity)); }
    private static Batch batch(LocalDate date,String supply,String quantity,Allocation... allocations) {
        return new Batch(date,supply,new BigDecimal(quantity),List.of(allocations),null);
    }

    private void mockUnits(ArrivalUnit... units) {
        when(jdbc.query(contains("FROM inv_material_aux_unit"),ArgumentMatchers.<RowMapper<ArrivalUnit>>any(),eq(1L),eq(10L)))
            .thenReturn(List.of(units));
    }
}
