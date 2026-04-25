package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.Map;
import java.util.UUID;

@Builder
public record RecommendationRequest(
        UUID projectId,
        String agentName,
        UUID sourceId,
        UUID metricId,
        UUID scorecardId,
        String priority,
        String title,
        String description,
        Map<String, Object> expectedImpact,
        String status
) {
}
