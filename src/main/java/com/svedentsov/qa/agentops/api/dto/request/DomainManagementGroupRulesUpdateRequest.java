package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record DomainManagementGroupRulesUpdateRequest(
        UUID projectId,
        String environment,
        List<EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest> groupRules,
        String updatedBy
) {
}
