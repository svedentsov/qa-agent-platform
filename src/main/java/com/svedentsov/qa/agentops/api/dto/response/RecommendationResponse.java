package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Builder
public record RecommendationResponse(
        UUID id,
        UUID projectId,
        String agentName,
        UUID sourceId,
        UUID metricId,
        UUID scorecardId,
        String priority,
        String title,
        String description,
        Map<String, Object> expectedImpact,
        String status,
        String assignedTo,
        OffsetDateTime dueAt,
        String lastComment,
        OffsetDateTime lastStatusChangedAt,
        OffsetDateTime completedAt,
        Map<String, Object> actualImpact,
        OffsetDateTime closedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
