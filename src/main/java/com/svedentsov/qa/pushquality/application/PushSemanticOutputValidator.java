package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * Enforces exact server-authored task/reference coverage after strict decoding.
 *
 * <p>No missing result is converted to {@code NO_FINDINGS}; any mismatch
 * rejects the complete stage output.</p>
 */
@Component
public final class PushSemanticOutputValidator {

    public static final String VERSION = "push-semantic-output-validator-v36";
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
            case CONFIGURABLE_EVALUATOR_EXECUTE -> VERSION
                + "+" + PushSemanticEvidenceCanonicalizer.VERSION
                + "+" + PushSemanticExactDecisionBoundaryProjector.VERSION
                + "+" + PushSemanticFormatFitFormulaProjector.VERSION
                + "+" + PushSemanticDeterministicLanguageConservatismProjector
                .VERSION
                + "+" + PushSemanticDeterministicSourceContradictionProjector
                .VERSION;
            case TONE_SAFETY_CLASSIFY -> VERSION;
        };
    }

    private final PushSemanticEvidenceCanonicalizer evidenceCanonicalizer;
    private final PushSemanticExactDecisionBoundaryProjector
        exactDecisionBoundaries;
    private final PushSemanticFormatFitFormulaProjector
        formatFitFormulaProjector;
    private final PushSemanticDeterministicClaimEvidenceProjector
        deterministicClaimEvidence;
    private final PushSemanticDeterministicLanguageSignalProjector
        deterministicLanguageSignals;
    private final PushSemanticDeterministicLanguageEvidenceProjector
        deterministicLanguageEvidence;
    private final PushSemanticDeterministicLanguageConservatismProjector
        deterministicLanguageConservatism;
    private final PushSemanticDeterministicSourceContradictionProjector
        deterministicSourceContradiction;
    private final PushSemanticDeterministicVerificationProjector
        deterministicVerification;
    private final PushSemanticConservativeAbstentionProjector
        abstentionProjector;
    private final PushSemanticReferenceValidator referenceValidator;

    public PushSemanticOutputValidator() {
        this(
            new PushSemanticEvidenceCanonicalizer(),
            new PushSemanticExactDecisionBoundaryProjector(),
            new PushSemanticFormatFitFormulaProjector(),
            new PushSemanticDeterministicClaimEvidenceProjector(),
            new PushSemanticDeterministicLanguageSignalProjector(),
            new PushSemanticDeterministicLanguageEvidenceProjector(),
            new PushSemanticDeterministicLanguageConservatismProjector(),
            new PushSemanticDeterministicSourceContradictionProjector(),
            new PushSemanticDeterministicVerificationProjector(),
            new PushSemanticConservativeAbstentionProjector(),
            new PushSemanticReferenceValidator()
        );
    }

    @Autowired
    public PushSemanticOutputValidator(
        PushSemanticEvidenceCanonicalizer evidenceCanonicalizer,
        PushSemanticExactDecisionBoundaryProjector exactDecisionBoundaries,
        PushSemanticFormatFitFormulaProjector formatFitFormulaProjector,
        PushSemanticDeterministicClaimEvidenceProjector
            deterministicClaimEvidence,
        PushSemanticDeterministicLanguageSignalProjector
            deterministicLanguageSignals,
        PushSemanticDeterministicLanguageEvidenceProjector
            deterministicLanguageEvidence,
        PushSemanticDeterministicLanguageConservatismProjector
            deterministicLanguageConservatism,
        PushSemanticDeterministicSourceContradictionProjector
            deterministicSourceContradiction,
        PushSemanticDeterministicVerificationProjector
            deterministicVerification,
        PushSemanticConservativeAbstentionProjector
            abstentionProjector,
        PushSemanticReferenceValidator referenceValidator
    ) {
        this.evidenceCanonicalizer = Objects.requireNonNull(
            evidenceCanonicalizer,
            "evidenceCanonicalizer"
        );
        this.exactDecisionBoundaries = Objects.requireNonNull(
            exactDecisionBoundaries,
            "exactDecisionBoundaries"
        );
        this.formatFitFormulaProjector = Objects.requireNonNull(
            formatFitFormulaProjector,
            "formatFitFormulaProjector"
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
        this.deterministicSourceContradiction = Objects.requireNonNull(
            deterministicSourceContradiction,
            "deterministicSourceContradiction"
        );
        this.deterministicVerification = Objects.requireNonNull(
            deterministicVerification,
            "deterministicVerification"
        );
        this.abstentionProjector = Objects.requireNonNull(
            abstentionProjector,
            "abstentionProjector"
        );
        this.referenceValidator = Objects.requireNonNull(
            referenceValidator,
            "referenceValidator"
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
        PushSemanticTaskOutput boundaryProjected;
        try {
            boundaryProjected = exactDecisionBoundaries.project(
                input,
                canonicalized
            );
        } catch (PushSemanticExactDecisionBoundaryProjector
                 .InvalidExactDecisionBoundaryException invalidBoundary) {
            throw rejected(invalidBoundary.diagnosticCode());
        }
        PushSemanticTaskOutput referenceProjected =
            PushDisputedWordReferenceProjector.project(
                input,
                boundaryProjected
            );
        PushSemanticFormatFitFormulaProjector.ProjectionReceipt
            formatFitProjection = formatFitFormulaProjector.project(
                input,
                referenceProjected
            );
        if (formatFitProjection.rejected()) {
            throw rejected(formatFitProjection.diagnosticCode());
        }
        PushSemanticTaskOutput claimEvidenceProjected =
            deterministicClaimEvidence.project(
                input,
                formatFitProjection.output()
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
        PushSemanticTaskOutput conservativelyProjected;
        try {
            conservativelyProjected = deterministicLanguageConservatism.project(
                input,
                languageEvidenceProjected
            );
        } catch (PushSemanticDeterministicLanguageConservatismProjector
                 .InvalidCorrectionRewriteException invalidCorrection) {
            throw rejected(
                "CONFIGURABLE_EVALUATOR_LANGUAGE_SOURCE_FRAGMENT_MISMATCH"
            );
        }
        PushSemanticTaskOutput sourceContradictionProjected =
            deterministicSourceContradiction.project(
                input,
                conservativelyProjected
            );
        PushSemanticTaskOutput verificationProjected =
            deterministicVerification.project(
                input,
                sourceContradictionProjected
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
        List<PushSemanticBatchAccess.ExpectedReference> actualReferences =
            referenceValidator.references(input, projected);
        if (!actualReferences.equals(access.expectedReferences())) {
            throw rejected("EXPECTED_REFERENCE_SET_MISMATCH");
        }
        return new ValidatedOutput(access, input, projected);
    }

    static ReferenceRejectedException rejected(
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
