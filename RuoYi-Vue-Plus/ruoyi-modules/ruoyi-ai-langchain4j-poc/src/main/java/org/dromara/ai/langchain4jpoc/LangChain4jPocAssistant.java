/*
文件用途：定义验证用 AI Service 对话契约。
功能目的：展示 LangChain4j 通过 Java 接口和消息注解表达模型角色与输入。
设计思路：由 AI Service 将业务接口代理为模型调用，控制器不直接拼接模型协议。
实现方法：接口使用系统消息说明当前验证范围，方法参数标注为用户消息。
文件版本：1.0.0
关键约束：仅本机验证，禁用业务数据，禁止提交密钥
依赖与引用：RuoYi-Vue-Plus/ruoyi-modules/ruoyi-ai-langchain4j-poc/README.md
初始开发人员：JY
当前责任人：JY
初始开发时间：待追溯
最近修改人员：待确认（Codex 辅助）
最近修改时间：2026-12-19
最近测试时间：2026-12-19
修改标记：ZY-ERP-20261219-独立模型样例
测试人员：Codex 辅助验证
测试状态：本机独立运行，未连接云模型
测试范围与记录位置：RuoYi-Vue-Plus/ruoyi-modules/ruoyi-ai-langchain4j-poc/README.md
责任人与 AI 辅助工具：JY；Codex（智能体）
*/
package org.dromara.ai.langchain4jpoc;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/** 对话接口由 LangChain4j AiServices 在运行时实现。 */
public interface LangChain4jPocAssistant {

    @SystemMessage("你是织云 ERP 的 LangChain4j 技术验证助手。当前样例没有接入 ERP 数据、员工身份、MCP 工具、知识库或对话历史；不得声称读取或修改过这些内容。请用简体中文清楚回答用户问题。")
    String chat(@UserMessage String message);
}
