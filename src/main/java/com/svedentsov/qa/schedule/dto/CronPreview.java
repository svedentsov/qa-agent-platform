package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.CronExpressionFormat;

public record CronPreview(
        String originalExpression,
        String normalizedExpression,
        CronExpressionFormat format,
        String humanDescription
) {}
