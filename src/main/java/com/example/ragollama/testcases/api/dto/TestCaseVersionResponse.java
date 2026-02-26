package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseVersion;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для ответа с версией тест-кейса.
 * Преобразует Json поля в нативные Java типы для корректной сериализации.
 */
public record TestCaseVersionResponse(
        UUID id,
        UUID testCaseId,
        Integer versionNumber,
        String title,
        String description,
        TestCase.TestType type,
        TestCase.Priority priority,
        TestCase.TestCaseStatus status,
        String preconditions,
        List<TestCaseStep> steps,
        String expectedResult,
        Map<String, Object> testData,
        Boolean automated,
        TestCaseVersion.ChangeType changeType,
        String changeSummary,
        String[] changedFields,
        Map<String, Object> diff,
        String changedBy,
        Instant changedAt,
        UUID previousVersionId
) {
}