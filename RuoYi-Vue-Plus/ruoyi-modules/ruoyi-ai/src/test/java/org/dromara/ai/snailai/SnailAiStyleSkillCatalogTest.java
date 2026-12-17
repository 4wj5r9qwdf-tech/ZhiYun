/*
 * 文件版本：1.0.0
 * 文件用途：验证款式档案 Skill 被 ERP 员工工具发现并读取。
 * 功能目的：验证款式档案 Skill 被 ERP 员工工具发现并读取
 * 设计思路：使用真实技能目录及与员工会话相同的工具回调。
 * 实现方法：核对技能标识、输入 schema 和尺寸规格维护指引。
 * 关键约束：用受控测试输入验证预期结果，测试代码和夹具不能操作真实履约单据。
 * 依赖与引用：SnailAiSkillCatalog、ReadZhiyunSkillTool、款式档案 RuoYi-Vue-Plus/.codex/skills/ruoyi-plus-ai-coding/SKILL.md。维护责任 JY，Codex 辅助，2026-12-16。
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
 * 文件用途：验证款式档案 Skill 被 ERP 员工工具发现并读取。
 * 设计思路：使用真实技能目录及与员工会话相同的工具回调。
 * 实现方法：核对技能标识、输入 schema 和尺寸规格维护指引。
 * 依赖：SnailAiSkillCatalog、ReadZhiyunSkillTool、款式档案 RuoYi-Vue-Plus/.codex/skills/ruoyi-plus-ai-coding/SKILL.md。维护责任 JY，Codex 辅助，2026-12-16。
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
