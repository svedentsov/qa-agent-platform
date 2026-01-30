package com.example.ragollama.agent.accessibility.api.dto;

import com.example.ragollama.agent.accessibility.model.AccessibilityReport;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "DTO ответа с результатами аудита доступности")
public record AccessibilityAuditResponse(
        @Schema(description = "Финальный отчет об аудите с рекомендациями и техническими деталями.")
        AccessibilityReport report
) {
}
