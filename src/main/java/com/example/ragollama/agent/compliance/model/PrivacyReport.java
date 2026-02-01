package com.example.ragollama.agent.compliance.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет о проверке на соответствие политикам конфиденциальности")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PrivacyReport(
        String overallStatus,
        String summary,
        List<PrivacyViolation> violations
) {
}
