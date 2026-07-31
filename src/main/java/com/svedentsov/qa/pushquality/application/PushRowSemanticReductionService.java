package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .ValidatedVerificationStages;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.ReductionDecision;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.RejectionReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Applies the deterministic reducer exactly once to every verified candidate.
 */
@Component
public final class PushRowSemanticReductionService {

    private final PushSemanticResultReducer reducer;
    private final PushSemanticReductionPolicyRegistry policies;

    public PushRowSemanticReductionService(
            PushSemanticResultReducer reducer,
            PushSemanticReductionPolicyRegistry policies
    ) {
        this.reducer = Objects.requireNonNull(reducer, "reducer");
        this.policies = Objects.requireNonNull(policies, "policies");
    }

    public ReductionBatch reduce(
            ValidatedInitialStages initial,
            ValidatedVerificationStages verification,
            List<VerificationCandidate> candidates,
            GatingMode gatingMode
    ) {
        return reduce(
                initial,
                verification,
                candidates,
                gatingMode,
                false
        );
    }

    public ReductionBatch reduce(
            ValidatedInitialStages initial,
            ValidatedVerificationStages verification,
            List<VerificationCandidate> candidates,
            GatingMode gatingMode,
            boolean referenceEvidenceAvailable
    ) {
        ValidatedInitialStages requiredInitial = Objects.requireNonNull(
                initial,
                "initial"
        );
        ValidatedVerificationStages requiredVerification =
                Objects.requireNonNull(
                        verification,
                        "verification"
                );
        List<VerificationCandidate> canonical = List.copyOf(
                Objects.requireNonNull(candidates, "candidates")
        );
        List<AcceptedCandidate> accepted = new ArrayList<>();
        List<RejectedCandidate> rejected = new ArrayList<>();
        for (VerificationCandidate candidate : canonical) {
            Objects.requireNonNull(candidate, "candidate");
            ReductionDecision decision = reducer.reduce(
                    requiredInitial.require(sourceTask(candidate))
                            .grounded(),
                    requiredVerification.require(
                            candidate.candidateRef()
                    ).grounded(),
                    candidate,
                    policies.require(
                            candidate,
                            gatingMode,
                            referenceEvidenceAvailable
                    )
            );
            if (decision.accepted()) {
                accepted.add(decision.acceptedCandidate());
            } else {
                rejected.add(new RejectedCandidate(
                        candidate.candidateRef(),
                        decision.rejectionReason()
                ));
            }
        }
        if (accepted.size() + rejected.size() != canonical.size()) {
            throw new IllegalStateException(
                    "semantic reduction coverage is incomplete"
            );
        }
        return new ReductionBatch(accepted, rejected);
    }

    private static SemanticTaskType sourceTask(
            VerificationCandidate candidate
    ) {
        return switch (candidate) {
            case ClaimVerificationCandidate ignored ->
                    SemanticTaskType.CLAIM_EXTRACT;
            case LanguageVerificationCandidate ignored ->
                    SemanticTaskType.LANGUAGE_RELATION_EVALUATE;
            case ToneVerificationCandidate ignored ->
                    SemanticTaskType.TONE_SAFETY_CLASSIFY;
        };
    }

    public record ReductionBatch(
            List<AcceptedCandidate> accepted,
            List<RejectedCandidate> rejected
    ) {

        public ReductionBatch {
            accepted = List.copyOf(accepted);
            rejected = List.copyOf(rejected);
            if (accepted.stream().anyMatch(Objects::isNull)
                    || rejected.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "semantic reduction batch is invalid"
                );
            }
        }

        @Override
        public String toString() {
            return "ReductionBatch[accepted=" + accepted.size()
                    + ", rejected=" + rejected
                    + ", findings=[REDACTED]]";
        }
    }

    public record RejectedCandidate(
            String candidateRef,
            RejectionReason reason
    ) {

        public RejectedCandidate {
            if (candidateRef == null || candidateRef.isBlank()) {
                throw new IllegalArgumentException(
                        "candidateRef is required"
                );
            }
            Objects.requireNonNull(reason, "reason");
        }
    }
}
