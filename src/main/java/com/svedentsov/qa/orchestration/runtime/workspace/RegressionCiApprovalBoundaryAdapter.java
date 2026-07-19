package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.CiApprovalTarget;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.ServerCiApprovalClaim;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionHashing;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Connects the exact J2 CI target to its durable independent approval pause. */
@Component
final class RegressionCiApprovalBoundaryAdapter implements J2RegressionCiApprovalBoundary {

    private final RegressionCiApprovalCoordinator coordinator;

    RegressionCiApprovalBoundaryAdapter(RegressionCiApprovalCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public Mono<ServerCiApprovalClaim> authorize(AuthorizationCommand command) {
        AuthorizationCommand value = Objects.requireNonNull(command, "command");
        CiApprovalTarget draft = new CiApprovalTarget(
                value.scopeHash(), value.workspaceId(), value.assessment().journeyId(),
                value.ciStepId(), value.ciRequestId(), value.ciIdempotencyKey(),
                value.assessment().assessmentHash(), value.assessment().plan().planHash(),
                value.assessment().plan().selectedTestSetHash(), value.ciConfigurationHash(),
                "0".repeat(64));
        CiApprovalTarget target = new CiApprovalTarget(
                draft.scopeHash(), draft.workspaceId(), draft.journeyId(), draft.ciStepId(),
                draft.ciRequestId(), draft.ciIdempotencyKey(), draft.assessmentHash(),
                draft.regressionPlanHash(), draft.selectedTestSetHash(),
                draft.ciConfigurationHash(), RegressionHashing.ciApprovalTargetHash(draft));
        return coordinator.register(new RegressionCiApprovalCoordinator.RegistrationCommand(
                        value.workspaceId(), value.runId(), target))
                .flatMap(registration -> {
                    if (!target.targetHash().equals(registration.targetHash())) {
                        return Mono.error(new SecurityException(
                                "J2_CI_APPROVAL_REGISTERED_TARGET_MISMATCH"));
                    }
                    return coordinator.approvedClaim(registration.pauseId())
                            .flatMap(claim -> exactClaim(target, claim))
                            .switchIfEmpty(Mono.defer(() -> unresolved(
                                    registration.pauseId(), target)));
                });
    }

    private Mono<ServerCiApprovalClaim> exactClaim(
            CiApprovalTarget expected,
            ServerCiApprovalClaim claim
    ) {
        if (!expected.equals(claim.target())) {
            return Mono.error(new SecurityException(
                    "J2_CI_APPROVAL_CLAIM_TARGET_MISMATCH"));
        }
        return Mono.just(claim);
    }

    private Mono<ServerCiApprovalClaim> unresolved(
            java.util.UUID pauseId,
            CiApprovalTarget expected
    ) {
        return coordinator.find(pauseId)
                .switchIfEmpty(Mono.error(new SecurityException(
                        "J2_CI_APPROVAL_REGISTERED_PAUSE_UNVERIFIABLE")))
                .flatMap(view -> {
                    if (!matches(expected, view)) {
                        return Mono.error(new SecurityException(
                                "J2_CI_APPROVAL_PAUSE_TARGET_MISMATCH"));
                    }
                    return switch (view.approvalState()) {
                        case PENDING -> Mono.error(new WorkspaceJourneyApprovalPauseException(
                                RegressionCiApprovalCoordinator.FLOW_ID,
                                pauseId,
                                "J2_CI_APPROVAL_PENDING",
                                AgentTaskExecutionHandler.Disposition.NOT_EVALUATED));
                        case REJECTED -> Mono.error(new WorkspaceJourneyCapabilityUnavailableException(
                                "qa.ci.run", "J2_CI_APPROVAL_REJECTED",
                                AgentTaskExecutionHandler.Disposition.NOT_EVALUATED));
                        case EXPIRED -> Mono.error(new IllegalStateException(
                                "J2_CI_APPROVAL_EXPIRED_RENEW_REQUIRED"));
                        case APPROVED -> Mono.error(new SecurityException(
                                "J2_CI_APPROVAL_APPROVED_CLAIM_UNVERIFIABLE"));
                    };
                });
    }

    private boolean matches(
            CiApprovalTarget target,
            RegressionCiApprovalCoordinator.PauseView view
    ) {
        return target.workspaceId().equals(view.workspaceId())
                && target.journeyId().equals(view.journeyId())
                && target.ciStepId().equals(view.ciStepId())
                && target.ciRequestId().equals(view.ciRequestId())
                && target.ciIdempotencyKey().equals(view.ciIdempotencyKey())
                && target.scopeHash().equals(view.scopeHash())
                && target.assessmentHash().equals(view.assessmentHash())
                && target.regressionPlanHash().equals(view.planHash())
                && target.selectedTestSetHash().equals(view.selectedTestSetHash())
                && target.ciConfigurationHash().equals(view.ciConfigurationHash())
                && target.targetHash().equals(view.targetHash());
    }
}
