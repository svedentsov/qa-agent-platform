package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationReport;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;

/**
 * Durable append-only boundary for immutable calibration reports.
 */
public interface PushSemanticCalibrationRegistryPort {

    Mono<StoredCalibrationReport> putIfAbsent(
            StoredCalibrationReport report
    );

    Mono<StoredCalibrationReport> findLatest(
            CalibrationProfileKey profile
    );

    record StoredCalibrationReport(
            CalibrationReport report,
            Instant expiresAt
    ) {

        public StoredCalibrationReport {
            report = Objects.requireNonNull(report, "report");
            expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(report.evaluatedAt())) {
                throw new IllegalArgumentException(
                        "calibration expiry must follow evaluation"
                );
            }
        }
    }
}
