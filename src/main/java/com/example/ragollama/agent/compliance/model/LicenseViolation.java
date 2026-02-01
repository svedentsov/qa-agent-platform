package com.example.ragollama.agent.compliance.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одно нарушение лицензионной политики")
@JsonIgnoreProperties(ignoreUnknown = true)
public record LicenseViolation(
        ScannedDependency dependency,
        String violatedPolicyRule,
        String reason
) {
}
