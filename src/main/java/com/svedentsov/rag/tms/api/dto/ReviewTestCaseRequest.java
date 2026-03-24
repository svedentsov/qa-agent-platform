package com.svedentsov.rag.tms.api.dto;

import com.svedentsov.rag.tms.domain.testcase.entity.TestCaseReview;
import jakarta.validation.constraints.NotNull;

public record ReviewTestCaseRequest(
        @NotNull(message = "Решение обязательно")
        TestCaseReview.ReviewDecision decision,
        String comments
) {
}