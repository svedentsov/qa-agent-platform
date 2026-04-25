package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record EvaluationModelRequest(
        UUID projectId,
        String name,
        String description,
        String createdBy
) {
}
