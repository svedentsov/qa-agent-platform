package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.util.*;

@Component
public final class PushSemanticOutputSchemaRegistry {

    public static final String CONFIGURABLE_EVALUATOR_SCOPED_SCHEMA_VERSION =
        "push-configurable-evaluator-scoped-provider-schema-v4";

    private static final String JSON_SCHEMA_DIALECT =
        "https://json-schema.org/draft/2020-12/schema";
    private static final String PROVIDER_TUPLE_SCHEMA_DIALECT =
        "http://json-schema.org/draft-07/schema#";
    private static final String REFERENCE_PATTERN =
        "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$";

    private final Map<SemanticTaskType, OutputSchemaDefinition> definitions;
    private final OutputSchemaDefinition numericEvaluatorDefinition;

    public PushSemanticOutputSchemaRegistry() {
        EnumMap<SemanticTaskType, OutputSchemaDefinition> values =
            new EnumMap<>(SemanticTaskType.class);
        register(values, definition(
            SemanticTaskType.CLAIM_EXTRACT,
            "claim-extract-v1",
            "push_claim_extract_v1",
            root(
                "claim-extract-v1",
                1,
                claimItem()
            )
        ));
        register(values, definition(
            SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
            "language-relation-v1",
            "push_language_relation_v1",
            root(
                "language-relation-v1",
                1,
                languageItem()
            )
        ));
        register(values, definition(
            SemanticTaskType.TONE_SAFETY_CLASSIFY,
            "tone-safety-v1",
            "push_tone_safety_v1",
            root(
                "tone-safety-v1",
                1,
                toneItem()
            )
        ));
        register(values, definition(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            "configurable-evaluator-v1",
            "push_configurable_evaluator_v1",
            configurableEvaluatorOutput()
        ));
        numericEvaluatorDefinition = definition(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            OutputConfiguration.NUMERIC_SCHEMA_VERSION,
            "push_configurable_evaluator_score_v2",
            configurableEvaluatorScoreOutput()
        );
        register(values, definition(
            SemanticTaskType.FINDING_VERIFY,
            "finding-verify-v1",
            "push_finding_verify_v1",
            verificationOutput()
        ));
        definitions = Map.copyOf(values);
    }

    public OutputSchemaDefinition require(SemanticTaskType taskType) {
        OutputSchemaDefinition definition = definitions.get(
            Objects.requireNonNull(taskType, "taskType")
        );
        if (definition == null) {
            throw new IllegalArgumentException(
                "semantic output schema is not registered"
            );
        }
        return definition;
    }

    public List<OutputSchemaDefinition> all() {
        return Arrays.stream(SemanticTaskType.values())
            .map(this::require)
            .toList();
    }

    public OutputSchemaDefinition require(SemanticTaskInput input) {
        SemanticTaskInput required = Objects.requireNonNull(input, "input");
        if (required instanceof ConfigurableEvaluatorTaskInput evaluator
            && evaluator.runtimeConfiguration().output().numeric()) {
            return numericEvaluatorDefinition;
        }
        return require(required.taskType());
    }

    public OutputSchemaDefinition requireNumericEvaluator() {
        return numericEvaluatorDefinition;
    }

    /**
     * Returns the exact provider schema for one server-authored input.
     * Legacy tasks retain their byte-identical static schema. A configurable
     * evaluator narrows the otherwise very large cross-family union to the
     * allowed decisions and exact result count. Infrastructure bindings are
     * restored from immutable server input after strict decoding.
     */
    public ScopedOutputSchema responseSchema(SemanticTaskInput input) {
        SemanticTaskInput required = Objects.requireNonNull(input, "input");
        OutputSchemaDefinition definition = require(required);
        if (!(required instanceof ConfigurableEvaluatorTaskInput evaluator)) {
            return new ScopedOutputSchema(
                definition.responseFormat(),
                definition.schemaDigest()
            );
        }
        boolean numeric = evaluator.runtimeConfiguration().output().numeric();
        Map<String, Object> scoped = new LinkedHashMap<>(numeric
            ? configurableEvaluatorScoreOutput(evaluator)
            : configurableEvaluatorOutput(evaluator));
        // Ollama's constrained-decoding grammar currently accepts the
        // Draft 7 tuple form but rejects the equivalent 2020-12
        // prefixItems form before generation. Keep the public catalog on
        // 2020-12 and scope only the exact provider request to Draft 7.
        scoped.put("$schema", PROVIDER_TUPLE_SCHEMA_DIALECT);
        Map<String, Object> immutable = deepImmutableMap(scoped);
        String name = "push_configurable_evaluator_"
            + evaluator.evaluatorGroup().name().toLowerCase(
            java.util.Locale.ROOT
        )
            + (numeric ? "_score_v2" : "_v2");
        return new ScopedOutputSchema(
            new PushSemanticResponseFormat(name, immutable, true),
            digest(immutable)
        );
    }

