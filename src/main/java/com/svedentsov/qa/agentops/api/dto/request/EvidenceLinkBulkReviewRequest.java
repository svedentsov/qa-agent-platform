package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record EvidenceLinkBulkReviewRequest(
        List<UUID> linkIds,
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
