package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.UUID;

@Builder
public record FailureDiagnosticsRetryResponse(
        UUID runId,
        String status,
        UUID scorecardId,
        String diagnosticsPath
) {
}
