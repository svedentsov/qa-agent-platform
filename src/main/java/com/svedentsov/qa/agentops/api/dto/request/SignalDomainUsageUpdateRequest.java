package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record SignalDomainUsageUpdateRequest(
        String signalCode,
        String domainCode,
        String usageStatus,
        String overrideReason,
        Integer priority,
        String changedBy
) {
}
