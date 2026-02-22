package com.example.ragollama.testcases.api.dto;

import java.util.UUID;

public record GenerateTestCasesRequest(
        UUID draftId,
        String assignedTo
) {
}
