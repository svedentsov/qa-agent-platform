package com.example.ragollama.agent.compliance.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о проверке на соответствие гео-специфичным нормам")
@JsonIgnoreProperties(ignoreUnknown = true)
public record GeoLegalReport(
        String jurisdiction,
        String overallStatus,
        String summary,
        List<GeoLegalViolation> violations
) {
}
