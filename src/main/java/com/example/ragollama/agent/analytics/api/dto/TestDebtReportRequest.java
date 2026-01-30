package com.example.ragollama.agent.analytics.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.Map;

@Schema(description = "DTO для запроса на отчет о тестовом техдолге")
public record TestDebtReportRequest(
) {
    public AgentContext toAgentContext() {
        // Передаем стандартный период анализа в 30 дней
        return new AgentContext(Map.of("days", 30));
    }
}
