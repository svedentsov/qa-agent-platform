package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.DecisionSubtype;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.Recommendation;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RecommendationStatus;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Pure separation-of-duties and hard-block decision policy. */
public final class PushEvaluatorQualityDecisionGuard {

    private static final Set<RecommendationStatus> SOFT_OVERRIDE_STATUSES = Set.of(
        RecommendationStatus.QUALITY_BELOW_FLOOR,
        RecommendationStatus.REGRESSION_LIKELY
    );

    public record DecisionRequest(
        ComparisonStatus comparisonStatus,
        ComparisonType comparisonType,
        Recommendation recommendation,
        HumanVerdict verdict,
        DecisionSubtype subtype,
        String rationale,
        String actorId,
        String candidateAuthorId,
        Set<String> evidenceParticipants,
        boolean canOverride,
        String ifMatchContentHash,
        long baselineHeadRevisionAtComparison,
        long currentBaselineHeadRevision
    ) {
        public DecisionRequest {
            Objects.requireNonNull(comparisonStatus, "comparisonStatus");
            Objects.requireNonNull(comparisonType, "comparisonType");
            Objects.requireNonNull(recommendation, "recommendation");
            Objects.requireNonNull(verdict, "verdict");
            Objects.requireNonNull(subtype, "subtype");
            actorId = required(actorId, "actorId");
            candidateAuthorId = required(candidateAuthorId, "candidateAuthorId");
            evidenceParticipants = evidenceParticipants == null
                ? Set.of() : Set.copyOf(evidenceParticipants);
            ifMatchContentHash = required(
                ifMatchContentHash, "ifMatchContentHash"
            );
            if (baselineHeadRevisionAtComparison < 0
                || currentBaselineHeadRevision < 0) {
                throw new IllegalArgumentException(
                    "baseline head revisions must be non-negative"
                );
            }
        }
    }

    public void validate(DecisionRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.comparisonStatus() != ComparisonStatus.READY) {
            reject("COMPARISON_NOT_READY");
        }
        if (!request.ifMatchContentHash().equals(
            request.recommendation().contentHash()
        )) {
            reject("COMPARISON_CONTENT_HASH_STALE");
        }
        if (request.verdict() != HumanVerdict.REVOKED
            && request.baselineHeadRevisionAtComparison()
            != request.currentBaselineHeadRevision()) {
            reject("ACTIVE_BASELINE_CHANGED_REBASE_REQUIRED");
        }
        Set<String> disallowed = new LinkedHashSet<>(
            request.evidenceParticipants()
        );
        disallowed.add(request.candidateAuthorId());
        if (disallowed.contains(request.actorId())) {
            reject("SEPARATION_OF_DUTIES_VIOLATION");
        }
        if (request.verdict() != HumanVerdict.APPROVED) {
            requireRationaleWhenNeeded(request);
            return;
        }
        if (request.recommendation().hardBlocked()) {
            reject("HARD_BLOCK_CANNOT_BE_OVERRIDDEN");
        }
        if (request.comparisonType() == ComparisonType.INITIAL_BASELINE) {
            if (request.subtype() != DecisionSubtype.INITIAL_BASELINE) {
                reject("INITIAL_BASELINE_SUBTYPE_REQUIRED");
            }
            if (request.recommendation().status()
                != RecommendationStatus.INITIAL_BASELINE_READY
                && !(request.canOverride()
                    && SOFT_OVERRIDE_STATUSES.contains(
                        request.recommendation().status()
                    )
                    && request.rationale() != null
                    && !request.rationale().isBlank())) {
                reject("INITIAL_BASELINE_NOT_ELIGIBLE");
            }
            return;
        }
        if (SOFT_OVERRIDE_STATUSES.contains(
            request.recommendation().status()
        ) && !validSoftOverride(request)) {
            reject("SOFT_REGRESSION_OVERRIDE_PERMISSION_REQUIRED");
        }
        if (request.subtype() == DecisionSubtype.OVERRIDE
            && !validSoftOverride(request)) {
            reject("INVALID_OVERRIDE");
        }
    }

    private static boolean validSoftOverride(DecisionRequest request) {
        return request.canOverride()
            && request.subtype() == DecisionSubtype.OVERRIDE
            && request.rationale() != null
            && !request.rationale().isBlank();
    }

    private static void requireRationaleWhenNeeded(DecisionRequest request) {
        if ((request.verdict() == HumanVerdict.REJECTED
            || request.verdict() == HumanVerdict.NEEDS_MORE_DATA
            || request.verdict() == HumanVerdict.REVOKED
            || request.subtype() == DecisionSubtype.OVERRIDE)
            && (request.rationale() == null || request.rationale().isBlank())) {
            reject("DECISION_RATIONALE_REQUIRED");
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private static void reject(String code) {
        throw new DecisionRejectedException(code);
    }

    public static final class DecisionRejectedException
        extends IllegalStateException {

        private final String code;

        public DecisionRejectedException(String code) {
            super(code);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
