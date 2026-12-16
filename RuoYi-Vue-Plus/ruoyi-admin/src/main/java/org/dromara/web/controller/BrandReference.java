/*
 * 功能目的：集中校验客户、款式和订单写入的品牌引用。
 * 设计思路：新引用限启用品牌；历史引用由各业务单据保留。
 * 实现方法：按品牌主键加共享行锁，串行化引用写入与档案启停、删除。
 * 依赖：品牌档案迁移、JdbcTemplate。
 */
package org.dromara.web.controller;

import java.util.Map;
import org.dromara.common.core.exception.ServiceException;
import org.springframework.jdbc.core.JdbcTemplate;

final class BrandReference {
    private BrandReference() {}

    static Long id(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        try {
            long parsed = Long.parseLong(value.toString());
            if (parsed > 0) return parsed;
        } catch (NumberFormatException ignored) {
            // 统一返回业务提示，避免把数据库类型转换错误暴露给用户。
        }
        throw new ServiceException("品牌编号无效");
    }

    static Map<String,Object> active(JdbcTemplate jdbc, Long id) {
        var rows = jdbc.queryForList("SELECT id::text AS \"brandId\",name AS \"brandName\" FROM biz_brand WHERE id=? AND status='0' FOR SHARE",id);
        if (rows.isEmpty()) throw new ServiceException("所选品牌不存在或已停用，请重新选择");
        return rows.getFirst();
    }
}
