/*
文件用途：按模型密钥是否配置，创建验证用 LangChain4j AI Service。
功能目的：无云模型凭据时仍可启动和浏览样例；注入凭据后才启用真实模型调用。
设计思路：密钥仅从 Spring 环境属性读取，不在代码、页面或仓库配置中保存。
实现方法：以 api-key 属性作为条件，将 LangChain4j ChatModel 交给 AiServices 生成接口实现。
关键约束：本模块只接受 OpenAI 兼容协议；模型服务商负责处理实际推理请求。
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

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 仅在配置模型 API Key 时注册可调用的 AI Service。 */
@Configuration(proxyBeanMethods = false)
@Conditional(LangChain4jPocAssistantConfiguration.HasKey.class)
public class LangChain4jPocAssistantConfiguration {

    // 环境模板常保留空变量。空白密钥按未配置处理，不向供应商发送请求。
    static final class HasKey implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var key = Binder.get(context.getEnvironment())
                .bind("langchain4j.open-ai.chat-model.api-key", String.class).orElse(null);
            return StringUtils.hasText(key);
        }
    }

    @Bean
    LangChain4jPocAssistant langChain4jPocAssistant(ChatModel chatModel) {
        return AiServices.builder(LangChain4jPocAssistant.class)
            .chatModel(chatModel)
            .build();
    }
}
