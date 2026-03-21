package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record TestCaseResponse(
        UUID id,
        UUID projectId,
        UUID sourceId,
        UUID checklistDraftId,
        String title,
        String description,
        TestType type,
        Priority priority,
        TestCaseStatus status,
        String preconditions,
        List<TestCaseStep> steps,
        String expectedResult,
        Map<String, Object> testData,
        boolean automated,
        UUID automatedTestId,
        Long inputTokens,
        Long outputTokens,
        Long generationDurationMs,
        Integer progress,
        String createdBy,
        OffsetDateTime createdAt,
        String updatedBy,
        OffsetDateTime updatedAt,
        String approvedBy,
        OffsetDateTime approvedAt
) {
}
