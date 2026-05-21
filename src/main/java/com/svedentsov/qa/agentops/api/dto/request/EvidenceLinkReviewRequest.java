package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.Map;

@Builder
public record EvidenceLinkReviewRequest(
        String relationStatus,
        Boolean verified,
        BigDecimal coveragePercent,
        String reviewerId,
        String reviewerNote,
        String reviewerReason,
        String owner,
        Map<String, Object> metadata
) {
}
