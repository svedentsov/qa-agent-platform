package com.example.ragollama.tms.api.dto;

import java.util.UUID;

public record GenerateTestCasesRequest(
        UUID draftId,
        String assignedTo
) {
}
