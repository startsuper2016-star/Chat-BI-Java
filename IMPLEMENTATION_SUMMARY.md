# 实现总结 - 仿照SQLBot的Prompt组装方式

## 主要优化点

### 1. 通过表达式code查询字段配置
- 从表达式中提取字段名
- 通过字段名查询 `YmsMetrParaValConf` 获取字段配置
- 通过字段名查询 `YmsMetrParaConf` 获取字段中文说明

### 2. 整合schema字段信息
- M-Schema格式包含字段中文说明
- 字段类型标记（动态字段/常量字段）
- 表结构信息

### 3. 提示词抽取到模板文件
- `src/main/resources/prompts/sql-generate-system.txt` - SQL生成系统提示词
- `src/main/resources/prompts/sql-generate-rules.txt` - SQL生成规则
- `src/main/resources/prompts/sql-generate-user.txt` - SQL生成用户问题模板
- `src/main/resources/prompts/expression-desc-system.txt` - 表达式描述系统提示词
- `src/main/resources/prompts/expression-desc-rules.txt` - 表达式描述规则
- `src/main/resources/prompts/expression-desc-user.txt` - 表达式描述用户问题模板

## 文件结构

```
src/main/resources/prompts/
├── sql-generate-system.txt      # SQL生成系统提示词
├── sql-generate-rules.txt       # SQL生成规则
├── sql-generate-user.txt        # SQL生成用户问题模板
├── expression-desc-system.txt   # 表达式描述系统提示词
├── expression-desc-rules.txt    # 表达式描述规则
└── expression-desc-user.txt     # 表达式描述用户问题模板
```

## 核心改动

### 1. PromptTemplateService.java
- 加载提示词模板文件
- 渲染模板（替换变量）
- 支持缓存和热更新

### 2. SqlGenerateService.java
- `analyzeExpressionFields()` - 从表达式中提取字段名
- `getFieldDescriptions()` - 通过字段名查询 `YmsMetrParaConf` 获取中文说明
- `buildMSchema()` - 构建M-Schema格式（包含字段中文说明）
- `buildFieldMappings()` - 构建字段映射（${}格式）
- `callLlmWithTemplates()` - 使用模板文件组装消息列表

### 3. ExpressionDescService.java
- 使用相同的字段查询和M-Schema构建逻辑
- 使用模板文件生成自然语言描述

## M-Schema格式（包含字段中文说明）

```
【DB_ID】 metrics_db
【Schema】
# Table: 产量表, 指标数据表
[
(实际产量:varchar, 产量, 动态字段),
(良率值:varchar, 良率, 动态字段)
]

【Constants】
目标产量 = 1000
```

## 消息列表结构（仿照SQLBot）

```java
// 1. SystemMessage → 系统提示词（从模板加载）
messages.add(SystemMessage.from(systemPrompt));

// 2. UserMessage → 规则提示词（从模板加载）
messages.add(UserMessage.from(rulesPrompt));

// 3. AiMessage → "我已掌握所有规则..."
messages.add(AiMessage.from("我已掌握所有SQL生成规则..."));

// 4. UserMessage → 表结构 M-Schema + 字段映射
messages.add(UserMessage.from(schemaPrompt));

// 5. AiMessage → "我已确认数据库信息..."
messages.add(AiMessage.from("我已确认数据库信息..."));

// 6. UserMessage → 用户当前问题（从模板渲染）
messages.add(UserMessage.from(userQuestion));
```

## 字段中文说明查询流程

```java
// 1. 从表达式中提取字段名
String[] tokens = expression.split("[\\s\\+\\-\\*\\/\\(\\)\\,\\>\\<\\=\\!]+");

// 2. 通过字段名查询YmsMetrParaValConf获取字段配置
YmsMetrParaValConf config = configMap.get(upperToken);

// 3. 通过字段名查询YmsMetrParaConf获取字段中文说明
YmsMetrParaConf paraConf = paraConfService.getByCode(fieldCode);

// 4. 在M-Schema中使用中文说明
if (paraConf != null && paraConf.getParaColName() != null) {
    fieldStr.append(", ").append(paraConf.getParaColName());
}
```

## 模板文件示例

### sql-generate-user.txt
```
请根据以下指标计算表达式生成SQL语句：

表达式: ${expression}

要求：
1. 将表达式中的字段名替换为模板化格式（${字段名}或${表名.字段名}）
2. 生成完整的SELECT语句
3. 确保SQL兼容Apache Doris数据库
```

### expression-desc-user.txt
```
请根据以下指标规则配置，生成自然语言描述：

指标规则名称: ${ruleName}
指标规则代码: ${ruleCode}
计算表达式: ${expression}
指标描述: ${ruleDesc}

涉及的字段:
${fieldDesc}

要求：
1. 用简洁的中文描述这个指标的计算逻辑
2. 说明涉及哪些字段和表
3. 如果是动态字段，说明数据来源
4. 用业务人员能理解的语言
```

## API接口

### 1. SQL生成接口
```
POST /api/sql-generate/expression
Content-Type: application/json

{
  "expression": "产量 * 良率",
  "factoryId": "F001",
  "productCode": "P001",
  "stepCode": "S001",
  "metricsId": "M001",
  "metricsRuleId": "R001"
}
```

### 2. 表达式描述接口
```
POST /api/expression/describe
Content-Type: application/json

{
  "expressionCode": "EXP001",
  "factoryId": "F001",
  "productCode": "P001",
  "stepCode": "S001",
  "metricsId": "M001",
  "metricsRuleId": "R001"
}
```

## 编译状态
项目已通过编译，无错误。
