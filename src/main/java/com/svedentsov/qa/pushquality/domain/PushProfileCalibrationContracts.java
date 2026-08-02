package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Typed contracts for durable profile-prompt quality checks. */
public final class PushProfileCalibrationContracts {

    public static final String CONTRACT_VERSION =
            "push-profile-calibration-v1";
    public static final String FINGERPRINT_VERSION =
            "push-profile-calibration-fingerprint-v1";
    public static final int DEVELOPMENT_CASES = 20;
    public static final int DEVELOPMENT_REPEATS = 1;
    public static final int ACCEPTANCE_REPEATS = 3;
    public static final Duration REPORT_VALIDITY = Duration.ofDays(90);

    private PushProfileCalibrationContracts() {
    }

    public enum CheckKind {
        DEVELOPMENT,
        ACCEPTANCE
    }

    public enum JobStatus {
        QUEUED,
        RUNNING,
        PASSED,
        FAILED
    }

    public enum ExposureState {
        NOT_APPLICABLE,
        RESERVED,
        EXPOSED
    }

    /** Exact immutable prompt/config binding captured when the job starts. */
    public record PromptBinding(
            SemanticTaskType taskType,
            PromptSource source,
            UUID promptVersionId,
            Integer promptVersion,
            String builtInVersion,
            String promptDigest,
            PromptProtection protection
    ) {

        public PromptBinding {
            taskType = Objects.requireNonNull(taskType, "taskType");
            source = Objects.requireNonNull(source, "source");
            promptDigest = hash(promptDigest, "promptDigest");
            protection = Objects.requireNonNull(protection, "protection");
            if (source == PromptSource.BUILT_IN) {
                if (promptVersionId != null || promptVersion != null) {
                    throw new IllegalArgumentException(
                            "Built-in prompt cannot reference a version row"
                    );
                }
                builtInVersion = text(
                        builtInVersion,
                        "builtInVersion",
                        80
                );
            } else {
                Objects.requireNonNull(promptVersionId, "promptVersionId");
                if (promptVersion == null || promptVersion < 1
                        || builtInVersion != null) {
                    throw new IllegalArgumentException(
                            "Stored prompt version binding is invalid"
                    );
                }
            }
        }

        public String versionBinding() {
            return source == PromptSource.BUILT_IN
                    ? "built-in:" + builtInVersion
                    : "profile-version:" + promptVersionId
                    + ":" + promptVersion;
        }
    }

    public record DiagnosticCount(String code, int count) {

        public DiagnosticCount {
            code = machineCode(code, "code");
            if (count < 1) {
                throw new IllegalArgumentException(
                        "Diagnostic count must be positive"
                );
            }
        }
    }

    /** Privacy-safe aggregate only; examples and raw prompt text are absent. */
    public record CalibrationAggregate(
            int evaluatedObservations,
            int oracleMismatchCount,
            BigDecimal firstAttemptSchemaSuccess,
            BigDecimal timeoutRate,
            BigDecimal runtimeUnavailableRate,
            BigDecimal weightedKappa,
            BigDecimal calibratedReliability,
            long inputTokens,
            long outputTokens,
            long p95LatencyMillis,
            String reportDigest,
            List<DiagnosticCount> diagnostics
    ) {

        public CalibrationAggregate {
            if (evaluatedObservations < 1
                    || oracleMismatchCount < 0
                    || inputTokens < 0
                    || outputTokens < 0
                    || p95LatencyMillis < 0) {
                throw new IllegalArgumentException(
                        "Calibration aggregate counters are invalid"
                );
            }
            rate(firstAttemptSchemaSuccess, "firstAttemptSchemaSuccess");
            rate(timeoutRate, "timeoutRate");
            rate(runtimeUnavailableRate, "runtimeUnavailableRate");
            optionalRate(weightedKappa, "weightedKappa");
            optionalRate(calibratedReliability, "calibratedReliability");
            if (reportDigest != null) {
                reportDigest = hash(reportDigest, "reportDigest");
            }
            diagnostics = List.copyOf(diagnostics);
        }
    }

