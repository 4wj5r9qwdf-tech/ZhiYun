/*
 * 文件用途：验证客户订单读取时采用当前款式名称及历史档案缺失时的展示回退。
 * 文件版本：1.0.0
 * 功能目的：确保款式改名后订单显示最新名称，且不改变其他订单字段。
 * 设计思路：以款式 ID 映射和订单明细验证显示层名称替换。
 * 实现方法：覆盖款式存在、档案缺失与 ID 为空。
 * 依赖与引用：CustomerOrderController.java；Docs/功能任务/ZY-ERP-20261113-订单与跟单.md
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * 最近修改时间：2026-11-27
 * 测试状态：目标 Maven 测试执行后记录于任务文档。
 */
package org.dromara.web.controller;

import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CustomerOrderStyleNameTest {
    @Test
    void currentNameReplacesDisplayOnlyAndMissingStyleKeepsSnapshot() {
        var line = new HashMap<String,Object>(Map.of("styleName", "旧名称", "quantity", 12));
        CustomerOrderController.replaceStyleDisplayLabel(line, "styleName", Map.of("3", "001 · 新名称"), 3L);
        assertEquals("001 · 新名称", line.get("styleName"));
        assertEquals(12, line.get("quantity"));
        CustomerOrderController.replaceStyleDisplayLabel(line, "styleName", Map.of(), 3L);
        CustomerOrderController.replaceStyleDisplayLabel(line, "styleName", Map.of(), null);
        assertEquals("001 · 新名称", line.get("styleName"));
    }
}
