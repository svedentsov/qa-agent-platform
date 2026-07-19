package com.svedentsov.qa.audit.export;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/** Aggregate-only export metrics. No actor, token, job or filter values are labels. */
@Component
public final class AuditExportMetrics {

    private final Counter requested;
    private final Counter completed;
    private final Counter failed;
    private final Counter downloaded;
    private final Counter expired;
    private final Counter cleanupFailures;
    private final Counter cleanupRepairs;
    private final Counter metadataPurged;
    private final Counter monitorFailures;
    private final AtomicLong backlog = new AtomicLong();
    private final AtomicLong overdue = new AtomicLong();
    private final AtomicLong oldestAgeSeconds = new AtomicLong();

    public AuditExportMetrics(MeterRegistry registry) {
        requested = registry.counter("audit.export.jobs.requested");
        completed = registry.counter("audit.export.jobs.completed");
        failed = registry.counter("audit.export.jobs.failed");
        downloaded = registry.counter("audit.export.jobs.downloaded");
        expired = registry.counter("audit.export.jobs.expired");
        cleanupFailures = registry.counter("audit.export.cleanup.failures");
        cleanupRepairs = registry.counter("audit.export.cleanup.repairs");
        metadataPurged = registry.counter("audit.export.metadata.purged");
        monitorFailures = registry.counter("audit.export.monitor.failures");
        registry.gauge("audit.export.backlog", backlog, AtomicLong::doubleValue);
        registry.gauge("audit.export.overdue", overdue, AtomicLong::doubleValue);
        registry.gauge("audit.export.oldest.age.seconds", oldestAgeSeconds, AtomicLong::doubleValue);
    }

    public void requested() { requested.increment(); }
    public void completed() { completed.increment(); }
    public void failed() { failed.increment(); }
    public void downloaded() { downloaded.increment(); }
    public void expired(long count) { expired.increment(Math.max(0L, count)); }
    public void cleanupFailed() { cleanupFailures.increment(); }
    public void cleanupRepaired() { cleanupRepairs.increment(); }
    public void metadataPurged(long count) { metadataPurged.increment(Math.max(0L, count)); }
    public void monitorFailed() { monitorFailures.increment(); }
    public void update(AuditExportBacklogSnapshot snapshot) {
        backlog.set(snapshot.pendingOrProcessing());
        overdue.set(snapshot.overdue());
        oldestAgeSeconds.set(snapshot.oldestAgeSeconds());
    }
}
