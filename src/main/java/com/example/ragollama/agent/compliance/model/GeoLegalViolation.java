package com.example.ragollama.agent.compliance.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Описание одного нарушения гео-специфичных норм")
@JsonIgnoreProperties(ignoreUnknown = true)
record GeoLegalViolation(
        String articleViolated,
        String description,
        String location,
        String recommendation
) {
}
