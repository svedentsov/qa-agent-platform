package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record AgentOpsAlertsWorkspaceResponse(
        UUID projectId,
        UUID selectedModelVersionId,
        List<RuleSetDto> ruleSets,
        List<AlertRuleRowDto> rules,
        List<EscalationChainDto> escalationChains,
        List<RecentAlertDto> recentAlerts,
        WorkspaceSummaryDto summary,
        List<FacetDto> severities,
        List<FacetDto> statuses,
        List<FacetDto> sourceTypes,
        PageMetaDto pageMeta
) {

    @Builder
    public record RuleSetDto(
            UUID modelId,
            UUID modelVersionId,
            String name,
            String status,
            String profileCode,
            String domainCode,
            boolean selected
    ) {
    }

    @Builder
    public record AlertRuleRowDto(
            UUID id,
            UUID metadataId,
            String sourceType,
            UUID sourceRuleId,
            String sourceCode,
            String displayName,
            String technicalName,
            String description,
            String conditionLabel,
            String severity,
            String routingTarget,
            String ownerTeam,
            boolean confirmationRequired,
            int escalationDelayMinutes,
            UUID escalationChainId,
            List<String> notificationChannels,
            List<String> actionCodes,
            boolean active,
            String status,
            BigDecimal weightPercent,
            int sortOrder,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record EscalationChainDto(
            UUID id,
            String code,
            String name,
            String description,
            UUID projectId,
            UUID modelVersionId,
            String ownerTeam,
            String primaryChannel,
            boolean primary,
            boolean active,
            List<EscalationStepDto> steps,
            OffsetDateTime updatedAt
    ) {
    }

    @Builder
    public record EscalationStepDto(
            UUID id,
            int stepNumber,
            String title,
            String targetType,
            String target,
            int waitMinutes,
            String actionType,
            boolean terminal,
            int sortOrder
    ) {
    }

    @Builder
    public record RecentAlertDto(
            UUID id,
            String alertType,
            String severity,
            UUID projectId,
            UUID modelVersionId,
            UUID scorecardId,
            UUID runId,
            String sourceType,
            UUID sourceRuleId,
            String sourceCode,
            String agentId,
            String agentName,
            String title,
            String message,
            String metricName,
            Double metricValue,
            Double thresholdValue,
            String status,
            String routingTarget,
            String ownerTeam,
            String assignedTo,
            UUID escalationChainId,
            int escalationStepNumber,
            OffsetDateTime nextEscalationAt,
            OffsetDateTime lastEscalatedAt,
            boolean escalationCompleted,
            OffsetDateTime snoozedUntil,
            OffsetDateTime triggeredAt,
            OffsetDateTime acknowledgedAt,
            String acknowledgedBy,
            OffsetDateTime resolvedAt,
            String resolvedBy,
            List<AlertNotificationDto> notifications,
            List<AlertEventActionDto> actions,
            Map<String, Object> details
    ) {
    }

    @Builder
    public record AlertNotificationDto(
            UUID id,
            String channel,
            String recipient,
            String status,
            String errorMessage,
            OffsetDateTime sentAt
    ) {
    }

    @Builder
    public record AlertEventActionDto(
            UUID id,
            String actionType,
            String actionStatus,
            String actor,
            String comment,
            OffsetDateTime createdAt,
            Map<String, Object> details
    ) {
    }

    @Builder
    public record WorkspaceSummaryDto(
            int totalRules,
            int activeRules,
            int criticalRules,
            int escalationChains,
            int activeAlerts,
            int pendingConfirmation
    ) {
    }

    @Builder
    public record FacetDto(
            String value,
            String label,
            long count
    ) {
    }

    @Builder
    public record PageMetaDto(
            int offset,
            int limit,
            int total,
            boolean hasMore
    ) {
    }
}
