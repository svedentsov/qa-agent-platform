package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationProfileKey;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationHarness.CalibrationReport;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistryPort;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationRegistryPort.StoredCalibrationReport;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.function.BiFunction;

/**
 * PostgreSQL append-only calibration report registry.
 */
@Component
public final class PostgresPushSemanticCalibrationRegistryAdapter
        implements PushSemanticCalibrationRegistryPort {

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresPushSemanticCalibrationRegistryAdapter(
            DatabaseClient database,
            ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<StoredCalibrationReport> putIfAbsent(
            StoredCalibrationReport stored
    ) {
        StoredCalibrationReport required = Objects.requireNonNull(
                stored,
                "stored"
        );
        CalibrationReport report = required.report();
        CalibrationProfileKey profile = report.profile();
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                        INSERT INTO push_semantic_calibration_reports (
                            report_digest, harness_version,
                            threshold_version, corpus_manifest_digest,
                            profile_version, model_fingerprint, locale,
                            semantic_task_type, rubric_version,
                            taxonomy_version, repeat_count, evaluated_at,
                            expires_at, status, gating_mode,
                            calibrated_reliability, report_json, created_at
                        ) VALUES (
                            :reportDigest, :harnessVersion,
                            :thresholdVersion, :corpusManifestDigest,
                            :profileVersion, :modelFingerprint, :locale,
                            :taskType, :rubricVersion,
                            :taxonomyVersion, :repeatCount, :evaluatedAt,
                            :expiresAt, :status, :gatingMode,
                            :reliability, :reportJson, clock_timestamp()
                        )
                        ON CONFLICT (report_digest) DO NOTHING
                        """)
                .bind("reportDigest", report.reportDigest())
                .bind("harnessVersion", report.harnessVersion())
                .bind("thresholdVersion", report.thresholdVersion())
                .bind(
                        "corpusManifestDigest",
                        report.corpusManifestDigest()
                )
                .bind("profileVersion", profile.profileVersion())
                .bind("modelFingerprint", profile.modelFingerprint())
                .bind("locale", profile.locale())
                .bind("taskType", profile.taskType().name())
                .bind("rubricVersion", profile.rubricVersion())
                .bind("taxonomyVersion", profile.taxonomyVersion())
                .bind("repeatCount", report.repeatCount())
                .bind("evaluatedAt", timestamp(report.evaluatedAt()))
                .bind("expiresAt", timestamp(required.expiresAt()))
                .bind("status", report.status().name())
                .bind("gatingMode", report.gatingMode().name())
                .bind(
                        "reportJson",
                        json(report)
                );
        insert = report.calibratedReliability() == null
                ? insert.bindNull(
                "reliability",
                java.math.BigDecimal.class
        )
                : insert.bind(
                "reliability",
                report.calibratedReliability()
        );
        return insert
                .fetch()
                .rowsUpdated()
                .then(findByDigest(report.reportDigest()))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "calibration report was not persisted"
                )));
    }

    @Override
    public Mono<StoredCalibrationReport> findLatest(
            CalibrationProfileKey profile
    ) {
        CalibrationProfileKey required = Objects.requireNonNull(
                profile,
                "profile"
        );
        return database.sql("""
                        SELECT report_json, expires_at
                          FROM push_semantic_calibration_reports
                         WHERE profile_version = :profileVersion
                           AND model_fingerprint = :modelFingerprint
                           AND locale = :locale
                           AND semantic_task_type = :taskType
                           AND rubric_version = :rubricVersion
                           AND taxonomy_version = :taxonomyVersion
                         ORDER BY evaluated_at DESC, report_digest DESC
                         LIMIT 1
                        """)
                .bind("profileVersion", required.profileVersion())
                .bind(
                        "modelFingerprint",
                        required.modelFingerprint()
                )
                .bind("locale", required.locale())
                .bind("taskType", required.taskType().name())
                .bind("rubricVersion", required.rubricVersion())
                .bind("taxonomyVersion", required.taxonomyVersion())
                .map(rowMapper())
                .one();
    }

    private Mono<StoredCalibrationReport> findByDigest(String digest) {
        return database.sql("""
                        SELECT report_json, expires_at
                          FROM push_semantic_calibration_reports
                         WHERE report_digest = :reportDigest
                        """)
                .bind("reportDigest", digest)
                .map(rowMapper())
                .one();
    }

    private BiFunction<Row, RowMetadata, StoredCalibrationReport>
    rowMapper() {
        return (row, metadata) -> new StoredCalibrationReport(
                readReport(row.get("report_json", Json.class)),
                instant(row.get("expires_at", OffsetDateTime.class))
        );
    }

    private Json json(CalibrationReport report) {
        try {
            return Json.of(mapper.writeValueAsString(report));
        } catch (Exception exception) {
            throw new IllegalArgumentException(
                    "could not serialize calibration report",
                    exception
            );
        }
    }

    private CalibrationReport readReport(Json value) {
        if (value == null) {
            throw new IllegalStateException(
                    "calibration report JSON is missing"
            );
        }
        try {
            return mapper.readValue(
                    value.asString(),
                    CalibrationReport.class
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "could not deserialize calibration report",
                    exception
            );
        }
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(OffsetDateTime value) {
        if (value == null) {
            throw new IllegalStateException(
                    "calibration timestamp is missing"
            );
        }
        return value.toInstant();
    }
}
