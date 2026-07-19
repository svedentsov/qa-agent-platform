package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5DangerousApprovalCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.EvidenceRef;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.security.SecurityJourneyContracts.*;

/** Connects the exact dangerous J5 plan to its durable independent-user approval. */
@Component
@ConditionalOnProperty(
    prefix = "app.agent-workflow.security-journey.sandbox",
    name = "enabled",
    havingValue = "true"
)
final class J5DangerousApprovalBoundaryAdapter
    implements J5SecurityDangerousApprovalBoundary {

    private final J5DangerousApprovalCoordinator coordinator;

    J5DangerousApprovalBoundaryAdapter(J5DangerousApprovalCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public Mono<ApprovalClaim> authorize(ApprovalCommand command) {
        ApprovalCommand value = Objects.requireNonNull(command, "command");
        var workspace = value.workspaceCommand();
        var planned = value.planned();
        UUID pauseId = stableId("j5-dangerous-pause", workspace.runId(), workspace.stepId(),
            planned.snapshotHash(), planned.plan().dangerousScenarioSetHash());
        UUID approvalId = stableId("j5-dangerous-approval", pauseId,
            planned.plan().dangerousScenarioSetHash());
        String idempotencyKey = "j5-dangerous:" + workspace.runId() + ":"
            + workspace.stepId() + ":" + planned.plan().dangerousScenarioSetHash()
                .substring(0, 16);
        return coordinator.register(new J5DangerousApprovalCoordinator.RegisterCommand(
                pauseId, approvalId, workspace.workspaceId(), workspace.runId(),
                workspace.stepId(), planned, idempotencyKey))
            .flatMap(registration -> {
                String targetHash = targetHash(workspace.workspaceId(), workspace.runId(),
                    workspace.stepId(), planned);
                if (!registration.pauseId().equals(pauseId)
                    || !registration.approvalId().equals(approvalId)
                    || !registration.targetHash().equals(targetHash)) {
                    return Mono.error(new SecurityException(
                        "J5_DANGEROUS_APPROVAL_REGISTERED_TARGET_MISMATCH"));
                }
                return coordinator.claim(pauseId)
                    .flatMap(claim -> exactClaim(
                        registration.approvalId(), planned, claim))
                    .switchIfEmpty(Mono.defer(() -> unresolved(pauseId)));
            });
    }

    private Mono<ApprovalClaim> exactClaim(
        UUID expectedApprovalId,
        SecurityJourneySnapshot planned,
        J5DangerousApprovalCoordinator.StoredClaim claim
    ) {
        if (!claim.approvalId().equals(expectedApprovalId)
            || !claim.snapshotHash().equals(planned.snapshotHash())
            || !claim.scopeHash().equals(planned.scope().scopeHash())
            || !claim.planHash().equals(planned.plan().planHash())
            || !claim.environmentHash().equals(planned.environment().environmentHash())
            || !claim.dangerousScenarioSetHash().equals(
                planned.plan().dangerousScenarioSetHash())) {
            return Mono.error(new SecurityException(
                "J5_DANGEROUS_APPROVAL_CLAIM_TARGET_MISMATCH"));
        }
        EvidenceRef evidence = new EvidenceRef(
            stableId("j5-dangerous-approval-evidence", claim.approvalId(),
                claim.decisionHash()),
            planned.scope().scopeHash(), EvidenceKind.APPROVAL,
            planned.plan().dangerousScenarioSetHash(), EvidenceIntegrity.VERIFIED,
            "j5-durable-dangerous-approval", claim.approvalId().toString(),
            claim.decidedAt());
        return Mono.just(new ApprovalClaim(
            claim.approvalId(), claim.actorId(), claim.decision(), evidence,
            claim.decidedAt(), "j5-dangerous-decision:" + claim.approvalId()));
    }

    private Mono<ApprovalClaim> unresolved(UUID pauseId) {
        return coordinator.find(pauseId)
            .switchIfEmpty(Mono.error(new SecurityException(
                "J5_DANGEROUS_APPROVAL_PAUSE_UNVERIFIABLE")))
            .flatMap(view -> switch (view.approvalState()) {
                case PENDING -> Mono.error(new WorkspaceJourneyApprovalPauseException(
                    J5DangerousApprovalCoordinator.FLOW_ID, pauseId,
                    "J5_DANGEROUS_ACTION_APPROVAL_PENDING",
                    AgentTaskExecutionHandler.Disposition.NOT_EVALUATED));
                case EXPIRED -> Mono.error(new WorkspaceJourneyCapabilityUnavailableException(
                    "qa.security.sandbox-run", "J5_DANGEROUS_ACTION_APPROVAL_EXPIRED",
                    AgentTaskExecutionHandler.Disposition.NOT_EVALUATED));
                case APPROVED, REJECTED -> Mono.error(new SecurityException(
                    "J5_DANGEROUS_APPROVAL_DECISION_UNVERIFIABLE"));
            });
    }

    private String targetHash(
        UUID workspaceId,
        UUID runId,
        UUID stepId,
        SecurityJourneySnapshot planned
    ) {
        return sha256(String.join("\n", "j5-dangerous-approval-target-v1",
            workspaceId.toString(), runId.toString(), stepId.toString(),
            planned.journeyId().toString(), planned.snapshotHash(),
            planned.scope().scopeHash(), planned.plan().planHash(),
            planned.environment().environmentHash(),
            planned.plan().dangerousScenarioSetHash()));
    }

    private static UUID stableId(String namespace, Object... values) {
        StringBuilder canonical = new StringBuilder(namespace);
        for (Object value : values) canonical.append('\0').append(value);
        return UUID.nameUUIDFromBytes(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest
                .getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("J5_APPROVAL_TARGET_HASH_FAILED", error);
        }
    }
}