    public record ScopedOutputSchema(
        PushSemanticResponseFormat responseFormat,
        String schemaDigest
    ) {

        public ScopedOutputSchema {
            PushSemanticResponseFormat required = Objects.requireNonNull(
                responseFormat,
                "responseFormat"
            );
            if (!required.strict() || !required.isUsable()) {
                throw new IllegalArgumentException(
                    "Scoped semantic response schema must be strict"
                );
            }
            if (!digest(required.schema()).equals(schemaDigest)) {
                throw new IllegalArgumentException(
                    "Scoped semantic response schema digest mismatch"
                );
            }
        }
    }

    public record OutputSchemaDefinition(
        SemanticTaskType taskType,
        String outputContractVersion,
        String schemaName,
        String schemaDigest,
        Map<String, Object> schema,
        PushSemanticResponseFormat responseFormat
    ) {

        public OutputSchemaDefinition {
            taskType = Objects.requireNonNull(taskType, "taskType");
            outputContractVersion = version(
                outputContractVersion,
                "outputContractVersion"
            );
            if (schemaName == null
                || !schemaName.matches("[a-z][a-z0-9_]{0,63}")) {
                throw new IllegalArgumentException(
                    "schemaName must be a bounded lowercase identifier"
                );
            }
            schema = deepImmutableMap(
                Objects.requireNonNull(schema, "schema")
            );
            String expectedDigest = digest(schema);
            if (!expectedDigest.equals(schemaDigest)) {
                throw new IllegalArgumentException(
                    "schemaDigest does not match the immutable schema"
                );
            }
            PushSemanticResponseFormat suppliedFormat =
                Objects.requireNonNull(
                    responseFormat,
                    "responseFormat"
                );
            if (!suppliedFormat.strict()
                || !schemaName.equals(suppliedFormat.name())
                || !schema.equals(suppliedFormat.schema())) {
                throw new IllegalArgumentException(
                    "structured response format must use the exact strict schema"
                );
            }
            responseFormat = new PushSemanticResponseFormat(
                schemaName,
                schema,
                true
            );
        }
    }

    private static OutputSchemaDefinition definition(
        SemanticTaskType taskType,
        String version,
        String name,
        Map<String, Object> schema
    ) {
        Map<String, Object> immutable = deepImmutableMap(schema);
        return new OutputSchemaDefinition(
            taskType,
            version,
            name,
            digest(immutable),
            immutable,
            new PushSemanticResponseFormat(name, immutable, true)
        );
    }

    private static Map<String, Object> root(
        String schemaVersion,
        int maxItems,
        Map<String, Object> resultItemSchema
    ) {
        Map<String, Object> result = new LinkedHashMap<>(object(
            Map.of(
                "schemaVersion", constant(schemaVersion),
                "results", array(resultItemSchema, 1, maxItems)
            ),
            "schemaVersion",
            "results"
        ));
        result.put("$schema", JSON_SCHEMA_DIALECT);
        return result;
    }

    private static Map<String, Object> claimItem() {
        Map<String, Object> candidate = object(
            Map.of(
                "claimType", enumStrings(ClaimType.values()),
                "evidence", evidence(),
                "normalizedLiteral", nullableString(160),
                "rationaleCode", enumStrings(
                    RationaleCode.EXPLICIT_LITERAL
                )
            ),
            "claimType",
            "evidence",
            "normalizedLiteral",
            "rationaleCode"
        );
        return variants(
            candidateItem(
                "itemRef",
                ItemResultStatus.COMPLETED,
                "claimCandidates",
                array(candidate, 1, 5),
                constant(null)
            ),
            candidateItem(
                "itemRef",
                ItemResultStatus.NO_FINDINGS,
                "claimCandidates",
                array(candidate, 0, 0),
                constant(null)
            ),
            candidateItem(
                "itemRef",
                ItemResultStatus.ABSTAIN,
                "claimCandidates",
                array(candidate, 0, 0),
                enumStrings(AbstainReason.values())
            )
        );
    }

