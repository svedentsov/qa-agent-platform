package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Builder
public record EvaluationModelVersionResponse(
        UUID id,
        UUID modelId,
        UUID sourceVersionId,
        String version,
        String status,
        String formula,
        BigDecimal verdictPassThreshold,
        BigDecimal verdictWarnThreshold,
        BigDecimal verdictFailThreshold,
        BigDecimal verdictTargetThreshold,
        BigDecimal verdictExcellentThreshold,
        Map<String, Object> scoringSettings,
        OffsetDateTime publishedAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
