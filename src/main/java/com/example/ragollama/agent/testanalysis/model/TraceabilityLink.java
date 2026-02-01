package com.example.ragollama.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Связь между тестом и требованием")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TraceabilityLink(
        String testName,
        String coveredRequirement,
        String explanation
) {
}
