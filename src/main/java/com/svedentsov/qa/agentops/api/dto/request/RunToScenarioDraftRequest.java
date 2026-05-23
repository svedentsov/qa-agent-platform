package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@Builder
public record RunToScenarioDraftRequest(
        UUID projectId,
        String packageCode,
        String name,
        String goal,
        String checkType,
        BigDecimal qualityThreshold,
        String promptVersionId,
        String modelId,
        Boolean requireHumanApproval,
        Boolean compareWithBaseline,
        UUID baselineId,
        Map<String, Object> labels,
        String createdBy
) {
}
