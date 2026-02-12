package com.example.ragollama.testcases.api.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record GenerateDraftRequest(
        @NotNull(message = "ID источника обязательно")
        UUID sourceId,
        String assignedTo
) {
}