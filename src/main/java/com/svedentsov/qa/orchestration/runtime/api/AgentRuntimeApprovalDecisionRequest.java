package com.svedentsov.qa.orchestration.runtime.api;

/**
 * Входной контракт решения по карточке подтверждения агентского режима.
 */
public record AgentRuntimeApprovalDecisionRequest(
        String actorUserId,
        String actor,
        String comment,
        String reason,
        String rejectionReason
) {
}
