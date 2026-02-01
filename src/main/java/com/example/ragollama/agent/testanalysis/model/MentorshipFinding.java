package com.example.ragollama.agent.testanalysis.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Один пункт в отчете от AI-наставника")
@JsonIgnoreProperties(ignoreUnknown = true)
public record MentorshipFinding(
        String category,
        String principle,
        String explanation,
        String codeSnippet,
        String recommendation
) {
}
