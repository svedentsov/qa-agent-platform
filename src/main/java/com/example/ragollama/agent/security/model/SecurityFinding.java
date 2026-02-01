package com.example.ragollama.agent.security.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Стандартизированное описание одной найденной уязвимости")
@JsonIgnoreProperties(ignoreUnknown = true)
public record SecurityFinding(
        String findingId,
        String source,
        String severity,
        String description,
        String location,
        String recommendation
) {
}
