/* 行政区分级编码：各上级独立计数，并拒绝缺少上级编码的自动发号。 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdministrativeRegionCodeTest {
    private final AdministrativeRegionController.CodeRule rule=new AdministrativeRegionController.CodeRule(true,"",2,1);
    @Test void rootsAndChildrenUseTheirOwnHistory() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(),eq(String.class),eq("administrative-region:CN:root"))).thenReturn(List.of("CN01"));
        when(jdbc.queryForList(anyString(),eq(String.class),eq("administrative-region:CN:10"))).thenReturn(List.of("CN0101"));
        when(jdbc.queryForList(contains("FOR UPDATE"),eq(10L))).thenReturn(List.of(Map.of("countryCode","CN","status","0","code","CN01")));
        when(jdbc.queryForObject(contains("FROM base_code_history"),eq(Boolean.class),any(),any(),any(),any())).thenReturn(false);
        var controller=new AdministrativeRegionController(jdbc);
        assertEquals("CN02",controller.nextRegionCode(new AdministrativeRegionController.Input("CN",null,"河南",null),rule));
        assertEquals("CN0102",controller.nextRegionCode(new AdministrativeRegionController.Input("CN",10L,"新市",null),rule));
    }
    @Test void missingParentCodeIsRejected() {
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForList(contains("FOR UPDATE"),eq(10L))).thenReturn(List.of(Map.of("countryCode","CN","status","0")));
        assertThrows(ServiceException.class,()->new AdministrativeRegionController(jdbc).nextRegionCode(new AdministrativeRegionController.Input("CN",10L,"新市",null),rule));
    }
}
