package com.example.ragollama.agent.dashboard.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Агрегированный отчет по качеству Pull Request")
@JsonIgnoreProperties(ignoreUnknown = true)
public record PRReviewReport(
        int overallScore,
        String summary,
        String markdownComment
) {
}
