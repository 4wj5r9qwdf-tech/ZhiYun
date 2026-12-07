/*
 * 文件用途：验证组织架构只读 MCP 工具的员工权限过滤。
 * 功能目的：确保 list 查看权限与历史 query 权限都能读组织详情和管辖信息，其他操作权限不能旁路查看。
 * 设计思路：使用与运行时一致的工具名和权限描述，直接调用智能体工具过滤器。
 * 实现方法：分别检查详情、管辖关系、管辖统计对两种查看权限的 OR 判定及无关权限拒绝。
 * 依赖与引用：SnailAiMcpToolPolicy；Docs/API/组织架构API.md。
 * 最近修改时间：2026-12-01；测试人员：Codex（智能体）。
 * 测试范围：MCP 静态权限过滤，不代表认证会话中的工具发现或真实调用验收。
 * 测试状态：通过（list、历史 query、通配权限允许；无权及仅 add 权限拒绝）。
 */
package org.dromara.ai.snailai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrganizationPermissionPolicyTest {

    @Test
    void organizationReadToolsAcceptEitherCurrentOrLegacyViewPermission() {
        Map<String, String> descriptions = Map.of(
            "org_get", "查询组织详情，需要 system:org:list 或 system:org:query",
            "org_manages_get", "查询组织管辖关系，需要 system:org:list 或 system:org:query",
            "org_manage_counts", "查询管辖统计，需要 system:org:list 或 system:org:query"
        );

        descriptions.forEach((name, description) -> {
            ToolCallback callback = callback(name, description);
            assertTrue(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("system:org:list")), name + " 应允许目录查看权限");
            assertTrue(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("system:org:query")), name + " 应兼容历史详情权限");
            assertTrue(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("*:*:*")), name + " 应允许超级管理员通配");
            assertFalse(SnailAiMcpToolPolicy.isAllowed(callback, Set.of()), name + " 不应匿名可见");
            assertFalse(SnailAiMcpToolPolicy.isAllowed(callback, Set.of("system:org:add")), name + " 不应把新增权限当作查看权限");
            assertTrue(SnailAiMcpToolPolicy.isReadOnlyName(name), name + " 应保持只读工具分类");
        });
    }

    private ToolCallback callback(String name, String description) {
        ToolDefinition definition = ToolDefinition.builder().name(name)
            .description(description).inputSchema("{\"type\":\"object\"}").build();
        return new ToolCallback() {
            @Override public ToolDefinition getToolDefinition() { return definition; }
            @Override public String call(String input) { return ""; }
        };
    }
}
