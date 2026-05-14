package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Builder
public record NormalizationWorkbenchSaveRequest(
        UUID modelVersionId,
        UUID projectId,
        Integer distributionDays,
        String updatedBy,
        List<MetricRulePatch> rules
) {

    @Builder
    public record MetricRulePatch(
            UUID ruleId,
            BigDecimal minValue,
            BigDecimal targetValue,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            BigDecimal weightPercent,
            Boolean normalizationEnabled,
            String normalizationOverride
    ) {
    }
}
