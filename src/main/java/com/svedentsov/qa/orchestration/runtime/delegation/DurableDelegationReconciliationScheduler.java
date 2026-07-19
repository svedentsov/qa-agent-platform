package com.svedentsov.qa.orchestration.runtime.delegation;

import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
class DurableDelegationReconciliationScheduler {

    private final DurableDelegationStore store;
    private final DelegationDatabaseClock databaseClock;
    private final DurableDelegationProperties properties;
    private final OrchestrationBackgroundProcessSupervisor supervisor;
    private final AtomicBoolean running = new AtomicBoolean();

    public DurableDelegationReconciliationScheduler(
            DurableDelegationStore store,
            DelegationDatabaseClock databaseClock,
            DurableDelegationProperties properties,
            OrchestrationBackgroundProcessSupervisor supervisor
    ) {
        this.store = Objects.requireNonNull(store, "store");
        this.databaseClock = Objects.requireNonNull(databaseClock, "databaseClock");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.supervisor = Objects.requireNonNull(supervisor, "supervisor");
    }

    @Scheduled(fixedDelayString = "${app.agent-runtime.delegation.reconciliation-interval:PT30S}")
    public void reconcile() {
        if (!properties.isEnabled() || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            supervisor.launch(
                    "durable-delegation-reconciliation",
                    reconcileOnce().doFinally(ignored -> running.set(false)).then());
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }

    public Mono<DelegationReconciliationResult> reconcileOnce() {
        return databaseClock.now().flatMap(databaseNow -> store.reconcileExpired(databaseNow, 100));
    }
}
