package com.example.ragollama.optimization.api.dto;

import com.example.ragollama.agent.AgentContext;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

import java.util.Map;

@Schema(description = "DTO для запроса на анализ распределенного трейса")
public record TraceAnalysisRequest(
        @Schema(description = "ID запроса (X-Request-ID) для анализа", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank
        String requestId
) {
    public AgentContext toAgentContext() {
        return new AgentContext(Map.of("requestId", this.requestId));
    }
}