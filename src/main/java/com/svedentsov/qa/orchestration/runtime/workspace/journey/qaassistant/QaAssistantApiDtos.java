package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

public final class QaAssistantApiDtos {

    private QaAssistantApiDtos() {
    }

    public record Scope(
        String tenantId,
        UUID projectId,
        UUID sessionId,
        UUID workspaceId
    ) {
        AssistantScope toDomain() {
            return new AssistantScope(tenantId, projectId, sessionId, workspaceId);
        }
    }

    public record CreateSessionRequest(
        Scope scope,
        QaIntent intent,
        String idempotencyKey,
        Instant requestedAt
    ) {
        CreateSessionCommand toCommand() {
            return new CreateSessionCommand(
                requireScope(scope), intent, idempotencyKey, requestedAt
            );
        }
    }

    public record ShowPlanRequest(
        Scope scope,
        UUID planId,
        QaIntent intent,
        String objective,
        List<ContextClaim> contextClaims,
        String idempotencyKey,
        Instant requestedAt
    ) {
        ShowPlanCommand toCommand() {
            return new ShowPlanCommand(
                requireScope(scope), planId, intent, objective, contextClaims,
                idempotencyKey, requestedAt
            );
        }
    }

    public record AnswerClarificationsRequest(
        Scope scope,
        UUID planId,
        String currentPlanHash,
        List<ClarificationAnswer> answers,
        List<ContextClaim> additionalContextClaims,
        String idempotencyKey,
        Instant requestedAt
    ) {
        AnswerClarificationsCommand toCommand() {
            return new AnswerClarificationsCommand(
                requireScope(scope), planId, currentPlanHash, answers,
                additionalContextClaims, idempotencyKey, requestedAt
            );
        }
    }

    public record StartRunRequest(
        Scope scope,
        UUID runId,
        String planHash,
        boolean executionConfirmed,
        Optional<DangerousRunApprovalClaim> dangerousApproval,
        String idempotencyKey,
        Instant requestedAt
    ) {
        StartRunCommand toCommand() {
            return new StartRunCommand(
                requireScope(scope), runId, planHash, executionConfirmed,
                dangerousApproval, idempotencyKey, requestedAt
            );
        }
    }

    public record SynchronizeRunRequest(
        Scope scope,
        UUID runId,
        String idempotencyKey,
        Instant requestedAt
    ) {
        SynchronizeRunCommand toCommand() {
            return new SynchronizeRunCommand(
                requireScope(scope), runId, idempotencyKey, requestedAt
            );
        }
    }

    public record ApprovalRequestRequest(
        Scope scope,
        UUID approvalId,
        String planHash,
        String idempotencyKey
    ) {
        public QaAssistantApprovalWorkflow.ApprovalRequestCommand toCommand() {
            return new QaAssistantApprovalWorkflow.ApprovalRequestCommand(
                approvalId, requireScope(scope), planHash, idempotencyKey
            );
        }
    }

    public record ApprovalDecisionRequest(
        Scope scope,
        UUID decisionId,
        String planHash,
        String reason,
        String idempotencyKey
    ) {
        public QaAssistantApprovalWorkflow.ApprovalDecisionCommand toCommand(
            UUID approvalId,
            QaAssistantApprovalWorkflow.ApprovalDecision decision
        ) {
            return new QaAssistantApprovalWorkflow.ApprovalDecisionCommand(
                decisionId, approvalId, requireScope(scope), planHash,
                decision, reason, idempotencyKey
            );
        }
    }

    private static AssistantScope requireScope(Scope scope) {
        if (scope == null) {
            throw new IllegalArgumentException("QA_ASSISTANT_SCOPE_REQUIRED");
        }
        return scope.toDomain();
    }
}
