package com.svedentsov.qa.orchestration.runtime.delegation;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Objects;

/** Replica-neutral worker; claimNext is intentionally restricted to BACKGROUND_CHILD in SQL. */
@Component
class DurableBackgroundDelegationWorker {

    private final DurableDelegationStore store;
    private final AgentDurableDelegationExecutionCoordinator coordinator;
    private final DurableDelegationProperties properties;
    private final DelegationDatabaseClock databaseClock;

    public DurableBackgroundDelegationWorker(
            DurableDelegationStore store,
            AgentDurableDelegationExecutionCoordinator coordinator,
            DurableDelegationProperties properties,
            DelegationDatabaseClock databaseClock
    ) {
        this.store = Objects.requireNonNull(store, "store");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.databaseClock = Objects.requireNonNull(databaseClock, "databaseClock");
    }

    public Mono<Boolean> runOnce() {
        if (!properties.isEnabled()) {
            return Mono.just(false);
        }
        return databaseClock.now().flatMap(databaseNow -> store.claimNext(
                        properties.getWorkerId() + ":background",
                        databaseNow,
                        properties.getLeaseDuration()))
                .flatMap(claim -> coordinator.executeBackground(claim).thenReturn(true))
                .defaultIfEmpty(false);
    }
}
