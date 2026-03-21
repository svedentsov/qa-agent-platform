package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseVersion;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;

import java.time.OffsetDateTime;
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
        TestType type,
        Priority priority,
        TestCaseStatus status,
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
        OffsetDateTime changedAt,
        UUID previousVersionId
) {
}