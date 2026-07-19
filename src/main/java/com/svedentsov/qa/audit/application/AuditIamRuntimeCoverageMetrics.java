package com.svedentsov.qa.audit.application;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/** Aggregate-only metrics for the latest bounded IAM source-identity reconciliation window. */
@Component
public final class AuditIamRuntimeCoverageMetrics {

    private final AtomicLong expected = new AtomicLong();
    private final AtomicLong actual = new AtomicLong();
    private final AtomicLong missing = new AtomicLong();
    private final AtomicLong known = new AtomicLong();

    public AuditIamRuntimeCoverageMetrics(MeterRegistry registry) {
        registry.gauge("audit.source.runtime.iam.window.expected", expected, AtomicLong::doubleValue);
        registry.gauge("audit.source.runtime.iam.window.actual", actual, AtomicLong::doubleValue);
        registry.gauge("audit.source.runtime.iam.window.missing", missing, AtomicLong::doubleValue);
        registry.gauge("audit.source.runtime.iam.window.known", known, AtomicLong::doubleValue);
    }

    public void update(IamAuditBackfillReport report) {
        if (report == null) {
            expected.set(0L);
            actual.set(0L);
            missing.set(0L);
            known.set(0L);
            return;
        }
        expected.set(report.expectedEvents());
        actual.set(report.actualEvents());
        missing.set(report.missingEvents());
        known.set(report.coverageKnown() ? 1L : 0L);
    }
}
