/*
 * 文件版本：1.0.0
 * 文件用途：为订单、品牌及投产数据库测试准备资料
 * 功能目的：让订单、品牌和投产数据库回归可从初始化的新库直接运行。
 * 设计思路：按业务员、公司、客户、已审核订单建立专用记录
 * 实现方法：按业务员、公司、客户、已审核订单建立专用记录
 * 关键约束：调用方须在回滚事务中创建测试数据
 * 依赖与引用：PostgreSQL 主建表与业务职责迁移。JY（Codex 辅助），2026-12-17。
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
 * 功能目的：让订单、品牌和投产数据库回归可从初始化的新库直接运行。
 * 实现方法：调用者在回滚事务内创建隔离的人员、公司、客户及订单记录。
 * 依赖：PostgreSQL 主建表与业务职责迁移。JY（Codex 辅助），2026-12-17。
 */
package org.dromara.web.controller;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import org.springframework.jdbc.core.JdbcTemplate;

final class OrderTestFixtures {
    private OrderTestFixtures() {}

    static long salesperson(JdbcTemplate jdbc) {
        long id = IdWorker.getId();
        jdbc.update("""
            INSERT INTO sys_user(user_id,user_name,nick_name,status,del_flag)
            VALUES (?,?,'【测试】业务员','0','0')
            """, id, "qa-" + id);
        jdbc.update("INSERT INTO sys_user_business_duty(user_id,duty_code) VALUES (?,'SALES')", id);
        return id;
    }

    static long company(JdbcTemplate jdbc) {
        long id = IdWorker.getId();
        jdbc.update("INSERT INTO sys_company(company_id,company_name) VALUES (?,?)", id, "【测试】公司 " + id);
        return id;
    }

    static long approvedOrder(JdbcTemplate jdbc) {
        long sales = salesperson(jdbc);
        long customer = jdbc.queryForObject("""
            INSERT INTO customer_master(customer_name,sales_representative_id)
            VALUES ('【测试】客户',?) RETURNING customer_id
            """, Long.class, sales);
        return jdbc.queryForObject("""
            INSERT INTO biz_customer_order(order_no,customer_id,company_id,sales_id,created_by,status,document)
            VALUES (?,?,?,?,?,'approved','{}') RETURNING id
            """, Long.class, "QA-" + sales, customer, company(jdbc), sales, sales);
    }
}
