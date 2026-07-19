package com.svedentsov.qa.orchestration.durability.monitoring;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/** Optional shadow-mode scheduler; disabled until explicitly enabled by operations. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.agent-workflow.durable-queue-monitoring",
        name = "enabled",
        havingValue = "true"
)
class DurableQueueMonitoringScheduler {

    private final DurableQueueSnapshotCollector collector;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final AtomicBoolean running = new AtomicBoolean();

    @Scheduled(fixedDelayString = "${app.agent-workflow.durable-queue-monitoring.poll-delay-ms:30000}")
    void collect() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        try {
            backgroundSupervisor.launch(
                    "durable-queue-monitoring",
                    collector.collectOnce().then().doFinally(ignored -> running.set(false)));
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }
}
