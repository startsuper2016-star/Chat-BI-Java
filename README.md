# chatBI

基于大语言模型的自然语言 / 指标表达式转 SQL 系统，面向制造业指标场景。

## 架构

双数据源架构：Oracle 存储指标配置，MySQL/Doris 存储分析数据。

### 三种 SQL 生成路径

| 路径 | 方式 | 入口 |
|------|------|------|
| LangChain4j Agent | Tool-calling 智能体，可查询表结构、执行 SQL | `/api/chat/` |
| Workflow Engine | 图引擎节点编排 | `/api/chat/workflow` |
| Expression-to-SQL | 指标表达式转 SQL 模板 | `SqlGenerateService` |

### 目录结构

```
src/main/java/com/glory/data/ai/
├── agent/          # LangChain4j Agent 接口和工具
│   └── tool/       # SQL 执行工具（只读）
├── chat/           # REST 控制器
├── service/        # 业务逻辑
├── workflow/       # 图引擎工作流
├── entity/         # Oracle 指标配置实体
├── mapper/         # MyBatis-Plus 映射器
├── dto/            # 请求/响应对象
└── config/         # 配置类
```

## 快速开始

### 环境要求

- JDK 17
- Maven（系统安装，无 wrapper）
- Oracle 和 MySQL/Doris 数据库

### 构建

```bash
mvn clean package -DskipTests
```

### 运行

```bash
mvn spring-boot:run
```

默认端口 6039，dev profile 自动激活。

### 分发包

`mvn package` 会在 `target/` 生成 `ChatBI-*-package.zip` 和 `ChatBI-*-package.tar.gz`：

```
ChatBI-0.0.1-SNAPSHOT/
├── bin/
│   ├── startup.sh      # Linux 启动
│   ├── startup.bat     # Windows 启动
│   └── shutdown.sh     # Linux 停止
├── lib/
│   └── ChatBI.jar
├── conf/
│   ├── application.yml
│   └── prompts/        # LLM Prompt 模板
└── logs/               # 日志输出
```

## 技术栈

- **Spring Boot 3.4** + JDK 17
- **LangChain4j 1.11** + LangGraph4j 1.5
- **MyBatis-Plus** + Dynamic Datasource + Druid
- Oracle + MySQL(Doris) 双数据源