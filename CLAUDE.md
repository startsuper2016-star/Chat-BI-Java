# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

chatBI is a Spring Boot application that uses LLM to convert natural language / metric expressions into SQL queries. It targets manufacturing metrics scenarios with a dual-database architecture: Oracle for metric configuration, MySQL/Doris for analytics data.

## Build & Run

Requires system-installed Maven (no wrapper included) and Java 17.

```bash
mvn clean package          # Build
mvn spring-boot:run        # Run (port 6039, dev profile active by default)
mvn test                   # Test (single context-load test, requires DB connectivity)
```

## Architecture

### Three SQL Generation Paths

**Path A — LangChain4j Agent** (`ChatService` + `SqlAgent`)
- Tool-calling agent with 3 tools: `queryAllTables`, `queryTableSchema`, `executeSql`
- SSE streaming + synchronous modes via `/api/chat/`

**Path B — Workflow Engine** (`WorkflowEngine` + `WorkflowGraphBuilder`)
- Graph-based node execution: START → LLM/SQL_GENERATE → END
- Each node has SSE message callbacks, used via `/api/chat/workflow`

**Path C — Expression-to-SQL** (`SqlGenerateService`)
- Manufacturing metric-focused: reads rules from Oracle, builds M-Schema from Doris, calls LLM
- Multi-step prompt chain: system → rules → schema → user question
- Validates LLM output (JSON format, placeholder correctness, table/column existence) with retry
- Returns SQL templates with `${TB_variable}.column` (字段), `${variable}` (常量), `${TB_variable}` (表引用) placeholders

### Multi-Datasource Routing

Baomidou Dynamic Datasource with `@DS("mysql")` / `@DS("oracle")` annotations at the service/mapper method level. The "mysql" datasource actually connects to Apache Doris (port 9030, MySQL-compatible protocol).

### Prompt Templates

Located in `src/main/resources/prompts/` as `.txt` files with `${variable}` substitution. Loaded and cached by `PromptTemplateService` using `ConcurrentHashMap`.

### Key Packages

| Package | Responsibility |
|---------|---------------|
| `agent/` + `agent/tool/` | LangChain4j agent interface and SQL-execution tools |
| `chat/` | REST controllers for chat and expression-to-SQL |
| `service/` | Business logic — chat orchestration, schema introspection, SQL generation |
| `workflow/` | Graph-based workflow engine with node/state abstractions |
| `entity/` + `mapper/` | Oracle metric config entities and MyBatis-Plus mappers |
| `dto/` | Request/response DTOs |
| `config/` | AI model properties, MyBatis-Plus pagination |

## Conventions

- All mappers use annotation-based SQL (`@Select`), no XML mapper files
- `ExecuteSqlQueryTool` enforces SELECT-only queries for safety
- LLM calls use low temperature (0.1) optimized for SQL generation
- Oracle-specific SQL (`ROWNUM <=`) in `YmsMetrRuleConfService` and `YmsMetrParaValConfService`
- Unified API responses via `Result.java` wrapper
