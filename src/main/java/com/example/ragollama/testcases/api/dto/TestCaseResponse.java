package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestCaseStatus;
import com.example.ragollama.testcases.domain.model.TestType;

import java.time.Instant;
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
        String createdBy,
        Instant createdAt,
        Instant updatedAt,
        String approvedBy,
        Instant approvedAt
) {
}