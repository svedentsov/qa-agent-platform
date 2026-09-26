package com.svedentsov.qa.pushquality.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Privacy-safe identity shared by every user-triggered Push Quality operation.
 *
 * <p>The raw idempotency key and request payload never enter the contract. A
 * server ledger persists only an operation kind, typed resource scope, an
 * opaque generation, the key hash and a canonical request fingerprint. Keys
 * generation is part of the key so retries remain deterministic.</p>
 */
public final class PushOperationContracts {

    /**
     * Canonical prefix emitted by current Push Quality clients.
     */
    public static final String KEY_PREFIX = "push-op-v1:";
    private static final Pattern VERSIONED_KEY = Pattern.compile(
        "^push-op-v1:([a-z][a-z0-9-]{1,39}):g([1-9][0-9]{0,8}):"
            + "([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-"
            + "[0-9a-f]{4}-[0-9a-f]{12})$"
    );
    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");

    private PushOperationContracts() {
    }

    public enum OperationKind {
        RUN_CANCEL("run-cancel"),
        RUN_DRAFT_EXPIRE("run-draft-expire"),
        RUN_DELETE("run-delete"),
        RUN_TECHNICAL_RETRY("run-retry"),
        ROW_EVALUATION_CREATE("row-create"),
        EVALUATOR_RERUN_CREATE("evaluator-rerun"),
        ROW_TECHNICAL_RETRY("row-retry"),
        ROW_EVALUATION_CANCEL("row-cancel"),
        CORRECTED_RUN_CREATE("corrected-run"),
        CORRECTED_EXPORT_CREATE("corrected-export"),
        PERSONALIZATION_DECISION("personalization-decision"),
        PERSONALIZATION_SEND("personalization-send"),
        PERSONALIZATION_OUTCOME("personalization-outcome");

        private final String wireName;

        OperationKind(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }
    }

    public sealed interface OperationScope permits
        RunScope,
        RowCreateScope,
        RowEvaluationScope,
        EvaluatorRerunScope,
        CorrectedRunScope,
        ExportScope,
        PersonalizationDecisionScope,
        DecisionScope {

        UUID projectId();
    }

    public record RunScope(UUID projectId, UUID runId)
        implements OperationScope {

        public RunScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
        }
    }

    public record RowCreateScope(
        UUID projectId,
        UUID runId,
        UUID rowId
    ) implements OperationScope {

        public RowCreateScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
        }
    }

    public record RowEvaluationScope(
        UUID projectId,
        UUID runId,
        UUID rowId,
        UUID rowEvaluationId
    ) implements OperationScope {

        public RowEvaluationScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        }
    }

    public record EvaluatorRerunScope(
        UUID projectId,
        UUID runId,
        String evaluatorCode
    ) implements OperationScope {

        public EvaluatorRerunScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            evaluatorCode = PushEvaluatorRerunContracts.evaluatorCode(
                evaluatorCode
            );
        }
    }

    public record CorrectedRunScope(
        UUID projectId,
        UUID parentRunId,
        UUID rowId,
        UUID rowEvaluationId
    ) implements OperationScope {

        public CorrectedRunScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(parentRunId, "parentRunId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
        }
    }

    public record ExportScope(
        UUID projectId,
        UUID runId,
        String requester
    ) implements OperationScope {

        public ExportScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            requester = bounded(requester, "requester", 255);
        }

        @Override
        public String toString() {
            return "ExportScope[projectId=" + projectId
                + ", runId=" + runId + ", requester=[REDACTED]]";
        }
    }

    public record DecisionScope(
        UUID projectId,
        UUID decisionId
    ) implements OperationScope {

        public DecisionScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(decisionId, "decisionId");
        }
    }

    public record PersonalizationDecisionScope(
        UUID projectId,
        UUID contextSnapshotId,
        UUID experimentId
    ) implements OperationScope {

        public PersonalizationDecisionScope {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(contextSnapshotId, "contextSnapshotId");
            Objects.requireNonNull(experimentId, "experimentId");
        }
    }

    public record OperationIdentity(
        OperationKind kind,
        OperationScope scope,
        long generation,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {

        public OperationIdentity {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(scope, "scope");
            if (generation < 0 || generation > 999_999_999L) {
                throw new IllegalArgumentException(
                    "operation generation must be within [0, 999999999]"
                );
            }
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
        }

        @Override
        public String toString() {
            return "OperationIdentity[kind=" + kind
                + ", scope=" + scope
                + ", generation=" + generation
                + ", idempotencyKeyHash=[SHA256]"
                + ", requestFingerprint=[SHA256]]";
        }
    }

    public static OperationIdentity identity(
        OperationKind kind,
        OperationScope scope,
        String rawIdempotencyKey,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {
        return new OperationIdentity(
            kind,
            scope,
            generation(kind, rawIdempotencyKey),
            idempotencyKeyHash,
            requestFingerprint
        );
    }

    /**
     * Returns zero for a legacy opaque key. A versioned key is fail-closed:
     * its embedded operation kind must match the server endpoint.
     */
    public static long generation(
        OperationKind expectedKind,
        String rawIdempotencyKey
    ) {
        Objects.requireNonNull(expectedKind, "expectedKind");
        String value = Objects.requireNonNull(
            rawIdempotencyKey,
            "rawIdempotencyKey"
        ).trim();
        if (!value.startsWith(KEY_PREFIX)) {
            return 0L;
        }
        Matcher matcher = VERSIONED_KEY.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                "Versioned Push operation key is malformed"
            );
        }
        if (!expectedKind.wireName().equals(matcher.group(1))) {
            throw new IllegalArgumentException(
                "Push operation key kind does not match endpoint"
            );
        }
        UUID.fromString(matcher.group(3));
        return Long.parseLong(matcher.group(2));
    }

    public static String framedFingerprint(
        String contractVersion,
        String... values
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, bounded(contractVersion, "contractVersion", 120));
            for (String value : values) {
                update(digest, Objects.requireNonNull(value, "fingerprint part"));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint Push operation",
                error
            );
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES)
            .putInt(bytes.length)
            .array());
        digest.update(bytes);
    }

    private static String hash(String value, String field) {
        String normalized = value == null ? null : value.trim();
        if (normalized == null || !SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(
                field + " must be a lowercase SHA-256 hash"
            );
        }
        return normalized;
    }

    private static String bounded(String value, String field, int maximum) {
        String normalized = value == null ? null : value.trim();
        if (normalized == null
            || normalized.isEmpty()
            || normalized.length() > maximum
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
                field + " must be bounded and printable"
            );
        }
        return normalized;
    }
}
