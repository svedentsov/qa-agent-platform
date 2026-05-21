package com.svedentsov.qa.agentops.api.dto.request;

import java.util.List;
import java.util.UUID;

public record SignalContractFieldRequest(
        String fieldPath,
        String fieldName,
        String parentPath,
        String jsonType,
        String format,
        Boolean required,
        Boolean nullable,
        List<String> enumValues,
        String description,
        UUID sourceSignalId,
        String sourceSignalCode,
        Integer sortOrder
) {
}
