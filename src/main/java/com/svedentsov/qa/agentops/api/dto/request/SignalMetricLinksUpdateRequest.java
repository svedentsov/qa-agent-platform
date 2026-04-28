package com.svedentsov.qa.agentops.api.dto.request;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record SignalMetricLinksUpdateRequest(
        List<SignalMetricLinkRequest> links,
        String changedBy
) {

    public record SignalMetricLinkRequest(
            UUID metricId,
            String metricCode,
            String role,
            BigDecimal confidence
    ) {
    }
}
