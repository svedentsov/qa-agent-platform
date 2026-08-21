package com.svedentsov.qa.pushquality.application.port.audit;

import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Canonical validation policy shared by immutable audit commands.
 */
public final class PushAuditContractPolicy {

    private PushAuditContractPolicy() {
    }

    public static void requireCoordinates(
        UUID projectId,
        UUID runId,
        Instant occurredAt
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(runId, "runId");
        Objects.requireNonNull(occurredAt, "occurredAt");
    }

    public static void requireExportCoordinates(
        UUID projectId,
        UUID runId,
        UUID exportId,
        Instant occurredAt
    ) {
        requireCoordinates(projectId, runId, occurredAt);
        Objects.requireNonNull(exportId, "exportId");
    }

    public static void requireRowCoordinates(
        UUID projectId,
        UUID runId,
        UUID rowEvaluationId,
        UUID sourceId,
        Instant occurredAt
    ) {
        requireCoordinates(projectId, runId, occurredAt);
        Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        Objects.requireNonNull(sourceId, "sourceId");
    }

    public static void requireTransition(
        RowEvaluationStatus previousStatus,
        RowEvaluationStatus requiredPreviousStatus,
        RowEvaluationStatus newStatus,
        RowEvaluationStatus requiredNewStatus,
        boolean contributesToBatchVerdict
    ) {
        if (previousStatus != requiredPreviousStatus
            || newStatus != requiredNewStatus) {
            throw new IllegalArgumentException(
                "row evaluation audit transition is invalid"
            );
        }
        if (contributesToBatchVerdict) {
            throw new IllegalArgumentException(
                "individual evaluation cannot affect batch verdict"
            );
        }
    }

    public static void requireStartTransition(
        RowEvaluationStatus previousStatus,
        RowEvaluationStatus newStatus,
        boolean contributesToBatchVerdict
    ) {
        if ((previousStatus != RowEvaluationStatus.COMPLETED
            && previousStatus != RowEvaluationStatus.CANCELLED)
            || newStatus != RowEvaluationStatus.QUEUED
            || contributesToBatchVerdict) {
            throw new IllegalArgumentException(
                "row evaluation start transition is invalid"
            );
        }
    }

    public static void requireCancellationTransition(
        RowEvaluationStatus previousStatus,
        RowEvaluationStatus newStatus,
        boolean contributesToBatchVerdict
    ) {
        if ((previousStatus != RowEvaluationStatus.QUEUED
            && previousStatus != RowEvaluationStatus.VALIDATING
            && previousStatus != RowEvaluationStatus.EVALUATING
            && previousStatus != RowEvaluationStatus.AGGREGATING)
            || newStatus != RowEvaluationStatus.CANCELLED
            || contributesToBatchVerdict) {
            throw new IllegalArgumentException(
                "row evaluation cancellation transition is invalid"
            );
        }
    }

    public static void positive(int value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(
                field + " must be positive"
            );
        }
    }

    public static void positiveBounded(
        int value,
        int maximum,
        String field
    ) {
        if (value < 1 || value > maximum) {
            throw new IllegalArgumentException(
                field + " must be between 1 and " + maximum
            );
        }
    }

    public static String sha256(String value, String field) {
        String normalized = normalized(value);
        if (normalized == null || !normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                field + " must be a lowercase SHA-256 hash"
            );
        }
        return normalized;
    }

    public static String machineCode(String value, String field) {
        String normalized = normalized(value);
        if (normalized == null
            || !normalized.matches("[A-Z][A-Z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                field + " must be a bounded uppercase machine code"
            );
        }
        return normalized;
    }

    public static String versionId(String value, String field) {
        String normalized = normalized(value);
        if (normalized == null
            || !normalized.matches(
            "[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}"
        )) {
            throw new IllegalArgumentException(
                field + " must be a bounded version identifier"
            );
        }
        return normalized;
    }

    public static String stableIdentity(String value, String field) {
        String normalized = normalized(value);
        if (normalized == null
            || normalized.length() > 200
            || normalized.chars().anyMatch(character ->
            character <= 0x1F || character == 0x7F)) {
            throw new IllegalArgumentException(
                field + " must be a stable bounded identity"
            );
        }
        return normalized;
    }

    public static String validateReasonReference(String value) {
        String normalized = normalized(value);
        if (normalized == null
            || !normalized.matches(
            "USER_REASON_SHA256:[0-9a-f]{64}"
        )) {
            throw new IllegalArgumentException(
                "reasonReference must be a redacted SHA-256 reference"
            );
        }
        return normalized;
    }

    public static BigDecimal score(BigDecimal value, String field) {
        BigDecimal required = Objects.requireNonNull(value, field);
        if (required.compareTo(BigDecimal.ZERO) < 0
            || required.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException(
                field + " must be between 0 and 100"
            );
        }
        return required;
    }

    private static String normalized(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
