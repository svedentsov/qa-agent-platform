package com.svedentsov.qa.orchestration.runtime.workspace.contextcapture;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskBoardService;
import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskDispatcher;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceChangeSetCaptureRecoverySchedulerTest {

    @Test
    void pollDoesNotOverlapAndStartsAgainAfterThePreviousPassFinishes() {
        WorkspaceChangeSetCaptureRepository repository = mock(
                WorkspaceChangeSetCaptureRepository.class);
        Sinks.Many<java.util.UUID> firstPass = Sinks.many().unicast().onBackpressureBuffer();
        when(repository.recoverStaleTaskIds(WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE))
                .thenReturn(firstPass.asFlux())
                .thenReturn(Flux.empty());
        when(repository.findQueuedTaskIds(WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE))
                .thenReturn(Flux.empty());
        WorkspaceChangeSetCaptureService service = new WorkspaceChangeSetCaptureService(
                repository,
                mock(SecurityContextAccessor.class),
                namespace -> java.util.UUID.randomUUID(),
                mock(AgentTaskBoardService.class),
                mock(AgentTaskDispatcher.class));
        WorkspaceChangeSetCaptureRecoveryScheduler scheduler =
                new WorkspaceChangeSetCaptureRecoveryScheduler(
                        service, new OrchestrationBackgroundProcessSupervisor());

        scheduler.poll();
        scheduler.poll();
        verify(repository).recoverStaleTaskIds(
                WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE);

        firstPass.tryEmitComplete();
        scheduler.poll();

        verify(repository, times(2)).recoverStaleTaskIds(
                WorkspaceChangeSetCaptureService.RECOVERY_BATCH_SIZE);
    }
}
