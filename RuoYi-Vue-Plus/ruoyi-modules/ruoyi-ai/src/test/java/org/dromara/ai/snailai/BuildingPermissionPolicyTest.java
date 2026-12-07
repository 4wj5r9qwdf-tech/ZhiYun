/*
 * 文件用途：验证建筑详情的智能体权限边界。
 * 功能目的：确保只读角色可以使用详情工具，未授权角色无法通过描述中的权限码绕过过滤。
 * 设计思路：构造与运行时工具相同的名称和描述，分别验证查看、旧查询、无权限及其他模块权限。
 * 实现方法：调用 SnailAiMcpToolPolicy 的实际过滤入口，不连接外部服务。
 * 依赖与引用：SnailAiMcpToolPolicy；Docs/API/建筑档案API.md。
 * 当前责任人：JY；最近修改人员：Codex（智能体）；AI辅助工具：Codex。
 * 最近修改时间：2026-12-01；测试时间：2026-12-01；测试人员：Codex（开发自测）。
 * 测试状态：1 项通过；覆盖权限过滤，不代表认证 MCP 调用或用户验收通过。
 */
package org.dromara.ai.snailai;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildingPermissionPolicyTest {
    @Test
    void detailAcceptsEitherBuildingReadPermissionButRejectsOthers() {
        ToolDefinition definition = ToolDefinition.builder().name("building_get")
            .description("按ID查询建筑档案，需要 system:building:list 或 system:building:query")
            .inputSchema("{\"type\":\"object\"}").build();
        ToolCallback callback = new ToolCallback() {
            @Override public ToolDefinition getToolDefinition() { return definition; }
            @Override public String call(String input) { return ""; }
        };
        assertTrue(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("system:building:list")));
        assertTrue(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("system:building:query")));
        assertTrue(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("*:*:*")));
        assertFalse(SnailAiMcpToolPolicy.isAllowed(callback, Set.of()));
        assertFalse(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("system:building:edit", "system:company:list")));
    }
}
