package com.example.ragollama.tms.api.dto;

import java.util.UUID;

public record GenerateDraftRequest(
        UUID sourceId,
        String assignedTo
) {
}
