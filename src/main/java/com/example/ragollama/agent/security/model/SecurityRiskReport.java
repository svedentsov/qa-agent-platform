package com.example.ragollama.agent.security.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет об аудите безопасности")
public record SecurityRiskReport(
        List<SecurityFinding> findings
) {
}
