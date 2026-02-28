package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestCaseStatus;
import com.example.ragollama.testcases.domain.model.TestType;

import java.util.List;
import java.util.Map;

public record UpdateTestCaseRequest(
        String title,
        String description,
        TestType type,
        Priority priority,
        TestCaseStatus status,
        String preconditions,
        List<TestCaseStep> steps,
        String expectedResult,
        Map<String, Object> testData
) {
}