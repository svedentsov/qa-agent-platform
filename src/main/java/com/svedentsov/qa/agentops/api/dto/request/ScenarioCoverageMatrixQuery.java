package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.UUID;

@Builder
public record ScenarioCoverageMatrixQuery(
        UUID projectId,
        UUID modelVersionId,
        OffsetDateTime periodStart,
        OffsetDateTime periodEnd,
        String environment,
        String version,
        String agentLevel,
        String agentGroup,
        String agentName,
        String domain,
        String checkType,
        String tag,
        String risk,
        String grouping,
        Boolean problemOnly,
        String selectedCellId,
        Integer limit
) {
}
