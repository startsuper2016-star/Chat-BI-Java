package com.glory.data.ai.dto;

import lombok.Data;

@Data
public class ChatRequest {
    private String query;
    private String datasource;
}
