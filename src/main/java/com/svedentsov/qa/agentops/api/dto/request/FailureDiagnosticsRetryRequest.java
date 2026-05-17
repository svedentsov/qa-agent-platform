package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

@Builder
public record FailureDiagnosticsRetryRequest(
        String retryFrom,
        String mode,
        String createdBy
) {
}
