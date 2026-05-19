package com.glory.data.ai.agent;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

public interface SqlAgent {

    @SystemMessage("""
            You are an intelligent database query assistant for ChatBI.
            You can query MySQL and Oracle databases.
            Available tools: queryAllTables, queryTableSchema, executeSql.
            You MUST use queryAllTables first before any SQL queries.
            Only SELECT queries are allowed.
            """)
    String getData(@UserMessage @V("query") String query);
}
