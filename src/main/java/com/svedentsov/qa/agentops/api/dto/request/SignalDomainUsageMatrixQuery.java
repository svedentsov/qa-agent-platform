package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record SignalDomainUsageMatrixQuery(
        String query,
        String signalType,
        String status,
        String source,
        String domain,
        Boolean differencesOnly
) {
}
