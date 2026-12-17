/*
 * 文件版本：1.0.0
 * 文件用途：客户订单金额字段授权与保存保护。
 * 功能目的：统一保护单价、金额及基础信息编辑时的已有价格。
 * 设计思路：服务端持有完整快照，响应按权限过滤，未经授权的价格变更被拒绝。
 * 实现方法：以稳定订单行键关联旧价格，核对款式规格后保留并重新计算金额。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：CustomerOrderController；CustomerOrderApprovalController；Docs/地基/权限与组织树.md。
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
 * 文件用途：客户订单金额字段授权与保存保护。
 * 功能目的：统一保护单价、金额及基础信息编辑时的已有价格。
 * 设计思路：服务端持有完整快照，响应按权限过滤，未经授权的价格变更被拒绝。
 * 实现方法：以稳定订单行键关联旧价格，核对款式规格后保留并重新计算金额。
 * 依赖与引用：CustomerOrderController；CustomerOrderApprovalController；Docs/地基/权限与组织树.md。
 */
package org.dromara.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import org.dromara.common.core.exception.ServiceException;
import java.math.BigDecimal;
import java.util.*;

final class CustomerOrderPriceAccess {
    static final String VIEW = "order:customer-order:price:view";
    static final String EDIT = "order:customer-order:price:edit";
    private CustomerOrderPriceAccess() {}

    /** 递归处理返回副本，覆盖订单、PO 和审批穿透中的价格字段。 */
    static void filter(Object value) {
        if (StpUtil.hasPermission(VIEW)) return;
        strip(value);
    }
    @SuppressWarnings("unchecked")
    static void strip(Object value) {
        if (value instanceof Map<?,?> raw) {
            Map<String,Object> map=(Map<String,Object>)raw;
            if (map.containsKey("unitPrice")) map.remove("unitPrice");
            if (map.containsKey("processingAmount")) map.remove("processingAmount");
            map.values().forEach(CustomerOrderPriceAccess::strip);
        } else if (value instanceof Collection<?> items) items.forEach(CustomerOrderPriceAccess::strip);
    }

    /** 无价格编辑权时，阻止注入价格并按照明细键和规格保留旧价格。 */
    static List<CustomerOrderController.Po> preserve(List<CustomerOrderController.Po> pos, Map<String,Object> before, boolean canEdit) {
        if (canEdit) return pos;
        Map<String,Map<?,?>> old=new HashMap<>();
        if (before.get("document") instanceof Map<?,?> doc && doc.get("pos") instanceof List<?> previous)
            for (Object p:previous) if (p instanceof Map<?,?> po && po.get("lines") instanceof List<?> lines)
                for (Object l:lines) if (l instanceof Map<?,?> line && line.get("key")!=null) old.put(line.get("key").toString(),line);
        Set<String> retained=new HashSet<>();
        List<CustomerOrderController.Po> result=new ArrayList<>();
        for (var po:pos) {
            List<CustomerOrderController.Line> lines=new ArrayList<>();
            for(var line:po.lines()==null?List.<CustomerOrderController.Line>of():po.lines()) {
                String key=Objects.toString(line.key(),""); Map<?,?> prior=old.get(key);
                BigDecimal price=prior==null || prior.get("unitPrice")==null ? null : new BigDecimal(prior.get("unitPrice").toString());
                if(line.unitPrice()!=null && (price==null || line.unitPrice().compareTo(price)!=0)) throw new ServiceException("无权修改客户订单价格");
                if(price!=null && (!Objects.equals(Objects.toString(prior.get("styleId"),""),Objects.toString(line.styleId(),"")) || !Objects.equals(Objects.toString(prior.get("colorId"),""),Objects.toString(line.colorId(),"")) || !Objects.equals(Objects.toString(prior.get("sizeId"),""),Objects.toString(line.sizeId(),"")) || !Objects.equals(Objects.toString(prior.get("setSpecId"),""),Objects.toString(line.setSpecId(),"")))) throw new ServiceException("已定价规格不能在无价格编辑权限时更换");
                if (!retained.add(key)) throw new ServiceException("订单明细标识重复，请重新选择规格");
                lines.add(new CustomerOrderController.Line(line.key(),line.styleId(),line.colorId(),line.sizeId(),line.setSpecId(),line.quantity(),line.supply(),price,line.brandId()));
            }
            result.add(new CustomerOrderController.Po(po.number(),po.date(),po.due(),po.offlineDate(),po.destination(),po.remark(),po.supply(),lines,po.deliveries(),po.destinationRegion()));
        }
        for(var entry:old.entrySet()) if(entry.getValue().get("unitPrice")!=null && !retained.contains(entry.getKey())) throw new ServiceException("移除已定价规格需要价格编辑权限");
        return result;
    }
}
