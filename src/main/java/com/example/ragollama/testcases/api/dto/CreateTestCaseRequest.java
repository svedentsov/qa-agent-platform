package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCase;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CreateTestCaseRequest(
        @NotNull(message = "ID проекта обязательно")
        UUID projectId,

        @NotNull(message = "ID источника обязательно")
        UUID sourceId,

        UUID checklistDraftId,  // опционально - если создается из черновика

        @NotBlank(message = "Название тест-кейса обязательно")
        String title,

        String description,

        @NotNull(message = "Тип тест-кейса обязателен")
        TestCase.TestType type,

        TestCase.Priority priority,  // default MEDIUM

        String preconditions,

        @NotEmpty(message = "Шаги тест-кейса обязательны")
        List<String> steps,

        @NotBlank(message = "Ожидаемый результат обязателен")
        String expectedResult,

        Map<String, Object> testData,

        List<String> tags
) {
}