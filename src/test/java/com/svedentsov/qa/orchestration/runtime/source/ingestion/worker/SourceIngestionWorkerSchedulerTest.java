package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceIngestionWorkerSchedulerTest {

    @Test
    void scheduledWorkUsesTheSharedInjectedSupervisor() {
        SourceIngestionWorker worker = mock(SourceIngestionWorker.class);
        OrchestrationBackgroundProcessSupervisor supervisor =
                mock(OrchestrationBackgroundProcessSupervisor.class);
        when(worker.pollOnce()).thenReturn(Mono.just(SourceIngestionWorkerOutcome.IDLE));
        when(supervisor.launch(eq("source-ingestion-worker-poll"), any(Mono.class)))
                .thenReturn(UUID.randomUUID());
        SourceIngestionWorkerScheduler scheduler = new SourceIngestionWorkerScheduler(worker, supervisor);

        scheduler.poll();

        verify(worker).pollOnce();
        verify(supervisor).launch(eq("source-ingestion-worker-poll"), any(Mono.class));
    }

    @Test
    void synchronousSupervisorFailureDoesNotLeavePollingLocked() {
        SourceIngestionWorker worker = mock(SourceIngestionWorker.class);
        OrchestrationBackgroundProcessSupervisor supervisor =
                mock(OrchestrationBackgroundProcessSupervisor.class);
        when(worker.pollOnce()).thenReturn(Mono.just(SourceIngestionWorkerOutcome.IDLE));
        when(supervisor.launch(eq("source-ingestion-worker-poll"), any(Mono.class)))
                .thenThrow(new IllegalStateException("launch failed"));
        SourceIngestionWorkerScheduler scheduler = new SourceIngestionWorkerScheduler(worker, supervisor);

        assertThatThrownBy(scheduler::poll)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("launch failed");
        when(supervisor.launch(eq("source-ingestion-worker-poll"), any(Mono.class)))
                .thenReturn(UUID.randomUUID());

        scheduler.poll();

        verify(worker, times(2)).pollOnce();
        verify(supervisor, times(2))
                .launch(eq("source-ingestion-worker-poll"), any(Mono.class));
    }
}
