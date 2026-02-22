package com.example.ragollama.testcases.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Запрос на импорт страницы базы знаний для генерации тест-кейсов
 */
public record ImportFromKnowledgeRequest(
        @NotNull(message = "ID проекта обязательно")
        UUID projectId,

        @NotBlank(message = "ID страницы базы знаний обязателен")
        String knowledgePageId,

        String title,

        String content
) {
}
