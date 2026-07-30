package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Enforces exact server-authored task/reference coverage after strict decoding.
 *
 * <p>No missing result is converted to {@code NO_FINDINGS}; any mismatch
 * rejects the complete stage output.</p>
 */
@Component
public final class PushSemanticOutputValidator {

    public static final String VERSION =
            "push-semantic-output-validator-v6";

    public static String fingerprintVersion(
            SemanticTaskType taskType
    ) {
        Objects.requireNonNull(taskType, "taskType");
        return switch (taskType) {
            case CLAIM_EXTRACT -> VERSION
                    + "+" + PushSemanticDeterministicClaimEvidenceScanner
                    .VERSION
                    + "+" + PushSemanticDeterministicClaimEvidenceProjector
                    .VERSION;
            case LANGUAGE_RELATION_EVALUATE -> VERSION
                    + "+" + PushSemanticDeterministicLanguageEvidenceProjector
                    .VERSION;
            case FINDING_VERIFY -> VERSION
                    + "+" + PushSemanticDeterministicVerificationProjector
                    .VERSION;
            default -> VERSION;
        };
    }

    private final PushSemanticRemediationProjector remediationProjector;
    private final PushSemanticRemediationScopeRegistry remediationScopes;
    private final PushSemanticEvidenceCanonicalizer evidenceCanonicalizer;
    private final PushSemanticDeterministicClaimEvidenceProjector
            deterministicClaimEvidence;
    private final PushSemanticDeterministicLanguageSignalProjector
            deterministicLanguageSignals;
    private final PushSemanticDeterministicLanguageEvidenceProjector
            deterministicLanguageEvidence;
    private final PushSemanticDeterministicLanguageConservatismProjector
            deterministicLanguageConservatism;
    private final PushSemanticDeterministicVerificationProjector
            deterministicVerification;
    private final PushSemanticConservativeAbstentionProjector
            abstentionProjector;

    public PushSemanticOutputValidator() {
        this(
                new PushSemanticRemediationProjector(
                        new PushRemediationDefinitionRegistry()
                ),
                new PushSemanticRemediationScopeRegistry(),
                new PushSemanticEvidenceCanonicalizer(),
                new PushSemanticDeterministicClaimEvidenceProjector(),
                new PushSemanticDeterministicLanguageSignalProjector(),
                new PushSemanticDeterministicLanguageEvidenceProjector(),
                new PushSemanticDeterministicLanguageConservatismProjector(),
                new PushSemanticDeterministicVerificationProjector(),
                new PushSemanticConservativeAbstentionProjector()
        );
    }

    @Autowired
    public PushSemanticOutputValidator(
            PushSemanticRemediationProjector remediationProjector,
            PushSemanticRemediationScopeRegistry remediationScopes,
            PushSemanticEvidenceCanonicalizer evidenceCanonicalizer,
            PushSemanticDeterministicClaimEvidenceProjector
                    deterministicClaimEvidence,
            PushSemanticDeterministicLanguageSignalProjector
                    deterministicLanguageSignals,
            PushSemanticDeterministicLanguageEvidenceProjector
                    deterministicLanguageEvidence,
            PushSemanticDeterministicLanguageConservatismProjector
                    deterministicLanguageConservatism,
            PushSemanticDeterministicVerificationProjector
                    deterministicVerification,
            PushSemanticConservativeAbstentionProjector
                    abstentionProjector
    ) {
        this.remediationProjector = Objects.requireNonNull(
                remediationProjector,
                "remediationProjector"
        );
        this.remediationScopes = Objects.requireNonNull(
                remediationScopes,
                "remediationScopes"
        );
        this.evidenceCanonicalizer = Objects.requireNonNull(
                evidenceCanonicalizer,
                "evidenceCanonicalizer"
        );
        this.deterministicClaimEvidence = Objects.requireNonNull(
                deterministicClaimEvidence,
                "deterministicClaimEvidence"
        );
        this.deterministicLanguageSignals = Objects.requireNonNull(
                deterministicLanguageSignals,
                "deterministicLanguageSignals"
        );
        this.deterministicLanguageEvidence = Objects.requireNonNull(
                deterministicLanguageEvidence,
                "deterministicLanguageEvidence"
        );
        this.deterministicLanguageConservatism = Objects.requireNonNull(
                deterministicLanguageConservatism,
                "deterministicLanguageConservatism"
        );
        this.deterministicVerification = Objects.requireNonNull(
                deterministicVerification,
                "deterministicVerification"
        );
        this.abstentionProjector = Objects.requireNonNull(
                abstentionProjector,
                "abstentionProjector"
        );
    }

