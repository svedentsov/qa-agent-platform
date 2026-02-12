package com.example.ragollama.testcases.api.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record GenerateTestCasesRequest(
        @NotNull(message = "ID черновика обязательно")
        UUID draftId,
        String assignedTo
) {
}