package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.util.List;
import java.util.UUID;

@Builder
public record AgentOpsAlertRuleUpsertRequest(
        UUID projectId,
        String sourceType,
        UUID sourceRuleId,
        String sourceCode,
        String displayName,
        String description,
        String conditionLabel,
        String severity,
        String routingTarget,
        Boolean confirmationRequired,
        Integer escalationDelayMinutes,
        UUID escalationChainId,
        String ownerTeam,
        List<String> notificationChannels,
        List<String> actionCodes,
        Boolean active,
        String actor
) {
}
