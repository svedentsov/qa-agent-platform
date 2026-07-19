package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.J4FindingReviewCoordinator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** Connects the final J4 executor to the durable per-finding user-review pause. */
@Component
final class J4FindingReviewBoundaryAdapter implements J4HumanReviewClaimSource {

    private final J4FindingReviewCoordinator coordinator;

    J4FindingReviewBoundaryAdapter(J4FindingReviewCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public Mono<HumanReviewClaim> claim(ClaimCommand command) {
        ClaimCommand value = Objects.requireNonNull(command, "command");
        FindingPackage findings = value.findings();
        UUID pauseId = stableId("j4-finding-review-pause-v1", value, findings);
        UUID reviewId = stableId("j4-finding-review-claim-v1", value, findings);
        String key = "j4-finding-review:" + value.workspaceRunId() + ":"
                + value.reviewStepId() + ":" + findings.packageId() + ":"
                + findings.packageHash().substring(0, 16);
        return coordinator.register(new J4FindingReviewCoordinator.RegisterCommand(
                        pauseId, reviewId, findings.packageId(), value.workspaceRunId(),
                        value.reviewStepId(), key))
                .flatMap(registration -> {
                    if (!registration.pauseId().equals(pauseId)
                            || !registration.reviewId().equals(reviewId)
                            || !registration.packageHash().equals(findings.packageHash())
                            || !registration.runHash().equals(findings.runHash())) {
                        return Mono.error(new SecurityException(
                                "J4_FINDING_REVIEW_REGISTERED_TARGET_MISMATCH"));
                    }
                    return coordinator.authoritativeClaim(findings)
                            .switchIfEmpty(Mono.error(new WorkspaceJourneyApprovalPauseException(
                                    J4FindingReviewCoordinator.FLOW_ID,
                                    pauseId,
                                    "J4_FINDING_REVIEW_PENDING",
                                    AgentTaskExecutionHandler.Disposition.NOT_EVALUATED)));
                });
    }

    private UUID stableId(String namespace, ClaimCommand command, FindingPackage findings) {
        String canonical = namespace + '\n' + command.workspaceRunId() + '\n'
                + command.reviewStepId() + '\n' + findings.packageId() + '\n'
                + findings.packageHash();
        return UUID.nameUUIDFromBytes(canonical.getBytes(StandardCharsets.UTF_8));
    }
}
