package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.Map;

@Builder
public record RecommendationStatusUpdateRequest(
        String status,
        String assignedTo,
        OffsetDateTime dueAt,
        Map<String, Object> actualImpact,
        String comment,
        String updatedBy
) {
}
