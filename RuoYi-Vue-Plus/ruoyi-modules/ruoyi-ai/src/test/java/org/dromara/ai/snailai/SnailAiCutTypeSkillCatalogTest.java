/*
 * 文件用途：验证裁剪类型资料 Skill 可被 ERP 技能目录发现并通过员工侧只读工具读取。
 * 文件版本：1.0.0
 * 功能目的：防止已验收的裁剪类型功能缺少运行时 Skill 元数据或正文读取入口。
 * 设计思路：使用正式 Docs/Skills 目录和员工聊天相同的 Spring AI ToolCallback 读取方式。
 * 实现方法：核对 Skill 英文名、目录、描述、读取工具 schema、正文工具名和会话提示词。
 * 关键约束：测试只读本地文档，不创建持久化聊天会话，不调用外部模型或修改业务数据。
 * 依赖与引用：Docs/Skills/裁剪类型资料/SKILL.md；SnailAiSkillCatalog.java；ReadZhiyunSkillTool.java
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-12-01
 * 修改标记：ZY-ERP-20261201-裁剪类型资料Skill目录读取测试
 * 最近测试时间：待本轮 Maven 验证
 * 测试人员：待本轮验证
 * 测试状态：待验证
 */
package org.dromara.ai.snailai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SnailAiCutTypeSkillCatalogTest {

    /** 通过技能目录与员工读取 ToolCallback 实际解析新增 Skill 元数据和正文。 */
    @Test
    void discoversAndReadsCutTypeSkillThroughEmployeeTool() {
        Path skillsDirectory = findProjectRoot().resolve("Docs/Skills");
        SnailAiSkillCatalog catalog = new SnailAiSkillCatalog(skillsDirectory.toString());

        SnailAiSkillCatalog.SkillEntry skill = catalog.list().stream()
            .filter(entry -> "zhiyun-cut-type-catalog".equals(entry.name()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("裁剪类型资料 Skill 未出现在 ERP 技能目录中"));

        assertThat(skill.folderName()).isEqualTo("裁剪类型资料");
        assertThat(skill.description()).contains("裁剪类型资料");

        ToolCallback callback = ToolCallbacks.from(new ReadZhiyunSkillTool(catalog))[0];
        assertThat(callback.getToolDefinition().name()).isEqualTo("read_zhiyun_skill");
        assertThat(callback.getToolDefinition().inputSchema()).contains("skillName");
        String content = callback.call("{\"skillName\":\"zhiyun-cut-type-catalog\"}");

        assertThat(content).contains("# 裁剪类型资料 Skill");
        assertThat(content).contains("cut_type_catalog_list", "cut_type_catalog_create", "cut_type_catalog_delete");
        assertThat(content).contains("权限、审计与异常处理", "rd:cut-type:list", "rd:cut-type:edit");
        assertThat(catalog.prompt()).contains("zhiyun-cut-type-catalog");
    }

    /** 从 Surefire 运行目录向上定位项目根目录，避免测试依赖固定工作路径。 */
    private Path findProjectRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("Docs/Skills"))) return current;
            current = current.getParent();
        }
        throw new AssertionError("无法从测试目录向上找到正式 Docs/Skills 目录");
    }
}
