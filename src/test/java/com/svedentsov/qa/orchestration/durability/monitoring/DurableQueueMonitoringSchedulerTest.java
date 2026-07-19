package com.svedentsov.qa.orchestration.durability.monitoring;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DurableQueueMonitoringSchedulerTest {

    @Test
    void scheduledCollectionUsesTheSharedSupervisor() {
        DurableQueueSnapshotCollector collector = mock(DurableQueueSnapshotCollector.class);
        OrchestrationBackgroundProcessSupervisor supervisor =
                mock(OrchestrationBackgroundProcessSupervisor.class);
        when(collector.collectOnce()).thenReturn(Mono.just(4));
        when(supervisor.launch(eq("durable-queue-monitoring"), any(Mono.class)))
                .thenReturn(UUID.randomUUID());
        DurableQueueMonitoringScheduler scheduler =
                new DurableQueueMonitoringScheduler(collector, supervisor);

        scheduler.collect();

        verify(collector).collectOnce();
        verify(supervisor).launch(eq("durable-queue-monitoring"), any(Mono.class));
    }
}
