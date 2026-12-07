/* 国家地区删除权限与客户引用保护回归测试。 */
package org.dromara.web.controller;
import cn.dev33.satoken.annotation.SaCheckPermission;
import org.dromara.common.core.constant.HttpStatus;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
class CountryRegionDeleteTest {
    @Test void deleteHasSeparatePermission() throws Exception {
        assertArrayEquals(new String[]{"system:country:remove"},CountryRegionController.class.getMethod("delete",String.class).getAnnotation(SaCheckPermission.class).value());
    }
    @Test void customerReferencePreventsDelete() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("FOR UPDATE"),eq("CN"))).thenReturn(List.of(Map.of("name_zh","中国","name_en","China","status","0")));
        when(jdbc.queryForObject(contains("FROM customer_master"),eq(Boolean.class),any(),any(),any(),any(),any(),any())).thenReturn(true);
        var result=new CountryRegionController(jdbc).delete("CN");
        assertEquals(HttpStatus.ERROR,result.getCode());
        verify(jdbc,never()).update(startsWith("UPDATE sys_country_region"),any(),any());
    }
    @Test void childAdministrativeRegionPreventsDelete() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("FOR UPDATE"),eq("CN"))).thenReturn(List.of(Map.of("name_zh","中国","name_en","China","status","0")));
        when(jdbc.queryForObject(contains("FROM customer_master"),eq(Boolean.class),any(),any(),any(),any(),any(),any())).thenReturn(false);
        when(jdbc.queryForObject(contains("to_regclass"),eq(String.class))).thenReturn("sys_administrative_region");
        when(jdbc.queryForObject(contains("FROM sys_administrative_region"),eq(Boolean.class),eq("CN"))).thenReturn(true);
        assertEquals(HttpStatus.ERROR,new CountryRegionController(jdbc).delete("CN").getCode());
        verify(jdbc,never()).update(startsWith("UPDATE sys_country_region"),any(),any());
    }
    @Test void unreferencedCountryIsSoftDeleted() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("FOR UPDATE"),eq("ZZ"))).thenReturn(List.of(Map.of("name_zh","测试地区","name_en","Test","status","0")));
        when(jdbc.queryForObject(contains("FROM customer_master"),eq(Boolean.class),any(),any(),any(),any(),any(),any())).thenReturn(false);
        try (var login=mockStatic(org.dromara.common.satoken.utils.LoginHelper.class); var audit=mockStatic(org.dromara.system.controller.system.BusinessAudit.class)) {
            login.when(org.dromara.common.satoken.utils.LoginHelper::getUserId).thenReturn(1L);
            assertEquals(HttpStatus.SUCCESS,new CountryRegionController(jdbc).delete("ZZ").getCode());
            verify(jdbc).update(contains("SET del_flag='1'"),eq(1L),eq("ZZ"));
        }
    }
}
