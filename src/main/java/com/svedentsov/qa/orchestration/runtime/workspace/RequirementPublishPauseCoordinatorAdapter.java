package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.requirement.RequirementPublishPauseCoordinator;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Connects the J1 publication pause to the journey-neutral task result protocol. */
@Component
final class RequirementPublishPauseCoordinatorAdapter
        implements WorkspaceJourneyApprovalPauseCoordinator {

    private final RequirementPublishPauseCoordinator delegate;

    RequirementPublishPauseCoordinatorAdapter(RequirementPublishPauseCoordinator delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public String flowId() {
        return RequirementPublishPauseCoordinator.FLOW_ID;
    }

    @Override
    public Mono<Void> waitForApproval(WaitCommand command) {
        WaitCommand value = Objects.requireNonNull(command, "command");
        if (!flowId().equals(value.flowId())) {
            return Mono.error(new IllegalArgumentException(
                    "J1 approval pause received another flow"));
        }
        return delegate.waitForApproval(new RequirementPublishPauseCoordinator.WaitCommand(
                        value.pauseId(), value.taskId(), value.workerId(), value.fencingToken(),
                        value.failureCode(), value.disposition().name()))
                .then();
    }
}
