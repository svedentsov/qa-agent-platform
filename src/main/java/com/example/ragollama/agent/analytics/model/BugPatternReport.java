package com.example.ragollama.agent.analytics.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Отчет об обнаруженных системных паттернах багов")
@JsonIgnoreProperties(ignoreUnknown = true)
public record BugPatternReport(
        List<BugPattern> patterns
) {
}
