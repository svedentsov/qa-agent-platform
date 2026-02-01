package com.example.ragollama.agent.strategy.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет об анализе рыночных возможностей")
@JsonIgnoreProperties(ignoreUnknown = true)
public record FeatureGapReport(
        String summary,
        List<String> featureGaps,
        String strategicOpportunity
) {
}
