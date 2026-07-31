package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicClaimEvidenceScanner.ClaimEvidenceHint;
import com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicSignalEnricher.DeterministicEvidenceHint;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

import static com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicSignalEnricher
        .EXPLICIT_TEMPORAL_CONTRADICTION;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicSignalEnricher
        .UNRESOLVED_DEMONSTRATIVE;

/**
 * Corrects only a false verifier rejection backed by an exact server proof.
 *
 * <p>The projector cannot create a candidate and does not infer tone, broad
 * language, or unsupported claim semantics. It leaves abstention, scope
 * rejection, ambiguous proof, and every non-exact candidate untouched.</p>
 */
@Component
public final class PushSemanticDeterministicVerificationProjector {

    public static final String VERSION =
            "push-semantic-deterministic-verification-v1";

    public PushSemanticTaskOutput project(
            SemanticTaskInput input,
            PushSemanticTaskOutput output
    ) {
        SemanticTaskInput requiredInput = Objects.requireNonNull(
                input,
                "input"
        );
        PushSemanticTaskOutput requiredOutput = Objects.requireNonNull(
                output,
                "output"
        );
        if (!(requiredInput instanceof FindingVerifyTaskInput verification)
                || !(requiredOutput instanceof FindingVerifyOutput result)
                || result.status() != ItemResultStatus.COMPLETED
                || result.decision() != VerificationDecision.REJECT
                || result.reasonCode()
                != VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
                || !result.candidateRef().equals(
                verification.candidate().candidateRef()
        )
                || !hasExactServerProof(verification)) {
            return requiredOutput;
        }
        return new FindingVerifyOutput(
                result.schemaVersion(),
                result.candidateRef(),
                ItemResultStatus.COMPLETED,
                VerificationDecision.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        );
    }

    private static boolean hasExactServerProof(
            FindingVerifyTaskInput input
    ) {
        return switch (input.candidate()) {
            case ClaimVerificationCandidate claim ->
                    hasExactClaimProof(input, claim);
            case LanguageVerificationCandidate language ->
                    hasExactLanguageProof(input, language.candidate());
            case ToneVerificationCandidate ignored -> false;
        };
    }

    private static boolean hasExactClaimProof(
            FindingVerifyTaskInput input,
            ClaimVerificationCandidate verification
    ) {
        var candidate = verification.candidate();
        List<ClaimEvidenceHint> matching =
                PushSemanticDeterministicClaimEvidenceScanner.scan(
                                input.item()
                        ).stream()
                        .filter(hint -> hint.claimType()
                                == candidate.claimType())
                        .filter(hint -> hint.evidence().equals(
                                candidate.evidence()
                        ))
                        .filter(hint -> Objects.equals(
                                hint.normalizedLiteral(),
                                candidate.normalizedLiteral()
                        ))
                        .toList();
        return matching.size() == 1;
    }

    private static boolean hasExactLanguageProof(
            FindingVerifyTaskInput input,
            LanguageDimensionSignal candidate
    ) {
        List<DeterministicEvidenceHint> matching =
                PushSemanticDeterministicSignalEnricher.evidenceHints(
                                input.item().deterministicSignals(),
                                input.item().locale(),
                                input.item().title(),
                                input.item().description()
                        ).stream()
                        .filter(hint -> supports(candidate, hint))
                        .toList();
        return matching.size() == 1;
    }

    private static boolean supports(
            LanguageDimensionSignal candidate,
            DeterministicEvidenceHint hint
    ) {
        if (candidate.evidence() == null
                || candidate.evidence().field() != hint.field()
                || candidate.evidence().startCodePoint()
                != hint.startCodePoint()
                || candidate.evidence().endCodePoint()
                != hint.endCodePoint()
                || !candidate.evidence().excerpt().equals(hint.excerpt())) {
            return false;
        }
        return switch (hint.signalCode()) {
            case UNRESOLVED_DEMONSTRATIVE ->
                    candidate.dimension() == LanguageDimension.CLARITY
                            && candidate.ruleCode()
                            == LanguageRuleCode.UNCLEAR_MESSAGE
                            && candidate.rationaleCode()
                            == RationaleCode.LOCAL_LANGUAGE_DEFECT;
            case EXPLICIT_TEMPORAL_CONTRADICTION ->
                    candidate.dimension()
                            == LanguageDimension.TITLE_BODY_CONSISTENCY
                            && candidate.ruleCode()
                            == LanguageRuleCode.TITLE_BODY_CONTRADICTION
                            && candidate.rationaleCode()
                            == RationaleCode.TITLE_BODY_RELATION;
            default -> false;
        };
    }
}
