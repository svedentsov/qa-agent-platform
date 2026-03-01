package com.example.ragollama.tms.api.dto;

import java.util.UUID;

/**
 * DTO для клонирования тест-кейсов.
 */
public final class CloneDto {

    private CloneDto() {
    }

    /**
     * Запрос на клонирование тест-кейса.
     */
    public record CloneRequest(
            UUID sourceTestCaseId,
            String newTitle,
            boolean copyLabels,
            boolean copyAttachments
    ) {
    }

    /**
     * Ответ после клонирования.
     */
    public record CloneResponse(
            UUID originalId,
            UUID clonedId,
            String clonedTitle
    ) {
    }
}