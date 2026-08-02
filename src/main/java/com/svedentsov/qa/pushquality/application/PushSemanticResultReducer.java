package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator.GroundedOutput;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .VerificationCandidate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The sole deterministic boundary that turns grounded model candidates into
 * backend-owned findings. It has no score or verdict input/output.
 */
@Component
public final class PushSemanticResultReducer {

    public static final String VERSION =
            "semantic-reducer-v1";

    public ReductionDecision reduce(
            GroundedOutput groundedSource,
            GroundedOutput groundedVerification,
            VerificationCandidate candidate,
            ReductionPolicy policy
    ) {
        Objects.requireNonNull(groundedSource, "groundedSource");
        Objects.requireNonNull(
                groundedVerification,
                "groundedVerification"
        );
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(policy, "policy");

        requireSourceBinding(groundedSource, candidate);
        FindingVerifyOutput verification = requireVerificationBinding(
                groundedSource,
                groundedVerification,
                candidate
        );
        if (verification.status() == ItemResultStatus.ABSTAIN
                || verification.decision()
                == VerificationDecision.ABSTAIN) {
            return ReductionDecision.rejected(
                    RejectionReason.VERIFIER_ABSTAINED
            );
        }
        if (verification.decision() != VerificationDecision.ACCEPT) {
            return ReductionDecision.rejected(
                    RejectionReason.VERIFIER_REJECTED
            );
        }
        if (candidate instanceof ClaimVerificationCandidate
                && policy.referenceEvidenceAvailable()) {
            return ReductionDecision.rejected(
                    RejectionReason.REFERENCE_VALIDATION_REQUIRED
            );
        }

        String ruleCode = ruleCode(candidate);
        RuleEvidence evidence = evidence(candidate);
        boolean requiresReview = policy.gatingMode()
                == GatingMode.ADVISORY_ONLY
                || candidate instanceof ClaimVerificationCandidate;
        RuleFinding finding = new RuleFinding(
                ruleCode,
                policy.ruleVersion(),
                policy.severity(),
                false,
                requiresReview,
                List.of(evidence),
                null,
                Map.of(
                        "candidateFamily", family(candidate),
                        "rationaleCode", rationaleCode(candidate),
                        "verificationPolicy",
                        "SAME_MODEL_FRESH_CONTEXT_FILTER"
                )
        );
        ValidatedFindingInput validatedFinding =
                new ValidatedFindingInput(
                        policy.findingRef(),
                        candidate.candidateRef(),
                        candidate.itemRef(),
                        candidate.contentHash(),
                        ruleCode,
                        candidate.evidence(),
                        policy.referenceEvidenceAvailable()
                );
        return ReductionDecision.accepted(new AcceptedCandidate(
                candidate.candidateRef(),
                groundedSource.validated().access().semanticBatchId(),
                groundedVerification.validated().access().semanticBatchId(),
                finding,
                validatedFinding
        ));
    }

    private static void requireSourceBinding(
            GroundedOutput source,
            VerificationCandidate candidate
    ) {
        if (!(source.validated().input() instanceof ContentTaskInput input)
                || input.items().stream().noneMatch(item ->
                item.itemRef().equals(candidate.itemRef())
                        && item.contentHash().equals(
                        candidate.contentHash()
                ))
                || !sourceContainsCandidate(source, candidate)) {
            throw rejected();
        }
    }

    private static boolean sourceContainsCandidate(
            GroundedOutput source,
            VerificationCandidate candidate
    ) {
        return switch (candidate) {
            case ClaimVerificationCandidate claim ->
                    source.validated().output()
                            instanceof ClaimExtractOutput output
                            && output.results().stream()
                            .filter(result -> result.itemRef().equals(
                                    claim.itemRef()
                            ))
                            .flatMap(result ->
                                    result.claimCandidates().stream())
                            .anyMatch(claim.candidate()::equals);
            case LanguageVerificationCandidate language ->
                    source.validated().output()
                            instanceof LanguageRelationOutput output
                            && output.results().stream()
                            .filter(result -> result.itemRef().equals(
                                    language.itemRef()
                            ))
                            .flatMap(result -> result.signals().stream())
                            .anyMatch(language.candidate()::equals);
            case ToneVerificationCandidate tone ->
                    source.validated().output()
                            instanceof ToneSafetyOutput output
                            && output.results().stream()
                            .filter(result -> result.itemRef().equals(
                                    tone.itemRef()
                            ))
                            .flatMap(result -> result.candidates().stream())
                            .anyMatch(tone.candidate()::equals);
        };
    }

    private static FindingVerifyOutput requireVerificationBinding(
            GroundedOutput source,
            GroundedOutput verification,
            VerificationCandidate candidate
    ) {
        if (!(verification.validated().input()
                instanceof FindingVerifyTaskInput input)
                || !(verification.validated().output()
                instanceof FindingVerifyOutput output)
                || !input.candidate().equals(candidate)
                || !output.candidateRef().equals(candidate.candidateRef())
                || source.validated().access().semanticBatchId().equals(
                verification.validated().access().semanticBatchId()
        )) {
            throw rejected();
        }
        return output;
    }

    private static String ruleCode(VerificationCandidate candidate) {
        return switch (candidate) {
            case ClaimVerificationCandidate ignored ->
                    "REQUIRES_FACT_CHECK";
            case LanguageVerificationCandidate language ->
                    language.candidate().ruleCode().name();
            case ToneVerificationCandidate tone ->
                    tone.candidate().category().name();
        };
    }

    private static String family(VerificationCandidate candidate) {
        return switch (candidate) {
            case ClaimVerificationCandidate ignored -> "CLAIM";
            case LanguageVerificationCandidate ignored -> "LANGUAGE";
            case ToneVerificationCandidate ignored -> "TONE";
        };
    }

