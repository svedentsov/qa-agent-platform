package com.svedentsov.qa.agentops.api.dto.request;

import java.util.List;
import java.util.UUID;

public record SignalContractVersionUpsertRequest(
        String version,
        UUID previousVersionId,
        String lifecycleStatus,
        List<SignalContractFieldRequest> fields,
        String changedBy
) {
}
