package com.svedentsov.qa.orchestration.support;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** Explicit deterministic sources for tests that construct production components directly. */
public final class DeterministicOrchestrationSources {

    public static final Instant DEFAULT_TIME = Instant.parse("2026-07-12T08:00:00Z");

    private DeterministicOrchestrationSources() {
    }

    public static OrchestrationTimeSource fixedTime() {
        return () -> DEFAULT_TIME;
    }

    public static OrchestrationTimeSource fixedTime(Instant value) {
        return () -> value;
    }

    public static OrchestrationIdSource sequentialIds() {
        AtomicLong sequence = new AtomicLong();
        return namespace -> new UUID(0L, sequence.incrementAndGet());
    }

    public static OrchestrationIdSource fixedId(UUID value) {
        return namespace -> value;
    }
}
