package com.svedentsov.qa.tms.api.dto;

import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseReview;
import jakarta.validation.constraints.NotNull;

public record ReviewTestCaseRequest(
        @NotNull(message = "Решение обязательно")
        TestCaseReview.ReviewDecision decision,
        String comments
) {
}