    public ValidatedOutput validate(
            PushSemanticBatchAccess access,
            SemanticTaskInput input,
            PushSemanticTaskOutput output
    ) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        PushSemanticTaskOutput canonicalized =
                evidenceCanonicalizer.canonicalize(input, output);
        PushSemanticTaskOutput claimEvidenceProjected =
                deterministicClaimEvidence.project(
                        input,
                        canonicalized
                );
        PushSemanticTaskOutput taxonomyProjected =
                deterministicLanguageSignals.project(
                        input,
                        claimEvidenceProjected
                );
        PushSemanticTaskOutput languageEvidenceProjected =
                deterministicLanguageEvidence.project(
                        input,
                        taxonomyProjected
                );
        PushSemanticTaskOutput conservativelyProjected =
                deterministicLanguageConservatism.project(
                        input,
                        languageEvidenceProjected
                );
        PushSemanticTaskOutput verificationProjected =
                deterministicVerification.project(
                        input,
                        conservativelyProjected
                );
        PushSemanticTaskOutput projected = abstentionProjector.project(
                input,
                verificationProjected
        );
        if (input.taskType() != access.taskType()
                || projected.taskType() != access.taskType()) {
            throw rejected("TASK_TYPE_MISMATCH");
        }
        if (!access.taskInputFingerprint().equals(
                PushSemanticTaskInputFingerprint.digest(input)
        )) {
            throw rejected("INPUT_FINGERPRINT_MISMATCH");
        }
        if (!access.versions().outputSchemaVersion().equals(
                projected.schemaVersion()
        )) {
            throw rejected("OUTPUT_SCHEMA_VERSION_MISMATCH");
        }
        PushSemanticTaskOutput policyProjected =
                projectRemediation(input, projected);
        List<ExpectedReference> actualReferences =
                references(input, policyProjected);
        if (!actualReferences.equals(access.expectedReferences())) {
            throw rejected("EXPECTED_REFERENCE_SET_MISMATCH");
        }
        return new ValidatedOutput(access, input, policyProjected);
    }

    private PushSemanticTaskOutput projectRemediation(
            SemanticTaskInput input,
            PushSemanticTaskOutput output
    ) {
        if (!(input instanceof RemediationTaskInput remediation)) {
            return output;
        }
        RemediationPlanOutput typed = requireType(
                output,
                RemediationPlanOutput.class
        );
        if (typed.results().size() != 1) {
            throw rejected("REMEDIATION_RESULT_COUNT_MISMATCH");
        }
        var result = typed.results().getFirst();
        if (!result.candidateRef().equals(
                remediation.validatedFinding().candidateRef()
        )) {
            throw rejected(
                    "REMEDIATION_CANDIDATE_REFERENCE_MISMATCH"
            );
        }
        return remediationProjector.canonicalizeSelection(
                typed,
                remediationScopes.require(
                        remediation.validatedFinding()
                )
        );
    }

    private List<ExpectedReference> references(
            SemanticTaskInput input,
            PushSemanticTaskOutput output
    ) {
        return switch (input) {
            case ContentTaskInput content ->
                    contentReferences(content, output);
            case FindingVerifyTaskInput verification -> {
                var typed = requireType(
                        output,
                        com.svedentsov.qa.pushquality.domain
                                .PushSemanticOutputContracts
                                .FindingVerifyOutput.class
                );
                if (!typed.candidateRef().equals(
                        verification.candidate().candidateRef()
                )) {
                    throw rejected(
                            "VERIFICATION_CANDIDATE_REFERENCE_MISMATCH"
                    );
                }
                yield List.of(new ExpectedReference(
                        verification.item().itemRef(),
                        verification.item().contentHash(),
                        typed.candidateRef()
                ));
            }
            case RemediationTaskInput remediation -> {
                RemediationPlanOutput typed = requireType(
                        output,
                        RemediationPlanOutput.class
                );
                if (typed.results().size() != 1) {
                    throw rejected(
                            "REMEDIATION_RESULT_COUNT_MISMATCH"
                    );
                }
                var result = typed.results().getFirst();
                if (!result.candidateRef()
                        .equals(remediation.validatedFinding()
                                .candidateRef())) {
                    throw rejected(
                            "REMEDIATION_CANDIDATE_REFERENCE_MISMATCH"
                    );
                }
                if (result.status() == ItemResultStatus.COMPLETED) {
                    remediationProjector.validateSelection(
                            result.selection(),
                            remediationScopes.require(
                                    remediation.validatedFinding()
                            )
                    );
                }
                yield List.of(new ExpectedReference(
                        remediation.item().itemRef(),
                        remediation.item().contentHash(),
                        result.candidateRef()
                ));
            }
        };
    }

    private static List<ExpectedReference> contentReferences(
            ContentTaskInput input,
            PushSemanticTaskOutput output
    ) {
        Map<String, String> actual = switch (output) {
            case ClaimExtractOutput claims -> mapReferences(
                    claims.results().stream()
                            .map(result -> Map.entry(
                                    result.itemRef(),
                                    result.contentHash()
                            ))
                            .toList()
            );
            case LanguageRelationOutput language -> mapReferences(
                    language.results().stream()
                            .map(result -> Map.entry(
                                    result.itemRef(),
                                    result.contentHash()
                            ))
                            .toList()
            );
            case ToneSafetyOutput tone -> mapReferences(
                    tone.results().stream()
                            .map(result -> Map.entry(
                                    result.itemRef(),
                                    result.contentHash()
                            ))
                            .toList()
            );
            default -> throw rejected("CONTENT_OUTPUT_TYPE_MISMATCH");
        };
        if (actual.size() != input.items().size()) {
            throw rejected("CONTENT_RESULT_COUNT_MISMATCH");
        }
        return input.items().stream()
                .map(item -> {
                    if (!item.contentHash().equals(
                            actual.get(item.itemRef())
                    )) {
                        throw rejected(
                                actual.containsKey(item.itemRef())
                                        ? "CONTENT_HASH_MISMATCH"
                                        : "CONTENT_ITEM_REFERENCE_MISMATCH"
                        );
                    }
                    return new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    );
                })
                .toList();
    }

    private static Map<String, String> mapReferences(
            List<Map.Entry<String, String>> entries
    ) {
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : entries) {
            if (result.put(entry.getKey(), entry.getValue()) != null) {
                throw rejected("DUPLICATE_CONTENT_ITEM_REFERENCE");
            }
        }
        return result;
    }

    private static <T extends PushSemanticTaskOutput> T requireType(
            PushSemanticTaskOutput output,
            Class<T> type
    ) {
        if (!type.equals(output.getClass())) {
            throw rejected("OUTPUT_TYPE_MISMATCH");
        }
        return type.cast(output);
    }

    private static ReferenceRejectedException rejected(
            String diagnosticCode
    ) {
        return new ReferenceRejectedException(diagnosticCode);
    }

    /**
     * Safe bounded exact-reference failure classification.
     *
     * <p>The diagnostic identifies only the rejected contract dimension and
     * never contains source content, hashes, or reference values.</p>
     */
    public static final class ReferenceRejectedException
            extends IllegalArgumentException {

        private final String diagnosticCode;

        private ReferenceRejectedException(String diagnosticCode) {
            super("semantic output failed exact task/reference validation");
            this.diagnosticCode = Objects.requireNonNull(
                    diagnosticCode,
                    "diagnosticCode"
            );
        }

        public String diagnosticCode() {
            return diagnosticCode;
        }
    }

    /**
     * Opaque validation receipt. It intentionally contains no repair path.
     */
    public static final class ValidatedOutput {

        private final PushSemanticBatchAccess access;
        private final SemanticTaskInput input;
        private final PushSemanticTaskOutput output;

        private ValidatedOutput(
                PushSemanticBatchAccess access,
                SemanticTaskInput input,
                PushSemanticTaskOutput output
        ) {
            this.access = access;
            this.input = input;
            this.output = output;
        }

        public PushSemanticBatchAccess access() {
            return access;
        }

        public SemanticTaskInput input() {
            return input;
        }

        public PushSemanticTaskOutput output() {
            return output;
        }

        @Override
        public String toString() {
            return "ValidatedOutput[semanticBatchId="
                    + access.semanticBatchId()
                    + ", taskType=" + access.taskType()
                    + ", output=[REDACTED_TYPED_RESULT]]";
        }
    }
}
