package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.UUID;

@Builder
public record AgentOpsAlertRuleEnabledRequest(
        boolean active,
        UUID projectId,
        String sourceType,
        UUID sourceRuleId,
        String sourceCode,
        String displayName,
        String actor
) {
}
