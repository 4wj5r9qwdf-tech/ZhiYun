/*
 * 文件版本：1.0.0
 * 文件用途：验证物料需求备货的采购包装取整。
 * 功能目的：保证按整组计划量向上取整后可折回库存单位，并拒绝不明确或无法无损换算的单位。
 * 设计思路：用虚构物料和固定系数直接验证生产算式，无需写入数据库。
 * 实现方法：覆盖整包与非整包、多个单位选择、无可用单位及库存精度不足。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/MaterialDemandPlanService.java；Docs/API/物料需求计划API.md
 * 初始开发人员：待追溯
 * 初始开发时间：待追溯
 * 当前责任人：JY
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
 * 文件用途：验证物料需求备货的采购包装取整。
 * 功能目的：保证按整组计划量向上取整后可折回库存单位，并拒绝不明确或无法无损换算的单位。
 * 设计思路：用虚构物料和固定系数直接验证生产算式，无需写入数据库。
 * 实现方法：覆盖整包与非整包、多个单位选择、无可用单位及库存精度不足。
 * 依赖与引用：RuoYi-Vue-Plus/ruoyi-admin/src/main/java/org/dromara/web/service/MaterialDemandPlanService.java；Docs/API/物料需求计划API.md
 * 当前责任人：JY；AI辅助工具：Codex；最近修改时间：2026-12-11
 * 修改标记：ZY-ERP-20261117-采购单位取整；测试结果见物料需求计划功能任务。
 */
package org.dromara.web.service;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MaterialDemandBackupRoundingTest {
    private final MaterialDemandPlanService service=new MaterialDemandPlanService(null,null);
    private final Map<String,String> box=Map.of("unitId","10","unitName","盒","inventoryFactor","20");
    private final Map<String,String> carton=Map.of("unitId","11","unitName","箱","inventoryFactor","100");

    @Test
    void initialPreparationUsesAnExplicitSystemAuditDescriptionOnlyWhenReasonIsBlank() {
        assertEquals("首次编制：设置加备",MaterialDemandPlanService.initialReason(null,"首次编制：设置加备"));
        assertEquals("首次编制：设置加备",MaterialDemandPlanService.initialReason("  ","首次编制：设置加备"));
        assertEquals("工艺损耗",MaterialDemandPlanService.initialReason(" 工艺损耗 ","首次编制：设置加备"));
    }

    @Test
    void purchaseUnitExtraUsesExactConversionAndBothUnitPrecisions() {
        var roll=Map.<String,Object>of("inventoryFactor","100","unitPlaces","0");
        assertEquals(0,new BigDecimal("200").compareTo(service.convertPurchaseBackup(new BigDecimal("2"),roll,3)));
        assertThrows(ServiceException.class,()->service.convertPurchaseBackup(new BigDecimal("0.5"),roll,3));
        var fractional=Map.<String,Object>of("inventoryFactor","2.5","unitPlaces","2");
        assertEquals(0,new BigDecimal("1.25").compareTo(service.convertPurchaseBackup(new BigDecimal("0.5"),fractional,2)));
        assertThrows(ServiceException.class,()->service.convertPurchaseBackup(new BigDecimal("0.5"),fractional,0));
        assertThrows(ServiceException.class,()->service.convertPurchaseBackup(BigDecimal.ONE,Map.of("inventoryFactor","0"),3));
    }

    @Test
    void roundsWholeDemandAndKeepsExactPackageTotals() {
        var group=group(List.of(box));
        var rounded=service.roundBackup(group,new BigDecimal("2545"),0,null);
        assertEquals("128",rounded.get("purchaseQuantity"));
        assertEquals("2560",rounded.get("roundedQuantity"));
        assertEquals("15",rounded.get("increment"));
        assertEquals("0",service.roundBackup(group,new BigDecimal("2540"),0,null).get("increment"));
    }

    @Test
    void requiresExplicitUnitWhenMoreThanOneIsAvailable() {
        var group=group(List.of(box,carton));
        assertThrows(ServiceException.class,()->service.roundBackup(group,new BigDecimal("2545"),0,null));
        assertEquals("2600",service.roundBackup(group,new BigDecimal("2545"),0,"11").get("roundedQuantity"));
        assertThrows(ServiceException.class,()->service.roundBackup(group,new BigDecimal("2545"),0,"99"));
    }

    @Test
    void rejectsUnavailableUnitsAndImpreciseInventoryConversion() {
        assertThrows(ServiceException.class,()->service.roundBackup(group(List.of()),BigDecimal.ONE,0,null));
        var fractionalBox=Map.of("unitId","12","unitName","包","inventoryFactor","2.5");
        var group=group(List.of(fractionalBox));
        assertThrows(ServiceException.class,()->service.roundBackup(group,new BigDecimal("6"),0,null));
        assertEquals("7.5",service.roundBackup(group,new BigDecimal("6"),1,null).get("roundedQuantity"));
    }

    /** 批量备货默认全按原数量计算。手动勾选后只允许本批内明确指定的物料组取整。 */
    @Test
    void roundsOnlyTheExplicitSubsetWhenEnabled() {
        var groups=List.of("fixed","variable");
        assertEquals(Set.of(),MaterialDemandPlanService.roundingScope(backup(groups,null,List.of("fixed"))));
        assertEquals(Set.of(),MaterialDemandPlanService.roundingScope(backup(groups,false,List.of("fixed"))));
        assertEquals(Set.of("fixed"),MaterialDemandPlanService.roundingScope(backup(groups,true,List.of("fixed"))));
        assertEquals(Set.of(),MaterialDemandPlanService.roundingScope(backup(groups,true,List.of())));
        assertEquals(Set.copyOf(groups),MaterialDemandPlanService.roundingScope(backup(groups,true,null)));
        assertThrows(ServiceException.class,()->MaterialDemandPlanService.roundingScope(backup(groups,true,List.of("outside"))));
    }

    private MaterialDemandPlanService.BackupSetting backup(List<String> groups,Boolean enabled,List<String> roundingGroups) {
        return new MaterialDemandPlanService.BackupSetting(groups,"rate",BigDecimal.ONE,"测试",enabled,null,roundingGroups);
    }

    private Map<String,Object> group(List<Map<String,String>> units) {
        return Map.of("materialCode","TEST","materialName","测试物料","roundingUnits",units);
    }
}
