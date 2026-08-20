package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.ClusteringProfile;
import com.svedentsov.qa.pushquality.domain.PushSemanticDuplicateContracts.SemanticRow;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class PushSemanticClusteringContracts {

    public static final int EMBEDDING_DIMENSIONS = 1_024;
    public static final int MAX_EMBEDDING_BATCH_SIZE = 256;
    public static final int MAX_CANDIDATE_PAGE_SIZE = 4_096;

    private PushSemanticClusteringContracts() {
    }

    public enum ClusteringStatus {
        RUNNING,
        COMPLETED,
        PARTIAL,
        FAILED,
        NOT_APPLICABLE,
        NOT_CONFIGURED
    }

    public record ProfileDocument(
        UUID projectId,
        UUID runId,
        String configFingerprint,
        String inputFingerprint,
        int totalRows,
        JsonNode thresholds,
        Instant retentionDeadline
    ) {

        public ProfileDocument {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            requireHash(configFingerprint, "configFingerprint");
            requireHash(inputFingerprint, "inputFingerprint");
            if (totalRows < 1) {
                throw new IllegalArgumentException(
                    "semantic clustering totalRows must be positive"
                );
            }
            thresholds = Objects.requireNonNull(thresholds, "thresholds")
                .deepCopy();
            // The canonical source deadline is published only when the
            // parent evaluation becomes terminal. Semantic data created
            // during AGGREGATING therefore carries a provisional null that
            // the database finalizes to the exact source_expires_at value.
        }

        @Override
        public JsonNode thresholds() {
            return thresholds.deepCopy();
        }
    }

    public record RuntimeProfile(
        String profileVersion,
        ClusteringProfile analyzerProfile,
        String embeddingModelDigest,
        String normalizationVersion,
        int dimensions,
        int embeddingBatchSize,
        int candidatePageSize,
        double minimumEffectiveVariants
    ) {

        public RuntimeProfile {
            profileVersion = requireVersion(
                profileVersion,
                "profileVersion"
            );
            analyzerProfile = Objects.requireNonNull(
                analyzerProfile,
                "analyzerProfile"
            );
            requireHash(embeddingModelDigest, "embeddingModelDigest");
            normalizationVersion = requireVersion(
                normalizationVersion,
                "normalizationVersion"
            );
            if (dimensions != EMBEDDING_DIMENSIONS) {
                throw new IllegalArgumentException(
                    "semantic clustering requires "
                        + EMBEDDING_DIMENSIONS
                        + " embedding dimensions"
                );
            }
            if (embeddingBatchSize < 1
                || embeddingBatchSize > MAX_EMBEDDING_BATCH_SIZE) {
                throw new IllegalArgumentException(
                    "embeddingBatchSize is out of bounds"
                );
            }
            if (candidatePageSize < 1
                || candidatePageSize > MAX_CANDIDATE_PAGE_SIZE) {
                throw new IllegalArgumentException(
                    "candidatePageSize is out of bounds"
                );
            }
            if (candidatePageSize
                < analyzerProfile.maxCandidatesPerContent()) {
                throw new IllegalArgumentException(
                    "candidatePageSize must cover one content candidate set"
                );
            }
            if (!Double.isFinite(minimumEffectiveVariants)
                || minimumEffectiveVariants < 1.0
                || minimumEffectiveVariants > 100.0) {
                throw new IllegalArgumentException(
                    "minimumEffectiveVariants must be within [1, 100]"
                );
            }
        }

        public RuntimeProfile(
            String profileVersion,
            ClusteringProfile analyzerProfile,
            String embeddingModelDigest,
            String normalizationVersion,
            int dimensions,
            int embeddingBatchSize,
            int candidatePageSize
        ) {
            this(
                profileVersion,
                analyzerProfile,
                embeddingModelDigest,
                normalizationVersion,
                dimensions,
                embeddingBatchSize,
                candidatePageSize,
                2.0
            );
        }
    }

    public record EmbeddingInput(
        String contentHash,
        String normalizedContent
    ) {

        public EmbeddingInput {
            requireHash(contentHash, "contentHash");
            if (normalizedContent == null
                || normalizedContent.isBlank()
                || normalizedContent.codePointCount(
                0,
                normalizedContent.length()
            ) > 8_192) {
                throw new IllegalArgumentException(
                    "normalized semantic content is invalid"
                );
            }
        }

        @Override
        public String toString() {
            return "EmbeddingInput[contentHash="
                + contentHash
                + ", normalizedContent=REDACTED]";
        }
    }

    public record EmbeddedContent(
        String contentHash,
        float[] embedding
    ) {

        public EmbeddedContent {
            requireHash(contentHash, "contentHash");
            if (embedding == null
                || embedding.length != EMBEDDING_DIMENSIONS) {
                throw new IllegalArgumentException(
                    "semantic embedding dimensions mismatch"
                );
            }
            embedding = embedding.clone();
            double norm = 0;
            for (float component : embedding) {
                if (!Float.isFinite(component)) {
                    throw new IllegalArgumentException(
                        "semantic embedding contains non-finite values"
                    );
                }
                norm += (double) component * component;
            }
            if (norm == 0) {
                throw new IllegalArgumentException(
                    "semantic embedding must have a non-zero norm"
                );
            }
        }

        @Override
        public float[] embedding() {
            return embedding.clone();
        }

        @Override
        public String toString() {
            return "EmbeddedContent[contentHash="
                + contentHash
                + ", embedding=REDACTED]";
        }
    }

    public record ContentMembership(
        String subjectKeyHmac,
        String contentHash,
        List<SemanticRow> rows
    ) {

        public ContentMembership {
            requireHash(subjectKeyHmac, "subjectKeyHmac");
            requireHash(contentHash, "contentHash");
            rows = List.copyOf(rows == null ? List.of() : rows);
            if (rows.isEmpty()) {
                throw new IllegalArgumentException(
                    "semantic content membership cannot be empty"
                );
            }
        }
    }

    public record ClusteringStart(
        UUID projectId,
        UUID runId,
        String configFingerprint,
        RuntimeProfile profile,
        String inputFingerprint,
        int totalRows,
        Instant retentionDeadline
    ) {

        public ClusteringStart {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            requireHash(configFingerprint, "configFingerprint");
            Objects.requireNonNull(profile, "profile");
            requireHash(inputFingerprint, "inputFingerprint");
            if (totalRows < 1) {
                throw new IllegalArgumentException(
                    "semantic clustering totalRows must be positive"
                );
            }
            // See ProfileDocument: null is the only safe provisional value.
        }
    }

    public record ClusteringReceipt(
        UUID projectId,
        UUID runId,
        String configFingerprint,
        ClusteringStatus status,
        String profileVersion,
        String inputFingerprint,
        int totalRows,
        int eligibleRows,
        int embeddedRows,
        int clusteredRows,
        int nearDuplicateRows,
        Double effectiveVariantCount,
        String reasonCode,
        Map<String, Long> reasonCounts
    ) {

        public ClusteringReceipt {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            requireHash(configFingerprint, "configFingerprint");
            Objects.requireNonNull(status, "status");
            profileVersion = optionalVersion(
                profileVersion,
                "profileVersion"
            );
            if (inputFingerprint != null) {
                requireHash(inputFingerprint, "inputFingerprint");
            }
            if (totalRows < 0
                || eligibleRows < 0
                || eligibleRows > totalRows
                || embeddedRows < 0
                || embeddedRows > eligibleRows
                || clusteredRows < 0
                || clusteredRows > embeddedRows
                || nearDuplicateRows < 0
                || nearDuplicateRows > clusteredRows
                || effectiveVariantCount != null
                && (!Double.isFinite(effectiveVariantCount)
                || effectiveVariantCount < 1.0)) {
                throw new IllegalArgumentException(
                    "semantic clustering receipt counters are invalid"
                );
            }
            reasonCode = optionalCode(reasonCode, "reasonCode");
            reasonCounts = Map.copyOf(
                reasonCounts == null ? Map.of() : reasonCounts
            );
        }

        public boolean available() {
            return status == ClusteringStatus.COMPLETED;
        }

        public int batchPartialFailureCount() {
            return status == ClusteringStatus.PARTIAL
                || status == ClusteringStatus.FAILED
                ? 1
                : 0;
        }
    }

    public record ClusteringOutcome(
        ClusteringReceipt receipt,
        List<String> diagnosticCodes
    ) {

        public ClusteringOutcome {
            Objects.requireNonNull(receipt, "receipt");
            diagnosticCodes = List.copyOf(
                diagnosticCodes == null ? List.of() : diagnosticCodes
            );
            if (diagnosticCodes.size() > 16) {
                throw new IllegalArgumentException(
                    "semantic clustering diagnostics are unbounded"
                );
            }
        }

        public static ClusteringOutcome of(ClusteringReceipt receipt) {
            return new ClusteringOutcome(
                receipt,
                receipt.reasonCode() == null
                    ? List.of()
                    : List.of(receipt.reasonCode())
            );
        }
    }

    private static void requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                field + " must be a lowercase SHA-256 hash"
            );
        }
    }

    private static String requireVersion(String value, String field) {
        if (value == null
            || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                field + " must be a bounded version"
            );
        }
        return value;
    }

    private static String optionalVersion(String value, String field) {
        return value == null ? null : requireVersion(value, field);
    }

    private static String optionalCode(String value, String field) {
        if (value == null) {
            return null;
        }
        if (!value.matches("[A-Z][A-Z0-9_]{0,79}")) {
            throw new IllegalArgumentException(
                field + " must be a bounded code"
            );
        }
        return value;
    }
}
