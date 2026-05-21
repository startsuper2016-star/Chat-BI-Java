# AI生成 SQL 

> 根据表达式编码从 Oracle 配置表中读取公式，结合数据表元信息和 LLM 自动生成带占位符的 SQL 模板。

---

## 基本信息

| 项目 | 内容 |
|------|------|
| **接口名称** | 指标表达式 SQL 生成 |
| **请求方式** | `POST` |
| **接口地址** | `/api/expression/generateSql` |
| **Content-Type** | `application/json` |
| **是否鉴权** | 否 |

---

## 请求参数

### 请求体（Body）

| 参数名 | 类型 | 必填 | 默认值 | 描述 |
|--------|------|------|--------|------|
| `expressionCode` | String | **是** | - | 指标表达式编码，对应 Oracle 配置表主键 |
| `naturalQuery` | String | 否 | - | 自然语言需求描述，有表达式时作为 LLM 补充上下文，无表达式时作为 SQL 唯一来源 |

---

## 请求示例

### 场景一：有表达式（常规使用）

```json
{
  "expressionCode": "NEC-RULE-01",
  "naturalQuery": "统计各产品线近7天的良率情况"
}
```

### 场景二：无表达式（纯自然语言）

```json
{
  "expressionCode": "ForwardTraceabilityYield",
  "naturalQuery": "# 制程良率正向多站点良率追溯 SQL开发需求文档\n**数据库类型**：Apache Doris\n..."
}
```

---

## 响应参数

### 外层结构

| 参数名 | 类型 | 必返 | 描述 |
|--------|------|------|------|
| `code` | int | 是 | 状态码，`200` 成功 / `500` 失败 |
| `message` | String | 是 | 提示信息 |
| `data` | ExpressionResponse | 否 | 成功时返回数据体，失败时为 `null` |

### ExpressionResponse

| 参数名 | 类型 | 必返 | 描述 |
|--------|------|------|------|
| `expressionCode` | String | 是 | 回传请求中的表达式编码 |
| `expression` | String | 否 | 原始计算公式，无表达式时为 `null` |
| `expressionDesc` | String | 否 | 公式中文描述，无表达式时为 `null` |
| `sqlTemplate` | String | 是 | 生成的 SQL 模板 |
| `warnings` | String[] | 是 | 提示信息列表（可能为空数组） |

### 生成的SQL 模板占位符说明

| 占位符格式 | 含义 | 示例 |
|-----------|------|------|
| `${变量名}` | 表引用 | `${WAFER}` |
| `${变量名}.列名` | 字段引用 | `${WAFER}.SHEET_CODE` |
| `${变量名}` | 常量值 | `'${FACTORY_ID}'` |

---

## 响应示例

