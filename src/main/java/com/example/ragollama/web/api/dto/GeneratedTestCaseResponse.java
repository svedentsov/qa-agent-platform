package com.example.ragollama.web.api.dto;

import java.util.List;
import java.util.UUID;

/**
 * Ответ с результатами генерации тест-кейсов из файла.
 *
 * @param sourceId      ID созданного источника
 * @param draftId       ID созданного черновика
 * @param fileName      имя исходного файла
 * @param testCases     список сгенерированных тест-кейсов
 * @param totalCount    общее количество тест-кейсов
 * @param positiveCount количество позитивных тестов
 * @param negativeCount количество негативных тестов
 * @param edgeCaseCount количество граничных тестов
 */
public record GeneratedTestCaseResponse(
        UUID sourceId,
        UUID draftId,
        String fileName,
        List<GeneratedTestCase> testCases,
        int totalCount,
        long positiveCount,
        long negativeCount,
        long edgeCaseCount
) {
    /**
     * Представление сгенерированного тест-кейса.
     *
     * @param title          заголовок тест-кейса
     * @param description    описание
     * @param type           тип теста (POSITIVE, NEGATIVE, EDGE_CASE)
     * @param steps          шаги выполнения
     * @param expectedResult ожидаемый результат
     * @param priority       приоритет (HIGH, MEDIUM, LOW)
     */
    public record GeneratedTestCase(
            String title,
            String description,
            String type,
            List<String> steps,
            String expectedResult,
            String priority
    ) {
    }
}
