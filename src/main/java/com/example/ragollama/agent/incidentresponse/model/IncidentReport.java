package com.example.ragollama.agent.incidentresponse.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Сводный отчет по инциденту в продакшене")
@JsonIgnoreProperties(ignoreUnknown = true)
public record IncidentReport(
        String summary,
        String probableCause,
        List<String> recentDeployments,
        List<String> recommendations
) {
}
