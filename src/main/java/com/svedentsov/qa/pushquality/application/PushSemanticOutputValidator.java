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
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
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
            case CONFIGURABLE_EVALUATOR_EXECUTE -> VERSION;
            case TONE_SAFETY_CLASSIFY -> VERSION;
            case REMEDIATION_PLAN -> VERSION;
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
            case ConfigurableEvaluatorTaskInput evaluator ->
                    configurableEvaluatorReferences(evaluator, output);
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

    private static List<ExpectedReference> configurableEvaluatorReferences(
            ConfigurableEvaluatorTaskInput input,
            PushSemanticTaskOutput output
    ) {
        ConfigurableEvaluatorOutput typed = requireType(
                output,
                ConfigurableEvaluatorOutput.class
        );
        if (!typed.evaluatorGroup().equals(input.evaluatorGroup())) {
            throw rejected("CONFIGURABLE_EVALUATOR_GROUP_MISMATCH");
        }
        if (!typed.evaluatorVersion().equals(input.evaluatorVersion())) {
            throw rejected("CONFIGURABLE_EVALUATOR_VERSION_MISMATCH");
        }
        if (typed.results().size() != input.items().size()) {
            throw rejected("CONFIGURABLE_EVALUATOR_RESULT_COUNT_MISMATCH");
        }

        Map<String, com.svedentsov.qa.pushquality.domain
                .PushSemanticOutputContracts.ConfigurableEvaluatorResult> actual =
                new LinkedHashMap<>();
        typed.results().forEach(result -> {
            if (actual.put(result.itemRef(), result) != null) {
                throw rejected("DUPLICATE_EVALUATOR_ITEM_REFERENCE");
            }
        });

        return input.items().stream()
                .map(item -> {
                    var result = actual.get(item.itemRef());
                    if (result == null) {
                        throw rejected(
                                "EVALUATOR_ITEM_REFERENCE_MISMATCH"
                        );
                    }
                    if (!result.contentHash().equals(item.contentHash())) {
                        throw rejected("EVALUATOR_CONTENT_HASH_MISMATCH");
                    }
                    if (!result.ruleCode().equals(item.ruleCode())) {
                        throw rejected("CONFIGURABLE_EVALUATOR_CODE_MISMATCH");
                    }
                    if (!input.runtimeConfiguration().output()
                            .allowedOutcomes().contains(
                                    result.outcome().name()
                            )) {
                        throw rejected(
                                "CONFIGURABLE_EVALUATOR_OUTCOME_NOT_ALLOWED"
                        );
                    }
                    boolean negative = result.outcome()
                            == com.svedentsov.qa.pushquality.domain
                            .PushSemanticOutputContracts.EvaluatorOutcome
                            .MINOR_DEVIATION
                            || result.outcome()
                            == com.svedentsov.qa.pushquality.domain
                            .PushSemanticOutputContracts.EvaluatorOutcome
                            .MAJOR_DEVIATION
                            || result.outcome()
                            == com.svedentsov.qa.pushquality.domain
                            .PushSemanticOutputContracts.EvaluatorOutcome
                            .VIOLATION;
                    if (negative && input.runtimeConfiguration().output()
                            .evidenceRequired() && result.evidence() == null) {
                        throw rejected(
                                "CONFIGURABLE_EVALUATOR_EVIDENCE_REQUIRED"
                        );
                    }
                    if (result.evidence() != null
                            && !item.evidenceWindows().contains(
                            result.evidence())) {
                        throw rejected(
                                "EVALUATOR_EVIDENCE_WINDOW_MISMATCH"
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
            case ConfigurableEvaluatorOutput ignored ->
                    throw rejected("CONTENT_OUTPUT_TYPE_MISMATCH");
            case com.svedentsov.qa.pushquality.domain
                    .PushSemanticOutputContracts.FindingVerifyOutput ignored ->
                    throw rejected("CONTENT_OUTPUT_TYPE_MISMATCH");
            case RemediationPlanOutput ignored ->
                    throw rejected("CONTENT_OUTPUT_TYPE_MISMATCH");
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
