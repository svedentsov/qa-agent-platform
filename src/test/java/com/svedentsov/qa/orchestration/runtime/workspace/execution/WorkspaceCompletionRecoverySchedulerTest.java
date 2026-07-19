package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.time.Duration;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceCompletionRecoverySchedulerTest {

    @Test
    void doesNotStartAnOverlappingPollAndReleasesGuardAfterCompletion() {
        WorkspaceCompletionRecoveryDispatcher dispatcher = mock(WorkspaceCompletionRecoveryDispatcher.class);
        OrchestrationBackgroundProcessSupervisor supervisor = new OrchestrationBackgroundProcessSupervisor();
        Sinks.One<WorkspaceExecutionContracts.DispatchReport> first = Sinks.one();
        when(dispatcher.dispatchOnce(
                "workspace-completion-local", 100, Duration.ofMinutes(2), Duration.ofSeconds(5)))
                .thenReturn(first.asMono(), Mono.just(new WorkspaceExecutionContracts.DispatchReport(0, 0, 0)));
        WorkspaceCompletionRecoveryScheduler scheduler =
                new WorkspaceCompletionRecoveryScheduler(dispatcher, supervisor);

        scheduler.poll();
        scheduler.poll();
        verify(dispatcher, times(1)).dispatchOnce(
                "workspace-completion-local", 100, Duration.ofMinutes(2), Duration.ofSeconds(5));

        first.tryEmitValue(new WorkspaceExecutionContracts.DispatchReport(0, 0, 0));
        scheduler.poll();

        verify(dispatcher, times(2)).dispatchOnce(
                "workspace-completion-local", 100, Duration.ofMinutes(2), Duration.ofSeconds(5));
    }
}
