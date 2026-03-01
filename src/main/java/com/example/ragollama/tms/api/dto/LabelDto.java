package com.example.ragollama.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для работы с лейблами тест-кейсов.
 */
public final class LabelDto {

    private LabelDto() {
    }

    /**
     * Запрос на создание лейбла.
     */
    public record LabelRequest(
            String name,
            String color,
            String icon,
            String description,
            int priority
    ) {
    }

    /**
     * Ответ с данными лейбла.
     */
    public record LabelResponse(
            UUID id,
            UUID projectId,
            String name,
            String color,
            String icon,
            String description,
            int priority,
            String createdBy,
            OffsetDateTime createdAt
    ) {
    }
}