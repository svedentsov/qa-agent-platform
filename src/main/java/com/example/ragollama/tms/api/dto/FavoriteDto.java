package com.example.ragollama.tms.api.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * DTO для работы с избранными тест-кейсами.
 */
public final class FavoriteDto {

    private FavoriteDto() {
    }

    /**
     * Ответ при добавлении в избранное.
     */
    public record FavoriteResponse(
            UUID id,
            UUID testCaseId,
            String testCaseTitle,
            String userId,
            OffsetDateTime createdAt
    ) {
    }
}