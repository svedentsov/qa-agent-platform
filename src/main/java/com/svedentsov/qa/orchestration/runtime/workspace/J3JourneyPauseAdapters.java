package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.ApprovalDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.Phase;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.RegisterCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseContracts.UserDecision;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J3JourneyPauseCoordinator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Production adapters from J3 executor boundaries to the durable pause ledger. */
final class J3JourneyPauseAdapters {
    private J3JourneyPauseAdapters() { }
}

@Component
final class J3ReproductionAuthorizationBoundaryAdapter
        implements J3ReproductionAuthorizationBoundary {

    private final J3JourneyPauseCoordinator coordinator;

    J3ReproductionAuthorizationBoundaryAdapter(J3JourneyPauseCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public Mono<Authorization> authorize(AuthorizationCommand command) {
        AuthorizationCommand value = Objects.requireNonNull(command, "command");
        RegisterCommand registration = new RegisterCommand(
                value.workspaceId(), value.runId(), value.stepId(), value.requestId(),
                value.requestId(), value.scope(), Phase.REPRODUCTION,
                value.analyzedSnapshot());
        return coordinator.register(registration)
                .flatMap(ignored -> coordinator.verifiedDecision(registration))
                .switchIfEmpty(Mono.defer(() -> pause(registration, "J3_REPRODUCTION_DECISION_PENDING")))
                .flatMap(decision -> {
                    if (decision.decision() == UserDecision.REJECTED) {
                        return Mono.error(new WorkspaceJourneyCapabilityUnavailableException(
                                "qa.defect.create", "J3_REPRODUCTION_REJECTED",
                                AgentTaskExecutionHandler.Disposition.NOT_EVALUATED));
                    }
                    var selected = decision.selectedRun().orElseThrow();
                    return Mono.just(new Authorization(
                            selected.authoritativeRun().binding().configurationHash(),
                            decision.evidence(), decision.decidedAt()));
                });
    }

    private <T> Mono<T> pause(RegisterCommand registration, String code) {
        return coordinator.register(registration).flatMap(stored -> Mono.error(
                new WorkspaceJourneyApprovalPauseException(
                        J3JourneyPauseContracts.FLOW_ID, stored.view().pauseId(), code,
                        AgentTaskExecutionHandler.Disposition.NOT_EVALUATED)));
    }
}

@Component
final class J3DefectApprovalBoundaryAdapter implements J3DefectApprovalBoundary {

    private final J3JourneyPauseCoordinator coordinator;

    J3DefectApprovalBoundaryAdapter(J3JourneyPauseCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public Mono<Decision> authorize(AuthorizationCommand command) {
        AuthorizationCommand value = Objects.requireNonNull(command, "command");
        RegisterCommand registration = new RegisterCommand(
                value.workspaceId(), value.runId(), value.stepId(), value.approvalId(),
                value.approvalId(), value.scope(), Phase.DEFECT_DRAFT,
                value.reproducedSnapshot());
        return coordinator.register(registration)
                .flatMap(ignored -> coordinator.verifiedDecision(registration))
                .switchIfEmpty(Mono.defer(() -> coordinator.register(registration)
                        .flatMap(stored -> Mono.error(new WorkspaceJourneyApprovalPauseException(
                                J3JourneyPauseContracts.FLOW_ID, stored.view().pauseId(),
                                "J3_DEFECT_DRAFT_DECISION_PENDING",
                                AgentTaskExecutionHandler.Disposition.NOT_EVALUATED)))))
                .map(decision -> new Decision(
                        decision.approvalId(), decision.actorId(),
                        decision.decision() == UserDecision.APPROVED
                                ? ApprovalDecision.APPROVED : ApprovalDecision.REJECTED,
                        decision.evidence(), decision.draft().orElseThrow(),
                        decision.decidedAt()));
    }
}

@Component
final class J3RetestAuthorizationBoundaryAdapter implements J3RetestAuthorizationBoundary {

    private final J3JourneyPauseCoordinator coordinator;

    J3RetestAuthorizationBoundaryAdapter(J3JourneyPauseCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public Mono<Authorization> authorize(AuthorizationCommand command) {
        AuthorizationCommand value = Objects.requireNonNull(command, "command");
        RegisterCommand registration = new RegisterCommand(
                value.workspaceId(), value.runId(), value.stepId(), value.requestId(),
                value.requestId(), value.scope(), Phase.RETEST, value.defectSnapshot());
        return coordinator.register(registration)
                .flatMap(ignored -> coordinator.verifiedDecision(registration))
                .switchIfEmpty(Mono.defer(() -> coordinator.register(registration)
                        .flatMap(stored -> Mono.error(new WorkspaceJourneyApprovalPauseException(
                                J3JourneyPauseContracts.FLOW_ID, stored.view().pauseId(),
                                "J3_RETEST_SELECTION_PENDING",
                                AgentTaskExecutionHandler.Disposition.NOT_EVALUATED)))))
                .flatMap(decision -> {
                    if (decision.decision() == UserDecision.REJECTED) {
                        return Mono.error(new WorkspaceJourneyCapabilityUnavailableException(
                                "qa.retest.run", "J3_RETEST_REJECTED",
                                AgentTaskExecutionHandler.Disposition.NOT_EVALUATED));
                    }
                    var selected = decision.selectedRun().orElseThrow();
                    return Mono.just(new Authorization(
                            selected.authoritativeRun().binding().commitHash(),
                            selected.authoritativeRun().binding().configurationHash(),
                            decision.evidence(), decision.decidedAt()));
                });
    }
}

@Component
final class J3JourneyApprovalPauseCoordinatorAdapter
        implements WorkspaceJourneyApprovalPauseCoordinator {

    private final J3JourneyPauseCoordinator coordinator;

    J3JourneyApprovalPauseCoordinatorAdapter(J3JourneyPauseCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public String flowId() {
        return J3JourneyPauseContracts.FLOW_ID;
    }

    @Override
    public Mono<Void> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        if (!flowId().equals(value.flowId())) {
            return Mono.error(new IllegalArgumentException("J3 pause received another flow"));
        }
        return coordinator.waitForDecision(new J3JourneyPauseContracts.WaitCommand(
                        value.pauseId(), value.taskId(), value.workerId(), value.fencingToken()))
                .flatMap(result -> {
                    boolean exact = switch (result.decisionState()) {
                        case PENDING -> "WAITING_APPROVAL".equals(result.taskStatus());
                        case APPROVED, REJECTED -> "QUEUED".equals(result.taskStatus());
                    };
                    return exact ? Mono.empty() : Mono.error(new SecurityException(
                            "J3_PAUSE_WAIT_STATE_MISMATCH"));
                });
    }
}
