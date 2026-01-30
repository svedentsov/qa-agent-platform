package com.example.ragollama.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Результат анализа влияния одного изменения")
@JsonIgnoreProperties(ignoreUnknown = true)
public record CustomerImpactAnalysis(
        String impactedUserGroup,
        String impactArea,
        String severity,
        String summary,
        String recommendation
) {
}
