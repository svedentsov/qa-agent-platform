package com.svedentsov.qa.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record GeneratedTestCasesResponse(
        UUID sourceId,
        UUID projectId,
        String generatedByAgent,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<UUID> testCaseIds
) {
}
