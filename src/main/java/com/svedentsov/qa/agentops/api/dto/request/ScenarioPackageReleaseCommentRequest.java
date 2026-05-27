package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record ScenarioPackageReleaseCommentRequest(
        String body,
        String commentType,
        String actor,
        UUID parentCommentId,
        Boolean resolved
) {
}
