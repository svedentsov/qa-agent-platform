package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import java.time.Instant;
import java.util.Map;

/**
 * Внешний результат операции подтверждения или отклонения вместе с выполненным наблюдением.
 */
public record AgentRuntimeApprovalDecisionResult(
        String id,
        String actionToApprove,
        String approver,
        String context,
        ApprovalStatus status,
        Instant createdAt,
        Instant expiresAt,
        String approvedBy,
        Instant approvedAt,
        String rejectedBy,
        Instant rejectedAt,
        String rejectionReason,
        String comment,
        Execution execution
) {

    public static AgentRuntimeApprovalDecisionResult from(PendingApproval approval, AgentRuntimeObservation execution) {
        return new AgentRuntimeApprovalDecisionResult(
                approval == null ? null : approval.getId(),
                approval == null ? null : approval.getActionToApprove(),
                approval == null ? null : approval.getApprover(),
                approval == null ? null : approval.getContext(),
                approval == null ? null : approval.getStatus(),
                approval == null ? null : approval.getCreatedAt(),
                approval == null ? null : approval.getExpiresAt(),
                approval == null ? null : approval.getApprovedBy(),
                approval == null ? null : approval.getApprovedAt(),
                approval == null ? null : approval.getRejectedBy(),
                approval == null ? null : approval.getRejectedAt(),
                approval == null ? null : approval.getRejectionReason(),
                approval == null ? null : approval.getComment(),
                Execution.from(execution)
        );
    }

    /**
     * Краткий снимок выполнения возможности после решения по подтверждению.
     */
    public record Execution(
            String capabilityName,
            AgentRuntimeObservation.Status status,
            String summary,
            Map<String, Object> details
    ) {

        public static Execution from(AgentRuntimeObservation observation) {
            if (observation == null) {
                return null;
            }
            return new Execution(
                    observation.capabilityName(),
                    observation.status(),
                    observation.summary(),
                    observation.details()
            );
        }
    }
}
