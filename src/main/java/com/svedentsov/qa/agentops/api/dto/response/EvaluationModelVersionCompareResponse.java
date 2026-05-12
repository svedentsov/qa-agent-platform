package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelVersionCompareResponse(
        UUID leftVersionId,
        UUID rightVersionId,
        String leftVersion,
        String rightVersion,
        SummaryDto summary,
        List<DiffItemDto> diffs
) {

    @Builder
    public record SummaryDto(
            int added,
            int removed,
            int changed,
            BigDecimal weightDelta,
            boolean thresholdsChanged,
            boolean scoringSettingsChanged
    ) {
    }

    @Builder
    public record DiffItemDto(
            String scope,
            UUID entityId,
            String entityCode,
            String entityName,
            String field,
            String leftValue,
            String rightValue,
            BigDecimal delta,
            String severity
    ) {
    }
}
