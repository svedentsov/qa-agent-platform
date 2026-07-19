package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** Recovers and executes only tasks recorded by the immutable context-capture ledger. */
@Component
@ConditionalOnProperty(
        prefix = "app.agent-workflow.workspace-execution",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
final class WorkspaceChangeSetCaptureRecoveryScheduler {

    private final WorkspaceChangeSetCaptureService service;
    private final OrchestrationBackgroundProcessSupervisor supervisor;
    private final AtomicBoolean running = new AtomicBoolean();

    WorkspaceChangeSetCaptureRecoveryScheduler(
            WorkspaceChangeSetCaptureService service,
            OrchestrationBackgroundProcessSupervisor supervisor
    ) {
        this.service = Objects.requireNonNull(service, "service");
        this.supervisor = Objects.requireNonNull(supervisor, "supervisor");
    }

    @Scheduled(fixedDelayString = "${app.agent-workflow.workspace-execution.context-capture-poll-delay:PT1S}")
    public void poll() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            supervisor.launch(
                    "workspace-context-capture-recovery",
                    service.recoverQueued()
                            .doFinally(ignored -> running.set(false))
            );
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }
}
