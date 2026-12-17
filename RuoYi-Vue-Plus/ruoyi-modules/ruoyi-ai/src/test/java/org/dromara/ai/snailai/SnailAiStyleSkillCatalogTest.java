/*
 * 文件用途：验证款式档案 Skill 被 ERP 员工工具发现并读取。
 * 设计思路：使用真实技能目录及与员工会话相同的工具回调。
 * 实现方法：核对技能标识、输入 schema 和尺寸规格维护指引。
 * 依赖：SnailAiSkillCatalog、ReadZhiyunSkillTool、款式档案 SKILL.md。维护责任 JY，Codex 辅助，2026-12-16。
 */
package org.dromara.ai.snailai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.support.ToolCallbacks;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SnailAiStyleSkillCatalogTest {
    @Test
    void discoversAndReadsStyleMeasurementsGuidance() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (current != null && !Files.isDirectory(current.resolve("Docs/Skills"))) current = current.getParent();
        assertThat(current).isNotNull();
        var catalog = new SnailAiSkillCatalog(current.resolve("Docs/Skills").toString());
        assertThat(catalog.list()).anyMatch(entry -> entry.name().equals("zhiyun-style-management")
            && entry.description().contains("尺寸规格"));
        var callback = ToolCallbacks.from(new ReadZhiyunSkillTool(catalog))[0];
        assertThat(callback.getToolDefinition().name()).isEqualTo("read_zhiyun_skill");
        assertThat(callback.getToolDefinition().inputSchema()).contains("skillName");
        assertThat(callback.call("{\"skillName\":\"zhiyun-style-management\"}"))
            .contains("measurements", "style_configuration", "style_update", "points: []");
    }
}
