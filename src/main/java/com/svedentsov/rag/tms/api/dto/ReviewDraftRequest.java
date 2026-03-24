package com.svedentsov.rag.tms.api.dto;

import com.svedentsov.rag.tms.domain.testcase.entity.ChecklistDraft;
import jakarta.validation.constraints.NotNull;

public record ReviewDraftRequest(
        @NotNull(message = "Решение обязательно")
        ChecklistDraft.DraftStatus decision,
        String comments
) {
}