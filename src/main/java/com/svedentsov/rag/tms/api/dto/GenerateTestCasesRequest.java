package com.svedentsov.rag.tms.api.dto;

import java.util.UUID;

public record GenerateTestCasesRequest(
        UUID draftId,
        String assignedTo
) {
}