    public record CalibrationJobView(
            String contractVersion,
            UUID id,
            UUID projectId,
            UUID draftId,
            long draftRevision,
            UUID profileFamilyId,
            CheckKind kind,
            JobStatus status,
            PromptBinding prompt,
            String modelRuntimeFingerprint,
            String taskFingerprint,
            String calibrationFingerprint,
            String corpusVersion,
            String corpusManifestDigest,
            String oracleVersion,
            String locale,
            ExposureState exposureState,
            int completed,
            int total,
            CalibrationAggregate aggregate,
            String failureCode,
            String requestedBy,
            Instant requestedAt,
            Instant startedAt,
            Instant completedAt,
            Instant reportExpiresAt
    ) {

        public CalibrationJobView {
            contractVersion = text(
                    contractVersion,
                    "contractVersion",
                    80
            );
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(draftId, "draftId");
            Objects.requireNonNull(profileFamilyId, "profileFamilyId");
            if (draftRevision < 1 || completed < 0 || total < 1
                    || completed > total) {
                throw new IllegalArgumentException(
                        "Calibration job progress is invalid"
                );
            }
            kind = Objects.requireNonNull(kind, "kind");
            status = Objects.requireNonNull(status, "status");
            prompt = Objects.requireNonNull(prompt, "prompt");
            modelRuntimeFingerprint = hash(
                    modelRuntimeFingerprint,
                    "modelRuntimeFingerprint"
            );
            taskFingerprint = hash(taskFingerprint, "taskFingerprint");
            calibrationFingerprint = hash(
                    calibrationFingerprint,
                    "calibrationFingerprint"
            );
            corpusVersion = text(corpusVersion, "corpusVersion", 120);
            corpusManifestDigest = hash(
                    corpusManifestDigest,
                    "corpusManifestDigest"
            );
            oracleVersion = text(oracleVersion, "oracleVersion", 120);
            locale = text(locale, "locale", 40);
            exposureState = Objects.requireNonNull(
                    exposureState,
                    "exposureState"
            );
            if ((kind == CheckKind.DEVELOPMENT)
                    != (exposureState == ExposureState.NOT_APPLICABLE)) {
                throw new IllegalArgumentException(
                        "Calibration exposure state does not match job kind"
                );
            }
            if ((status == JobStatus.PASSED || status == JobStatus.FAILED)
                    != (completedAt != null)) {
                throw new IllegalArgumentException(
                        "Calibration terminal timestamp is invalid"
                );
            }
            if (status == JobStatus.PASSED && completed != total) {
                throw new IllegalArgumentException(
                        "Passed calibration must be complete"
                );
            }
            if ((aggregate == null) != (status == JobStatus.QUEUED
                    || status == JobStatus.RUNNING
                    || failureCode != null)) {
                // A failed execution may have only a bounded failure code. A
                // completed quality decision always carries an aggregate.
                if (!(status == JobStatus.FAILED
                        && aggregate != null
                        && failureCode != null)) {
                    throw new IllegalArgumentException(
                            "Calibration result binding is invalid"
                    );
                }
            }
            if (failureCode != null) {
                failureCode = machineCode(failureCode, "failureCode");
            }
            requestedBy = text(requestedBy, "requestedBy", 255);
            requestedAt = Objects.requireNonNull(
                    requestedAt,
                    "requestedAt"
            );
            if (startedAt != null && startedAt.isBefore(requestedAt)) {
                throw new IllegalArgumentException(
                        "Calibration start precedes request"
                );
            }
            if (completedAt != null && startedAt == null) {
                throw new IllegalArgumentException(
                        "Terminal calibration has no start time"
                );
            }
            if (reportExpiresAt != null
                    && (status != JobStatus.PASSED
                    || kind != CheckKind.ACCEPTANCE
                    || !reportExpiresAt.isAfter(completedAt))) {
                throw new IllegalArgumentException(
                        "Calibration report expiry is invalid"
                );
            }
        }

        public PromptQualityState qualityState() {
            if (kind == CheckKind.ACCEPTANCE
                    && status == JobStatus.PASSED
                    && reportExpiresAt != null) {
                return PromptQualityState.CALIBRATED;
            }
            if (kind == CheckKind.DEVELOPMENT
                    && status == JobStatus.PASSED) {
                return PromptQualityState.DEVELOPMENT_PASSED;
            }
            return PromptQualityState.NEEDS_CHECK;
        }
    }

    private static void rate(BigDecimal value, String field) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0
                || value.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void optionalRate(BigDecimal value, String field) {
        if (value != null) {
            rate(value, field);
        }
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    private static String machineCode(String value, String field) {
        if (value == null
                || !value.matches("[A-Z][A-Z0-9_]{1,95}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    private static String text(String value, String field, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }
}
