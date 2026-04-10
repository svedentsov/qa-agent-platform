package com.svedentsov.qa.tms.api.dto;

import com.svedentsov.qa.tms.domain.testcase.entity.ChecklistDraft;
import jakarta.validation.constraints.NotNull;

public record ReviewDraftRequest(
        @NotNull(message = "Решение обязательно")
        ChecklistDraft.DraftStatus decision,
        String comments
) {
}