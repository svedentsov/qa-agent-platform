package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record SignalCoverageMatrixQuery(
        UUID projectId,
        UUID modelVersionId,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        String environment,
        String profile,
        String agentLevel,
        String agentName,
        String grouping,
        Boolean problemOnly,
        String selectedGapId,
        Integer limit
) {
}
