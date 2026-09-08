package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.application.PushEvaluatorAttemptExchangeBindingPort.Selection;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

/** Closed projection of saved visible messages, never private artifacts or raw provider envelopes. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PushEvaluatorAttemptExchangeView(
    String contractVersion, Source source, Selection selection, UUID physicalExchangeId,
    String taskType, String attemptStatus, Instant startedAt, Instant completedAt,
    int subjectCount, Instant expiresAt, Part request, Part response, Metadata metadata, Usage usage
) {
    public static final String VERSION = "push-evaluator-attempt-exchange-v1";
    public enum Source { PROFILE, EVALUATOR_TEST }
    public enum State { SAVED, PENDING, UNAVAILABLE, EXPIRED, DELETED }
    public enum UsageScope { PHYSICAL_EXCHANGE }
    public enum CostStatus { EXACT, NOT_CONFIGURED, UNAVAILABLE }

    /** One physical charge and the selected evaluator's share; never a charge per subject row. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Cost(CostStatus status, String currency, BigDecimal physicalCost,
                       BigDecimal selectedEvaluatorCost, String allocationMethod,
                       BigDecimal allocationFraction, Integer evaluatorCount) {
        public Cost {
            Objects.requireNonNull(status, "status");
            if (currency != null && !currency.matches("[A-Z]{3}")
                || physicalCost != null && physicalCost.signum() < 0
                || selectedEvaluatorCost != null && selectedEvaluatorCost.signum() < 0
                || allocationFraction != null && (allocationFraction.signum() <= 0 || allocationFraction.compareTo(BigDecimal.ONE) > 0)
                || evaluatorCount != null && (evaluatorCount < 1 || evaluatorCount > 8)
                || (status == CostStatus.EXACT) != (physicalCost != null && selectedEvaluatorCost != null)
                || status == CostStatus.EXACT && (currency == null || allocationMethod == null || allocationFraction == null || evaluatorCount == null)
                || status == CostStatus.EXACT && selectedEvaluatorCost.compareTo(physicalCost.multiply(allocationFraction)) != 0
                || status != CostStatus.EXACT && (physicalCost != null || selectedEvaluatorCost != null)) {
                throw new IllegalArgumentException("Invalid physical exchange cost");
            }
        }
        public static Cost unavailable() { return new Cost(CostStatus.UNAVAILABLE, null, null, null, null, null, null); }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Part(State state, String text, String unavailableReason) {
        public Part {
            Objects.requireNonNull(state, "state");
            if (state == State.SAVED
                ? text == null || text.isBlank() || text.length() > 1_048_576 || unavailableReason != null
                : text != null || unavailableReason == null || !unavailableReason.matches("[A-Z][A-Z0-9_]{0,79}")) {
                throw new IllegalArgumentException("Invalid visible exchange part");
            }
        }
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Metadata(String providerName, String modelName, String promptVersion,
                           PushSemanticResolvedInferenceManifest.Manifest inferenceManifest,
                           PushSemanticTransportSnapshot transportSnapshot) {
        public Metadata(String providerName, String modelName, String promptVersion,
                        PushSemanticResolvedInferenceManifest.Manifest inferenceManifest) {
            this(providerName, modelName, promptVersion, inferenceManifest, null);
        }
    }

    /** These counters belong to the physical call, not to the selected row or evaluator allocation. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Usage(UsageScope scope, boolean tokenUsageConfirmed, Integer inputTokens, Integer outputTokens,
                        Long inputProcessingNanos, Long outputProcessingNanos,
                        Long providerTotalDurationNanos, Long providerLoadDurationNanos, Cost cost) {
        public Usage(UsageScope scope, boolean tokenUsageConfirmed, Integer inputTokens, Integer outputTokens,
                     Long inputProcessingNanos, Long outputProcessingNanos,
                     Long providerTotalDurationNanos, Long providerLoadDurationNanos) {
            this(scope, tokenUsageConfirmed, inputTokens, outputTokens, inputProcessingNanos, outputProcessingNanos,
                providerTotalDurationNanos, providerLoadDurationNanos, Cost.unavailable());
        }
    }
}
