package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.shared.llm.JsonSchemaResponseFormat;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Component
public final class PushSemanticOutputSchemaRegistry {

    public static final String CONFIGURABLE_EVALUATOR_SCOPED_SCHEMA_VERSION =
            "push-configurable-evaluator-scoped-provider-schema-v1";

    private static final String JSON_SCHEMA_DIALECT =
            "https://json-schema.org/draft/2020-12/schema";
    private static final String PROVIDER_TUPLE_SCHEMA_DIALECT =
            "http://json-schema.org/draft-07/schema#";
    private static final String REFERENCE_PATTERN =
            "^[A-Za-z0-9][A-Za-z0-9_.:-]{0,159}$";

    private final Map<SemanticTaskType, OutputSchemaDefinition> definitions;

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
        register(values, definition(
                SemanticTaskType.FINDING_VERIFY,
                "finding-verify-v1",
                "push_finding_verify_v1",
                verificationOutput()
        ));
        register(values, definition(
                SemanticTaskType.REMEDIATION_PLAN,
                "remediation-plan-v1",
                "push_remediation_plan_v1",
                root(
                        "remediation-plan-v1",
                        1,
                        remediationItem()
                )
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

    /**
     * Returns the exact provider schema for one server-authored input.
     * Legacy tasks retain their byte-identical static schema. A configurable
     * evaluator narrows the otherwise very large cross-family union to the
     * selected family, enabled rule, and exact result count.
     */
    public ScopedOutputSchema responseSchema(SemanticTaskInput input) {
        SemanticTaskInput required = Objects.requireNonNull(input, "input");
        OutputSchemaDefinition definition = require(required.taskType());
        if (!(required instanceof ConfigurableEvaluatorTaskInput evaluator)) {
            return new ScopedOutputSchema(
                    definition.responseFormat(),
                    definition.schemaDigest()
            );
        }
        Map<String, Object> scoped = new LinkedHashMap<>(
                configurableEvaluatorOutput(evaluator)
        );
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
                + "_v1";
        return new ScopedOutputSchema(
                new JsonSchemaResponseFormat(name, immutable, true),
                digest(immutable)
        );
    }

    public record ScopedOutputSchema(
            JsonSchemaResponseFormat responseFormat,
            String schemaDigest
    ) {

        public ScopedOutputSchema {
            JsonSchemaResponseFormat required = Objects.requireNonNull(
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
            JsonSchemaResponseFormat responseFormat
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
            JsonSchemaResponseFormat suppliedFormat =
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
            responseFormat = new JsonSchemaResponseFormat(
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
                new JsonSchemaResponseFormat(name, immutable, true)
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

    private static Map<String, Object> configurableEvaluatorOutput(
            ConfigurableEvaluatorTaskInput input
    ) {
        return object(
                Map.of(
                        "schemaVersion", constant("configurable-evaluator-v1"),
                        "evaluatorGroup", constant(input.evaluatorGroup().name()),
                        "evaluatorVersion", constant(input.evaluatorVersion()),
                        "results", tupleArray(input.items().stream()
                                .map(item -> scopedConfigurableEvaluatorResult(
                                        item,
                                        input.runtimeConfiguration()
                                ))
                                .toList())
                ),
                "schemaVersion",
                "evaluatorGroup",
                "evaluatorVersion",
                "results"
        );
    }

    /**
     * Provider-only scoped shape for one exact rule item.
     *
     * <p>The immutable public contract above keeps the complete cross-field
     * variants. Repeating up to 96 exact evidence objects inside MINOR,
     * MAJOR, and VIOLATION makes a five-item Ollama grammar much larger than
     * the actual task prompt. The runtime validator already requires an
     * emitted span to equal one current item's evidence window and enforces
     * every outcome/reason/evidence combination. The constrained decoder only
     * needs the exact identifiers, bounded enums, and bounded evidence shape
     * here. This keeps the grammar strict without copying the untrusted data
     * index into the response contract.</p>
     */
    private static Map<String, Object> scopedConfigurableEvaluatorResult(
            ConfigurableEvaluatorItem item,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
                    .RuntimeConfiguration configuration
    ) {
        Map<String, Object> itemRef = constant(item.itemRef());
        Map<String, Object> contentHash = constant(item.contentHash());
        Map<String, Object> ruleCode = constant(item.ruleCode().name());
        Set<String> allowed = configuration.output().allowedOutcomes();
        List<Map<String, Object>> variants = new ArrayList<>();
        if (allowed.contains(EvaluatorOutcome.COMPLIANT.name())) {
            variants.add(configurableEvaluatorResultVariant(
                        itemRef, contentHash, ruleCode,
                        EvaluatorOutcome.COMPLIANT,
                        constant(EvaluatorReasonCode.RULE_COMPLIANT.name()),
                        constant(null), constant(null), constant(null)
                ));
        }
        if (allowed.contains(EvaluatorOutcome.MINOR_DEVIATION.name())) {
            addNegativeEvaluatorVariants(
                    variants, itemRef, contentHash, ruleCode,
                    EvaluatorOutcome.MINOR_DEVIATION,
                    EvaluatorReasonCode.MINOR_DEVIATION_OBSERVED,
                    configuration.output().evidenceRequired()
            );
        }
        if (allowed.contains(EvaluatorOutcome.MAJOR_DEVIATION.name())) {
            addNegativeEvaluatorVariants(
                    variants, itemRef, contentHash, ruleCode,
                    EvaluatorOutcome.MAJOR_DEVIATION,
                    EvaluatorReasonCode.MAJOR_DEVIATION_OBSERVED,
                    configuration.output().evidenceRequired()
            );
        }
        if (allowed.contains(EvaluatorOutcome.VIOLATION.name())) {
            addNegativeEvaluatorVariants(
                    variants, itemRef, contentHash, ruleCode,
                    EvaluatorOutcome.VIOLATION,
                    EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                    configuration.output().evidenceRequired()
            );
        }
        if (allowed.contains(EvaluatorOutcome.REVIEW.name())) {
            variants.add(configurableEvaluatorResultVariant(
                        itemRef, contentHash, ruleCode,
                        EvaluatorOutcome.REVIEW,
                        constant(EvaluatorReasonCode
                                .MANUAL_REVIEW_REQUIRED.name()),
                        constant(null), constant(null), constant(null)
                ));
        }
        if (allowed.contains(EvaluatorOutcome.ABSTAIN.name())) {
            variants.add(configurableEvaluatorResultVariant(
                        itemRef, contentHash, ruleCode,
                        EvaluatorOutcome.ABSTAIN,
                        constant(null), constant(null), constant(null),
                        enumStrings(AbstainReason.values())
                ));
        }
        return variants.isEmpty()
                ? throwNoEvaluatorOutcomes()
                : variants(variants.toArray(Map[]::new));
    }

    private static void addNegativeEvaluatorVariants(
            List<Map<String, Object>> target,
            Map<String, Object> itemRef,
            Map<String, Object> contentHash,
            Map<String, Object> ruleCode,
            EvaluatorOutcome outcome,
            EvaluatorReasonCode reason,
            boolean evidenceRequired
    ) {
        target.add(configurableEvaluatorResultVariant(
                itemRef, contentHash, ruleCode, outcome,
                constant(reason.name()), evidence(),
                enumStrings(EvaluatorRationaleCode.values()), constant(null)
        ));
        if (!evidenceRequired) {
            target.add(configurableEvaluatorResultVariant(
                    itemRef, contentHash, ruleCode, outcome,
                    constant(reason.name()), constant(null),
                    constant(null), constant(null)
            ));
        }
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

    private static Map<String, Object> remediationItem() {
        Map<String, Object> selection = variants(
                remediationSelection(
                        RemediationStatus.AVAILABLE,
                        constant(null),
                        enumStrings(RemediationAction.values()),
                        array(enumStrings(SemanticContentField.values()), 1, 2),
                        array(
                                enumStrings(RemediationConstraint.values()),
                                1,
                                8
                        )
                ),
                remediationSelection(
                        RemediationStatus.NEEDS_CONTEXT,
                        enumStrings(
                                RemediationReason.REFERENCE_SOURCE_MISSING,
                                RemediationReason.SENSITIVE_CONTEXT_REQUIRED
                        ),
                        enumStrings(RemediationAction.values()),
                        array(enumStrings(SemanticContentField.values()), 1, 2),
                        array(
                                enumStrings(RemediationConstraint.values()),
                                1,
                                8
                        )
                ),
                remediationSelection(
                        RemediationStatus.NOT_AVAILABLE,
                        enumStrings(
                                RemediationReason.SAFE_TEMPLATE_UNAVAILABLE,
                                RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE,
                                RemediationReason.SOURCE_EXPIRED,
                                RemediationReason.CONFLICTING_REMEDIATIONS
                        ),
                        constant(null),
                        array(enumStrings(SemanticContentField.values()), 0, 0),
                        array(
                                enumStrings(RemediationConstraint.values()),
                                0,
                                0
                        )
                ),
                remediationSelection(
                        RemediationStatus.NOT_APPLICABLE,
                        constant(RemediationReason.NO_ACTION_REQUIRED.name()),
                        constant(null),
                        array(enumStrings(SemanticContentField.values()), 0, 0),
                        array(
                                enumStrings(RemediationConstraint.values()),
                                0,
                                0
                        )
                )
        );
        Map<String, Object> completed = object(
                Map.of(
                        "candidateRef", reference(),
                        "status", constant(ItemResultStatus.COMPLETED.name()),
                        "selection", selection,
                        "abstainReason", constant(null)
                ),
                "candidateRef",
                "status",
                "selection",
                "abstainReason"
        );
        Map<String, Object> abstained = object(
                Map.of(
                        "candidateRef", reference(),
                        "status", constant(ItemResultStatus.ABSTAIN.name()),
                        "selection", constant(null),
                        "abstainReason", enumStrings(AbstainReason.values())
                ),
                "candidateRef",
                "status",
                "selection",
                "abstainReason"
        );
        return variants(completed, abstained);
    }

    private static Map<String, Object> remediationSelection(
            RemediationStatus status,
            Map<String, Object> reason,
            Map<String, Object> action,
            Map<String, Object> targets,
            Map<String, Object> constraints
    ) {
        return object(
                Map.of(
                        "status", constant(status.name()),
                        "reasonCode", reason,
                        "actionCode", action,
                        "targetFields", targets,
                        "constraintCodes", constraints
                ),
                "status",
                "reasonCode",
                "actionCode",
                "targetFields",
                "constraintCodes"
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
                        "field", enumStrings(SemanticContentField.values()),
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
