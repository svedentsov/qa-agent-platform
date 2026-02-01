package com.example.ragollama.agent.security.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Единый, приоритизированный отчет по безопасности")
@JsonIgnoreProperties(ignoreUnknown = true)
public record UnifiedSecurityReport(
        int overallRiskScore,
        String executiveSummary,
        List<SecurityFinding> prioritizedFindings
) {
}
