package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.time.OffsetDateTime;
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
        String assignedTo,
        OffsetDateTime dueAt,
        String lastComment,
        Map<String, Object> actualImpact,
        String status
) {
}
