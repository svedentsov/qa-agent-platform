package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticOutputValidator.ValidatedOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Grounds every source-derived span against NFC text by Unicode code points.
 */
@Component
public final class PushEvidenceGroundingValidator {

    public static final String VERSION = "evidence-validator-v2";

    public GroundedOutput validate(ValidatedOutput validated) {
        Objects.requireNonNull(validated, "validated");
        switch (validated.input()) {
            case ContentTaskInput content -> validateContent(
                content,
                validated.output()
            );
            case ConfigurableEvaluatorTaskInput evaluator -> validateEvaluator(
                evaluator,
                validated.output()
            );
            case FindingVerifyTaskInput verification -> validateVerificationInput(verification);
        }
        boolean evidenceRequired = validated.input()
            instanceof ConfigurableEvaluatorTaskInput evaluator
            && evaluator.runtimeConfiguration().output().evidenceRequired();
        PerfectScoreEvidenceNormalization normalization =
            withoutSuperfluousPerfectScoreEvidence(
                validated.output(),
                evidenceRequired
            );
        return new GroundedOutput(
            validated,
            normalization.output(),
            new NormalizationReceipt(
                VERSION,
                normalization.normalizedResultCount(),
                normalization.removedEvidenceCount()
            )
        );
    }

    /**
     * A perfect numeric score has no negative evidence to persist. Provider
     * evidence is removed only after every quote has passed exact grounding,
     * so a fabricated quote or occurrence still fails closed above.
     */
    private static PerfectScoreEvidenceNormalization
    withoutSuperfluousPerfectScoreEvidence(
        PushSemanticTaskOutput output,
        boolean evidenceRequired
    ) {
        if (!evidenceRequired
            || !(output instanceof ConfigurableEvaluatorScoreOutput numeric)) {
            return new PerfectScoreEvidenceNormalization(output, 0, 0);
        }
        int normalizedResultCount = (int) numeric.results().stream()
            .filter(result -> result.score().compareTo(
                java.math.BigDecimal.ONE
            ) == 0 && !result.evidence().isEmpty())
            .count();
        int removedEvidenceCount = numeric.results().stream()
            .filter(result -> result.score().compareTo(
                java.math.BigDecimal.ONE
            ) == 0)
            .mapToInt(result -> result.evidence().size())
            .sum();
        if (normalizedResultCount == 0) {
            return new PerfectScoreEvidenceNormalization(output, 0, 0);
        }
        var results = numeric.results().stream()
            .map(result -> result.score().compareTo(
                java.math.BigDecimal.ONE
            ) == 0 && !result.evidence().isEmpty()
                ? new ConfigurableEvaluatorScoreResult(
                    result.itemRef(),
                    result.contentHash(),
                    result.ruleCode(),
                    result.score(),
                    result.reason(),
                    java.util.List.of()
                )
                : result)
            .toList();
        return new PerfectScoreEvidenceNormalization(
            new ConfigurableEvaluatorScoreOutput(
                numeric.schemaVersion(),
                numeric.evaluatorGroup(),
                numeric.evaluatorVersion(),
                results
            ),
            normalizedResultCount,
            removedEvidenceCount
        );
    }

    private record PerfectScoreEvidenceNormalization(
        PushSemanticTaskOutput output,
        int normalizedResultCount,
        int removedEvidenceCount
    ) {

        private PerfectScoreEvidenceNormalization {
            Objects.requireNonNull(output, "output");
            if (normalizedResultCount < 0
                || removedEvidenceCount < normalizedResultCount) {
                throw new IllegalArgumentException(
                    "perfect-score evidence normalization is invalid"
                );
            }
        }
    }

