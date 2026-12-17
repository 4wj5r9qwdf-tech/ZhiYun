/*
 * 文件版本：1.0.0
 * 文件用途：集中校验客户、款式和订单写入的品牌引用
 * 功能目的：集中校验客户、款式和订单写入的品牌引用。
 * 设计思路：新引用限启用品牌；历史引用由各业务单据保留。
 * 实现方法：按品牌主键加共享行锁，串行化引用写入与档案启停、删除。
 * 关键约束：对象标识、业务状态和授权结果以服务端为准，变更不得越过现有业务契约。
 * 依赖与引用：品牌档案迁移、JdbcTemplate。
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
