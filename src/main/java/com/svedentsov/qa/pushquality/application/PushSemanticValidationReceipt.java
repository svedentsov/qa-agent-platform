package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticCacheContracts
        .SemanticTerminalOutcome;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Application-internal capability proving validator and reducer completion.
 *
 * <p>The package-private constructor keeps cache admission behind the ordinary
 * backend validation/reducer boundary. Every receipt is bound to one exact
 * evaluation input, output and immutable execution attempt.</p>
 */
public final class PushSemanticValidationReceipt {

    private final String evaluationFingerprint;
    private final String taskInputFingerprint;
    private final String outputFingerprint;
    private final UUID sourceExecutionRef;
    private final UUID sourceStageAttemptRef;
    private final String sourceSecuredRequestDigest;
    private final String sourceProviderOutputDigest;
    private final boolean sourceProviderReasoningDiscarded;
    private final SemanticTerminalOutcome outcome;
    private final List<String> expectedReferences;
    private final List<String> validatedReferences;
    private final boolean schemaValidated;
    private final boolean referenceOwnershipValidated;
    private final boolean taxonomyValidated;
    private final boolean evidenceGroundingValidated;
    private final boolean sanitizationValidated;
    private final boolean applicabilityValidated;
    private final boolean securityBoundaryValidated;
    private final boolean reducerAccepted;
    private final boolean budgetComplete;

    PushSemanticValidationReceipt(
            String evaluationFingerprint,
            String taskInputFingerprint,
            String outputFingerprint,
            UUID sourceExecutionRef,
            UUID sourceStageAttemptRef,
            String sourceSecuredRequestDigest,
            String sourceProviderOutputDigest,
            boolean sourceProviderReasoningDiscarded,
            SemanticTerminalOutcome outcome,
            List<String> expectedReferences,
            List<String> validatedReferences,
            boolean schemaValidated,
            boolean referenceOwnershipValidated,
            boolean taxonomyValidated,
            boolean evidenceGroundingValidated,
            boolean sanitizationValidated,
            boolean applicabilityValidated,
            boolean securityBoundaryValidated,
            boolean reducerAccepted,
            boolean budgetComplete
    ) {
        this.evaluationFingerprint = requireHash(
                evaluationFingerprint,
                "evaluationFingerprint"
        );
        this.taskInputFingerprint = requireHash(
                taskInputFingerprint,
                "taskInputFingerprint"
        );
        this.outputFingerprint = requireHash(
                outputFingerprint,
                "outputFingerprint"
        );
        this.sourceExecutionRef = Objects.requireNonNull(
                sourceExecutionRef,
                "sourceExecutionRef"
        );
        this.sourceStageAttemptRef = Objects.requireNonNull(
                sourceStageAttemptRef,
                "sourceStageAttemptRef"
        );
        this.sourceSecuredRequestDigest = requireHash(
                sourceSecuredRequestDigest,
                "sourceSecuredRequestDigest"
        );
        this.sourceProviderOutputDigest = requireHash(
                sourceProviderOutputDigest,
                "sourceProviderOutputDigest"
        );
        this.sourceProviderReasoningDiscarded =
                sourceProviderReasoningDiscarded;
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.expectedReferences = immutableReferences(
                expectedReferences,
                "expectedReferences"
        );
        this.validatedReferences = immutableReferences(
                validatedReferences,
                "validatedReferences"
        );
        this.schemaValidated = schemaValidated;
        this.referenceOwnershipValidated = referenceOwnershipValidated;
        this.taxonomyValidated = taxonomyValidated;
        this.evidenceGroundingValidated = evidenceGroundingValidated;
        this.sanitizationValidated = sanitizationValidated;
        this.applicabilityValidated = applicabilityValidated;
        this.securityBoundaryValidated = securityBoundaryValidated;
        this.reducerAccepted = reducerAccepted;
        this.budgetComplete = budgetComplete;
    }

    PushSemanticValidationReceipt(
            String evaluationFingerprint,
            String taskInputFingerprint,
            String outputFingerprint,
            UUID sourceExecutionRef,
            UUID sourceStageAttemptRef,
            SemanticTerminalOutcome outcome,
            List<String> expectedReferences,
            List<String> validatedReferences,
            boolean schemaValidated,
            boolean referenceOwnershipValidated,
            boolean taxonomyValidated,
            boolean evidenceGroundingValidated,
            boolean sanitizationValidated,
            boolean applicabilityValidated,
            boolean securityBoundaryValidated,
            boolean reducerAccepted,
            boolean budgetComplete
    ) {
        this(
                evaluationFingerprint,
                taskInputFingerprint,
                outputFingerprint,
                sourceExecutionRef,
                sourceStageAttemptRef,
                outputFingerprint,
                outputFingerprint,
                true,
                outcome,
                expectedReferences,
                validatedReferences,
                schemaValidated,
                referenceOwnershipValidated,
                taxonomyValidated,
                evidenceGroundingValidated,
                sanitizationValidated,
                applicabilityValidated,
                securityBoundaryValidated,
                reducerAccepted,
                budgetComplete
        );
    }

    public String evaluationFingerprint() {
        return evaluationFingerprint;
    }

    public String taskInputFingerprint() {
        return taskInputFingerprint;
    }

    public String outputFingerprint() {
        return outputFingerprint;
    }

    public UUID sourceExecutionRef() {
        return sourceExecutionRef;
    }

    public UUID sourceStageAttemptRef() {
        return sourceStageAttemptRef;
    }

    public String sourceSecuredRequestDigest() {
        return sourceSecuredRequestDigest;
    }

    public String sourceProviderOutputDigest() {
        return sourceProviderOutputDigest;
    }

    public boolean sourceProviderReasoningDiscarded() {
        return sourceProviderReasoningDiscarded;
    }

    public SemanticTerminalOutcome outcome() {
        return outcome;
    }

    public List<String> expectedReferences() {
        return expectedReferences;
    }

    public boolean permitsCacheAdmission() {
        boolean successful = outcome == SemanticTerminalOutcome.COMPLETED
                || outcome == SemanticTerminalOutcome.NO_FINDINGS;
        return successful
                && expectedReferences.size() == 1
                && expectedReferences.equals(validatedReferences)
                && schemaValidated
                && referenceOwnershipValidated
                && taxonomyValidated
                && evidenceGroundingValidated
                && sanitizationValidated
                && applicabilityValidated
                && securityBoundaryValidated
                && reducerAccepted
                && budgetComplete;
    }

    @Override
    public String toString() {
        return "PushSemanticValidationReceipt[outcome=" + outcome
                + ", expectedCount=" + expectedReferences.size()
                + ", validatedCount=" + validatedReferences.size()
                + ", fullyValidated=" + permitsCacheAdmission()
                + ", bindings=[REDACTED_HASHES]]";
    }

    private static List<String> immutableReferences(
            List<String> references,
            String field
    ) {
        if (references == null
                || references.size() > 1
                || references.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    field + " exceeds the per-content cache contract"
            );
        }
        List<String> result = references.stream()
                .map(reference -> boundedReference(reference, field))
                .sorted()
                .toList();
        Set<String> unique = new HashSet<>(result);
        if (unique.size() != result.size()) {
            throw new IllegalArgumentException(
                    field + " must contain unique references"
            );
        }
        return result;
    }

    private static String boundedReference(String value, String field) {
        if (value == null
                || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                    field + " contains an invalid server reference"
            );
        }
        return value;
    }

    private static String requireHash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    field + " must be lowercase SHA-256"
            );
        }
        return value;
    }
}
