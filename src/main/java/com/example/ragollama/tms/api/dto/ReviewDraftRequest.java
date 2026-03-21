package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.entity.ChecklistDraft;
import jakarta.validation.constraints.NotNull;

public record ReviewDraftRequest(
        @NotNull(message = "Решение обязательно")
        ChecklistDraft.DraftStatus decision,
        String comments
) {
}