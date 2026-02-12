package com.example.ragollama.testcases.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ImportFromConfluenceRequest(
        @NotNull(message = "ID проекта обязательно")
        UUID projectId,

        @NotBlank(message = "URL страницы Confluence обязателен")
        String confluenceUrl,

        String confluencePageId,

        String title
) {
}