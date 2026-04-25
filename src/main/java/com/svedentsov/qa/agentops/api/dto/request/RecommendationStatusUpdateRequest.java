package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record RecommendationStatusUpdateRequest(
        String status,
        String assignedTo,
        String comment,
        String updatedBy
) {
}
