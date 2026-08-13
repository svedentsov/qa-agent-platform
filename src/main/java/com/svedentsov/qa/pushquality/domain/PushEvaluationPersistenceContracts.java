package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.BatchRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.RowDecision;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushExactDuplicateAnalyzer.RowDuplicateSignal;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.SemanticVersionSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class PushEvaluationPersistenceContracts {

    private PushEvaluationPersistenceContracts() {
    }

    public record EvaluationContext(
        UUID runId,
        UUID projectId,
        UUID rootRunId,
        UUID parentRunId,
        RunType runType,
        String ownerId,
        ColumnMapping columnMapping,
        int expectedRows,
        int profileVersion,
        String configFingerprint,
        ProviderLimitProfile providerLimits,
        boolean duplicateRecipientHardGate,
        Instant startedAt,
        SelectedCorrection selectedCorrection,
        BatchSemanticContext batchSemantic
    ) {

        public EvaluationContext {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            rootRunId = rootRunId == null ? runId : rootRunId;
            runType = runType == null ? RunType.INITIAL : runType;
            if (ownerId == null || ownerId.isBlank()) {
                throw new IllegalArgumentException("ownerId is required");
            }
            Objects.requireNonNull(columnMapping, "columnMapping");
            if (!columnMapping.complete() || expectedRows < 1 || profileVersion < 1) {
                throw new IllegalArgumentException("invalid evaluation snapshot");
            }
            if (configFingerprint == null || !configFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("invalid config fingerprint");
            }
            providerLimits = providerLimits == null
                ? ProviderLimitProfile.unbounded()
                : providerLimits;
            Objects.requireNonNull(startedAt, "startedAt");
            if ((runType == RunType.ROW_CORRECTION)
                != (selectedCorrection != null)) {
                throw new IllegalArgumentException(
                    "corrected run evaluation requires one selected correction"
                );
            }
        }

        public EvaluationContext(
            UUID runId,
            UUID projectId,
            UUID rootRunId,
            UUID parentRunId,
            RunType runType,
            String ownerId,
            ColumnMapping columnMapping,
            int expectedRows,
            int profileVersion,
            String configFingerprint,
            ProviderLimitProfile providerLimits,
            boolean duplicateRecipientHardGate,
            Instant startedAt,
            SelectedCorrection selectedCorrection
        ) {
            this(
                runId,
                projectId,
                rootRunId,
                parentRunId,
                runType,
                ownerId,
                columnMapping,
                expectedRows,
                profileVersion,
                configFingerprint,
                providerLimits,
                duplicateRecipientHardGate,
                startedAt,
                selectedCorrection,
                null
            );
        }

        public EvaluationContext(
            UUID runId,
            UUID projectId,
            UUID rootRunId,
            UUID parentRunId,
            RunType runType,
            String ownerId,
            ColumnMapping columnMapping,
            int expectedRows,
            int profileVersion,
            String configFingerprint,
            ProviderLimitProfile providerLimits,
            boolean duplicateRecipientHardGate,
            Instant startedAt
        ) {
            this(
                runId,
                projectId,
                rootRunId,
                parentRunId,
                runType,
                ownerId,
                columnMapping,
                expectedRows,
                profileVersion,
                configFingerprint,
                providerLimits,
                duplicateRecipientHardGate,
                startedAt,
                null,
                null
            );
        }

        public EvaluationContext(
            UUID runId,
            UUID projectId,
            UUID rootRunId,
            String ownerId,
            ColumnMapping columnMapping,
            int expectedRows,
            int profileVersion,
            String configFingerprint,
            ProviderLimitProfile providerLimits,
            boolean duplicateRecipientHardGate,
            Instant startedAt
        ) {
            this(
                runId,
                projectId,
                rootRunId,
                null,
                RunType.INITIAL,
                ownerId,
                columnMapping,
                expectedRows,
                profileVersion,
                configFingerprint,
                providerLimits,
                duplicateRecipientHardGate,
                startedAt,
                null,
                null
            );
        }
    }

    public record BatchSemanticContext(
        UUID approvalId,
        String campaignType,
        String locale,
        String platformProfileVersion,
        Instant retentionDeadline,
        SemanticCachePolicy cachePolicy,
        SemanticVersionSnapshot versions,
        ProfileRuntimeSnapshot profileRuntime,
        String campaignContext
    ) {

        public BatchSemanticContext {
            Objects.requireNonNull(approvalId, "approvalId");
            if (campaignType == null || campaignType.isBlank()) {
                throw new IllegalArgumentException(
                    "campaignType is required"
                );
            }
            if (locale == null || locale.isBlank()) {
                throw new IllegalArgumentException("locale is required");
            }
            if (platformProfileVersion == null
                || platformProfileVersion.isBlank()) {
                throw new IllegalArgumentException(
                    "platformProfileVersion is required"
                );
            }
            Objects.requireNonNull(
                retentionDeadline,
                "retentionDeadline"
            );
            Objects.requireNonNull(cachePolicy, "cachePolicy");
            Objects.requireNonNull(versions, "versions");
            campaignContext = boundedNullable(
                campaignContext,
                "campaignContext",
                2_000
            );
        }

        public BatchSemanticContext(
            UUID approvalId,
            String campaignType,
            String locale,
            String platformProfileVersion,
            Instant retentionDeadline,
            SemanticCachePolicy cachePolicy,
            SemanticVersionSnapshot versions,
            ProfileRuntimeSnapshot profileRuntime
        ) {
            this(
                approvalId,
                campaignType,
                locale,
                platformProfileVersion,
                retentionDeadline,
                cachePolicy,
                versions,
                profileRuntime,
                null
            );
        }

        public BatchSemanticContext(
            UUID approvalId,
            String campaignType,
            String locale,
            String platformProfileVersion,
            Instant retentionDeadline,
            SemanticCachePolicy cachePolicy,
            SemanticVersionSnapshot versions
        ) {
            this(
                approvalId,
                campaignType,
                locale,
                platformProfileVersion,
                retentionDeadline,
                cachePolicy,
                versions,
                null,
                null
            );
        }

        private static String boundedNullable(
            String value,
            String name,
            int maxLength
        ) {
            String normalized = value == null || value.isBlank()
                ? null
                : value.trim();
            if (normalized != null && normalized.codePointCount(
                0,
                normalized.length()
            ) > maxLength) {
                throw new IllegalArgumentException(
                    name + " exceeds " + maxLength + " characters"
                );
            }
            return normalized;
        }
    }

    public record PersistedRowEvaluation(
        UUID rowId,
        UUID originRowId,
        UUID contentRevisionId,
        UUID rowEvaluationId,
        int rowNumber,
        String userIdHmac,
        String contentHash,
        String evaluationFingerprint,
        List<RuleFinding> findings,
        RowDecision decision,
        RowDuplicateSignal duplicateSignal,
        ContentMeasurements contentMeasurements,
        Instant evaluatedAt
    ) {

        public PersistedRowEvaluation {
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(originRowId, "originRowId");
            Objects.requireNonNull(contentRevisionId, "contentRevisionId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            requireHash(userIdHmac, "userIdHmac");
            requireHash(contentHash, "contentHash");
            requireHash(evaluationFingerprint, "evaluationFingerprint");
            findings = List.copyOf(findings == null ? List.of() : findings);
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(duplicateSignal, "duplicateSignal");
            contentMeasurements = contentMeasurements == null
                ? ContentMeasurements.unavailable()
                : contentMeasurements;
            Objects.requireNonNull(evaluatedAt, "evaluatedAt");
            if (!rowId.equals(decision.rowId()) || !rowId.equals(duplicateSignal.rowId())) {
                throw new IllegalArgumentException("row evaluation identity mismatch");
            }
        }

        public PersistedRowEvaluation(
            UUID rowId,
            UUID originRowId,
            UUID contentRevisionId,
            UUID rowEvaluationId,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            String evaluationFingerprint,
            List<RuleFinding> findings,
            RowDecision decision,
            RowDuplicateSignal duplicateSignal,
            Instant evaluatedAt
        ) {
            this(
                rowId,
                originRowId,
                contentRevisionId,
                rowEvaluationId,
                rowNumber,
                userIdHmac,
                contentHash,
                evaluationFingerprint,
                findings,
                decision,
                duplicateSignal,
                ContentMeasurements.unavailable(),
                evaluatedAt
            );
        }
    }

    public record ContentMeasurements(
        Integer titleCodePoints,
        Integer titleGraphemes,
        Integer titleUtf8Bytes,
        Integer descriptionCodePoints,
        Integer descriptionGraphemes,
        Integer descriptionUtf8Bytes,
        Integer payloadUtf8Bytes,
        boolean providerHardLimitExceeded
    ) {

        public ContentMeasurements {
            nonNegative(titleCodePoints, "titleCodePoints");
            nonNegative(titleGraphemes, "titleGraphemes");
            nonNegative(titleUtf8Bytes, "titleUtf8Bytes");
            nonNegative(descriptionCodePoints, "descriptionCodePoints");
            nonNegative(descriptionGraphemes, "descriptionGraphemes");
            nonNegative(descriptionUtf8Bytes, "descriptionUtf8Bytes");
            nonNegative(payloadUtf8Bytes, "payloadUtf8Bytes");
            boolean complete = titleCodePoints != null
                && titleGraphemes != null
                && titleUtf8Bytes != null
                && descriptionCodePoints != null
                && descriptionGraphemes != null
                && descriptionUtf8Bytes != null
                && payloadUtf8Bytes != null;
            boolean empty = titleCodePoints == null
                && titleGraphemes == null
                && titleUtf8Bytes == null
                && descriptionCodePoints == null
                && descriptionGraphemes == null
                && descriptionUtf8Bytes == null
                && payloadUtf8Bytes == null;
            if (!complete && !empty) {
                throw new IllegalArgumentException(
                    "content measurements must be complete or unavailable"
                );
            }
            if (empty && providerHardLimitExceeded) {
                throw new IllegalArgumentException(
                    "unavailable measurements cannot exceed a limit"
                );
            }
        }

        public static ContentMeasurements measure(
            NormalizedContent content,
            ProviderLimitProfile limits
        ) {
            Objects.requireNonNull(content, "content");
            limits = limits == null
                ? ProviderLimitProfile.unbounded()
                : limits;
            var title = PushUnicodeTextMetrics.measure(content.title());
            var description = PushUnicodeTextMetrics.measure(
                content.description()
            );
            int payload = Math.addExact(
                limits.payloadFixedUtf8Bytes(),
                Math.addExact(
                    title.utf8Bytes(),
                    description.utf8Bytes()
                )
            );
            boolean exceeded = exceeds(
                title.graphemes(),
                limits.titleGraphemeHardMax()
            ) || exceeds(
                description.graphemes(),
                limits.descriptionGraphemeHardMax()
            ) || exceeds(
                title.utf8Bytes(),
                limits.titleUtf8ByteHardMax()
            ) || exceeds(
                description.utf8Bytes(),
                limits.descriptionUtf8ByteHardMax()
            ) || exceeds(payload, limits.payloadUtf8ByteHardMax());
            return new ContentMeasurements(
                title.codePoints(),
                title.graphemes(),
                title.utf8Bytes(),
                description.codePoints(),
                description.graphemes(),
                description.utf8Bytes(),
                payload,
                exceeded
            );
        }

        public static ContentMeasurements unavailable() {
            return new ContentMeasurements(
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                false
            );
        }

        public boolean available() {
            return titleGraphemes != null;
        }

        private static boolean exceeds(int actual, Integer limit) {
            return limit != null && actual > limit;
        }

        private static void nonNegative(Integer value, String name) {
            if (value != null && value < 0) {
                throw new IllegalArgumentException(
                    name + " cannot be negative"
                );
            }
        }
    }

    public record BatchFacts(
        List<BatchRow> rows,
        int partialFailureCount,
        int batchThreshold,
        PushNumericScoringContracts.ScoreFormulaSnapshot scoreFormula
    ) {

        public BatchFacts {
            rows = List.copyOf(rows == null ? List.of() : rows);
            if (rows.isEmpty()
                || partialFailureCount < 0
                || partialFailureCount > rows.size()
                || batchThreshold < 0
                || batchThreshold > 100) {
                throw new IllegalArgumentException("invalid batch facts");
            }
        }

        public BatchFacts(
            List<BatchRow> rows,
            int partialFailureCount
        ) {
            this(rows, partialFailureCount, 0, null);
        }

        public BatchFacts(
            List<BatchRow> rows,
            int partialFailureCount,
            int batchThreshold
        ) {
            this(rows, partialFailureCount, batchThreshold, null);
        }
    }

    private static void requireHash(String value, String name) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be lowercase SHA-256");
        }
    }
}
