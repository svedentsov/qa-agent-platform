package com.svedentsov.qa.tms.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для быстрого редактирования тест-кейсов.
 */
public final class QuickEditDto {

    private QuickEditDto() {
    }

    /**
     * Запрос на быстрое редактирование поля.
     */
    public record QuickEditRequest(
            @NotNull(message = "ID тест-кейса обязателен")
            UUID testCaseId,
            @NotBlank(message = "Поле обязательно")
            String field,
            Object newValue
    ) {
    }

    /**
     * Ответ после быстрого редактирования.
     */
    public record QuickEditResponse(
            UUID testCaseId,
            String field,
            Object oldValue,
            Object newValue,
            OffsetDateTime updatedAt
    ) {
    }
}
