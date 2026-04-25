package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record EvaluationModelValidationResponse(
        UUID modelVersionId,
        String status,
        BigDecimal totalWeightPercent,
        List<String> errors,
        List<String> warnings
) {
    public boolean valid() {
        return errors == null || errors.isEmpty();
    }
}
