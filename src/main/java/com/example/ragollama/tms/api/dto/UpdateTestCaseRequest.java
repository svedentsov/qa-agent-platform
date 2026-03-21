package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;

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
