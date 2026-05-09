package com.svedentsov.qa.tms.api.dto;

import java.util.List;
import java.util.UUID;

public record GenerateDraftRequest(
        UUID sourceId,
        String assignedTo,
        List<String> testTypes,
        Integer count,
        String priority,
        String additionalContext
) {
}
