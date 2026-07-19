package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseGateApprovalCoordinator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Connects the J7 review request to the common durable approval wait. */
@Component
final class ReleaseGateReviewPauseCoordinatorAdapter
    implements WorkspaceJourneyApprovalPauseCoordinator {

    private final ReleaseGateApprovalCoordinator coordinator;

    ReleaseGateReviewPauseCoordinatorAdapter(ReleaseGateApprovalCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public String flowId() {
        return ReleaseGateApprovalCoordinator.FLOW_ID;
    }

    @Override
    public Mono<Void> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        if (!flowId().equals(value.flowId())) {
            return Mono.error(new IllegalArgumentException("J7 review received another flow"));
        }
        return coordinator.waitForApproval(new ReleaseGateApprovalCoordinator.PauseWaitCommand(
                value.pauseId(), value.taskId(), value.workerId(), value.fencingToken()))
            .flatMap(result -> {
                boolean exactState = switch (result.reviewState()) {
                    case "PENDING" -> "WAITING_APPROVAL".equals(result.taskStatus());
                    case "ACKNOWLEDGED", "REJECTED" -> "QUEUED".equals(result.taskStatus());
                    default -> false;
                };
                return exactState
                    ? Mono.<Void>empty()
                    : Mono.error(new SecurityException("J7_REVIEW_WAIT_STATE_MISMATCH"));
            });
    }
}
