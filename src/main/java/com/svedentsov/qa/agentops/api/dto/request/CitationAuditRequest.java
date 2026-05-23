package com.svedentsov.qa.agentops.api.dto.request;

import java.time.Instant;
import java.util.UUID;

public record CitationAuditRequest(
        UUID projectId,
        String agentName,
        UUID modelVersionId,
        String environment,
        String scenarioPackageCode,
        String status,
        String reviewerId,
        Instant start,
        Instant end,
        UUID selectedClaimId,
        String query,
        int offset,
        int limit,
        String sort
) {
}
