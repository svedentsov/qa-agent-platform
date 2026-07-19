package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionCiApprovalCoordinator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Persists the journey-neutral task transition to the exact J2 approval wait. */
@Component
final class RegressionCiApprovalPauseCoordinatorAdapter
        implements WorkspaceJourneyApprovalPauseCoordinator {

    private final RegressionCiApprovalCoordinator coordinator;

    RegressionCiApprovalPauseCoordinatorAdapter(RegressionCiApprovalCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public String flowId() {
        return RegressionCiApprovalCoordinator.FLOW_ID;
    }

    @Override
    public Mono<Void> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        if (!flowId().equals(value.flowId())) {
            return Mono.error(new IllegalArgumentException(
                    "J2 approval pause received another flow"));
        }
        return coordinator.waitForApproval(new RegressionCiApprovalCoordinator.WaitCommand(
                        value.pauseId(), value.taskId(), value.workerId(), value.fencingToken()))
                .flatMap(result -> {
                    boolean exactState = switch (result.approvalState()) {
                        case "PENDING" -> "WAITING_APPROVAL".equals(result.taskStatus());
                        case "APPROVED" -> "QUEUED".equals(result.taskStatus());
                        case "REJECTED" -> "QUEUED".equals(result.taskStatus());
                        default -> false;
                    };
                    return exactState
                            ? Mono.<Void>empty()
                            : Mono.error(new SecurityException(
                            "J2_CI_APPROVAL_WAIT_STATE_MISMATCH"));
                });
    }
}
