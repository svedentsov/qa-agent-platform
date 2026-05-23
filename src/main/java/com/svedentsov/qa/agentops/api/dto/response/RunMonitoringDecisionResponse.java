package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Builder
public record RunMonitoringDecisionResponse(
        UUID runId,
        String decision,
        BigDecimal score,
        String reviewerId,
        OffsetDateTime reviewedAt,
        String qualityStatus,
        List<String> recordedSignals,
        OffsetDateTime recordedAt,
        String status
) {
}
