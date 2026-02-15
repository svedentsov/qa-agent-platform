package com.example.ragollama.testcases.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Ответ на запрос импорта тест-кейсов.
 */
public record ImportTestCasesResponse(
        boolean success,
        int totalProcessed,
        int imported,
        int updated,
        int skipped,
        int failed,
        List<ImportError> errors,
        List<UUID> importedTestCaseIds
) {
    /**
     * Ошибка импорта конкретного тест-кейса.
     */
    public record ImportError(
            int rowNumber,
            String title,
            String errorMessage
    ) {}

    /**
     * Создает успешный ответ.
     */
    public static ImportTestCasesResponse success(int imported, List<UUID> ids) {
        return new ImportTestCasesResponse(
                true, imported, imported, 0, 0, 0,
                List.of(), ids
        );
    }

    /**
     * Создает ответ с ошибками.
     */
    public static ImportTestCasesResponse withErrors(int total, int imported, int failed, List<ImportError> errors, List<UUID> ids) {
        return new ImportTestCasesResponse(
                failed == 0, total, imported, 0, 0, failed,
                errors, ids
        );
    }
}
