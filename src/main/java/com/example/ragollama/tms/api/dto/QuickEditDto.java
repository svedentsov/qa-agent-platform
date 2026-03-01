package com.example.ragollama.tms.api.dto;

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
            UUID testCaseId,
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