    private static void validateContent(
        ContentTaskInput input,
        com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.PushSemanticTaskOutput output
    ) {
        Map<String, SemanticContentItem> items = input.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                SemanticContentItem::itemRef,
                Function.identity()
            ));
        switch (output) {
            case ClaimExtractOutput claims -> claims.results()
                .forEach(result -> result.claimCandidates()
                    .forEach(candidate -> validateClaim(
                        requiredItem(items, result.itemRef()),
                        candidate
                    )));
            case LanguageRelationOutput language -> language.results()
                .forEach(result -> result.signals().stream()
                    .filter(signal -> signal.evidence() != null)
                    .forEach(signal -> validateSpan(
                        requiredItem(items, result.itemRef()),
                        signal.evidence()
                    )));
            case ToneSafetyOutput tone -> tone.results()
                .forEach(result -> result.candidates()
                    .forEach(candidate -> validateSpan(
                        requiredItem(items, result.itemRef()),
                        candidate.evidence()
                    )));
            case ConfigurableEvaluatorOutput ignored -> throw rejected();
            case ConfigurableEvaluatorScoreOutput ignored -> throw rejected();
            case FindingVerifyOutput ignored -> throw rejected();
        }
    }

    private static void validateEvaluator(
        ConfigurableEvaluatorTaskInput input,
        com.svedentsov.qa.pushquality.domain
            .PushSemanticOutputContracts.PushSemanticTaskOutput output
    ) {
        Map<String, ConfigurableEvaluatorItem> items = input.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                ConfigurableEvaluatorItem::itemRef,
                Function.identity()
            ));
        Set<SemanticContentField> allowedEvidenceFields = Set.copyOf(
            PushConfigurableEvaluatorEvidenceFields.declared(
                input.runtimeConfiguration()
            )
        );
        switch (output) {
            case ConfigurableEvaluatorOutput evaluator -> evaluator.results()
                .forEach(result -> {
                    ConfigurableEvaluatorItem item = items.get(
                        result.itemRef()
                    );
                    if (item == null) {
                        throw rejected(
                            GroundingViolation.ITEM_REFERENCE_UNKNOWN
                        );
                    }
                    if (result.evidence() != null) {
                        validateDeclaredField(
                            allowedEvidenceFields,
                            result.evidence().field()
                        );
                        validateSpan(item.content(), result.evidence());
                    }
                });
            case ConfigurableEvaluatorScoreOutput evaluator -> evaluator
                .results().forEach(result -> {
                    ConfigurableEvaluatorItem item = items.get(
                        result.itemRef()
                    );
                    if (item == null) {
                        throw rejected(
                            GroundingViolation.ITEM_REFERENCE_UNKNOWN
                        );
                    }
                    result.evidence().forEach(evidence -> {
                        validateDeclaredField(
                            allowedEvidenceFields,
                            evidence.field()
                        );
                        validateQuote(item.content(), evidence);
                    });
                });
            default -> throw rejected();
        }
    }

    private static void validateVerificationInput(
        FindingVerifyTaskInput input
    ) {
        validateSpan(input.item(), input.candidate().evidence());
        if (input.candidate() instanceof ClaimVerificationCandidate claim) {
            validateClaim(input.item(), claim.candidate());
        }
    }

    private static void validateClaim(
        SemanticContentItem item,
        ClaimCandidate candidate
    ) {
        validateSpan(item, candidate.evidence());
        String literal = candidate.normalizedLiteral();
        if (literal == null) {
            return;
        }
        if (!Normalizer.isNormalized(literal, Normalizer.Form.NFC)) {
            throw rejected(
                GroundingViolation.LITERAL_NOT_NFC,
                "N" + literal.codePointCount(0, literal.length())
            );
        }
        if (!candidate.evidence().excerpt().contains(literal)) {
            throw rejected(
                GroundingViolation.LITERAL_OUTSIDE_EVIDENCE,
                "L" + literal.codePointCount(0, literal.length())
                    + "_X" + candidate.evidence().excerpt()
                    .codePointCount(
                        0,
                        candidate.evidence().excerpt().length()
                    )
            );
        }
    }

    private static void validateSpan(
        SemanticContentItem item,
        EvidenceSpan evidence
    ) {
        String source = PushConfigurableEvaluatorEvidenceFields.source(
            item,
            evidence.field()
        );
        if (source == null) {
            throw rejected(GroundingViolation.EVIDENCE_SOURCE_UNAVAILABLE);
        }
        String normalized = Normalizer.normalize(
            source,
            Normalizer.Form.NFC
        );
        String excerpt = evidence.excerpt();
        if (!Normalizer.isNormalized(excerpt, Normalizer.Form.NFC)) {
            throw rejected(
                GroundingViolation.EXCERPT_NOT_NFC,
                "X" + excerpt.codePointCount(0, excerpt.length())
            );
        }
        int codePoints = normalized.codePointCount(0, normalized.length());
        if (evidence.endCodePoint() > codePoints) {
            throw rejected(
                GroundingViolation.RANGE_OUT_OF_BOUNDS,
                spanDiagnostic(evidence, excerpt, codePoints)
            );
        }
        int start = normalized.offsetByCodePoints(
            0,
            evidence.startCodePoint()
        );
        int end = normalized.offsetByCodePoints(
            0,
            evidence.endCodePoint()
        );
        if (!normalized.substring(start, end).equals(excerpt)) {
            throw rejected(
                GroundingViolation.SPAN_EXCERPT_MISMATCH,
                spanDiagnostic(evidence, excerpt, codePoints)
            );
        }
    }

    private static void validateQuote(
        SemanticContentItem item,
        EvaluatorScoreEvidence evidence
    ) {
        String source = PushConfigurableEvaluatorEvidenceFields.source(
            item,
            evidence.field()
        );
        if (source == null) {
            throw rejected(GroundingViolation.EVIDENCE_SOURCE_UNAVAILABLE);
        }
        String normalizedSource = Normalizer.normalize(
            source,
            Normalizer.Form.NFC
        );
        String quote = evidence.quote();
        if (!Normalizer.isNormalized(quote, Normalizer.Form.NFC)) {
            throw rejected(
                GroundingViolation.QUOTE_NOT_NFC,
                "Q" + quote.codePointCount(0, quote.length())
            );
        }
        int from = 0;
        int found = -1;
        for (int occurrence = 1; occurrence <= evidence.occurrence(); occurrence++) {
            found = normalizedSource.indexOf(quote, from);
            if (found < 0) {
                throw rejected(
                    GroundingViolation.QUOTE_OCCURRENCE_MISSING,
                    "O" + evidence.occurrence()
                        + "_Q" + quote.codePointCount(0, quote.length())
                        + "_L" + normalizedSource.codePointCount(
                            0,
                            normalizedSource.length()
                        )
                );
            }
            from = found + quote.length();
        }
    }

    private static String spanDiagnostic(
        EvidenceSpan evidence,
        String excerpt,
        int sourceCodePoints
    ) {
        return "S" + evidence.startCodePoint()
            + "_E" + evidence.endCodePoint()
            + "_X" + excerpt.codePointCount(0, excerpt.length())
            + "_L" + sourceCodePoints;
    }

    private static void validateDeclaredField(
        Set<SemanticContentField> allowed,
        SemanticContentField field
    ) {
        if (!allowed.contains(field)) {
            throw rejected(
                GroundingViolation.EVIDENCE_FIELD_NOT_DECLARED,
                field.name()
            );
        }
    }

    private static SemanticContentItem requiredItem(
        Map<String, SemanticContentItem> items,
        String itemRef
    ) {
        SemanticContentItem item = items.get(itemRef);
        if (item == null) {
            throw rejected(GroundingViolation.ITEM_REFERENCE_UNKNOWN);
        }
        return item;
    }

    private static GroundingRejectedException rejected() {
        return rejected(GroundingViolation.OUTPUT_TYPE_UNSUPPORTED);
    }

    private static GroundingRejectedException rejected(
        GroundingViolation violation
    ) {
        return rejected(violation, "NONE");
    }

    private static GroundingRejectedException rejected(
        GroundingViolation violation,
        String safeDiagnostic
    ) {
        return new GroundingRejectedException(
            violation,
            safeDiagnostic
        );
    }

    public enum GroundingViolation {
        ITEM_REFERENCE_UNKNOWN,
        OUTPUT_TYPE_UNSUPPORTED,
        EXCERPT_NOT_NFC,
        RANGE_OUT_OF_BOUNDS,
        SPAN_EXCERPT_MISMATCH,
        QUOTE_NOT_NFC,
        QUOTE_OCCURRENCE_MISSING,
        EVIDENCE_FIELD_NOT_DECLARED,
        EVIDENCE_SOURCE_UNAVAILABLE,
        LITERAL_NOT_NFC,
        LITERAL_OUTSIDE_EVIDENCE
    }

    public static final class GroundingRejectedException
        extends IllegalArgumentException {

        private final GroundingViolation violation;
        private final String diagnosticCode;

        private GroundingRejectedException(
            GroundingViolation violation,
            String safeDiagnostic
        ) {
            super("semantic evidence is not exactly grounded in NFC source text"
                + " [" + diagnosticCode(violation, safeDiagnostic)
                + "]");
            this.violation = Objects.requireNonNull(
                violation,
                "violation"
            );
            this.diagnosticCode = diagnosticCode(
                violation,
                safeDiagnostic
            );
        }

        public GroundingViolation violation() {
            return violation;
        }

        public String diagnosticCode() {
            return diagnosticCode;
        }

        private static String diagnosticCode(
            GroundingViolation violation,
            String safeDiagnostic
        ) {
            String value = Objects.requireNonNull(
                violation,
                "violation"
            ).name() + "_" + Objects.requireNonNull(
                safeDiagnostic,
                "safeDiagnostic"
            );
            if (!value.matches("[A-Z][A-Z0-9_]{1,95}")) {
                throw new IllegalArgumentException(
                    "grounding diagnostic code is invalid"
                );
            }
            return value;
        }
    }

    /**
     * Opaque receipt required by the reducer.
     */
    public static final class GroundedOutput {

        private final ValidatedOutput validated;
        private final PushSemanticTaskOutput output;
        private final NormalizationReceipt normalizationReceipt;

        private GroundedOutput(
            ValidatedOutput validated,
            PushSemanticTaskOutput output,
            NormalizationReceipt normalizationReceipt
        ) {
            this.validated = validated;
            this.output = Objects.requireNonNull(output, "output");
            this.normalizationReceipt = Objects.requireNonNull(
                normalizationReceipt,
                "normalizationReceipt"
            );
        }

        public ValidatedOutput validated() {
            return validated;
        }

        /**
         * Server-owned output safe for reducer, cache and persistence.
         */
        public PushSemanticTaskOutput output() {
            return output;
        }

        public boolean perfectScoreEvidenceRemoved() {
            return normalizationReceipt.normalizedResultCount() > 0;
        }

        public NormalizationReceipt normalizationReceipt() {
            return normalizationReceipt;
        }

        @Override
        public String toString() {
            return "GroundedOutput[semanticBatchId="
                + validated.access().semanticBatchId()
                + ", taskType=" + validated.access().taskType()
                + ", normalizedPerfectScoreResults="
                + normalizationReceipt.normalizedResultCount()
                + ", removedEvidence="
                + normalizationReceipt.removedEvidenceCount()
                + ", evidence=[REDACTED_VALIDATED_SPANS]]";
        }
    }

    /**
     * Safe, content-free trace of post-grounding canonicalization.
     */
    public record NormalizationReceipt(
        String validatorVersion,
        int normalizedResultCount,
        int removedEvidenceCount
    ) {

        public NormalizationReceipt {
            if (!VERSION.equals(validatorVersion)
                || normalizedResultCount < 0
                || removedEvidenceCount < normalizedResultCount) {
                throw new IllegalArgumentException(
                    "grounding normalization receipt is invalid"
                );
            }
        }
    }
}
