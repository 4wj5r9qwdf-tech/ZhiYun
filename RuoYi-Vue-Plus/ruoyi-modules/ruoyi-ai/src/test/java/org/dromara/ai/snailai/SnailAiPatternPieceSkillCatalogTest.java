/*
 * 文件用途：验证裁片资料 Skill 可被 ERP 会话技能目录发现并由只读工具按名称读取。
 * 文件版本：1.0.0
 * 功能目的：防止裁片资料 Skill 缺少运行时元数据或无法从正式技能目录按需读取。
 * 设计思路：测试正式 Docs/Skills 目录、SnailAiSkillCatalog 扫描逻辑及 ReadZhiyunSkillTool 入口。
 * 实现方法：从测试工作目录向上定位仓库根目录，发现英文 Skill 标识后调用只读工具并核对正文。
 * 关键约束：只读项目 Skill 文件，不创建会话、不调用外部模型、不改业务数据。
 * 依赖与引用：Docs/Skills/裁片资料/SKILL.md；SnailAiSkillCatalog.java；ReadZhiyunSkillTool.java
 * 初始开发人员：Codex（智能体）
 * 初始开发时间：2026-11-27
 * 当前责任人：JY
 * 最近修改人员：Codex（智能体）
 * AI辅助工具：Codex（智能体）
 * 最近修改时间：2026-11-29
 * 修改标记：ZY-ERP-20261127-裁片资料Skill运行时读取核验；ZY-ERP-20261129-记录Skill ToolCallback读取测试与异常处理指引
 * 最近测试时间：2026-11-29
 * 测试人员：Codex（开发自测）
 * 测试状态：Skill ToolCallback 静态读取测试通过，共1项；未创建持久化 SnailAI 会话
 * 测试范围与记录位置：Maven Surefire 报告；裁片资料验收记录见对应功能任务
 */
package org.dromara.ai.snailai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SnailAiPatternPieceSkillCatalogTest {

    @Test
    void discoversAndReadsPatternPieceSkillThroughEmployeeTool() {
        Path skillsDirectory = findProjectRoot().resolve("Docs/Skills");
        SnailAiSkillCatalog catalog = new SnailAiSkillCatalog(skillsDirectory.toString());

        SnailAiSkillCatalog.SkillEntry patternPieceSkill = catalog.list().stream()
            .filter(entry -> "zhiyun-pattern-piece-catalog".equals(entry.name()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("裁片资料 Skill 未出现在 ERP 技能目录中"));

        assertThat(patternPieceSkill.folderName()).isEqualTo("裁片资料");
        assertThat(patternPieceSkill.description()).contains("裁片资料", "自动编码规则");

        ToolCallback callback = ToolCallbacks.from(new ReadZhiyunSkillTool(catalog))[0];
        assertThat(callback.getToolDefinition().name()).isEqualTo("read_zhiyun_skill");
        assertThat(callback.getToolDefinition().inputSchema()).contains("skillName");
        String content = callback.call("{\"skillName\":\"zhiyun-pattern-piece-catalog\"}");

        assertThat(content).contains("# 裁片资料 Skill");
        assertThat(content).contains("pattern_piece_catalog_list");
        assertThat(content).contains("pattern_piece_code_rule_get");
        assertThat(content).contains("异常、空结果与复核", "当前权限范围内未查到", "`403`", "没有批量写工具");
        assertThat(catalog.prompt()).contains("zhiyun-pattern-piece-catalog");
    }

    private Path findProjectRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("Docs/Skills"))) return current;
            current = current.getParent();
        }
        throw new AssertionError("无法从测试目录向上找到正式 Docs/Skills 目录");
    }
}
