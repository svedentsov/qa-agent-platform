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
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationReason;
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

@Component
public final class PushSemanticOutputSchemaRegistry {

    private static final String JSON_SCHEMA_DIALECT =
            "https://json-schema.org/draft/2020-12/schema";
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
