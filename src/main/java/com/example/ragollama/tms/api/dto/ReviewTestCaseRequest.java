package com.example.ragollama.tms.api.dto;

import com.example.ragollama.tms.domain.testcase.entity.TestCaseReview;
import jakarta.validation.constraints.NotNull;

public record ReviewTestCaseRequest(
        @NotNull(message = "Решение обязательно")
        TestCaseReview.ReviewDecision decision,
        String comments
) {
}