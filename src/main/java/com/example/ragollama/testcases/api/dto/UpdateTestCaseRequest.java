package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCase;
import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.Map;

public record UpdateTestCaseRequest(
        @NotBlank(message = "Название тест-кейса обязательно")
        String title,

        String description,

        TestCase.TestType type,

        TestCase.Priority priority,

        TestCase.TestCaseStatus status,

        String preconditions,

        List<TestCaseStep> steps,

        String expectedResult,

        Map<String, Object> testData,

        List<String> tags
) {
}