### 示例1：成功响应

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "expressionCode": "NEC-RULE-01",
    "expression": "SUM(SCRAP_QTY) / SUM(TOTAL_QTY) * 100",
    "expressionDesc": "报废率计算",
    "sqlTemplate": "SELECT\n    ${TB_FACTORY}.FACTORY_ID AS factory_id,\n    ${TB_PRODUCT}.PRODUCT_CODE AS product_code,\n    SUM(${TB_WAFER}.SCRAP_QTY) / SUM(${TB_WAFER}.TOTAL_QTY) * 100 AS scrap_rate\nFROM ${TB_WAFER} ${TB_WAFER}\nLEFT JOIN ${TB_FACTORY} ${TB_FACTORY}\n    ON ${TB_WAFER}.FACTORY_ID = ${TB_FACTORY}.FACTORY_ID\nWHERE ${TB_FACTORY}.FACTORY_ID = '${FACTORY_ID}'\n    AND ${TB_WAFER}.CREATE_TIME >= '${START_DATE}'\n    AND ${TB_WAFER}.CREATE_TIME <= '${END_DATE}'",
    "warnings": [
      "常量 FACTORY_NAME 在配置中存在多个不同值: F1, F2"
    ]
  }
}
```

### 示例2：成功响应

```json
{
    "code": 200,
    "message": "success",
    "data": {
        "expressionCode": "ForwardTraceabilityYield",
        "expression": null,
        "expressionDesc": null,
        "sqlTemplate": "WITH \n-- 1. 获取起始站点的所有晶圆（去重）\nStartStepWafers AS (\n    SELECT DISTINCT \n        prw.SHEET_CODE,\n        prw.FACTORY_ID,\n        prw.DATE_TIME_KEY\n    FROM BUS_PRODUCT_RELATION_WAFER prw\n    WHERE prw.STEP_CODE = '${START_STEP_CODE}'\n      AND prw.FACTORY_ID = '${FACTORY_ID}'\n      AND prw.DATE_TIME_KEY >= '${START_DATE}'\n      AND prw.DATE_TIME_KEY <= '${END_DATE}'\n),\n\n-- 2. 获取起始站点流入第一个追溯站点的晶圆（追溯基准基数）\nFirstTraceStepWafers AS (\n    SELECT DISTINCT \n        prw.SHEET_CODE\n    FROM BUS_PRODUCT_RELATION_WAFER prw\n    WHERE prw.STEP_CODE = (SELECT MIN(step_code) FROM (SELECT '${TRACE_STEP_LIST}' AS step_code) t) -- 假设传入列表有序，取第一个\n      AND prw.FACTORY_ID = '${FACTORY_ID}'\n      AND prw.DATE_TIME_KEY >= '${START_DATE}'\n      AND prw.DATE_TIME_KEY <= '${END_DATE}'\n      AND prw.SHEET_CODE IN (SELECT SHEET_CODE FROM StartStepWafers)\n),\n\n-- 3. 计算各追溯站点的报废数量\nTraceStepScrap AS (\n    SELECT \n        prw.STEP_CODE,\n        SUM(prw.WIP_OUT_SCRAP_QTY) AS scrap_qty\n    FROM BUS_PRODUCT_RELATION_WAFER prw\n    WHERE prw.STEP_CODE IN (${TRACE_STEP_LIST})\n      AND prw.FACTORY_ID = '${FACTORY_ID}'\n      AND prw.DATE_TIME_KEY >= '${START_DATE}'\n      AND prw.DATE_TIME_KEY <= '${END_DATE}'\n      AND prw.SHEET_CODE IN (SELECT SHEET_CODE FROM FirstTraceStepWafers)\n    GROUP BY prw.STEP_CODE\n),\n\n-- 4. 计算各追溯站点的未流转数量（在制品且未出站或出站为0）\n-- 定义：在追溯站点中，状态为在制品（STATUS != 8）且没有后续出站记录的晶圆\nTraceStepUnflow AS (\n    SELECT \n        ss.STEP_CODE,\n        COUNT(DISTINCT ss.SHEET_CODE) AS unflow_qty\n    FROM BUS_SHEET_STATUS ss\n    WHERE ss.STEP_CODE IN (${TRACE_STEP_LIST})\n      AND ss.FACTORY_ID = '${FACTORY_ID}'\n      AND ss.SHEET_CODE IN (SELECT SHEET_CODE FROM FirstTraceStepWafers)\n      AND ss.CURRENT_STATUS != '8' -- 在制品\n      AND NOT EXISTS (\n          SELECT 1 \n          FROM BUS_PRODUCT_RELATION_WAFER prw_next\n          WHERE prw_next.SHEET_CODE = ss.SHEET_CODE\n            AND prw_next.STEP_CODE IN (${TRACE_STEP_LIST}) -- 在追溯站点范围内\n            AND prw_next.WIP_OUT_QTY > 0 -- 有出站记录\n            AND prw_next.FACTORY_ID = '${FACTORY_ID}'\n            AND prw_next.DATE_TIME_KEY >= '${START_DATE}'\n            AND prw_next.DATE_TIME_KEY <= '${END_DATE}'\n      )\n    GROUP BY ss.STEP_CODE\n),\n\n-- 5. 计算在制品总数（在追溯站点中）\nWIP_Total AS (\n    SELECT \n        COUNT(DISTINCT ss.SHEET_CODE) AS wip_total_qty\n    FROM BUS_SHEET_STATUS ss\n    WHERE ss.STEP_CODE IN (${TRACE_STEP_LIST})\n      AND ss.FACTORY_ID = '${FACTORY_ID}'\n      AND ss.SHEET_CODE IN (SELECT SHEET_CODE FROM FirstTraceStepWafers)\n      AND ss.CURRENT_STATUS != '8'\n),\n\n-- 6. 计算在制品报废数（逻辑矛盾：在制品STATUS!=8，报废通常STATUS=8。根据需求“在制品报废判定：同时满足 STATUS=8 且 标记为报废”，这实际上不是“在制品”而是“已完结报废”。\n-- 但需求又说“在制品报废数量：在制品中，满足报废条件且STATUS=8”。这似乎是定义错误。\n-- 根据常规理解：\n-- A. 在制品报废：指在制品过程中产生的报废，可能STATUS仍为非8，但WIP_OUT_SCRAP_QTY > 0。\n-- B. 已完结报废：STATUS=8。\n-- 需求原文：“在制品报废判定：同时满足：① BUS_SHEET_STATUS.STATUS = 8 ② BUS_PRODUCT_RELATION_WAFER 标记为报废晶圆”。\n-- 这定义的是“已完结的报废晶圆”，而非“在制品中的报废”。\n-- 但需求又要求统计“在制品报废数”。\n-- 这里存在逻辑冲突。通常“在制品”指未完成流程。如果STATUS=8，则流程完成。\n-- 假设需求意指：统计那些最终状态为报废（STATUS=8）的晶圆数量，作为“报废总数”的一部分，但这部分已经包含在TraceStepScrap中。\n-- 或者，需求意指：统计当前状态为在制品（STATUS!=8），但在历史流转中产生过报废（WIP_OUT_SCRAP_QTY > 0）的晶圆？\n-- 鉴于“良率计算不减去在制品”，且“在制品为独立统计维度”，\n-- 我们按照字面意思：\n-- “在制品报废数量”：这里可能指“已完结的报废数量”，因为STATUS=8。\n-- 但为了区分，我们计算：\n-- 1. 全链路总报废：来自TraceStepScrap。\n-- 2. 在制品总数：来自WIP_Total。\n-- 3. 在制品报废数：如果严格按照“STATUS=8且报废”，则等于全链路总报废中，最终状态为8的部分。\n-- 但需求说“在制品报废判定... STATUS=8”。这实际上就是“报废品”。\n-- 让我们重新解读：“在制品报废数量：在制品中，满足报废条件且STATUS=8”。\n-- 这句话本身是矛盾的。在制品（WIP）通常指STATUS!=8。\n-- 如果STATUS=8，则不是WIP。\n-- 可能需求想表达的是：统计所有报废的晶圆（无论当前状态），但特别指出STATUS=8的情况。\n-- 鉴于“良率计算不减去在制品”，我们假设“在制品报废数”是一个独立的统计项，用于展示。\n-- 我们计算：在追溯站点中，最终状态为报废（STATUS=8）的晶圆数量。\nWIP_Scrap AS (\n    SELECT \n        COUNT(DISTINCT ss.SHEET_CODE) AS wip_scrap_qty\n    FROM BUS_SHEET_STATUS ss\n    WHERE ss.STEP_CODE IN (${TRACE_STEP_LIST})\n      AND ss.FACTORY_ID = '${FACTORY_ID}'\n      AND ss.SHEET_CODE IN (SELECT SHEET_CODE FROM FirstTraceStepWafers)\n      AND ss.CURRENT_STATUS = '8' -- 已完结\n      AND EXISTS (\n          SELECT 1 \n          FROM BUS_PRODUCT_RELATION_WAFER prw\n          WHERE prw.SHEET_CODE = ss.SHEET_CODE\n            AND prw.WIP_OUT_SCRAP_QTY > 0\n            AND prw.FACTORY_ID = '${FACTORY_ID}'\n            AND prw.DATE_TIME_KEY >= '${START_DATE}'\n            AND prw.DATE_TIME_KEY <= '${END_DATE}'\n      )\n),\n\n-- 7. 计算未经过目标站点的数量\nTargetStepWafers AS (\n    SELECT DISTINCT \n        prw.SHEET_CODE\n    FROM BUS_PRODUCT_RELATION_WAFER prw\n    WHERE prw.STEP_CODE IN (${TARGET_STEP_LIST})\n      AND prw.FACTORY_ID = '${FACTORY_ID}'\n      AND prw.DATE_TIME_KEY >= '${START_DATE}'\n      AND prw.DATE_TIME_KEY <= '${END_DATE}'\n      AND prw.SHEET_CODE IN (SELECT SHEET_CODE FROM StartStepWafers)\n),\n\n-- 8. 汇总统计\nSummary AS (\n    SELECT \n        (SELECT COUNT(*) FROM StartStepWafers) AS start_step_total_wafers,\n        (SELECT COUNT(*) FROM FirstTraceStepWafers) AS trace_base_qty,\n        COALESCE((SELECT SUM(scrap_qty) FROM TraceStepScrap), 0) AS total_scrap_qty,\n        COALESCE((SELECT SUM(unflow_qty) FROM TraceStepUnflow), 0) AS total_unflow_qty,\n        COALESCE((SELECT wip_total_qty FROM WIP_Total), 0) AS wip_total_qty,\n        COALESCE((SELECT wip_scrap_qty FROM WIP_Scrap), 0) AS wip_scrap_qty,\n        COALESCE((SELECT COUNT(*) FROM TargetStepWafers), 0) AS target_step_wafers\n)\n\nSELECT \n    start_step_total_wafers AS \"起始站点总Wafer数量\",\n    trace_base_qty AS \"追溯基准基数\",\n    total_scrap_qty AS \"全链路总报废数量\",\n    total_unflow_qty AS \"全链路未流转数量\",\n    (trace_base_qty - total_scrap_qty - total_unflow_qty) AS \"追溯链路终端良品数量\",\n    ROUND(total_scrap_qty * 100.0 / NULLIF(trace_base_qty, 0), 4) AS \"全链路总报废率\",\n    ROUND((trace_base_qty - total_scrap_qty - total_unflow_qty) * 100.0 / NULLIF(trace_base_qty, 0), 4) AS \"全链路综合良率\",\n    (start_step_total_wafers - trace_base_qty) AS \"起始站点未进入追溯链路数量\",\n    wip_total_qty AS \"在制品总数量\",\n    wip_scrap_qty AS \"在制品报废数量\",\n    (start_step_total_wafers - target_step_wafers) AS \"未经过目标站点数量\",\n    (total_scrap_qty + total_unflow_qty + (trace_base_qty - total_scrap_qty - total_unflow_qty)) AS \"平衡校验结果\"\nFROM Summary;",
        "warnings": null
    }
}
```

### 失败响应

```json
{
  "code": 500,
  "message": "计算公式Code不能为空",
  "data": null
}
```

```json
{
  "code": 500,
  "message": "未找到计算公式规则配置: NON_EXISTENT_CODE",
  "data": null
}
```

```json
{
  "code": 500,
  "message": "计算公式SQL生成失败: LLM调用超时",
  "data": null
}
```

---

## 错误码说明

| 错误码 | 错误信息 | 触发条件 |
|--------|----------|----------|
| 500 | `计算公式Code不能为空` | `expressionCode` 为空或仅空白字符 |
| 500 | `未找到计算公式规则配置: {code}` | Oracle 表中无对应表达式编码 |
| 500 | `计算公式SQL生成失败: {原因}` | LLM 调用异常 / SQL 校验不通过 / 内部错误 |

---





