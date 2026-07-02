package com.svedentsov.qa.tms.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * Ответ о принятии черновика в фоновую генерацию тест-кейсов.
 */
@Schema(description = "Ответ о запуске фоновой генерации тест-кейсов из черновика")
public record GenerateTestCasesAcceptedResponse(
        @Schema(description = "Сообщение о запуске фоновой генерации")
        String message,

        @Schema(description = "Идентификатор черновика, для которого запущена генерация")
        String draftId,

        @Schema(description = "Текущий статус фоновой генерации")
        String status
) {

    private static final String STARTED_MESSAGE = "Генерация тест-кейсов запущена";
    private static final String IN_PROGRESS = "IN_PROGRESS";

    public static GenerateTestCasesAcceptedResponse inProgress(UUID draftId) {
        return new GenerateTestCasesAcceptedResponse(STARTED_MESSAGE, draftId.toString(), IN_PROGRESS);
    }
}
