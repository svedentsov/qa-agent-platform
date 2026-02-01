package com.example.ragollama.agent.executive.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Одно унифицированное нарушение политики")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PolicyViolation(
        String sourceAgent,
        String policyArea,
        String severity,
        String description,
        String filePath,
        String recommendation
) {
}
