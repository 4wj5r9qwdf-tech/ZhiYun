/*
 * 文件版本：1.0.0
 * 文件用途：回归客户订单目的地快照
 * 功能目的：回归客户订单目的地快照
 * 设计思路：构造已有地址和新请求，调用解析方法检查回显、分级及清空
 * 实现方法：构造已有地址和新请求，调用解析方法检查回显、分级及清空
 * 关键约束：历史地址名称应随订单快照保留
 * 依赖与引用：Docs/功能任务/ZY-ERP-20261113-订单与跟单.md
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
 */
/* 订单目的地的历史名称快照与显式清除规则。 */
package org.dromara.web.controller;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.lang.reflect.Method;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class CustomerOrderDestinationTest {
    private final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    private final CustomerOrderController controller=new CustomerOrderController(jdbc,null,null,null,null,null,null);
    private Object resolve(CustomerOrderController.Place place,Object previous) throws Exception {
        Method m=CustomerOrderController.class.getDeclaredMethod("resolveDestination",CustomerOrderController.Place.class,Object.class);
        m.setAccessible(true);return m.invoke(controller,place,previous);
    }
    @Test void retainsPreviousSnapshotWhenSelectionUnchanged() throws Exception {
        var old=Map.of("countryCode","CN","regionId","1","countryName","中国","regionPath","旧名称","snapshotKey","key");
        assertEquals(old,resolve(new CustomerOrderController.Place("CN","1","不同名称","不同路径","key"),old));
        assertEquals(old,resolve(null,old));
        verifyNoInteractions(jdbc);
    }
    @Test void blankCountryExplicitlyClearsSelection() throws Exception {
        assertNull(resolve(new CustomerOrderController.Place("",null,null,null,null),Map.of("countryCode","CN")));
        verifyNoInteractions(jdbc);
    }
    @Test void batchRemovalPreservesSnapshotByIdentity() throws Exception {
        var first=Map.of("countryCode","CN","regionId","1","countryName","中国","regionPath","老一","snapshotKey","one");
        var second=Map.of("countryCode","CN","regionId","1","countryName","中国","regionPath","老二","snapshotKey","two");
        var old=Map.<String,Object>of("pos",List.of(Map.of("number","PO1","deliveries",List.of(Map.of("destinationRegion",first),Map.of("destinationRegion",second)))));
        var delivery=new LinkedHashMap<String,Object>();delivery.put("destinationRegion",second);
        var po=new LinkedHashMap<String,Object>();po.put("number","PO1");po.put("deliveries",List.of(delivery));
        Method m=CustomerOrderController.class.getDeclaredMethod("applyDestinationSnapshots",List.class,Map.class);m.setAccessible(true);m.invoke(controller,List.of(po),old);
        assertEquals(second,delivery.get("destinationRegion"));
        verifyNoInteractions(jdbc);
    }
    @Test void newSelectionUsesServerNamesRatherThanClientSnapshot() throws Exception {
        when(jdbc.queryForList(contains("FROM sys_country_region"),eq("CN"))).thenReturn(List.of(Map.of("name_zh","中国")));
        when(jdbc.queryForList(contains("WITH RECURSIVE path"),eq(1L),eq("CN"))).thenReturn(List.of(Map.of("path","河北省 / 邢台市","valid",true)));
        var result=(Map<?,?>)resolve(new CustomerOrderController.Place("CN","1","伪造国家","伪造路径",null),null);
        assertEquals("中国",result.get("countryName"));
        assertEquals("河北省 / 邢台市",result.get("regionPath"));
        assertNotNull(result.get("snapshotKey"));
    }
}
