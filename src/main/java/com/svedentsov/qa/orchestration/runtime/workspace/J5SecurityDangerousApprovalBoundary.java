package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.WorkspaceJourneyCapabilityContracts.Command;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.ApprovalDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EvidenceRef;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.SecurityJourneySnapshot;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Separate server-verified person decision for the exact dangerous J5 scenario set. */
public interface J5SecurityDangerousApprovalBoundary {

    Mono<ApprovalClaim> authorize(ApprovalCommand command);

    record ApprovalCommand(Command workspaceCommand, SecurityJourneySnapshot planned) {
        public ApprovalCommand {
            workspaceCommand = Objects.requireNonNull(workspaceCommand, "workspaceCommand");
            planned = Objects.requireNonNull(planned, "planned");
        }
    }

    record ApprovalClaim(
        UUID approvalId,
        String actorId,
        ApprovalDecision decision,
        EvidenceRef evidence,
        Instant decidedAt,
        String idempotencyKey
    ) {
        public ApprovalClaim {
            approvalId = Objects.requireNonNull(approvalId, "approvalId");
            if (actorId == null || !actorId.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}")) {
                throw new IllegalArgumentException("J5_APPROVAL_ACTOR_INVALID");
            }
            decision = Objects.requireNonNull(decision, "decision");
            evidence = Objects.requireNonNull(evidence, "evidence");
            decidedAt = Objects.requireNonNull(decidedAt, "decidedAt");
            if (idempotencyKey == null
                || !idempotencyKey.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,159}")) {
                throw new IllegalArgumentException("J5_APPROVAL_IDEMPOTENCY_KEY_INVALID");
            }
        }
    }
}
