package com.svedentsov.rag.agent.accessibility.api.dto;

import com.svedentsov.rag.agent.accessibility.model.AccessibilityReport;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "DTO ответа с результатами аудита доступности")
public record AccessibilityAuditResponse(
        @Schema(description = "Финальный отчет об аудите с рекомендациями и техническими деталями.")
        AccessibilityReport report
) {
}