    private static Map<String, Object> languageItem() {
        Map<String, Object> signal = variants(
            languageProblemSignal(
                LanguageDimension.CLARITY,
                LanguageRuleCode.UNCLEAR_MESSAGE,
                RationaleCode.LOCAL_LANGUAGE_DEFECT
            ),
            languageProblemSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                RationaleCode.LOCAL_LANGUAGE_DEFECT
            ),
            languageProblemSignal(
                LanguageDimension.AMBIGUITY,
                LanguageRuleCode.AMBIGUOUS_MESSAGE,
                RationaleCode.AMBIGUOUS_MEANING
            ),
            languageProblemSignal(
                LanguageDimension.TITLE_BODY_CONSISTENCY,
                LanguageRuleCode.TITLE_BODY_CONTRADICTION,
                RationaleCode.TITLE_BODY_RELATION
            ),
            languageProblemSignal(
                LanguageDimension.TITLE_BODY_COMPLEMENTARITY,
                LanguageRuleCode.TITLE_BODY_REDUNDANCY,
                RationaleCode.TITLE_BODY_RELATION
            )
        );
        return variants(
            candidateItem(
                "itemRef",
                ItemResultStatus.COMPLETED,
                "signals",
                array(signal, 1, 5),
                constant(null)
            ),
            candidateItem(
                "itemRef",
                ItemResultStatus.NO_FINDINGS,
                "signals",
                array(signal, 0, 0),
                constant(null)
            ),
            candidateItem(
                "itemRef",
                ItemResultStatus.ABSTAIN,
                "signals",
                array(signal, 0, 0),
                enumStrings(AbstainReason.values())
            )
        );
    }

    private static Map<String, Object> toneItem() {
        Map<String, Object> candidate = variants(
            toneCandidate(
                ToneCategory.ARTIFICIAL_URGENCY,
                RationaleCode.PRESSURE_OR_URGENCY
            ),
            toneCandidate(
                ToneCategory.MANIPULATIVE_PRESSURE,
                RationaleCode.PRESSURE_OR_URGENCY
            ),
            toneCandidate(
                ToneCategory.INTRUSIVE_PERSONALIZATION,
                RationaleCode.PERSONALIZATION_BOUNDARY
            ),
            toneCandidate(
                ToneCategory.AMBIGUOUS_SEMANTIC_SAFETY_RISK,
                RationaleCode.SEMANTIC_SAFETY_AMBIGUITY
            )
        );
        return variants(
            candidateItem(
                "itemRef",
                ItemResultStatus.COMPLETED,
                "candidates",
                array(candidate, 1, 3),
                constant(null)
            ),
            candidateItem(
                "itemRef",
                ItemResultStatus.NO_FINDINGS,
                "candidates",
                array(candidate, 0, 0),
                constant(null)
            ),
            candidateItem(
                "itemRef",
                ItemResultStatus.ABSTAIN,
                "candidates",
                array(candidate, 0, 0),
                enumStrings(AbstainReason.values())
            )
        );
    }

    private static Map<String, Object> configurableEvaluatorOutput() {
        Map<String, Object> result = new LinkedHashMap<>(object(
            Map.of(
                "schemaVersion", constant("configurable-evaluator-v1"),
                "evaluatorGroup", machineCode(80),
                "evaluatorVersion", reference(),
                "results", array(
                    configurableEvaluatorResult(),
                    1,
                    8
                )
            ),
            "schemaVersion",
            "evaluatorGroup",
            "evaluatorVersion",
            "results"
        ));
        result.put("$schema", JSON_SCHEMA_DIALECT);
        return result;
    }

    private static Map<String, Object> configurableEvaluatorResult() {
        Map<String, Object> itemRef = reference();
        Map<String, Object> contentHash = sha256();
        Map<String, Object> ruleCode = machineCode(120);
        return variants(
            configurableEvaluatorResultVariant(
                itemRef, contentHash, ruleCode,
                EvaluatorOutcome.COMPLIANT,
                constant(EvaluatorReasonCode.RULE_COMPLIANT.name()),
                constant(null), constant(null), constant(null)
            ),
            configurableEvaluatorResultVariant(
                itemRef, contentHash, ruleCode,
                EvaluatorOutcome.MINOR_DEVIATION,
                constant(EvaluatorReasonCode
                    .MINOR_DEVIATION_OBSERVED.name()),
                evidence(),
                enumStrings(EvaluatorRationaleCode.values()),
                constant(null)
            ),
            configurableEvaluatorResultVariant(
                itemRef, contentHash, ruleCode,
                EvaluatorOutcome.MAJOR_DEVIATION,
                constant(EvaluatorReasonCode
                    .MAJOR_DEVIATION_OBSERVED.name()),
                evidence(),
                enumStrings(EvaluatorRationaleCode.values()),
                constant(null)
            ),
            configurableEvaluatorResultVariant(
                itemRef, contentHash, ruleCode,
                EvaluatorOutcome.VIOLATION,
                constant(EvaluatorReasonCode
                    .RULE_VIOLATION_OBSERVED.name()),
                evidence(),
                enumStrings(EvaluatorRationaleCode.values()),
                constant(null)
            ),
            configurableEvaluatorResultVariant(
                itemRef, contentHash, ruleCode,
                EvaluatorOutcome.REVIEW,
                constant(EvaluatorReasonCode
                    .MANUAL_REVIEW_REQUIRED.name()),
                constant(null), constant(null), constant(null)
            ),
            configurableEvaluatorResultVariant(
                itemRef, contentHash, ruleCode,
                EvaluatorOutcome.ABSTAIN,
                constant(null), constant(null), constant(null),
                enumStrings(AbstainReason.values())
            )
        );
    }

    private static Map<String, Object> configurableEvaluatorScoreOutput() {
        Map<String, Object> result = new LinkedHashMap<>(object(
            Map.of(
                "schemaVersion",
                constant(OutputConfiguration.NUMERIC_SCHEMA_VERSION),
                "evaluatorGroup", machineCode(80),
                "evaluatorVersion", reference(),
                "results", array(configurableEvaluatorScoreResult(), 1, 8)
            ),
            "schemaVersion",
            "evaluatorGroup",
            "evaluatorVersion",
            "results"
        ));
        result.put("$schema", JSON_SCHEMA_DIALECT);
        return result;
    }

    private static Map<String, Object> configurableEvaluatorScoreResult() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("itemRef", reference());
        properties.put("contentHash", sha256());
        properties.put("ruleCode", machineCode(120));
        properties.put("reason", russianReason());
        properties.put(
            "evidence",
            array(scoreEvidence(List.of(SemanticContentField.values())), 0, 4)
        );
        properties.put("score", decimal(0, 1));
        return object(
            properties,
            "itemRef",
            "contentHash",
            "ruleCode",
            "reason",
            "evidence",
            "score"
        );
    }

    private static Map<String, Object> scoreEvidence(
        List<SemanticContentField> allowedFields
    ) {
        List<SemanticContentField> fields = List.copyOf(allowedFields);
        if (fields.isEmpty()) {
            throw new IllegalArgumentException(
                "Score evidence fields must be non-empty"
            );
        }
        return object(
            Map.of(
                "field", enumStrings(fields.toArray(
                    SemanticContentField[]::new
                )),
                "quote", string(1, 1_024),
                "occurrence", integer(1, 32)
            ),
            "field",
            "quote",
            "occurrence"
        );
    }

    private static Map<String, Object> configurableEvaluatorOutput(
        ConfigurableEvaluatorTaskInput input
    ) {
        return object(
            Map.of(
                "results", tupleArray(input.items().stream()
                    .map(item -> compactConfigurableEvaluatorResult(
                        input.runtimeConfiguration()
                    ))
                    .toList())
            ),
            "results"
        );
    }

    private static Map<String, Object> configurableEvaluatorScoreOutput(
        ConfigurableEvaluatorTaskInput input
    ) {
        var scale = input.runtimeConfiguration().output().scoreScale();
        List<SemanticContentField> evidenceFields =
            PushConfigurableEvaluatorEvidenceFields.requireDeclared(
                input.runtimeConfiguration()
            );
        return object(
            Map.of(
                "results", tupleArray(input.items().stream()
                    .map(item -> compactConfigurableEvaluatorScoreResult(
                        scale,
                        input.runtimeConfiguration().output()
                            .evidenceRequired(),
                        evidenceFields,
                        item.ruleCode().name()
                    ))
                    .toList())
            ),
            "results"
        );
    }

    private static Map<String, Object> compactConfigurableEvaluatorScoreResult(
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale scale,
        boolean evidenceRequired,
        List<SemanticContentField> evidenceFields,
        String ruleCode
    ) {
        Map<String, Object> score = scale.continuous()
            ? boundedScore()
            : decimalEnum(scale.allowedValues());
        if (scale.continuous()
            && evidenceRequired
            && "TOV_MESSAGE_NOVELTY".equals(ruleCode)) {
            return noveltyScoreResultWithEvidenceContract(
                evidenceFields,
                russianReasonForRule(ruleCode)
            );
        }
        return configurableEvaluatorScoreResultVariant(
            score,
            0,
            4,
            evidenceFields,
            russianReasonForRule(ruleCode)
        );
    }

    private static Map<String, Object>
    noveltyScoreResultWithEvidenceContract(
        List<SemanticContentField> evidenceFields,
        Map<String, Object> reason
    ) {
        // Score precedes evidence so Ollama can choose the low-score branch
        // before the branch makes non-empty evidence mandatory.
        return variants(
            configurableEvaluatorScoreResultVariant(
                constant(1),
                0,
                4,
                evidenceFields,
                reason,
                true
            ),
            configurableEvaluatorScoreResultVariant(
                nonPerfectScore(),
                1,
                4,
                evidenceFields,
                reason,
                true
            )
        );
    }

    private static Map<String, Object>
    configurableEvaluatorScoreResultVariant(
        Map<String, Object> score,
        int minimumEvidence,
        int maximumEvidence,
        List<SemanticContentField> evidenceFields,
        Map<String, Object> reason
    ) {
        return configurableEvaluatorScoreResultVariant(
            score,
            minimumEvidence,
            maximumEvidence,
            evidenceFields,
            reason,
            false
        );
    }

    private static Map<String, Object>
    configurableEvaluatorScoreResultVariant(
        Map<String, Object> score,
        int minimumEvidence,
        int maximumEvidence,
        List<SemanticContentField> evidenceFields,
        Map<String, Object> reason,
        boolean scoreBeforeEvidence
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("reason", reason);
        Map<String, Object> evidence = array(
            scoreEvidence(evidenceFields),
            minimumEvidence,
            maximumEvidence
        );
        if (scoreBeforeEvidence) {
            properties.put("score", score);
            properties.put("evidence", evidence);
            return object(properties, "reason", "score", "evidence");
        }
        properties.put("evidence", evidence);
        properties.put("score", score);
        return object(properties, "reason", "evidence", "score");
    }

    /**
     * Provider-only scoped shape for one exact rule item.
     *
     * <p>The immutable public contract above keeps the complete cross-field
     * variants. Repeating up to 96 exact evidence objects inside MINOR,
     * MAJOR, and VIOLATION makes a five-item Ollama grammar much larger than
     * the actual task prompt. The model returns only semantic decisions and
     * optional evidence. The decoder binds each result by position to the
     * server-owned item, evaluator version, family, hash, and rule code. This
     * keeps infrastructure metadata out of the provider request while the
     * canonical persisted output remains fully bound.</p>
     */
    private static Map<String, Object> compactConfigurableEvaluatorResult(
        com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
            .RuntimeConfiguration configuration
    ) {
        Set<String> allowed = configuration.output().allowedOutcomes();
        List<Map<String, Object>> variants = new ArrayList<>();
        if (allowed.contains(EvaluatorOutcome.COMPLIANT.name())) {
            variants.add(compactConfigurableEvaluatorResultVariant(
                EvaluatorOutcome.COMPLIANT,
                constant(EvaluatorReasonCode.RULE_COMPLIANT.name()),
                constant(null), constant(null), constant(null)
            ));
        }
        if (allowed.contains(EvaluatorOutcome.MINOR_DEVIATION.name())) {
            addCompactNegativeEvaluatorVariants(
                variants,
                EvaluatorOutcome.MINOR_DEVIATION,
                EvaluatorReasonCode.MINOR_DEVIATION_OBSERVED,
                configuration.output().evidenceRequired()
            );
        }
        if (allowed.contains(EvaluatorOutcome.MAJOR_DEVIATION.name())) {
            addCompactNegativeEvaluatorVariants(
                variants,
                EvaluatorOutcome.MAJOR_DEVIATION,
                EvaluatorReasonCode.MAJOR_DEVIATION_OBSERVED,
                configuration.output().evidenceRequired()
            );
        }
        if (allowed.contains(EvaluatorOutcome.VIOLATION.name())) {
            addCompactNegativeEvaluatorVariants(
                variants,
                EvaluatorOutcome.VIOLATION,
                EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                configuration.output().evidenceRequired()
            );
        }
        if (allowed.contains(EvaluatorOutcome.REVIEW.name())) {
            variants.add(compactConfigurableEvaluatorResultVariant(
                EvaluatorOutcome.REVIEW,
                constant(EvaluatorReasonCode
                    .MANUAL_REVIEW_REQUIRED.name()),
                constant(null), constant(null), constant(null)
            ));
        }
        if (allowed.contains(EvaluatorOutcome.ABSTAIN.name())) {
            variants.add(compactConfigurableEvaluatorResultVariant(
                EvaluatorOutcome.ABSTAIN,
                constant(null), constant(null), constant(null),
                enumStrings(AbstainReason.values())
            ));
        }
        return variants.isEmpty()
            ? throwNoEvaluatorOutcomes()
            : variants(variants.toArray(Map[]::new));
    }

    private static void addCompactNegativeEvaluatorVariants(
        List<Map<String, Object>> target,
        EvaluatorOutcome outcome,
        EvaluatorReasonCode reason,
        boolean evidenceRequired
    ) {
        target.add(compactConfigurableEvaluatorResultVariant(
            outcome,
            constant(reason.name()), evidence(),
            enumStrings(EvaluatorRationaleCode.values()), constant(null)
        ));
        if (!evidenceRequired) {
            target.add(compactConfigurableEvaluatorResultVariant(
                outcome,
                constant(reason.name()), constant(null),
                constant(null), constant(null)
            ));
        }
    }

    private static Map<String, Object>
    compactConfigurableEvaluatorResultVariant(
        EvaluatorOutcome outcome,
        Map<String, Object> reasonCode,
        Map<String, Object> evidenceSchema,
        Map<String, Object> rationaleCode,
        Map<String, Object> abstainReason
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("outcome", constant(outcome.name()));
        properties.put("reasonCode", reasonCode);
        properties.put("evidence", evidenceSchema);
        properties.put("rationaleCode", rationaleCode);
        properties.put("abstainReason", abstainReason);
        return object(
            properties,
            "outcome",
            "reasonCode",
            "evidence",
            "rationaleCode",
            "abstainReason"
        );
    }

    private static Map<String, Object> throwNoEvaluatorOutcomes() {
        throw new IllegalArgumentException(
            "Configurable evaluator outcomes are required"
        );
    }

    private static Map<String, Object> configurableEvaluatorResultVariant(
        Map<String, Object> itemRef,
        Map<String, Object> contentHash,
        Map<String, Object> ruleCode,
        EvaluatorOutcome outcome,
        Map<String, Object> reasonCode,
        Map<String, Object> evidenceSchema,
        Map<String, Object> rationaleCode,
        Map<String, Object> abstainReason
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        // Provider-side constrained decoding follows the property order in
        // the schema. Ask for the semantic decision before optional evidence
        // fields: otherwise a model can select an evidence-bearing branch
        // merely because the input exposes phrase windows, and that early
        // grammar choice then forces a false violation outcome. JSON object
        // order is not part of the public contract; this ordering only makes
        // the first constrained choice the evaluator's actual decision.
        properties.put("outcome", constant(outcome.name()));
        properties.put("reasonCode", reasonCode);
        properties.put("evidence", evidenceSchema);
        properties.put("rationaleCode", rationaleCode);
        properties.put("abstainReason", abstainReason);
        properties.put("itemRef", itemRef);
        properties.put("contentHash", contentHash);
        properties.put("ruleCode", ruleCode);
        return object(
            properties,
            "outcome",
            "reasonCode",
            "evidence",
            "rationaleCode",
            "abstainReason",
            "itemRef",
            "contentHash",
            "ruleCode"
        );
    }

    private static Map<String, Object> languageProblemSignal(
        LanguageDimension dimension,
        LanguageRuleCode ruleCode,
        RationaleCode rationaleCode
    ) {
        return object(
            Map.of(
                "dimension", constant(dimension.name()),
                "ordinalValue", enumValues(1, 2),
                "ruleCode", constant(ruleCode.name()),
                "evidence", evidence(),
                "rationaleCode", constant(rationaleCode.name())
            ),
            "dimension",
            "ordinalValue",
            "ruleCode",
            "evidence",
            "rationaleCode"
        );
    }

    private static Map<String, Object> toneCandidate(
        ToneCategory category,
        RationaleCode rationaleCode
    ) {
        return object(
            Map.of(
                "category", constant(category.name()),
                "evidence", evidence(),
                "rationaleCode", constant(rationaleCode.name())
            ),
            "category",
            "evidence",
            "rationaleCode"
        );
    }

    private static Map<String, Object> verificationOutput() {
        Map<String, Object> result = new LinkedHashMap<>(variants(
            verificationVariant(
                ItemResultStatus.COMPLETED,
                VerificationDecision.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
            ),
            verificationVariant(
                ItemResultStatus.COMPLETED,
                VerificationDecision.REJECT,
                VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
            ),
            verificationVariant(
                ItemResultStatus.COMPLETED,
                VerificationDecision.REJECT,
                VerificationReason.CANDIDATE_OUT_OF_SCOPE
            ),
            verificationVariant(
                ItemResultStatus.ABSTAIN,
                VerificationDecision.ABSTAIN,
                VerificationReason.INSUFFICIENT_CONTEXT
            )
        ));
        result.put("$schema", JSON_SCHEMA_DIALECT);
        return result;
    }

    private static Map<String, Object> verificationVariant(
        ItemResultStatus status,
        VerificationDecision decision,
        VerificationReason reason
    ) {
        return object(
            Map.of(
                "schemaVersion",
                constant("finding-verify-v1"),
                "candidateRef", reference(),
                "status", constant(status.name()),
                "decision", constant(decision.name()),
                "reasonCode", constant(reason.name())
            ),
            "schemaVersion",
            "candidateRef",
            "status",
            "decision",
            "reasonCode"
        );
    }

    private static Map<String, Object> candidateItem(
        String referenceName,
        ItemResultStatus status,
        String valuesName,
        Map<String, Object> valuesSchema,
        Map<String, Object> abstainSchema
    ) {
        return object(
            Map.of(
                referenceName, reference(),
                "contentHash", sha256(),
                "status", constant(status.name()),
                valuesName, valuesSchema,
                "abstainReason", abstainSchema
            ),
            referenceName,
            "contentHash",
            "status",
            valuesName,
            "abstainReason"
        );
    }

    private static Map<String, Object> evidence() {
        return object(
            Map.of(
                "field", enumStrings(
                    SemanticContentField.TITLE,
                    SemanticContentField.DESCRIPTION
                ),
                "startCodePoint", integer(0, 32_767),
                "endCodePoint", integer(1, 32_768),
                "excerpt", string(1, 512)
            ),
            "field",
            "startCodePoint",
            "endCodePoint",
            "excerpt"
        );
    }

    private static Map<String, Object> object(
        Map<String, Object> properties,
        String... required
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", "object");
        result.put("additionalProperties", false);
        result.put("properties", new LinkedHashMap<>(properties));
        result.put("required", List.of(required));
        return result;
    }

    @SafeVarargs
    private static Map<String, Object> variants(
        Map<String, Object>... variants
    ) {
        return Map.of("oneOf", List.of(variants));
    }

    private static Map<String, Object> array(
        Map<String, Object> items,
        int minimum,
        int maximum
    ) {
        return Map.of(
            "type", "array",
            "items", items,
            "minItems", minimum,
            "maxItems", maximum,
            "uniqueItems", true
        );
    }

    private static Map<String, Object> tupleArray(
        List<Map<String, Object>> items
    ) {
        if (items.isEmpty()) {
            throw new IllegalArgumentException("tuple items are required");
        }
        return Map.of(
            "type", "array",
            "items", List.copyOf(items),
            "additionalItems", false,
            "minItems", items.size(),
            "maxItems", items.size()
        );
    }

    private static Map<String, Object> reference() {
        return Map.of(
            "type", "string",
            "pattern", REFERENCE_PATTERN,
            "maxLength", 160
        );
    }

    private static Map<String, Object> sha256() {
        return Map.of(
            "type", "string",
            "pattern", "^[0-9a-f]{64}$",
            "minLength", 64,
            "maxLength", 64
        );
    }

    private static Map<String, Object> nullableString(int maximum) {
        return Map.of(
            "type", List.of("string", "null"),
            "minLength", 1,
            "maxLength", maximum
        );
    }

    private static Map<String, Object> string(
        int minimum,
        int maximum
    ) {
        return Map.of(
            "type", "string",
            "minLength", minimum,
            "maxLength", maximum
        );
    }

    private static Map<String, Object> russianReason() {
        return Map.of(
            "type", "string",
            "minLength", 16,
            "maxLength", 1_000,
            "description",
            PushEvaluatorReasonLanguagePolicy.JSON_SCHEMA_DESCRIPTION
        );
    }

    private static Map<String, Object> russianReasonForRule(String ruleCode) {
        return switch (ruleCode) {
            case "TOV_FORMAT_FIT" -> russianReason(
                PushEvaluatorReasonLanguagePolicy.FORMAT_FIT_JSON_SCHEMA_PATTERN
            );
            case "TOV_PART_COHERENCE" -> russianReason(
                PushEvaluatorReasonLanguagePolicy.PART_COHERENCE_JSON_SCHEMA_PATTERN
            );
            case "TOV_MESSAGE_NOVELTY" -> russianReason(
                PushEvaluatorReasonLanguagePolicy.NOVELTY_JSON_SCHEMA_PATTERN
            );
            default -> russianReason();
        };
    }

    private static Map<String, Object> russianReason(String pattern) {
        return Map.of(
            "type", "string",
            "minLength", 16,
            "maxLength", 1_000,
            "pattern", pattern,
            "description",
            PushEvaluatorReasonLanguagePolicy.JSON_SCHEMA_DESCRIPTION
        );
    }

    private static Map<String, Object> machineCode(int maximum) {
        return Map.of(
            "type", "string",
            "pattern", "^[A-Z][A-Z0-9_]{1," + (maximum - 1) + "}$",
            "minLength", 2,
            "maxLength", maximum
        );
    }

    private static Map<String, Object> integer(int minimum, int maximum) {
        return Map.of(
            "type", "integer",
            "minimum", minimum,
            "maximum", maximum
        );
    }

    private static Map<String, Object> decimal(int minimum, int maximum) {
        return Map.of(
            "type", "number",
            "minimum", minimum,
            "maximum", maximum
        );
    }

    private static Map<String, Object> boundedScore() {
        return Map.of(
            "type", "number",
            "minimum", 0,
            "maximum", 1,
            "multipleOf", new java.math.BigDecimal("0.0001")
        );
    }

    private static Map<String, Object> nonPerfectScore() {
        return Map.of(
            "type", "number",
            "minimum", 0,
            "exclusiveMaximum", 1,
            "multipleOf", new java.math.BigDecimal("0.0001")
        );
    }

    private static Map<String, Object> decimalEnum(
        List<java.math.BigDecimal> values
    ) {
        return Map.of(
            "type", "number",
            "enum", List.copyOf(values)
        );
    }

    private static Map<String, Object> constant(Object value) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("const", value);
        return result;
    }

    private static Map<String, Object> enumValues(Object... values) {
        return Map.of("enum", List.of(values));
    }

    private static Map<String, Object> enumStrings(Enum<?>... values) {
        return Map.of(
            "type",
            "string",
            "enum",
            Arrays.stream(values).map(Object::toString).toList()
        );
    }

    private static void register(
        Map<SemanticTaskType, OutputSchemaDefinition> values,
        OutputSchemaDefinition definition
    ) {
        if (values.putIfAbsent(
            definition.taskType(),
            definition
        ) != null) {
            throw new IllegalStateException(
                "duplicate semantic output schema"
            );
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> deepImmutableMap(
        Map<String, Object> source
    ) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(key, deepImmutable(value)));
        return Collections.unmodifiableMap(copy);
    }

    private static Object deepImmutable(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> typed = new LinkedHashMap<>();
            map.forEach((key, nested) -> typed.put(
                String.valueOf(key),
                deepImmutable(nested)
            ));
            return Collections.unmodifiableMap(typed);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(nested -> copy.add(deepImmutable(nested)));
            return Collections.unmodifiableList(copy);
        }
        return value;
    }

    private static String digest(Map<String, Object> schema) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            byte[] canonical = mapper.writer()
                .with(
                    com.fasterxml.jackson.databind
                        .SerializationFeature
                        .ORDER_MAP_ENTRIES_BY_KEYS
                )
                .writeValueAsBytes(schema);
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(canonical)
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not fingerprint semantic output schema",
                exception
            );
        }
    }

    private static String version(String value, String field) {
        if (value == null
            || !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}")) {
            throw new IllegalArgumentException(
                field + " must be a bounded version identifier"
            );
        }
        return value;
    }
}
