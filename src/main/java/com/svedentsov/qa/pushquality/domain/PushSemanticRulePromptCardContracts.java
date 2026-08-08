package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .MissingContextOutcome;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Server-owned atomic prompt-card contracts; held-out data is absent by type. */
public final class PushSemanticRulePromptCardContracts {

    public static final String CARD_SCHEMA_VERSION =
            "push-semantic-rule-prompt-card-v1";
    public static final String EXAMPLE_SCHEMA_VERSION =
            "push-semantic-rule-prompt-example-v1";

    private PushSemanticRulePromptCardContracts() {
    }

    public enum ExampleKind {
        COMPLIANT,
        VIOLATION,
        NEAR_MISS,
        EXCEPTION,
        MISSING_CONTEXT
    }

    /** Only development examples can enter the runtime card boundary. */
    public enum RuntimeExampleSplit {
        DEVELOPMENT
    }

    public record ContractRef(String version, String digest) {

        public ContractRef {
            version = required(version, "version", 160);
            digest = hash(digest, "digest");
        }
    }

    public record EvidencePolicy(
            List<SemanticContentField> allowedFields,
            boolean exactSpanRequiredForDeviation,
            boolean reasoningForbidden
    ) {

        public EvidencePolicy {
            allowedFields = immutableRequired(
                    allowedFields,
                    "allowedFields"
            );
            distinct(allowedFields, "allowedFields");
            if (!reasoningForbidden) {
                throw new IllegalArgumentException(
                        "Prompt cards must forbid free-form reasoning"
                );
            }
        }
    }

    public record ExpectedEvidence(
            SemanticContentField field,
            String exactExcerpt
    ) {

        public ExpectedEvidence {
            field = Objects.requireNonNull(field, "field");
            exactExcerpt = required(
                    exactExcerpt,
                    "exactExcerpt",
                    512
            );
        }
    }

    public record SyntheticInput(String title, String description) {

        public SyntheticInput {
            title = required(title, "title", 1_024);
            description = required(description, "description", 2_048);
        }
    }

