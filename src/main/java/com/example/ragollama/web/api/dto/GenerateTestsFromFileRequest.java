package com.example.ragollama.web.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Запрос на генерацию тест-кейсов из загруженного файла.
 *
 * @param fileId            ID файла для генерации тестов
 * @param projectId         ID проекта, в который будут добавлены тест-кейсы
 * @param knowledgePageId   ID страницы базы знаний для связывания (опционально)
 * @param testTypes         типы тестов (POSITIVE, NEGATIVE, EDGE_CASE)
 * @param count             количество тест-кейсов для генерации
 * @param assignedTo        назначенный рецензент
 * @param additionalContext дополнительный контекст для генерации
 */
public record GenerateTestsFromFileRequest(
        UUID fileId,
        UUID projectId,
        UUID knowledgePageId,
        List<String> testTypes,
        Integer count,
        String assignedTo,
        String additionalContext
) {
    public GenerateTestsFromFileRequest {
        // Значения по умолчанию
        if (testTypes == null || testTypes.isEmpty()) {
            testTypes = List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");
        }
        if (count == null || count <= 0) {
            count = 5;
        }
        if (assignedTo == null || assignedTo.isBlank()) {
            assignedTo = "system";
        }
        if (additionalContext == null) {
            additionalContext = "";
        }
    }
}
