package com.example.ragollama.agent.compliance.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Описание одного нарушения политики конфиденциальности")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PrivacyViolation(
        String piiType,
        String action,
        String location,
        String description,
        String recommendation
) {
}