    public record RulePromptExampleV1(
            String schemaVersion,
            String exampleId,
            String evaluatorCode,
            ExampleKind kind,
            String locale,
            SyntheticInput syntheticInput,
            Map<String, String> syntheticContext,
            EvaluatorOutcome expectedOutcome,
            List<EvaluatorReasonCode> expectedReasonCodes,
            List<ExpectedEvidence> expectedEvidence,
            RuntimeExampleSplit split,
            String exampleDigest
    ) {

        public RulePromptExampleV1 {
            if (!EXAMPLE_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported prompt example schema"
                );
            }
            exampleId = machineCode(exampleId, "exampleId");
            evaluatorCode = machineCode(
                    evaluatorCode,
                    "evaluatorCode"
            );
            kind = Objects.requireNonNull(kind, "kind");
            locale = required(locale, "locale", 20);
            syntheticInput = Objects.requireNonNull(
                    syntheticInput,
                    "syntheticInput"
            );
            syntheticContext = Map.copyOf(Objects.requireNonNull(
                    syntheticContext,
                    "syntheticContext"
            ));
            if (syntheticContext.size() > 16) {
                throw new IllegalArgumentException(
                        "Synthetic context exceeds its bound"
                );
            }
            expectedOutcome = Objects.requireNonNull(
                    expectedOutcome,
                    "expectedOutcome"
            );
            expectedReasonCodes = immutableRequired(
                    expectedReasonCodes,
                    "expectedReasonCodes"
            );
            distinct(expectedReasonCodes, "expectedReasonCodes");
            expectedEvidence = List.copyOf(Objects.requireNonNull(
                    expectedEvidence,
                    "expectedEvidence"
            ));
            if (expectedEvidence.size() > 2) {
                throw new IllegalArgumentException(
                        "Expected evidence exceeds its bound"
                );
            }
            split = Objects.requireNonNull(split, "split");
            exampleDigest = hash(exampleDigest, "exampleDigest");
        }
    }

    public record RulePromptCardV1(
            String schemaVersion,
            String evaluatorCode,
            SemanticTaskType taskType,
            EvaluatorRuleGroup family,
            String cardVersion,
            String objective,
            List<String> applicability,
            List<String> violationCriteria,
            List<String> compliantCriteria,
            List<String> exclusions,
            List<String> exceptions,
            List<String> requiredContext,
            MissingContextOutcome missingContextOutcome,
            EvidencePolicy evidencePolicy,
            List<EvaluatorOutcome> allowedOutcomes,
            List<EvaluatorReasonCode> allowedReasonCodes,
            List<RulePromptExampleV1> examples,
            List<String> sourceClauseRefs,
            ContractRef rubricRef,
            ContractRef outputSchemaRef,
            String developmentExampleSetDigest,
            String cardDigest
    ) {

        public RulePromptCardV1 {
            if (!CARD_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported rule prompt card schema"
                );
            }
            evaluatorCode = machineCode(
                    evaluatorCode,
                    "evaluatorCode"
            );
            if (taskType != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE) {
                throw new IllegalArgumentException(
                        "Rule prompt card has an incompatible task"
                );
            }
            family = Objects.requireNonNull(family, "family");
            cardVersion = required(cardVersion, "cardVersion", 160);
            objective = required(objective, "objective", 2_000);
            applicability = boundedTextList(
                    applicability,
                    "applicability",
                    16
            );
            violationCriteria = boundedTextList(
                    violationCriteria,
                    "violationCriteria",
                    16
            );
            compliantCriteria = boundedTextList(
                    compliantCriteria,
                    "compliantCriteria",
                    16
            );
            exclusions = boundedTextList(exclusions, "exclusions", 16);
            exceptions = boundedTextList(exceptions, "exceptions", 16);
            requiredContext = boundedTextList(
                    requiredContext,
                    "requiredContext",
                    16
            );
            missingContextOutcome = Objects.requireNonNull(
                    missingContextOutcome,
                    "missingContextOutcome"
            );
            evidencePolicy = Objects.requireNonNull(
                    evidencePolicy,
                    "evidencePolicy"
            );
            allowedOutcomes = immutableRequired(
                    allowedOutcomes,
                    "allowedOutcomes"
            );
            distinct(allowedOutcomes, "allowedOutcomes");
            allowedReasonCodes = immutableRequired(
                    allowedReasonCodes,
                    "allowedReasonCodes"
            );
            distinct(allowedReasonCodes, "allowedReasonCodes");
            examples = List.copyOf(Objects.requireNonNull(
                    examples,
                    "examples"
            ));
            String exactEvaluatorCode = evaluatorCode;
            if (examples.size() > 5 || examples.stream().anyMatch(example ->
                    !example.evaluatorCode().equals(exactEvaluatorCode))) {
                throw new IllegalArgumentException(
                        "Rule prompt card examples are incompatible"
                );
            }
            sourceClauseRefs = boundedTextList(
                    sourceClauseRefs,
                    "sourceClauseRefs",
                    16
            );
            rubricRef = Objects.requireNonNull(rubricRef, "rubricRef");
            outputSchemaRef = Objects.requireNonNull(
                    outputSchemaRef,
                    "outputSchemaRef"
            );
            developmentExampleSetDigest = hash(
                    developmentExampleSetDigest,
                    "developmentExampleSetDigest"
            );
            cardDigest = hash(cardDigest, "cardDigest");
        }
    }

    private static List<String> boundedTextList(
            List<String> values,
            String field,
            int maximumSize
    ) {
        List<String> result = immutableRequired(values, field).stream()
                .map(value -> required(value, field, 2_000))
                .toList();
        if (result.size() > maximumSize) {
            throw new IllegalArgumentException(field + " exceeds its bound");
        }
        distinct(result, field);
        return result;
    }

    private static <T> List<T> immutableRequired(
            List<T> values,
            String field
    ) {
        List<T> result = List.copyOf(Objects.requireNonNull(values, field));
        if (result.isEmpty() || result.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        return result;
    }

    private static void distinct(List<?> values, String field) {
        if (Set.copyOf(values).size() != values.size()) {
            throw new IllegalArgumentException(field + " must be distinct");
        }
    }

    private static String machineCode(String value, String field) {
        String result = required(value, field, 160);
        if (!result.matches("[A-Z0-9][A-Z0-9_-]{0,159}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return result;
    }

    private static String hash(String value, String field) {
        String result = required(value, field, 64);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return result;
    }

    private static String required(
            String value,
            String field,
            int maximum
    ) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.strip();
    }
}
