<!--
文件用途：本机模型样例说明
功能目的：在 ERP 以外验证单轮对话
设计思路：显式启用独立模块，默认只监听回环
实现方法：使用环境配置、静态页面和独立 REST 服务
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
-->
# 织云 LangChain4j 独立验证模块

这个目录是一个隔离的 Spring Boot Maven 子模块，用来体验 LangChain4j 的代码组织、模型配置和可执行 JAR。它使用织云当前工程的 Java 21、Spring Boot 4.1.2 版本，但没有加入 `ruoyi-admin` 的依赖，也没有替换或修改 SnailAI 的运行链路。在聚合器中通过 langchain4j-poc 配置显式启用。

当前样例只实现“静态对话页 → REST API → LangChain4j AI Service → OpenAI 兼容云模型”这一条链路。ERP 员工身份、权限、MCP 工具、审批、知识库、对话历史、多智能体和语音均未接入；页面也明确标出这个边界。

## 构建

在 `RuoYi-Vue-Plus` 目录运行：

```bash
./mvnw -Plangchain4j-poc -pl ruoyi-modules/ruoyi-ai-langchain4j-poc -am -DskipTests clean package
```

生成的独立可执行包为 `ruoyi-modules/ruoyi-ai-langchain4j-poc/target/ruoyi-ai-langchain4j-poc.jar`。本模块没有 Docker 镜像，也不需要本地大模型运行时；运行需要 Java 21 和云端模型凭据。

## 运行与试聊

通过当前终端环境注入模型配置，不要把 API Key 写进代码或提交到 Git：

```bash
export LANGCHAIN4J_BASE_URL="https://你的模型服务商/v1"
export LANGCHAIN4J_MODEL_NAME="服务商提供的模型名"
export LANGCHAIN4J_OPEN_AI_CHAT_MODEL_API_KEY="你的 API Key"
java -jar ruoyi-modules/ruoyi-ai-langchain4j-poc/target/ruoyi-ai-langchain4j-poc.jar
```

浏览器打开 `http://127.0.0.1:8914/`。默认服务只监听本机回环地址。未设置 API Key 时仍可启动和查看页面，但不能调用模型。可用服务商的兼容接口路径、模型名和额外请求参数需以对应服务商文档为准。

## 依赖版本

模块使用 LangChain4j BOM `1.24.1`。OpenAI 兼容接入和 Spring Boot 4 的 starter 由 BOM 管理；Boot 4 starter 当前版本线为 `1.24.1-beta34`，属于预发布标记，适合本次隔离验证，不作为已批准的生产升级版本。官方文档要求 Boot 4 使用 `-spring-boot4-starter` 后缀。

## 关键代码

- `src/main/java/org/dromara/ai/langchain4jpoc/LangChain4jPocAssistant.java`：AI Service 声明。
- `src/main/java/org/dromara/ai/langchain4jpoc/LangChain4jPocAssistantConfiguration.java`：把模型实现装配到 AI Service。
- `src/main/java/org/dromara/ai/langchain4jpoc/LangChain4jPocController.java`：对话状态和请求入口。
- `src/main/resources/application.yml`：模型网关地址、模型名和本地监听端口；没有密钥。
- `src/main/resources/static/index.html`：独立试聊页。

## 本机回归

不注入凭据，启动独立包。检查首页可访问，状态接口 configured 为 false，空白与超过 4000 字的消息返回 400，合法消息返回 503。不调用外部服务。
