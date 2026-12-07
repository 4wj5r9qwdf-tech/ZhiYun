/* 客户订单价格保护：验证只读编辑保留旧价并拒绝未授权变更。 */
package org.dromara.web.controller;

import org.dromara.common.core.exception.ServiceException;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CustomerOrderPriceAccessTest {
    final UUID key=UUID.randomUUID();
    CustomerOrderController.Line line(BigDecimal price, Long style) { return new CustomerOrderController.Line(key,style,2L,3L,null,5,"customer",price); }
    CustomerOrderController.Po po(CustomerOrderController.Line line) { return new CustomerOrderController.Po("PO",null,null,null,null,null,null,List.of(line),List.of(),null); }
    Map<String,Object> before() { return Map.of("document",Map.of("pos",List.of(Map.of("lines",List.of(Map.of("key",key.toString(),"styleId","1","colorId","2","sizeId","3","unitPrice","10.25")))))); }
    @Test void preservesPriceAndRejectsTampering() {
        assertEquals(new BigDecimal("10.25"),CustomerOrderPriceAccess.preserve(List.of(po(line(null,1L))),before(),false).getFirst().lines().getFirst().unitPrice());
        assertThrows(ServiceException.class,()->CustomerOrderPriceAccess.preserve(List.of(po(line(new BigDecimal("3"),1L))),before(),false));
        assertThrows(ServiceException.class,()->CustomerOrderPriceAccess.preserve(List.of(po(line(null,4L))),before(),false));
        assertThrows(ServiceException.class,()->CustomerOrderPriceAccess.preserve(List.of(),before(),false));
    }
    @Test void removesNestedPrices() {
        var line=new LinkedHashMap<String,Object>(); line.put("unitPrice",3); line.put("processingAmount",15); line.put("quantity",5);
        var document=new LinkedHashMap<String,Object>(); document.put("pos",List.of(Map.of("lines",List.of(line))));
        CustomerOrderPriceAccess.strip(document);
        assertFalse(line.containsKey("unitPrice")); assertFalse(line.containsKey("processingAmount")); assertEquals(5,line.get("quantity"));
    }
}
