/*
文件用途：提供本机验证页面所需的状态查询和单轮对话接口。
功能目的：让开发者直接观察 LangChain4j AI Service 的调用入口和云模型请求结果。
设计思路：接口仅服务本机演示，不接入 ERP 登录、MCP 写工具、审批、审计或生产路由。
实现方法：状态接口报告模型是否已配置；对话接口校验输入长度后调用 LangChain4j AI Service。
关键约束：服务绑定 127.0.0.1；单次输入最多 4000 字符；模型异常返回通用提示，不回显密钥。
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

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 为静态验证页提供最小的对话 HTTP API。 */
@RestController
@RequestMapping("/api/langchain4j")
public class LangChain4jPocController {

    private final ObjectProvider<LangChain4jPocAssistant> assistantProvider;
    private final String modelName;

    public LangChain4jPocController(
        ObjectProvider<LangChain4jPocAssistant> assistantProvider,
        @Value("${langchain4j.open-ai.chat-model.model-name:未配置}") String modelName
    ) {
        this.assistantProvider = assistantProvider;
        this.modelName = modelName;
    }

    /** 返回不包含凭据的本地验证状态，供页面显示是否可以发起云模型调用。 */
    @GetMapping("/status")
    public StatusResponse status() {
        return new StatusResponse(assistantProvider.getIfAvailable() != null, modelName);
    }

    /** 校验单次输入后交给 LangChain4j AI Service 调用已配置的云模型。 */
    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入要发送的内容。");
        }
        String message = request.message().trim();
        if (message.length() > 4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "单次输入不能超过 4000 个字符。");
        }

        LangChain4jPocAssistant assistant = assistantProvider.getIfAvailable();
        if (assistant == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "尚未配置模型 API Key，请查看模块 README。");
        }

        try {
            return new ChatResponse(assistant.chat(message), modelName);
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "云模型调用失败，请检查服务商地址、模型名称、额度和网络。");
        }
    }

    /** 状态返回值不包含任何模型凭据。 */
    public record StatusResponse(boolean configured, String modelName) {
    }

    /** 对话请求只接受当前页面输入的一条文本消息。 */
    public record ChatRequest(String message) {
    }

    /** 对话响应标注本次调用使用的模型配置名。 */
    public record ChatResponse(String answer, String modelName) {
    }
}
