package com.svedentsov.qa.tms.api.dto;

import java.util.UUID;

public record GenerateTestCasesRequest(
        UUID draftId,
        String assignedTo
) {
}
