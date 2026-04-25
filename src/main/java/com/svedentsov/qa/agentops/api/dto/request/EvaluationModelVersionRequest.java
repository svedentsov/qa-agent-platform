package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record EvaluationModelVersionRequest(
        String version,
        UUID sourceVersionId,
        String createdBy
) {
}
