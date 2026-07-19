package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.infrastructure.AuditOutboxHealthSnapshot;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

@Component
public class AuditOutboxMetrics {

    private final Counter projected;
    private final Counter pollFailures;
    private final AtomicLong claimable = new AtomicLong();
    private final AtomicLong processing = new AtomicLong();
    private final AtomicLong quarantined = new AtomicLong();
    private final AtomicLong oldestAgeSeconds = new AtomicLong();

    public AuditOutboxMetrics(MeterRegistry registry) {
        projected = registry.counter("audit.outbox.projected");
        pollFailures = registry.counter("audit.outbox.poll.failures");
        registry.gauge("audit.outbox.claimable", claimable, AtomicLong::doubleValue);
        registry.gauge("audit.outbox.processing", processing, AtomicLong::doubleValue);
        registry.gauge("audit.outbox.quarantined", quarantined, AtomicLong::doubleValue);
        registry.gauge("audit.outbox.oldest.age.seconds", oldestAgeSeconds, AtomicLong::doubleValue);
    }

    void projected(long count) {
        projected.increment(Math.max(0L, count));
    }

    void pollFailed() {
        pollFailures.increment();
    }

    void update(AuditOutboxHealthSnapshot snapshot) {
        claimable.set(snapshot.claimable());
        processing.set(snapshot.processing());
        quarantined.set(snapshot.quarantined());
        oldestAgeSeconds.set(snapshot.oldestClaimableAgeSeconds());
    }
}
