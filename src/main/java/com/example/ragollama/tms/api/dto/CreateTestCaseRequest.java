package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CreateTestCaseRequest(
        @NotNull(message = "ID проекта обязательно")
        @JsonProperty("projectId")
        UUID projectId,

        @JsonProperty("sourceId")
        UUID sourceId,  // опционально - может быть null при ручном создании

        @JsonProperty("checklistDraftId")
        UUID checklistDraftId,  // опционально - если создается из черновика

        @NotBlank(message = "Название тест-кейса обязательно")
        String title,

        String description,

        @NotNull(message = "Тип тест-кейса обязателен")
        TestType type,

        Priority priority,  // default MEDIUM

        TestCaseStatus status,  // default DRAFT

        String preconditions,

        List<TestCaseStep> steps,

        String expectedResult,

        Map<String, Object> testData
) {
}