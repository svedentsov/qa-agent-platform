package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.J4FindingReviewCoordinator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Persists the exact non-terminal wait raised by the final J4 executor. */
@Component
final class J4FindingReviewPauseCoordinatorAdapter
        implements WorkspaceJourneyApprovalPauseCoordinator {

    private final J4FindingReviewCoordinator coordinator;

    J4FindingReviewPauseCoordinatorAdapter(J4FindingReviewCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public String flowId() {
        return J4FindingReviewCoordinator.FLOW_ID;
    }

    @Override
    public Mono<Void> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        if (!flowId().equals(value.flowId())) {
            return Mono.error(new IllegalArgumentException("J4 review pause received another flow"));
        }
        return coordinator.waitForReview(new J4FindingReviewCoordinator.WaitCommand(
                        value.pauseId(), value.taskId(), value.workerId(), value.fencingToken()))
                .flatMap(result -> "WAITING_APPROVAL".equals(result.taskStatus())
                        && !result.reviewComplete()
                        ? Mono.<Void>empty()
                        : Mono.error(new SecurityException(
                        "J4_FINDING_REVIEW_WAIT_STATE_MISMATCH")));
    }
}
