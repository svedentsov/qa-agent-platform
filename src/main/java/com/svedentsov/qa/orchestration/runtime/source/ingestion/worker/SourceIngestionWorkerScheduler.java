package com.svedentsov.qa.orchestration.runtime.source.ingestion.worker;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.agent-workflow.source-ingestion-worker",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false
)
public class SourceIngestionWorkerScheduler {

    private final SourceIngestionWorker worker;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Scheduled(fixedDelayString = "${app.agent-workflow.source-ingestion-worker.poll-delay-ms:1000}")
    public void poll() {
        if (!polling.compareAndSet(false, true)) {
            return;
        }
        try {
            backgroundSupervisor.launch(
                    "source-ingestion-worker-poll",
                    worker.pollOnce().doFinally(ignored -> polling.set(false)).then()
            );
        } catch (RuntimeException error) {
            polling.set(false);
            throw error;
        }
    }
}
