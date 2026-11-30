/*
 * 文件用途：为基础资料编码提供按前缀递增的历史查询。
 * 功能目的：保留已保存编码的历史，避免删除、修改或改变补零位数后重复生成序号。
 * 设计思路：档案写入触发器持久保留编码，按资料范围及完整前缀计算最大数字后缀。
 * 实现方法：保存前按资料范围加事务锁，建议编码只读查询；历史与档案在同一事务提交。
 * 依赖与引用：sql/基础资料编码历史_20261127.sql；Docs/规划/系统与流程/系统需求规划.md。
 * 当前责任人：JY；AI辅助工具：Codex；最近修改时间：2026-11-27。
 */
package org.dromara.web.service;

import org.springframework.jdbc.core.JdbcTemplate;
import java.math.BigInteger;

/** 基础资料编码范围内的历史流水；业务单号不使用此服务。 */
public final class FoundationCodeHistory {
    private FoundationCodeHistory() {}

    /** 与档案写入触发器使用同一事务锁，防止手工编码和自动编码并发冲突。 */
    public static void lock(JdbcTemplate jdbc, String scope) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?,0)) IS NULL", Boolean.class, "base-code:" + scope);
    }

    /** 比较数字后缀的数值而非补零后的字符串；超出字段长度时明确报错。 */
    public static String next(JdbcTemplate jdbc, String scope, String prefix, int digits, int maxLength) {
        return next(jdbc, scope, prefix, digits, maxLength, 1);
    }

    /** 起始号只规定首次分配下限，历史最大序号始终优先。 */
    public static String next(JdbcTemplate jdbc, String scope, String prefix, int digits, int maxLength, long start) {
        BigInteger max = BigInteger.valueOf(start - 1);
        for (String code : jdbc.queryForList("SELECT code FROM base_code_history WHERE scope_key=?", String.class, scope)) {
            if (!code.regionMatches(true, 0, prefix, 0, prefix.length())) continue;
            String suffix = code.substring(prefix.length());
            if (suffix.matches("[0-9]+")) max = max.max(new BigInteger(suffix));
        }
        String number = max.add(BigInteger.ONE).toString();
        String result = prefix + "0".repeat(Math.max(0, digits - number.length())) + number;
        if (result.length() > maxLength) throw new IllegalStateException("生成的编码超过字段长度，请调整编码规则");
        return result;
    }
}
