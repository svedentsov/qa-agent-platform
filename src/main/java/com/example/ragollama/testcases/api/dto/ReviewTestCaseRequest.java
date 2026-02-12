package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCaseReview;
import jakarta.validation.constraints.NotNull;

public record ReviewTestCaseRequest(
        @NotNull(message = "Решение обязательно")
        TestCaseReview.ReviewDecision decision,
        String comments
) {
}