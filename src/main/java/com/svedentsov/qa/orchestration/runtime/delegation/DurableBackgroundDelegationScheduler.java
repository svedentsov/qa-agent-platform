package com.svedentsov.qa.orchestration.runtime.delegation;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
class DurableBackgroundDelegationScheduler {

    private final DurableBackgroundDelegationWorker worker;
    private final DurableDelegationProperties properties;
    private final OrchestrationBackgroundProcessSupervisor supervisor;
    private final AtomicBoolean running = new AtomicBoolean();

    public DurableBackgroundDelegationScheduler(
            DurableBackgroundDelegationWorker worker,
            DurableDelegationProperties properties,
            OrchestrationBackgroundProcessSupervisor supervisor
    ) {
        this.worker = Objects.requireNonNull(worker, "worker");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.supervisor = Objects.requireNonNull(supervisor, "supervisor");
    }

    @Scheduled(fixedDelayString = "${app.agent-runtime.delegation.poll-interval:PT1S}")
    public void poll() {
        if (!properties.isEnabled() || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            supervisor.launch(
                    "durable-background-delegation",
                    worker.runOnce().doFinally(ignored -> running.set(false)).then());
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }
}
