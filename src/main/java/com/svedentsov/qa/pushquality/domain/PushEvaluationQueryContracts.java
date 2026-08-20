package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightError;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Privacy-safe read models for the Push Quality status and rows resources.
 *
 * <p>These contracts deliberately exclude owners, raw recipient identifiers,
 * recipient HMACs, content, content hashes and private artifact locators.</p>
 */
public final class PushEvaluationQueryContracts {

    private PushEvaluationQueryContracts() {
    }

    public enum SourceState {
        AVAILABLE,
        EXPIRED,
        DELETED
    }

    public enum ContentVisibility {
        AVAILABLE,
        EXPIRED,
        DELETED
    }

    public enum JobStatus {
        QUEUED,
        CLAIMED,
        RETRY_WAIT,
        PAUSED,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    public enum SemanticState {
        NOT_REQUESTED,
        QUEUED,
        RUNNING,
        COMPLETED,
        PARTIAL,
        ABSTAINED,
        FAILED
    }

    public enum ReviewState {
        UNREVIEWED,
        PENDING,
        APPROVED,
        REJECTED,
        OVERRIDDEN
    }

    public enum RowEvaluationStatus {
        QUEUED,
        VALIDATING,
        EVALUATING,
        AGGREGATING,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    public record JobDiagnostic(
        JobStatus status,
        int checkpointRowNumber,
        int attemptCount,
        Instant nextAttemptAt,
        Instant pauseRequestedAt,
        String failureCode
    ) {

        public JobDiagnostic(
            JobStatus status,
            int checkpointRowNumber,
            int attemptCount,
            Instant nextAttemptAt,
            String failureCode
        ) {
            this(
                status,
                checkpointRowNumber,
                attemptCount,
                nextAttemptAt,
                null,
                failureCode
            );
        }

        public JobDiagnostic {
            status = Objects.requireNonNull(status, "status");
            if (checkpointRowNumber < 0 || attemptCount < 0) {
                throw new IllegalArgumentException("job counters must not be negative");
            }
            nextAttemptAt = Objects.requireNonNull(nextAttemptAt, "nextAttemptAt");
            if (status == JobStatus.PAUSED && pauseRequestedAt == null) {
                throw new IllegalArgumentException(
                    "paused job requires pauseRequestedAt"
                );
            }
            failureCode = normalized(failureCode, "failureCode", 80);
        }
    }

