package com.svedentsov.qa.orchestration.runtime.postrun;

import java.time.Instant;
import java.util.List;

/**
 * Хранит компактный набор данных Post Run Review Diagnostics Snapshot, передаваемый внутри контура post-run анализа agent runtime.
 */
public record PostRunReviewDiagnosticsSnapshot(
        Instant generatedAt,
        OperationalState operationalState,
        QueueStats queue,
        OutcomeStats outcomes,
        RuntimePolicy runtimePolicy,
        QualityGates qualityGates,
        List<DiagnosticItem> diagnostics,
        List<String> traceEvents,
        List<String> auditEvents,
        List<String> metricNames
) {

    /**
     * Хранит компактный набор данных Operational State, передаваемый внутри контура post-run анализа agent runtime.
     */
    public record OperationalState(
            String code,
            String label,
            String summary
    ) {
    }

    /**
     * Хранит компактный набор данных Queue Stats, передаваемый внутри контура post-run анализа agent runtime.
     */
    public record QueueStats(
            long total,
            long queued,
            long running,
            long completed,
            long skipped,
            long failedRetryable,
            long failedFinal,
            long overdueRetryable,
            int maxQueuedReviews,
            int maxFailedRetryableReviews
    ) {
    }

    /**
     * Хранит компактный набор данных Outcome Stats, передаваемый внутри контура post-run анализа agent runtime.
     */
    public record OutcomeStats(
            long noOp,
            long candidatesCreated,
            long blockedBySafety,
            long skippedByPolicy,
            long failed
    ) {
    }

    /**
     * Хранит компактный набор данных Runtime Policy, передаваемый внутри контура post-run анализа agent runtime.
     */
    public record RuntimePolicy(
            boolean enabled,
            boolean asyncEnabled,
            boolean shadowMode,
            boolean createCandidatesInShadow,
            boolean autoPromote,
            boolean aiReviewerEnabled,
            int retryLimit,
            String reviewerVersion
    ) {
    }

    /**
     * Хранит компактный набор данных Quality Gates, передаваемый внутри контура post-run анализа agent runtime.
     */
    public record QualityGates(
            String promotionPolicy,
            String memoryActivation,
            String skillPromotion,
            String policyRecommendation,
            String duplicateSuppression,
            String shadowMode,
            String autoApply
    ) {
    }

    /**
     * Хранит компактный набор данных Diagnostic Item, передаваемый внутри контура post-run анализа agent runtime.
     */
    public record DiagnosticItem(
            String code,
            String label,
            String severity,
            String help
    ) {
    }
}
