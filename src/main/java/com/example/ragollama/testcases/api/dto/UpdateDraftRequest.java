package com.example.ragollama.testcases.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record UpdateDraftRequest(
        @NotEmpty(message = "Список пунктов не может быть пустым")
        @Valid
        List<DraftItemDto> draftItems,

        String reviewComments
) {
}