    public record StateTransition(
        long sequenceNumber,
        RunStatus previousStatus,
        RunStatus newStatus,
        String reasonCode,
        Instant occurredAt
    ) {

        public StateTransition {
            if (sequenceNumber < 1) {
                throw new IllegalArgumentException("sequenceNumber must be positive");
            }
            newStatus = Objects.requireNonNull(newStatus, "newStatus");
            reasonCode = normalized(reasonCode, "reasonCode", 80);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    /**
     * Safe, immutable evaluator evaluator identity shown with a historical run.
     * It intentionally contains no prompt material, provider payload or row
     * content; callers can use the code/version pair to navigate back to the
     * evaluator catalog without reconstructing a current configuration.
     */
    public record EvaluatorPlanBinding(
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String familyCode,
        String taskType
    ) {

        public EvaluatorPlanBinding {
            evaluatorCode = normalized(
                evaluatorCode,
                "evaluatorCode",
                120
            );
            evaluatorVersionId = Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException(
                    "evaluatorVersion must be positive"
                );
            }
            familyCode = normalized(familyCode, "familyCode", 120);
            taskType = normalized(taskType, "taskType", 120);
        }
    }

    /**
     * Public projection of the exact evaluator publication frozen in a run input
     * snapshot. A {@code null} value on {@link StatusProjection} means that
     * the historical run predates evaluator selection; it is never inferred from a
     * current profile or catalog state.
     */
    public record EvaluatorPlanLineage(
        UUID profileId,
        UUID profileFamilyId,
        long profileVersion,
        String publicationVersion,
        String executionPlanDigest,
        List<EvaluatorPlanBinding> bindings
    ) {

        public EvaluatorPlanLineage {
            profileId = Objects.requireNonNull(profileId, "profileId");
            profileFamilyId = Objects.requireNonNull(
                profileFamilyId,
                "profileFamilyId"
            );
            if (profileVersion < 1) {
                throw new IllegalArgumentException(
                    "evaluator profile version must be positive"
                );
            }
            publicationVersion = normalized(
                publicationVersion,
                "publicationVersion",
                120
            );
            executionPlanDigest = Objects.requireNonNull(
                nullableSha256(
                    executionPlanDigest,
                    "executionPlanDigest"
                ),
                "executionPlanDigest"
            );
            bindings = List.copyOf(bindings == null ? List.of() : bindings);
            if (bindings.isEmpty()
                || bindings.stream()
                .map(EvaluatorPlanBinding::evaluatorCode)
                .collect(java.util.stream.Collectors.toSet())
                .size() != bindings.size()) {
                throw new IllegalArgumentException(
                    "evaluator evaluator plan bindings must be non-empty and unique"
                );
            }
        }
    }

    public record StatusProjection(
        UUID runId,
        UUID projectId,
        String sourceSha256,
        String sourceFilename,
        SourceState sourceState,
        Instant retentionDeadline,
        Preflight preflight,
        RunStatus status,
        double progress,
        int totalRows,
        int processedRows,
        int partialFailureCount,
        Double totalScore,
        Verdict verdict,
        long decisionVersion,
        RunType runType,
        UUID parentRunId,
        UUID rootRunId,
        long version,
        Instant createdAt,
        Instant uploadedAt,
        Instant startedAt,
        Instant updatedAt,
        Instant completedAt,
        String failureCode,
        JobDiagnostic job,
        List<StateTransition> timeline,
        Instant observedAt,
        EvaluatorPlanLineage evaluatorPlan
    ) {

        /**
         * Compatibility constructor for status projections created before the
         * optional evaluator evaluator-plan lineage was added.
         */
        public StatusProjection(
            UUID runId,
            UUID projectId,
            String sourceSha256,
            String sourceFilename,
            SourceState sourceState,
            Instant retentionDeadline,
            Preflight preflight,
            RunStatus status,
            double progress,
            int totalRows,
            int processedRows,
            int partialFailureCount,
            Double totalScore,
            Verdict verdict,
            long decisionVersion,
            RunType runType,
            UUID parentRunId,
            UUID rootRunId,
            long version,
            Instant createdAt,
            Instant uploadedAt,
            Instant startedAt,
            Instant updatedAt,
            Instant completedAt,
            String failureCode,
            JobDiagnostic job,
            List<StateTransition> timeline,
            Instant observedAt
        ) {
            this(
                runId, projectId, sourceSha256, sourceFilename,
                sourceState, retentionDeadline, preflight, status,
                progress, totalRows, processedRows, partialFailureCount,
                totalScore, verdict, decisionVersion, runType,
                parentRunId, rootRunId, version, createdAt, uploadedAt,
                startedAt, updatedAt, completedAt, failureCode, job,
                timeline, observedAt, null
            );
        }

        /**
         * Compatibility constructor for projections created before optional
         * upload filename support. Historical status values retain their
         * original semantics and simply expose no filename.
         */
        public StatusProjection(
            UUID runId,
            UUID projectId,
            String sourceSha256,
            SourceState sourceState,
            Instant retentionDeadline,
            Preflight preflight,
            RunStatus status,
            double progress,
            int totalRows,
            int processedRows,
            int partialFailureCount,
            Double totalScore,
            Verdict verdict,
            long decisionVersion,
            RunType runType,
            UUID parentRunId,
            UUID rootRunId,
            long version,
            Instant createdAt,
            Instant uploadedAt,
            Instant startedAt,
            Instant updatedAt,
            Instant completedAt,
            String failureCode,
            JobDiagnostic job,
            List<StateTransition> timeline,
            Instant observedAt
        ) {
            this(
                runId, projectId, sourceSha256, null, sourceState,
                retentionDeadline, preflight, status, progress, totalRows,
                processedRows, partialFailureCount, totalScore, verdict,
                decisionVersion, runType, parentRunId, rootRunId, version,
                createdAt, uploadedAt, startedAt, updatedAt, completedAt,
                failureCode, job, timeline, observedAt, null
            );
        }

        public StatusProjection {
            runId = Objects.requireNonNull(runId, "runId");
            projectId = Objects.requireNonNull(projectId, "projectId");
            sourceSha256 = nullableSha256(sourceSha256, "sourceSha256");
            sourceState = Objects.requireNonNull(sourceState, "sourceState");
            preflight = Objects.requireNonNull(preflight, "preflight");
            status = Objects.requireNonNull(status, "status");
            if (!Double.isFinite(progress) || progress < 0 || progress > 1) {
                throw new IllegalArgumentException("progress must be between zero and one");
            }
            if (totalRows < 0
                || processedRows < 0
                || processedRows > totalRows
                || partialFailureCount < 0
                || partialFailureCount > processedRows) {
                throw new IllegalArgumentException("invalid run row counters");
            }
            if (totalScore != null
                && (!Double.isFinite(totalScore)
                || totalScore < 0
                || totalScore > 100)) {
                throw new IllegalArgumentException("totalScore must be between zero and 100");
            }
            if (decisionVersion < 0 || version < 0) {
                throw new IllegalArgumentException("run versions must not be negative");
            }
            runType = Objects.requireNonNull(runType, "runType");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            uploadedAt = Objects.requireNonNull(uploadedAt, "uploadedAt");
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
            failureCode = normalized(failureCode, "failureCode", 80);
            timeline = List.copyOf(timeline == null ? List.of() : timeline);
            requireOrderedTimeline(timeline);
            observedAt = Objects.requireNonNull(observedAt, "observedAt");
        }

        public boolean evaluationStarted() {
            return startedAt != null;
        }

        public boolean schemaReady() {
            return preflight.startAllowed();
        }

        /**
         * Returns whether the persisted draft can be started at the supplied instant.
         * Equality with the retention deadline is expired, not startable.
         */
        public boolean startAllowed(Instant now) {
            Objects.requireNonNull(now, "now");
            return status == RunStatus.UPLOADED
                && sourceState == SourceState.AVAILABLE
                && retentionDeadline != null
                && retentionDeadline.isAfter(now)
                && preflight.startAllowed();
        }

        /**
         * Uses the database observation time captured with this projection. This is
         * the authoritative value for API actions and retention-boundary decisions.
         */
        public boolean startAllowed() {
            return startAllowed(observedAt);
        }

        public List<PreflightError> preflightErrors() {
            return preflight.errors();
        }
    }

    /**
     * Privacy-safe summary used by the project history. The original CSV name
     * is intentionally not reconstructed from a private artifact locator; old
     * runs remain identifiable by their immutable digest and timestamps.
     */
    public record RunHistoryItem(
        UUID runId,
        String sourceSha256,
        String sourceFilename,
        SourceState sourceState,
        RunStatus status,
        double progress,
        int totalRows,
        int processedRows,
        long completedChecks,
        long totalChecks,
        long inputTokens,
        long outputTokens,
        long llmCallCount,
        long llmAverageLatencyMillis,
        long llmTimingCallCount,
        Long llmAverageInputProcessingMillis,
        Long llmAverageOutputProcessingMillis,
        Double llmAverageInputTokensPerSecond,
        Double llmAverageOutputTokensPerSecond,
        long llmLifecycleTimingCallCount,
        Long llmAverageProviderTotalMillis,
        Long llmAverageProviderLoadMillis,
        Long llmMaximumProviderLoadMillis,
        Long llmAverageEffectiveInputMillis,
        Long llmAverageWarmInputMillis,
        Double llmEffectiveInputTokensPerSecond,
        Double llmWarmInputTokensPerSecond,
        long durationMillis,
        Double totalScore,
        Verdict verdict,
        RunType runType,
        Instant createdAt,
        Instant startedAt,
        Instant updatedAt,
        Instant completedAt
    ) {

        public RunHistoryItem {
            runId = Objects.requireNonNull(runId, "runId");
            sourceSha256 = nullableSha256(sourceSha256, "sourceSha256");
            sourceState = Objects.requireNonNull(sourceState, "sourceState");
            status = Objects.requireNonNull(status, "status");
            if (!Double.isFinite(progress) || progress < 0 || progress > 1) {
                throw new IllegalArgumentException(
                    "progress must be between zero and one"
                );
            }
            if (totalRows < 0
                || processedRows < 0
                || processedRows > totalRows) {
                throw new IllegalArgumentException(
                    "invalid history row counters"
                );
            }
            if (completedChecks < 0
                || totalChecks < 0
                || completedChecks > totalChecks) {
                throw new IllegalArgumentException(
                    "invalid history check counters"
                );
            }
            if (inputTokens < 0 || outputTokens < 0) {
                throw new IllegalArgumentException(
                    "history token counters must be non-negative"
                );
            }
            if (llmCallCount < 0 || llmAverageLatencyMillis < 0) {
                throw new IllegalArgumentException(
                    "history LLM usage must be non-negative"
                );
            }
            if (llmTimingCallCount < 0
                || llmTimingCallCount > llmCallCount) {
                throw new IllegalArgumentException(
                    "history LLM timing coverage is invalid"
                );
            }
            boolean hasDirectionalTiming = llmTimingCallCount > 0;
            if (hasDirectionalTiming
                != (llmAverageInputProcessingMillis != null)
                || hasDirectionalTiming
                != (llmAverageOutputProcessingMillis != null)
                || hasDirectionalTiming
                != (llmAverageInputTokensPerSecond != null)
                || hasDirectionalTiming
                != (llmAverageOutputTokensPerSecond != null)) {
                throw new IllegalArgumentException(
                    "history LLM directional timing must be complete"
                );
            }
            if (llmLifecycleTimingCallCount < 0
                || llmLifecycleTimingCallCount > llmTimingCallCount) {
                throw new IllegalArgumentException(
                    "history LLM lifecycle timing coverage is invalid"
                );
            }
            boolean hasLifecycleTiming = llmLifecycleTimingCallCount > 0;
            if (hasLifecycleTiming
                != (llmAverageProviderTotalMillis != null)
                || hasLifecycleTiming
                != (llmAverageProviderLoadMillis != null)
                || hasLifecycleTiming
                != (llmMaximumProviderLoadMillis != null)
                || hasLifecycleTiming
                != (llmAverageEffectiveInputMillis != null)
                || hasLifecycleTiming
                != (llmAverageWarmInputMillis != null)
                || hasLifecycleTiming
                != (llmEffectiveInputTokensPerSecond != null)
                || hasLifecycleTiming
                != (llmWarmInputTokensPerSecond != null)) {
                throw new IllegalArgumentException(
                    "history LLM lifecycle timing must be complete"
                );
            }
            if (hasLifecycleTiming
                && (llmAverageProviderTotalMillis < 0
                || llmAverageProviderLoadMillis < 0
                || llmMaximumProviderLoadMillis < 0
                || llmAverageEffectiveInputMillis < 0
                || llmAverageWarmInputMillis < 0
                || llmAverageWarmInputMillis
                    > llmAverageEffectiveInputMillis
                || llmAverageProviderLoadMillis
                    > llmMaximumProviderLoadMillis
                || !Double.isFinite(llmEffectiveInputTokensPerSecond)
                || llmEffectiveInputTokensPerSecond < 0
                || !Double.isFinite(llmWarmInputTokensPerSecond)
                || llmWarmInputTokensPerSecond < 0)) {
                throw new IllegalArgumentException(
                    "history LLM lifecycle timing must be non-negative"
                );
            }
            if (hasDirectionalTiming
                && (llmAverageInputProcessingMillis < 0
                || llmAverageOutputProcessingMillis < 0
                || !Double.isFinite(llmAverageInputTokensPerSecond)
                || llmAverageInputTokensPerSecond < 0
                || !Double.isFinite(llmAverageOutputTokensPerSecond)
                || llmAverageOutputTokensPerSecond < 0)) {
                throw new IllegalArgumentException(
                    "history LLM directional timing must be non-negative"
                );
            }
            if (durationMillis < 0) {
                throw new IllegalArgumentException(
                    "history duration must be non-negative"
                );
            }
            if (totalScore != null
                && (!Double.isFinite(totalScore)
                || totalScore < 0
                || totalScore > 100)) {
                throw new IllegalArgumentException(
                    "totalScore must be between zero and 100"
                );
            }
            runType = Objects.requireNonNull(runType, "runType");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }

        public long totalTokens() {
            return Math.addExact(inputTokens, outputTokens);
        }
    }

    public record RunHistoryPage(
        UUID projectId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<RunHistoryItem> items
    ) {

        public RunHistoryPage {
            projectId = Objects.requireNonNull(projectId, "projectId");
            if (page < 0) {
                throw new IllegalArgumentException("page must be zero-based");
            }
            if (size < 1
                || size > PushEvaluationPageLimits
                .HISTORY_MAX_PAGE_SIZE) {
                throw new IllegalArgumentException(
                    "size must be between one and "
                        + PushEvaluationPageLimits
                        .HISTORY_MAX_PAGE_SIZE
                );
            }
            if (totalItems < 0) {
                throw new IllegalArgumentException(
                    "totalItems must not be negative"
                );
            }
            long expectedPages = totalItems / size
                + (totalItems % size == 0 ? 0 : 1);
            if (totalPages != expectedPages) {
                throw new IllegalArgumentException(
                    "totalPages does not match totalItems"
                );
            }
            items = List.copyOf(items == null ? List.of() : items);
            if (items.size() > size || items.size() > totalItems) {
                throw new IllegalArgumentException(
                    "invalid history page item count"
                );
            }
            requireStableHistoryOrder(items);
        }
    }

    public record RowItem(
        UUID rowId,
        int rowNumber,
        Verdict systemVerdict,
        Verdict effectiveVerdict,
        BigDecimal qualityScore,
        Severity maxSeverity,
        boolean requiresHumanReview,
        UUID clusterId,
        int clusterSize,
        boolean semanticNearDuplicate,
        SemanticState semanticState,
        ReviewState reviewState,
        SourceState sourceState,
        ContentVisibility contentVisibility,
        long rowVersion,
        long reviewVersion,
        UUID initialRowEvaluationId,
        UUID latestRowEvaluationId,
        Integer latestRevisionNumber,
        RowEvaluationStatus latestRevisionStatus,
        long inputTokens,
        long outputTokens,
        long processingDurationMillis,
        int completedChecks,
        int totalChecks,
        Instant updatedAt
    ) {

        public RowItem {
            rowId = Objects.requireNonNull(rowId, "rowId");
            if (rowNumber < 1) {
                throw new IllegalArgumentException("rowNumber must be positive");
            }
            if (qualityScore != null
                && (qualityScore.compareTo(BigDecimal.ZERO) < 0
                || qualityScore.compareTo(BigDecimal.valueOf(100)) > 0)) {
                throw new IllegalArgumentException(
                    "qualityScore must be between zero and 100"
                );
            }
            if (clusterId == null) {
                if (clusterSize != 0 || semanticNearDuplicate) {
                    throw new IllegalArgumentException(
                        "cluster metadata requires clusterId"
                    );
                }
            } else if (clusterSize < 1) {
                throw new IllegalArgumentException(
                    "clusterSize must be positive for a clustered row"
                );
            }
            if (semanticNearDuplicate && clusterSize < 2) {
                throw new IllegalArgumentException(
                    "semantic near-duplicate cluster must contain "
                        + "at least two rows"
                );
            }
            semanticState = Objects.requireNonNull(semanticState, "semanticState");
            reviewState = Objects.requireNonNull(reviewState, "reviewState");
            sourceState = Objects.requireNonNull(sourceState, "sourceState");
            contentVisibility = Objects.requireNonNull(
                contentVisibility,
                "contentVisibility"
            );
            if (rowVersion < 0 || reviewVersion < 0) {
                throw new IllegalArgumentException("row versions must not be negative");
            }
            if (latestRowEvaluationId == null) {
                if (latestRevisionNumber != null || latestRevisionStatus != null) {
                    throw new IllegalArgumentException(
                        "latest evaluation metadata requires its pointer"
                    );
                }
            } else if (latestRevisionNumber == null
                || latestRevisionNumber < 1
                || latestRevisionStatus == null) {
                throw new IllegalArgumentException(
                    "latest evaluation pointer requires revision and status"
                );
            }
            if (inputTokens < 0 || outputTokens < 0
                || processingDurationMillis < 0) {
                throw new IllegalArgumentException(
                    "row execution usage must not be negative"
                );
            }
            if (completedChecks < 0 || totalChecks < 0
                || completedChecks > totalChecks) {
                throw new IllegalArgumentException(
                    "row check progress must be within the execution plan"
                );
            }
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }

        public long totalTokens() {
            return Math.addExact(inputTokens, outputTokens);
        }

        public RowItem(
            UUID rowId,
            int rowNumber,
            Verdict systemVerdict,
            Verdict effectiveVerdict,
            BigDecimal qualityScore,
            Severity maxSeverity,
            boolean requiresHumanReview,
            UUID clusterId,
            int clusterSize,
            boolean semanticNearDuplicate,
            SemanticState semanticState,
            ReviewState reviewState,
            SourceState sourceState,
            ContentVisibility contentVisibility,
            long rowVersion,
            long reviewVersion,
            UUID initialRowEvaluationId,
            UUID latestRowEvaluationId,
            Integer latestRevisionNumber,
            RowEvaluationStatus latestRevisionStatus,
            Instant updatedAt
        ) {
            this(
                rowId,
                rowNumber,
                systemVerdict,
                effectiveVerdict,
                qualityScore,
                maxSeverity,
                requiresHumanReview,
                clusterId,
                clusterSize,
                semanticNearDuplicate,
                semanticState,
                reviewState,
                sourceState,
                contentVisibility,
                rowVersion,
                reviewVersion,
                initialRowEvaluationId,
                latestRowEvaluationId,
                latestRevisionNumber,
                latestRevisionStatus,
                0,
                0,
                0,
                0,
                0,
                updatedAt
            );
        }

        public RowItem(
            UUID rowId,
            int rowNumber,
            Verdict systemVerdict,
            Verdict effectiveVerdict,
            BigDecimal qualityScore,
            Severity maxSeverity,
            boolean requiresHumanReview,
            SemanticState semanticState,
            ReviewState reviewState,
            SourceState sourceState,
            ContentVisibility contentVisibility,
            long rowVersion,
            long reviewVersion,
            UUID initialRowEvaluationId,
            UUID latestRowEvaluationId,
            Integer latestRevisionNumber,
            RowEvaluationStatus latestRevisionStatus,
            Instant updatedAt
        ) {
            this(
                rowId,
                rowNumber,
                systemVerdict,
                effectiveVerdict,
                qualityScore,
                maxSeverity,
                requiresHumanReview,
                null,
                0,
                false,
                semanticState,
                reviewState,
                sourceState,
                contentVisibility,
                rowVersion,
                reviewVersion,
                initialRowEvaluationId,
                latestRowEvaluationId,
                latestRevisionNumber,
                latestRevisionStatus,
                0,
                0,
                0,
                0,
                0,
                updatedAt
            );
        }
    }

    public record RowsPage(
        UUID runId,
        int page,
        int size,
        long totalItems,
        long totalPages,
        List<RowItem> items
    ) {

        public RowsPage {
            runId = Objects.requireNonNull(runId, "runId");
            if (page < 0) {
                throw new IllegalArgumentException("page must be zero-based");
            }
            if (size < 1
                || size > PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE) {
                throw new IllegalArgumentException(
                    "size must be between one and "
                        + PushEvaluationPageLimits.ROWS_MAX_PAGE_SIZE
                );
            }
            if (totalItems < 0) {
                throw new IllegalArgumentException("totalItems must not be negative");
            }
            long expectedPages = totalItems / size + (totalItems % size == 0 ? 0 : 1);
            if (totalPages != expectedPages) {
                throw new IllegalArgumentException("totalPages does not match totalItems");
            }
            items = List.copyOf(items == null ? List.of() : items);
            if (items.size() > size || items.size() > totalItems) {
                throw new IllegalArgumentException("invalid page item count");
            }
            requireStableRowOrder(items);
        }
    }

    private static void requireOrderedTimeline(List<StateTransition> timeline) {
        long previousSequence = 0;
        for (StateTransition transition : timeline) {
            if (transition.sequenceNumber() <= previousSequence) {
                throw new IllegalArgumentException(
                    "state timeline must be strictly ordered"
                );
            }
            previousSequence = transition.sequenceNumber();
        }
    }

    private static void requireStableRowOrder(List<RowItem> items) {
        RowItem previous = null;
        for (RowItem current : items) {
            if (previous != null
                && (previous.rowNumber() > current.rowNumber()
                || (previous.rowNumber() == current.rowNumber()
                && previous.rowId().compareTo(current.rowId()) >= 0))) {
                throw new IllegalArgumentException(
                    "row page must use stable rowNumber,rowId order"
                );
            }
            previous = current;
        }
    }

    private static void requireStableHistoryOrder(
        List<RunHistoryItem> items
    ) {
        RunHistoryItem previous = null;
        for (RunHistoryItem current : items) {
            if (previous != null
                && (previous.createdAt().isBefore(current.createdAt())
                || (previous.createdAt().equals(current.createdAt())
                && previous.runId().compareTo(current.runId()) <= 0))) {
                throw new IllegalArgumentException(
                    "history page must use stable createdAt,runId order"
                );
            }
            previous = current;
        }
    }

    private static String nullableSha256(String value, String name) {
        String normalized = normalized(value, name, 64);
        if (normalized != null && !normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(name + " must be lowercase SHA-256");
        }
        return normalized;
    }

    private static String normalized(
        String value,
        String name,
        int maximumLength
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maximumLength
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }
}
