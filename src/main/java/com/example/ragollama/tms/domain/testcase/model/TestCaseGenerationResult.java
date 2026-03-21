package com.example.ragollama.tms.domain.testcase.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.UUID;

/**
 * Результат генерации тест-кейса из требований.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestCaseGenerationResult(
        String title,
        String type,
        String priority,
        String description,
        String preconditions,
        List<String> steps,
        String expectedResult,
        List<String> tags,
        UUID projectId
) {
    /**
     * Компактный конструктор для обратной совместимости.
     * Позволяет использовать старую сигнатуру: (title, type, steps, expectedResult)
     */
    public TestCaseGenerationResult(String title, String type, List<String> steps, String expectedResult) {
        this(title, type, null, null, null, steps, expectedResult, null, null);
    }

    /**
     * Создаёт минимальный результат с обязательными полями.
     */
    public static TestCaseGenerationResult of(String title, String type, List<String> steps, String expectedResult) {
        return new TestCaseGenerationResult(title, type, null, null, null, steps, expectedResult, null, null);
    }

    /**
     * Создаёт полный результат.
     */
    public static TestCaseGenerationResult full(
            String title,
            String type,
            String priority,
            String description,
            String preconditions,
            List<String> steps,
            String expectedResult,
            List<String> tags,
            UUID projectId) {
        return new TestCaseGenerationResult(title, type, priority, description, preconditions, steps, expectedResult, tags, projectId);
    }
}
