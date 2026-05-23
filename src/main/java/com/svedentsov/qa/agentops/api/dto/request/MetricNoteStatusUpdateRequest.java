package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record MetricNoteStatusUpdateRequest(
        String status,
        String updatedBy
) {
}
