package com.example.ragollama.tms.domain.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Результат генерации тест-кейса из требований.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TestCaseGenerationResult(
        String title,
        String type,
        List<String> steps,
        String expectedResult
) {
}
