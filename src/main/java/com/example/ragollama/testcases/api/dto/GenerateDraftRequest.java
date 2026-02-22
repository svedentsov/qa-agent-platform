package com.example.ragollama.testcases.api.dto;

import java.util.UUID;

public record GenerateDraftRequest(
        UUID sourceId,
        String assignedTo
) {
}
