package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.ReductionPolicy;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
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
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Backend-owned semantic rule/severity policy for content-only evaluation.
 */
@Component
public final class PushSemanticReductionPolicyRegistry {

    public static final String VERSION =
            "push-semantic-reduction-policy-v1";

    public ReductionPolicy require(
            VerificationCandidate candidate,
            GatingMode gatingMode
    ) {
        return require(candidate, gatingMode, false);
    }

    public ReductionPolicy require(
            VerificationCandidate candidate,
            GatingMode gatingMode,
            boolean referenceEvidenceAvailable
    ) {
        VerificationCandidate required = Objects.requireNonNull(
                candidate,
                "candidate"
        );
        return new ReductionPolicy(
                "semantic:" + required.candidateRef(),
                VERSION,
                severity(required),
                referenceEvidenceAvailable,
                Objects.requireNonNull(gatingMode, "gatingMode")
        );
    }

    private static Severity severity(
            VerificationCandidate candidate
    ) {
        return switch (candidate) {
            case ClaimVerificationCandidate ignored -> Severity.HIGH;
            case LanguageVerificationCandidate language ->
                    language.candidate().ordinalValue() == 2
                            ? Severity.HIGH
                            : Severity.MEDIUM;
            case ToneVerificationCandidate ignored -> Severity.HIGH;
        };
    }
}
