/*
文件用途：LangChain4j 验证应用启动入口。
功能目的：以项目当前 Spring Boot 版本独立启动一个本地验证服务。
设计思路：独立包扫描范围，避免把原 RuoYi ERP、SnailAI 组件自动装配进验证应用。
实现方法：Spring Boot 应用入口只扫描本验证模块的控制器和配置。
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

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 本地 LangChain4j 验证服务入口。 */
@SpringBootApplication
public class LangChain4jPocApplication {

    public static void main(String[] args) {
        SpringApplication.run(LangChain4jPocApplication.class, args);
    }
}
