package com.svedentsov.qa.pushquality.application;

import java.time.Duration;

/**
 * Application-owned, bounded-cardinality metrics contract.
 *
 * <p>Adapters may export these signals to Micrometer or another backend, but
 * application services never depend on that implementation detail.</p>
 */
public interface PushQualityMetricsPort {

    default void recordRunStatus(RunMetricStatus status) { }

    default void recordUploadPreflight(
            Duration duration,
            UploadPreflightStatus status
    ) { }

    default void recordUploadDraft(UploadDraftStatus status) { }

    default void recordAbandonedUpload(AbandonedReason reason) { }

    default void recordRowsProcessed(long rows) { }

    default void recordEvaluationDuration(
            EvaluationStage stage,
            OperationStatus status,
            Duration duration
    ) { }

    default void recordFinding(
            FindingSeverity severity,
            RuleFamily family,
            long count
    ) { }

    default void recordLlmCall(
            OperationStatus status,
            ModelFamily modelFamily
    ) { }

    default void recordSemanticStageAttempt(
            SemanticTaskType taskType,
            OperationStatus status
    ) { }

    default void recordSemanticCandidate(
            SemanticTaskType taskType,
            CandidateOutcome outcome
    ) { }

    default void recordSemanticBudgetExhaustion(BudgetType budgetType) { }

    default void observeCalibrationStatus(
            ModelFamily modelFamily,
            SemanticTaskType taskType,
            CalibrationStatus status
    ) { }

    default void recordLlmCacheEvent(CacheStatus status) { }

    default void recordLlmCost(
            Currency currency,
            ModelFamily modelFamily,
            long minimalUnits
    ) { }

    default void recordManualReview(ManualReviewAction action) { }

    default void recordBatchVerdict(BatchVerdict verdict) { }

    default void recordRowEvaluation(
            RowEvaluationTrigger trigger,
            OperationStatus status,
            CacheStatus cacheStatus
    ) { }

    default void recordRowEvaluationDuration(
            RowEvaluationTrigger trigger,
            OperationStatus status,
            Duration duration
    ) { }

    default void recordRowEvaluationConflict(RowConflictReason reason) { }

    default void recordCorrectedChildRun(RunMetricStatus status) { }

    default void recordDashboardQuery(OperationStatus status) { }

    default void recordDashboardQueryDuration(
            OperationStatus status,
            Duration duration
    ) { }

    default void recordDashboardCacheEvent(DashboardCacheStatus status) { }

    default void recordDashboardSnapshotStale(SnapshotStaleReason reason) { }

    static PushQualityMetricsPort noop() {
        return new PushQualityMetricsPort() { };
    }

    static Duration elapsed(long startedNanos) {
        return Duration.ofNanos(
                Math.max(0, System.nanoTime() - startedNanos)
        );
    }

    enum RunMetricStatus {
        UPLOADED, STARTED, COMPLETED, FAILED, CANCELLED, UNKNOWN
    }

    enum UploadPreflightStatus {
        SUCCESS,
        CONTRACT_FAILURE,
        STORAGE_FAILURE,
        PERSISTENCE_FAILURE,
        AUTHORIZATION_FAILURE,
        UNKNOWN
    }

    enum UploadDraftStatus {
        UPLOADED,
        PREFLIGHT_FAILED,
        STORE_FAILED,
        PERSIST_FAILED,
        AUTHORIZATION_FAILED,
        UNKNOWN
    }

    enum AbandonedReason {
        DRAFT_EXPIRED, USER_CANCELLED, UNKNOWN
    }

    enum EvaluationStage {
        VALIDATING, EVALUATING, AGGREGATING, OVERALL, UNKNOWN
    }

    enum OperationStatus {
        SUCCESS,
        FAILURE,
        RETRY,
        CANCELLED,
        EXPIRED,
        ABSTAIN,
        INVALID,
        UNAVAILABLE,
        UNKNOWN
    }

    enum FindingSeverity {
        CRITICAL, HIGH, MEDIUM, LOW, INFO, UNKNOWN
    }

    enum RuleFamily {
        CONTRACT,
        PLACEHOLDER,
        UNICODE,
        PROVIDER_LIMIT,
        RECIPIENT_ID,
        PRIVACY,
        DUPLICATE,
        SEMANTIC,
        OTHER,
        UNKNOWN
    }

    enum ModelFamily {
        GPT_OSS_20B, OTHER, UNKNOWN
    }

    enum SemanticTaskType {
        CLAIM_EXTRACT,
        LANGUAGE_RELATION_EVALUATE,
        TONE_SAFETY_CLASSIFY,
        FINDING_VERIFY,
        REMEDIATION_PLAN,
        OTHER,
        UNKNOWN
    }

    enum CandidateOutcome {
        ACCEPTED, REJECTED, ABSTAINED, INVALID, UNKNOWN
    }

    enum BudgetType {
        ROW_CALLS,
        ROW_TOKENS,
        RUN_CALLS,
        RUN_TOKENS,
        QUEUE_CONCURRENCY,
        VERIFIER_CALLS,
        REMEDIATION_CALLS,
        WALL_TIME,
        CIRCUIT_OPEN,
        OTHER,
        UNKNOWN
    }

    enum CalibrationStatus {
        UNCALIBRATED, CALIBRATED, DEGRADED, UNKNOWN
    }

    enum CacheStatus {
        MISS, REUSED, BYPASSED, REJECTED, UNKNOWN
    }

    enum Currency {
        USD_CENTS, RUB_KOPECKS, OTHER, UNKNOWN
    }

    enum ManualReviewAction {
        ACCEPT_FINDING, DISMISS_FINDING, APPROVE_ROW, BLOCK_ROW, UNKNOWN
    }

    enum BatchVerdict {
        PASS, WARN, REVIEW, BLOCK, UNKNOWN
    }

    enum RowEvaluationTrigger {
        INITIAL_BATCH, SAME_CONTENT, EDITED_CONTENT, RESCORE, UNKNOWN
    }

    enum RowConflictReason {
        ACTIVE_EVALUATION,
        VERSION_MISMATCH,
        IDEMPOTENCY_CONFLICT,
        SOURCE_EXPIRED,
        OTHER,
        UNKNOWN
    }

    enum DashboardCacheStatus {
        MISS, HIT, BYPASSED, EXPIRED, UNKNOWN
    }

    enum SnapshotStaleReason {
        DECISION_VERSION_CHANGED,
        DATA_CUTOFF_CHANGED,
        EXPIRED,
        INCOMPATIBLE,
        OTHER,
        UNKNOWN
    }
}