    private static String rationaleCode(VerificationCandidate candidate) {
        return switch (candidate) {
            case ClaimVerificationCandidate claim ->
                    claim.candidate().rationaleCode().name();
            case LanguageVerificationCandidate language ->
                    language.candidate().rationaleCode().name();
            case ToneVerificationCandidate tone ->
                    tone.candidate().rationaleCode().name();
        };
    }

    private static RuleEvidence evidence(
            VerificationCandidate candidate
    ) {
        var span = candidate.evidence();
        return new RuleEvidence(
                switch (span.field()) {
                    case TITLE -> ContentField.TITLE;
                    case DESCRIPTION -> ContentField.DESCRIPTION;
                },
                span.startCodePoint(),
                span.endCodePoint(),
                sha256(span.excerpt())
        );
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "SHA-256 is unavailable",
                    exception
            );
        }
    }

    private static IllegalArgumentException rejected() {
        return new IllegalArgumentException(
                "semantic reducer input binding is invalid"
        );
    }

    public record ReductionPolicy(
            String findingRef,
            String ruleVersion,
            Severity severity,
            boolean referenceEvidenceAvailable,
            GatingMode gatingMode
    ) {

        public ReductionPolicy {
            if (findingRef == null
                    || !findingRef.matches(
                    "[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}"
            )
                    || ruleVersion == null
                    || !ruleVersion.matches(
                    "[A-Za-z0-9][A-Za-z0-9_.:-]{0,79}"
            )) {
                throw new IllegalArgumentException(
                        "semantic reducer policy references are invalid"
                );
            }
            severity = Objects.requireNonNull(severity, "severity");
            if (severity == Severity.CRITICAL) {
                throw new IllegalArgumentException(
                        "semantic severity cannot exceed HIGH"
                );
            }
            gatingMode = Objects.requireNonNull(
                    gatingMode,
                    "gatingMode"
            );
        }
    }

    public enum RejectionReason {
        VERIFIER_REJECTED,
        VERIFIER_ABSTAINED,
        REFERENCE_VALIDATION_REQUIRED
    }

    public record ReductionDecision(
            boolean accepted,
            AcceptedCandidate acceptedCandidate,
            RejectionReason rejectionReason
    ) {

        private static ReductionDecision accepted(
                AcceptedCandidate candidate
        ) {
            return new ReductionDecision(true, candidate, null);
        }

        private static ReductionDecision rejected(
                RejectionReason reason
        ) {
            return new ReductionDecision(false, null, reason);
        }
    }

    /**
     * Reducer-issued trust object consumed by remediation and persistence.
     */
    public static final class AcceptedCandidate {

        private final String candidateRef;
        private final UUID sourceSemanticBatchId;
        private final UUID verificationSemanticBatchId;
        private final RuleFinding finding;
        private final ValidatedFindingInput validatedFinding;

        private AcceptedCandidate(
                String candidateRef,
                UUID sourceSemanticBatchId,
                UUID verificationSemanticBatchId,
                RuleFinding finding,
                ValidatedFindingInput validatedFinding
        ) {
            this.candidateRef = candidateRef;
            this.sourceSemanticBatchId = sourceSemanticBatchId;
            this.verificationSemanticBatchId =
                    verificationSemanticBatchId;
            this.finding = finding;
            this.validatedFinding = validatedFinding;
        }

        public String candidateRef() {
            return candidateRef;
        }

        public RuleFinding finding() {
            return finding;
        }

        public ValidatedFindingInput validatedFinding() {
            return validatedFinding;
        }

        public ReducerAcceptedSemanticFindingWrite persistenceWrite(
                PersistenceContext context,
                PushSemanticRemediationProjector.ValidatedProjection
                        remediation
        ) {
            Objects.requireNonNull(context, "context");
            return new ReducerAcceptedSemanticFindingWrite(
                    context.findingId(),
                    context.projectId(),
                    context.runId(),
                    context.rowId(),
                    context.rowEvaluationId(),
                    sourceSemanticBatchId,
                    verificationSemanticBatchId,
                    context.remediationSemanticBatchId(),
                    context.sourceStageResultId(),
                    context.verificationStageResultId(),
                    context.remediationStageResultId(),
                    candidateRef,
                    context.configFingerprint(),
                    PushEvidenceGroundingValidator.VERSION,
                    VERSION,
                    finding,
                    remediation,
                    context.createdAt()
            );
        }

        @Override
        public String toString() {
            return "AcceptedCandidate[candidateRef=" + candidateRef
                    + ", sourceSemanticBatchId=" + sourceSemanticBatchId
                    + ", verificationSemanticBatchId="
                    + verificationSemanticBatchId
                    + ", finding=[REDACTED_SEMANTIC_FINDING]]";
        }
    }

    public record PersistenceContext(
            UUID findingId,
            UUID projectId,
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            UUID remediationSemanticBatchId,
            UUID sourceStageResultId,
            UUID verificationStageResultId,
            UUID remediationStageResultId,
            String configFingerprint,
            Instant createdAt
    ) {

        public PersistenceContext {
            Objects.requireNonNull(findingId, "findingId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowId, "rowId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(
                    sourceStageResultId,
                    "sourceStageResultId"
            );
            Objects.requireNonNull(
                    verificationStageResultId,
                    "verificationStageResultId"
            );
            if ((remediationSemanticBatchId == null)
                    != (remediationStageResultId == null)) {
                throw new IllegalArgumentException(
                        "remediation lineage must be complete"
                );
            }
            if (configFingerprint == null
                    || !configFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                        "configFingerprint must be lowercase SHA-256"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }
}
