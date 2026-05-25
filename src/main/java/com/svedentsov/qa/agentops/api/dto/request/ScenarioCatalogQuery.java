package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record ScenarioCatalogQuery(
        UUID projectId,
        String agentId,
        UUID generationRunId,
        String tab,
        String query,
        String checkType,
        String confidence,
        String duplicates,
        String coverage,
        String cost,
        String requiresManualApproval,
        String sort,
        String direction,
        int page,
        int size
) {
}
