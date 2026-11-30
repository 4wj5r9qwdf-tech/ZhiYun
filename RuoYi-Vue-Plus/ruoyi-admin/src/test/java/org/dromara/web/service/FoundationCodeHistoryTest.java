/*
 * 文件用途：验证基础资料前缀编码历史的序号计算。
 * 功能目的：验证切换前缀、补零位数变化和扩位时不回收已用序号。
 * 实现方法：隔离数据库历史查询，对最大数字后缀和字段长度进行断言。
 * 依赖与引用：FoundationCodeHistory；sql/基础资料编码历史_20261127.sql。
 * 当前责任人：JY；AI辅助工具：Codex；最近修改时间：2026-11-27。
 */
package org.dromara.web.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FoundationCodeHistoryTest {
    @Test
    void usesHighestNumericSuffixForEachPrefixAndIgnoresPadding() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), eq("color")))
            .thenReturn(List.of("CLR0015", "CLR7", "ALT0003", "CLR00ABC"));
        assertEquals("CLR016", FoundationCodeHistory.next(jdbc, "color", "CLR", 3, 40));
        assertEquals("ALT0004", FoundationCodeHistory.next(jdbc, "color", "ALT", 4, 40));
        assertEquals("NEW0001", FoundationCodeHistory.next(jdbc, "color", "NEW", 4, 40));
    }

    @Test
    void expandsWidthAndRejectsFieldOverflow() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), eq("size"))).thenReturn(List.of("SZ9999"));
        assertEquals("SZ10000", FoundationCodeHistory.next(jdbc, "size", "SZ", 4, 7));
        assertThrows(IllegalStateException.class, () -> FoundationCodeHistory.next(jdbc, "size", "SZ", 4, 6));
    }

    @Test
    void configurableStartNeverMovesAnExistingPrefixBackwards() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(String.class), eq("part"))).thenReturn(List.of("CP0015", "ALT0007"));
        assertEquals("CP0016", FoundationCodeHistory.next(jdbc, "part", "CP", 4, 20, 3));
        assertEquals("CP0020", FoundationCodeHistory.next(jdbc, "part", "CP", 4, 20, 20));
        assertEquals("NEW0001", FoundationCodeHistory.next(jdbc, "part", "NEW", 4, 20, 1));
        assertEquals("ALT0008", FoundationCodeHistory.next(jdbc, "part", "ALT", 4, 20, 1));
    }
}
