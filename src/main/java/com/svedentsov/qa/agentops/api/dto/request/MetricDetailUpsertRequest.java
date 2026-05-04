package com.svedentsov.qa.agentops.api.dto.request;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record MetricDetailUpsertRequest(
        MetricDefinitionUpsertRequest metric,
        List<MetricSourceLinkRequest> sources,
        List<MetricDomainLinkRequest> domains,
        List<MetricProfileLinkRequest> profiles,
        List<MetricThresholdProfileRequest> thresholdProfiles,
        List<MetricScenarioRequest> scenarios,
        String changedBy
) {

    public record MetricSourceLinkRequest(
            UUID sourceId,
            String role,
            BigDecimal confidence
    ) {
    }

    public record MetricDomainLinkRequest(
            String code,
            String name
    ) {
    }

    public record MetricProfileLinkRequest(
            String code,
            String name,
            BigDecimal weightHint,
            Boolean hardGateHint
    ) {
    }

    public record MetricThresholdProfileRequest(
            String profileCode,
            BigDecimal passThreshold,
            BigDecimal warnThreshold,
            BigDecimal failThreshold,
            Boolean hardGate,
            String normalization
    ) {
    }

    public record MetricScenarioRequest(
            String code,
            String name,
            String description,
            Map<String, Object> inputExample,
            Map<String, Object> expectedOutput,
            BigDecimal sampleScore,
            Integer sortOrder
    ) {
    }
}
