package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import java.time.Instant;
import java.util.UUID;

/**
 * DTO HTTP API для предложений изменения памяти, навыков и других runtime-controlled surfaces.
 *
 * <p>Клиент видит метаданные предложения изменений и статус решения, но не получает сырую полезную нагрузку и детали,
 * которые остаются очищенными на границе сервиса.</p>
 */
public final class AgentRuntimeUpdateProposalApiDtos {

    private AgentRuntimeUpdateProposalApiDtos() {
    }

    /**
     * Хранит компактный набор данных Proposal, передаваемый внутри контура HTTP API agent runtime.
     */
    public record Proposal(
            UUID id,
            String proposalType,
            String status,
            String tenantId,
            UUID projectId,
            String workspaceId,
            UUID sessionId,
            UUID sourceExecutionId,
            String sourceAgent,
            String targetRef,
            String summary,
            String rationale,
            Instant createdAt,
            Instant updatedAt,
            Instant decidedAt,
            String decidedBy,
            String decisionReason,
            boolean payloadRedacted,
            boolean detailsRedacted
    ) {
        public static Proposal from(AgentRuntimeUpdateProposal proposal) {
            return new Proposal(
                    proposal.getId(),
                    proposal.getProposalType(),
                    proposal.getStatus(),
                    proposal.getTenantId(),
                    proposal.getProjectId(),
                    proposal.getWorkspaceId(),
                    proposal.getSessionId(),
                    proposal.getSourceExecutionId(),
                    safe(proposal.getSourceAgent()),
                    safe(proposal.getTargetRef()),
                    safe(proposal.getSummary()),
                    safe(proposal.getRationale()),
                    proposal.getCreatedAt(),
                    proposal.getUpdatedAt(),
                    proposal.getDecidedAt(),
                    safe(proposal.getDecidedBy()),
                    safe(proposal.getDecisionReason()),
                    true,
                    true
            );
        }

        private static String safe(String value) {
            return value == null ? null : AgentRuntimeRedactor.redactText(value);
        }
    }

    /**
     * Хранит компактный набор данных Decision Request, передаваемый внутри контура HTTP API agent runtime.
     */
    public record DecisionRequest(
            String actorUserId,
            String actor,
            String comment,
            String reason,
            String rejectionReason
    ) {
    }
}
