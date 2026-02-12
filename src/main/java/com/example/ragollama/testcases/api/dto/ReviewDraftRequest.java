package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.ChecklistDraft;
import jakarta.validation.constraints.NotNull;

public record ReviewDraftRequest(
        @NotNull(message = "Решение обязательно")
        ChecklistDraft.DraftStatus decision,
        String comments
) {
}