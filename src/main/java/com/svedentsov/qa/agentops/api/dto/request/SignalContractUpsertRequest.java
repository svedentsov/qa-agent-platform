package com.svedentsov.qa.agentops.api.dto.request;

import java.util.UUID;

public record SignalContractUpsertRequest(
        String code,
        String displayName,
        String description,
        UUID sourceId,
        String owner,
        String domain,
        String status,
        String changedBy
) {
}
