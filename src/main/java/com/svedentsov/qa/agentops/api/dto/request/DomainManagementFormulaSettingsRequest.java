package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.Map;

@Builder
public record DomainManagementFormulaSettingsRequest(
        String formula,
        BigDecimal verdictPassThreshold,
        BigDecimal verdictWarnThreshold,
        BigDecimal verdictFailThreshold,
        BigDecimal verdictTargetThreshold,
        BigDecimal verdictExcellentThreshold,
        Map<String, Object> normalizationConfig,
        String updatedBy
) {
}
