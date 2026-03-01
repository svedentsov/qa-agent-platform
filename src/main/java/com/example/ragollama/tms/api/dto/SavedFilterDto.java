package com.example.ragollama.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для работы с сохранёнными фильтрами.
 */
public final class SavedFilterDto {

    private SavedFilterDto() {
    }

    /**
     * Запрос на создание фильтра.
     */
    public record SavedFilterRequest(
            UUID projectId,
            String name,
            String description,
            Map<String, Object> filterConfig,
            boolean isPublic
    ) {
    }

    /**
     * Ответ с данными фильтра.
     */
    public record SavedFilterResponse(
            UUID id,
            UUID projectId,
            String userId,
            String name,
            String description,
            Map<String, Object> filterConfig,
            boolean isPublic,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }
}