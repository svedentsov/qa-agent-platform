package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record AgentOpsAlertDryRunResponse(
        UUID projectId,
        UUID modelVersionId,
        UUID scorecardId,
        UUID runId,
        String agentName,
        int candidateCount,
        List<CandidateAlertDto> candidates
) {

    @Builder
    public record CandidateAlertDto(
            String dedupeKey,
            String alertType,
            String severity,
            String sourceType,
            UUID sourceRuleId,
            String sourceCode,
            String title,
            String message,
            String metricName,
            Double metricValue,
            Double thresholdValue,
            String routingTarget,
            String ownerTeam,
            UUID escalationChainId,
            List<String> notificationChannels,
            List<String> actionCodes,
            Map<String, Object> details
    ) {
    }
}
