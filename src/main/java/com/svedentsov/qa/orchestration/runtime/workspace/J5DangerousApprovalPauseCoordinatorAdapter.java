package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.security.J5DangerousApprovalCoordinator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Makes the J5 approval pause available to the common task result handler. */
@Component
final class J5DangerousApprovalPauseCoordinatorAdapter
    implements WorkspaceJourneyApprovalPauseCoordinator {

    private final J5DangerousApprovalCoordinator coordinator;

    J5DangerousApprovalPauseCoordinatorAdapter(J5DangerousApprovalCoordinator coordinator) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    @Override
    public String flowId() {
        return J5DangerousApprovalCoordinator.FLOW_ID;
    }

    @Override
    public Mono<Void> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        if (!flowId().equals(value.flowId())) {
            return Mono.error(new IllegalArgumentException("J5_APPROVAL_FLOW_ID_MISMATCH"));
        }
        return coordinator.waitForApproval(new J5DangerousApprovalCoordinator.WaitCommand(
                value.pauseId(), value.taskId(), value.workerId(), value.fencingToken()))
            .flatMap(result -> {
                boolean exact = switch (result.state()) {
                    case PENDING -> "WAITING_APPROVAL".equals(result.taskStatus());
                    case APPROVED, REJECTED -> "QUEUED".equals(result.taskStatus());
                    case EXPIRED -> "WAITING_APPROVAL".equals(result.taskStatus());
                };
                return exact ? Mono.<Void>empty() : Mono.error(new SecurityException(
                    "J5_APPROVAL_WAIT_RESULT_INVALID"));
            });
    }
}
