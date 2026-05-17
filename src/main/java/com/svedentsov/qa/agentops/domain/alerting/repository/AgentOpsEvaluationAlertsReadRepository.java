package com.svedentsov.qa.agentops.domain.alerting.repository;

import io.r2dbc.postgresql.codec.Json;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AgentOpsEvaluationAlertsReadRepository {

    Flux<AlertDashboardRow> findAlertRows(
            UUID projectId,
            UUID modelVersionId,
            String severity,
            String domain,
            String agentName,
            String environment,
            String scenarioPackageCode,
            String escalationStage,
            String status,
            String responsible,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            int limit
    );

    Flux<AlertDashboardRow> findRecentAcknowledgements(UUID projectId, UUID modelVersionId, int limit);

    Flux<EscalationStepRow> findEscalationSteps(UUID projectId, UUID modelVersionId);

    Flux<IncidentRow> findRecentIncidents(UUID projectId, UUID modelVersionId, int limit);

    record AlertDashboardRow(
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
            String agentLevel,
            String title,
            String message,
            Json details,
            String metricCode,
            String metricName,
            Double metricValue,
            Double thresholdValue,
            String thresholdLabel,
            String status,
            String routingTarget,
            String ownerTeam,
            String assignedTo,
            UUID escalationChainId,
            String escalationChainName,
            int escalationStepNumber,
            String escalationStepTitle,
            OffsetDateTime nextEscalationAt,
            OffsetDateTime lastEscalatedAt,
            boolean escalationCompleted,
            OffsetDateTime snoozedUntil,
            String dedupeKey,
            boolean confirmationRequired,
            int escalationDelayMinutes,
            String conditionLabel,
            String environment,
            String scenarioPackageCode,
            String scenarioPackageName,
            String domainCode,
            String domainName,
            OffsetDateTime triggeredAt,
            OffsetDateTime acknowledgedAt,
            String acknowledgedBy,
            OffsetDateTime resolvedAt,
            String resolvedBy,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            OffsetDateTime lastActionAt,
            String lastActionType
    ) {
    }

    record EscalationStepRow(
            UUID chainId,
            String chainCode,
            String chainName,
            UUID stepId,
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

    record IncidentRow(
            String incidentKey,
            UUID alertId,
            String severity,
            String status,
            String title,
            String summary,
            String agentName,
            OffsetDateTime openedAt
    ) {
    }
}
