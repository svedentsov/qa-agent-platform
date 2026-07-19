package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/** Periodically delivers durable terminal-run messages without overlapping polls. */
@Component
@ConditionalOnProperty(
        prefix = "app.agent-workflow.workspace-execution",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
final class WorkspaceCompletionRecoveryScheduler {

    private final WorkspaceCompletionRecoveryDispatcher dispatcher;
    private final OrchestrationBackgroundProcessSupervisor supervisor;
    private final AtomicBoolean running = new AtomicBoolean();

    WorkspaceCompletionRecoveryScheduler(
            WorkspaceCompletionRecoveryDispatcher dispatcher,
            OrchestrationBackgroundProcessSupervisor supervisor
    ) {
        this.dispatcher = dispatcher;
        this.supervisor = supervisor;
    }

    @Scheduled(fixedDelayString = "${app.agent-workflow.workspace-execution.completion-poll-delay:PT1S}")
    public void poll() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            supervisor.launch(
                    "workspace-completion-recovery",
                    dispatcher.dispatchOnce(
                                    "workspace-completion-local",
                                    100,
                                    Duration.ofMinutes(2),
                                    Duration.ofSeconds(5))
                            .doFinally(ignored -> running.set(false))
                            .then()
            );
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }
}
