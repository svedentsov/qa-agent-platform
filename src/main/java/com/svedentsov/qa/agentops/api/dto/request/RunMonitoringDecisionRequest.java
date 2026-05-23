package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record RunMonitoringDecisionRequest(
        UUID projectId,
        String decision,
        String comment,
        BigDecimal score,
        String reviewerId,
        OffsetDateTime reviewedAt,
        String qualityStatus,
        List<String> usedMetricCodes,
        Map<String, Object> provenance,
        String createdBy
) {
}
