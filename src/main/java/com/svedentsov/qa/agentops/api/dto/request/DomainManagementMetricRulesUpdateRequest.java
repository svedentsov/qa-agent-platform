package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record DomainManagementMetricRulesUpdateRequest(
        UUID projectId,
        String environment,
        List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> rules,
        String updatedBy
) {
}
