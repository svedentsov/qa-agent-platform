package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Project-scoped evaluator-owned prompt contracts.
 *
 * <p>A profile may pin an exact evaluator version, but never owns or mutates
 * the prompt material represented here.</p>
 */
public final class PushEvaluatorPromptContracts {

    public static final String CONTRACT_VERSION = "push-evaluator-prompt-contract-v2";
    private static final Pattern RULE_CODE = Pattern.compile(
        "[A-Z][A-Z0-9_]{1,119}"
    );
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");

    private PushEvaluatorPromptContracts() {
    }

    public enum ModelBindingMode {
        PROJECT_DEFAULT,
        PINNED
    }

    /**
     * Stable pointers used by the prompt editor; profile publications pin IDs.
     */
    public enum PromptVersionLabel {
        LATEST,
        PRODUCTION
    }

    /**
     * The execution mechanism is data owned by an evaluator version.
     */
    public enum ExecutionMechanism {
        LLM,
        DETERMINISTIC
    }

    /**
     * Explicit result used when one evaluator cannot be executed.
     */
    public enum FailureAction {
        MARK_FAILED,
        REVIEW,
        ABSTAIN
    }

    /**
     * Safe sources that a saved evaluator version may bind to its prompt.
     */
    public enum InputSource {
        TITLE,
        DESCRIPTION,
        LOCALE,
        CAMPAIGN_TYPE,
        CAMPAIGN_CONTEXT,
        PROJECT_REFERENCE
    }

    /**
     * Declarative operators evaluated by the trusted backend before a model
     * call. Values are compared exactly with the named runtime input; prompt
     * text and evaluator codes are never interpreted as applicability rules.
     */
    public enum ApplicabilityOperator {
        PRESENT,
        EQUALS,
        ONE_OF
    }

    /**
     * One condition over an explicitly declared evaluator input variable.
     */
    public record ApplicabilityCondition(
        String inputName,
        ApplicabilityOperator operator,
        List<String> values
    ) {
        public ApplicabilityCondition {
            inputName = bounded(inputName, "inputName", 64);
            if (!inputName.matches("[a-z][a-z0-9_]{0,63}")) {
                throw new IllegalArgumentException(
                    "Evaluator applicability input name is invalid"
                );
            }
            operator = Objects.requireNonNull(operator, "operator");
            values = List.copyOf(values == null ? List.of() : values)
                .stream()
                .map(value -> bounded(value, "applicability value", 2_000))
                .toList();
            if (values.size() != Set.copyOf(values).size()
                || operator == ApplicabilityOperator.PRESENT
                && !values.isEmpty()
                || operator == ApplicabilityOperator.EQUALS
                && values.size() != 1
                || operator == ApplicabilityOperator.ONE_OF
                && (values.isEmpty() || values.size() > 20)) {
                throw new IllegalArgumentException(
                    "Evaluator applicability condition is inconsistent"
                );
            }
        }
    }

    /**
     * Immutable evaluator-owned applicability policy. All conditions must
     * match; otherwise the evaluator is persisted as NOT_APPLICABLE and the
     * provider is not called.
     */
    public record ApplicabilityPolicy(
        String policyVersion,
        List<ApplicabilityCondition> conditions
    ) {
        public static final String VERSION =
            "push-evaluator-applicability-v1";

        public ApplicabilityPolicy {
            if (!VERSION.equals(policyVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator applicability policy version is unsupported"
                );
            }
            conditions = List.copyOf(Objects.requireNonNull(
                conditions,
                "conditions"
            ));
            if (conditions.isEmpty() || conditions.size() > 12
                || conditions.stream()
                .map(ApplicabilityCondition::inputName)
                .distinct().count() != conditions.size()) {
                throw new IllegalArgumentException(
                    "Evaluator applicability conditions must be non-empty and unique"
                );
            }
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record InputVariable(
        String name,
        InputSource source,
        boolean required,
        ReferenceType referenceType,
        UUID referenceVersionId
    ) {
        public InputVariable {
            name = bounded(name, "name", 64);
            if (!name.matches("[a-z][a-z0-9_]{0,63}")) {
                throw new IllegalArgumentException(
                    "Evaluator input variable name is invalid"
                );
            }
            source = Objects.requireNonNull(source, "source");
            if (source == InputSource.PROJECT_REFERENCE) {
                referenceType = Objects.requireNonNull(
                    referenceType,
                    "referenceType"
                );
                referenceVersionId = Objects.requireNonNull(
                    referenceVersionId,
                    "referenceVersionId"
                );
                if (!PushProjectDictionaryContracts.isDictionaryType(
                    referenceType
                )) {
                    throw new IllegalArgumentException(
                        "Evaluator project reference type is invalid"
                    );
                }
            } else if (referenceType != null || referenceVersionId != null) {
                throw new IllegalArgumentException(
                    "Only a project reference input may pin a dictionary"
                );
            }
        }

        public InputVariable(
            String name,
            InputSource source,
            boolean required
        ) {
            this(name, source, required, null, null);
        }
    }

    public enum ScoreDirection {
        HIGHER_IS_BETTER
    }

    /**
     * Interpretation of the numeric interval owned by one evaluator version.
     * Binary scales accept only the two endpoints. Continuous scales accept
     * every contract-precision decimal inside the interval; their anchors are
     * semantic guides, not an enum of permitted model outputs.
     */
    public enum ScoreScaleMode {
        BINARY,
        CONTINUOUS
    }

    /**
     * One visible semantic anchor of an evaluator-owned numeric scale.
     */
    public record ScoreAnchor(
        BigDecimal value,
        String label,
        String description
    ) {
        public ScoreAnchor {
            value = normalizedScore(value, "anchor value");
            label = bounded(label, "anchor label", 120).strip();
            description = bounded(
                description,
                "anchor description",
                2_000
            ).strip();
        }
    }

    /**
     * Immutable evaluator-owned scale. Historical v1 scales retain their
     * exact discrete allowlist. Forward v2 scales explicitly distinguish
     * binary endpoints from a continuous interval while keeping reviewed
     * anchors as interpretation guidance.
     */
    public record ScoreScale(
        String scaleVersion,
        ScoreDirection direction,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ScoreScaleMode mode,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<BigDecimal> allowedValues,
        List<ScoreAnchor> anchors
    ) {
        public static final String LEGACY_VERSION =
            "push-evaluator-score-scale-v1";
        /** Compatibility alias used by historical v1 constructors. */
        public static final String VERSION = LEGACY_VERSION;
        public static final String CURRENT_VERSION =
            "push-evaluator-score-scale-v2";

        /**
         * Compatibility constructor for immutable historical v1 payloads and
         * their existing Java fixtures.
         */
        public ScoreScale(
            String scaleVersion,
            ScoreDirection direction,
            List<BigDecimal> allowedValues,
            List<ScoreAnchor> anchors
        ) {
            this(scaleVersion, direction, null, allowedValues, anchors);
        }

        public ScoreScale {
            if (!LEGACY_VERSION.equals(scaleVersion)
                && !CURRENT_VERSION.equals(scaleVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator score scale version is unsupported"
                );
            }
            direction = Objects.requireNonNull(direction, "direction");
            if (direction != ScoreDirection.HIGHER_IS_BETTER) {
                throw new IllegalArgumentException(
                    "Evaluator score direction must be higher-is-better"
                );
            }
            allowedValues = List.copyOf(allowedValues == null
                ? List.of()
                : allowedValues).stream().map(value -> normalizedScore(
                    value,
                    "allowed score"
                )).toList();
            anchors = List.copyOf(Objects.requireNonNull(
                anchors,
                "anchors"
            ));
            validateOrderedEndpoints(anchors.stream()
                .map(ScoreAnchor::value)
                .toList(), "Evaluator anchors");

            if (LEGACY_VERSION.equals(scaleVersion)) {
                if (mode != null) {
                    throw new IllegalArgumentException(
                        "Historical evaluator scale cannot declare a mode"
                    );
                }
                validateOrderedEndpoints(
                    allowedValues,
                    "Evaluator allowed scores"
                );
                if (anchors.size() != allowedValues.size()
                    || !anchors.stream().map(ScoreAnchor::value).toList()
                    .equals(allowedValues)) {
                    throw new IllegalArgumentException(
                        "Every historical score must have one ordered anchor"
                    );
                }
            } else if (mode == ScoreScaleMode.BINARY) {
                if (!allowedValues.equals(List.of(
                    BigDecimal.ZERO,
                    BigDecimal.ONE
                )) || anchors.size() != 2
                    || !anchors.stream().map(ScoreAnchor::value).toList()
                    .equals(allowedValues)) {
                    throw new IllegalArgumentException(
                        "Binary evaluator scale must contain only anchored 0 and 1"
                    );
                }
            } else if (mode == ScoreScaleMode.CONTINUOUS) {
                if (!allowedValues.isEmpty() || anchors.size() < 3) {
                    throw new IllegalArgumentException(
                        "Continuous evaluator scale uses at least three guidance anchors and no allowlist"
                    );
                }
            } else {
                throw new IllegalArgumentException(
                    "Forward evaluator score scale mode is required"
                );
            }
        }

        public boolean permits(BigDecimal score) {
            BigDecimal normalized = normalizedScore(score, "score");
            return mode == ScoreScaleMode.CONTINUOUS
                || allowedValues.contains(normalized);
        }

        public boolean continuous() {
            return mode == ScoreScaleMode.CONTINUOUS;
        }

        private static void validateOrderedEndpoints(
            List<BigDecimal> values,
            String label
        ) {
            if (values.size() < 2 || values.size() > 21
                || values.getFirst().compareTo(BigDecimal.ZERO) != 0
                || values.getLast().compareTo(BigDecimal.ONE) != 0
                || values.stream().distinct().count() != values.size()) {
                throw new IllegalArgumentException(label + " are invalid");
            }
            for (int index = 1; index < values.size(); index++) {
                if (values.get(index - 1).compareTo(values.get(index)) >= 0) {
                    throw new IllegalArgumentException(
                        label + " must be strictly ordered"
                    );
                }
            }
        }
    }

    public record OutputConfiguration(
        String schemaVersion,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Set<String> allowedOutcomes,
        boolean evidenceRequired,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ScoreScale scoreScale
    ) {
        public static final String CATEGORICAL_SCHEMA_VERSION =
            "configurable-evaluator-v1";
        public static final String NUMERIC_SCHEMA_VERSION =
            "configurable-evaluator-score-v2";

        public OutputConfiguration(
            String schemaVersion,
            Set<String> allowedOutcomes,
            boolean evidenceRequired
        ) {
            this(
                schemaVersion,
                allowedOutcomes,
                evidenceRequired,
                null
            );
        }

        public OutputConfiguration {
            schemaVersion = bounded(
                schemaVersion,
                "schemaVersion",
                80
            );
            allowedOutcomes = allowedOutcomes == null
                ? Set.of()
                : Set.copyOf(allowedOutcomes);
            boolean categorical = CATEGORICAL_SCHEMA_VERSION.equals(
                schemaVersion
            );
            boolean numeric = NUMERIC_SCHEMA_VERSION.equals(schemaVersion);
            if (!categorical && !numeric) {
                throw new IllegalArgumentException(
                    "Evaluator output schema version is unsupported"
                );
            }
            if (categorical && (allowedOutcomes.isEmpty()
                || allowedOutcomes.stream().anyMatch(value ->
                    value == null
                        || !value.matches("[A-Z][A-Z0-9_]{0,63}"))
                || !Set.of(
                    "COMPLIANT",
                    "MINOR_DEVIATION",
                    "MAJOR_DEVIATION",
                    "VIOLATION",
                    "REVIEW",
                    "ABSTAIN"
                ).containsAll(allowedOutcomes))) {
                throw new IllegalArgumentException(
                    "Evaluator output outcomes are invalid"
                );
            }
            if (categorical && scoreScale != null
                || numeric && (!allowedOutcomes.isEmpty()
                    || scoreScale == null)) {
                throw new IllegalArgumentException(
                    "Evaluator output configuration mixes categorical and numeric contracts"
                );
            }
        }

        @JsonIgnore
        public boolean categorical() {
            return CATEGORICAL_SCHEMA_VERSION.equals(schemaVersion);
        }

        @JsonIgnore
        public boolean numeric() {
            return NUMERIC_SCHEMA_VERSION.equals(schemaVersion);
        }
    }

    /**
     * Complete non-executable configuration pinned to one immutable evaluator
     * version. The prompt text remains the visible {@code promptTemplate}; no
     * additional hidden system or user prompt is part of this configuration.
     */
    public record RuntimeConfiguration(
        String configurationVersion,
        ExecutionMechanism mechanism,
        List<InputVariable> inputs,
        OutputConfiguration output,
        FailureAction failureAction,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ApplicabilityPolicy applicabilityPolicy
    ) {
        public static final String VERSION = "push-configurable-evaluator-runtime-v1";
        public static final String NUMERIC_VERSION =
            "push-configurable-evaluator-runtime-v2";
        public static final RuntimeConfiguration DEFAULT_LLM =
            new RuntimeConfiguration(
                VERSION,
                ExecutionMechanism.LLM,
                List.of(
                    new InputVariable(
                        "title", InputSource.TITLE, true
                    ),
                    new InputVariable(
                        "description",
                        InputSource.DESCRIPTION,
                        true
                    ),
                    new InputVariable(
                        "locale", InputSource.LOCALE, true
                    ),
                    new InputVariable(
                        "campaign_type",
                        InputSource.CAMPAIGN_TYPE,
                        false
                    )
                ),
                new OutputConfiguration(
                    "configurable-evaluator-v1",
                    Set.of(
                        "COMPLIANT",
                        "MINOR_DEVIATION",
                        "MAJOR_DEVIATION",
                        "VIOLATION",
                        "REVIEW",
                        "ABSTAIN"
                    ),
                    true
                ),
                FailureAction.MARK_FAILED,
                null
            );
        public static final RuntimeConfiguration DEFAULT_DETERMINISTIC =
            new RuntimeConfiguration(
                VERSION,
                ExecutionMechanism.DETERMINISTIC,
                DEFAULT_LLM.inputs(),
                DEFAULT_LLM.output(),
                FailureAction.MARK_FAILED,
                null
            );

        /**
         * Compatibility constructor for versions created before executable
         * applicability policies were introduced. Absence means ALWAYS.
         */
        public RuntimeConfiguration(
            String configurationVersion,
            ExecutionMechanism mechanism,
            List<InputVariable> inputs,
            OutputConfiguration output,
            FailureAction failureAction
        ) {
            this(
                configurationVersion,
                mechanism,
                inputs,
                output,
                failureAction,
                null
            );
        }

        public RuntimeConfiguration {
            if (!VERSION.equals(configurationVersion)
                && !NUMERIC_VERSION.equals(configurationVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator runtime configuration version is unsupported"
                );
            }
            mechanism = Objects.requireNonNull(mechanism, "mechanism");
            inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
            if (inputs.isEmpty()
                || inputs.stream().map(InputVariable::name).distinct()
                .count() != inputs.size()) {
                throw new IllegalArgumentException(
                    "Evaluator input variables must be non-empty and unique"
                );
            }
            output = Objects.requireNonNull(output, "output");
            failureAction = Objects.requireNonNull(
                failureAction,
                "failureAction"
            );
            if (VERSION.equals(configurationVersion)
                != output.categorical()) {
                throw new IllegalArgumentException(
                    "Evaluator runtime and output contract versions do not match"
                );
            }
            if (output.numeric()
                && (mechanism != ExecutionMechanism.LLM
                    || failureAction != FailureAction.MARK_FAILED)) {
                throw new IllegalArgumentException(
                    "Numeric evaluator runtime must use LLM and MARK_FAILED"
                );
            }
            if (failureAction == FailureAction.REVIEW
                && !output.allowedOutcomes().contains("REVIEW")
                || failureAction == FailureAction.ABSTAIN
                && !output.allowedOutcomes().contains("ABSTAIN")) {
                throw new IllegalArgumentException(
                    "Evaluator failure action must be an allowed outcome"
                );
            }
            if (applicabilityPolicy != null) {
                Map<String, InputVariable> byName = inputs.stream().collect(
                    java.util.stream.Collectors.toUnmodifiableMap(
                        InputVariable::name,
                        input -> input
                    )
                );
                applicabilityPolicy.conditions().forEach(condition -> {
                    InputVariable input = byName.get(condition.inputName());
                    if (input == null) {
                        throw new IllegalArgumentException(
                            "Evaluator applicability condition references an unknown input"
                        );
                    }
                    if (input.source() == InputSource.PROJECT_REFERENCE
                        && condition.operator()
                        != ApplicabilityOperator.PRESENT) {
                        throw new IllegalArgumentException(
                            "Project reference applicability supports PRESENT only"
                        );
                    }
                });
            }
        }

        public Map<String, InputSource> inputSources() {
            return inputs.stream().collect(java.util.stream.Collectors
                .toUnmodifiableMap(InputVariable::name, InputVariable::source));
        }

        /**
         * Stable material for mutation idempotency. The categorical layout is
         * intentionally retained for historical commands; exact reference
         * coordinates and numeric score anchors extend it only when present.
         */
        @JsonIgnore
        public String requestFingerprintMaterial() {
            String inputMaterial = inputs.stream().map(input -> {
                String legacyIdentity = input.name() + ":"
                    + input.source().name() + ":" + input.required();
                if (input.referenceType() == null
                    && input.referenceVersionId() == null) {
                    return legacyIdentity;
                }
                return legacyIdentity + ":"
                    + Objects.toString(input.referenceType(), "-") + ":"
                    + Objects.toString(input.referenceVersionId(), "-");
            }).collect(java.util.stream.Collectors.joining(","));
            String outcomes = output.allowedOutcomes().stream()
                .sorted()
                .collect(java.util.stream.Collectors.joining(","));
            String base = configurationVersion + "|" + mechanism.name()
                + "|" + inputMaterial + "|" + output.schemaVersion()
                + "|" + outcomes + "|" + output.evidenceRequired() + "|"
                + failureAction.name();
            ScoreScale scale = output.scoreScale();
            StringBuilder canonical = new StringBuilder(base);
            if (scale != null) {
                canonical.append("|scale=")
                    .append(scale.scaleVersion()).append('|')
                    .append(scale.direction().name()).append('|');
                if (scale.mode() != null) {
                    canonical.append(scale.mode().name()).append('|');
                }
                canonical.append(scale.allowedValues().size()).append('|');
                scale.allowedValues().forEach(value -> appendFingerprintPart(
                    canonical,
                    value.toPlainString()
                ));
                canonical.append(scale.anchors().size()).append('|');
                scale.anchors().forEach(anchor -> {
                    appendFingerprintPart(
                        canonical,
                        anchor.value().toPlainString()
                    );
                    appendFingerprintPart(canonical, anchor.label());
                    appendFingerprintPart(canonical, anchor.description());
                });
            }
            if (applicabilityPolicy != null) {
                canonical.append("|applicability=");
                appendFingerprintPart(
                    canonical,
                    applicabilityPolicy.policyVersion()
                );
                canonical.append(applicabilityPolicy.conditions().size())
                    .append('|');
                applicabilityPolicy.conditions().forEach(condition -> {
                    appendFingerprintPart(canonical, condition.inputName());
                    appendFingerprintPart(
                        canonical,
                        condition.operator().name()
                    );
                    canonical.append(condition.values().size()).append('|');
                    condition.values().forEach(value ->
                        appendFingerprintPart(canonical, value));
                });
            }
            return canonical.toString();
        }

        private static void appendFingerprintPart(
            StringBuilder target,
            String value
        ) {
            target.append(value.length()).append(':').append(value).append('|');
        }
    }

    private static BigDecimal normalizedScore(
        BigDecimal value,
        String field
    ) {
        BigDecimal required = Objects.requireNonNull(value, field)
            .stripTrailingZeros();
        if (required.compareTo(BigDecimal.ZERO) < 0
            || required.compareTo(BigDecimal.ONE) > 0
            || Math.max(required.scale(), 0) > 4) {
            throw new IllegalArgumentException(
                field + " must be a decimal within [0, 1] with at most four fractional digits"
            );
        }
        return required.scale() < 0
            ? required.setScale(0)
            : required;
    }

    /**
     * Safe, versioned subset of model generation parameters.
     */
    public record ModelConfiguration(
        BigDecimal temperature,
        int maxOutputTokens
    ) {

        public static final ModelConfiguration DEFAULT =
            new ModelConfiguration(BigDecimal.ZERO, 4_096);

        public ModelConfiguration {
            temperature = Objects.requireNonNull(
                temperature,
                "temperature"
            ).stripTrailingZeros();
            if (temperature.compareTo(BigDecimal.ZERO) < 0
                || temperature.compareTo(BigDecimal.valueOf(2)) > 0) {
                throw new IllegalArgumentException(
                    "temperature must be between 0 and 2"
                );
            }
            if (maxOutputTokens < 64 || maxOutputTokens > 16_384) {
                throw new IllegalArgumentException(
                    "maxOutputTokens must be between 64 and 16384"
                );
            }
        }
    }

    /**
     * Optional model pin is part of evaluator-version identity.
     */
    public record ModelBinding(
        ModelBindingMode mode,
        String modelRef,
        String bindingVersion
    ) {

        public ModelBinding {
            mode = Objects.requireNonNull(mode, "mode");
            bindingVersion = bounded(
                bindingVersion,
                "bindingVersion",
                80
            );
            if (mode == ModelBindingMode.PROJECT_DEFAULT) {
                if (modelRef != null) {
                    throw new IllegalArgumentException(
                        "Project-default model binding cannot pin a model"
                    );
                }
            } else {
                modelRef = bounded(modelRef, "modelRef", 200);
            }
        }
    }

    /**
     * Safe history row; raw prompt material is deliberately absent.
     */
    public record EvaluatorPromptVersionSummary(
        UUID evaluatorVersionId,
        int version,
        UUID baseVersionId,
        UUID sourceTemplateVersionId,
        String promptDigest,
        PromptQualityState qualityState,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        Set<PromptVersionLabel> labels,
        boolean current,
        String createdBy,
        Instant createdAt
    ) {

        public EvaluatorPromptVersionSummary {
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            positive(version, "version");
            promptDigest = hash(promptDigest, "promptDigest");
            qualityState = Objects.requireNonNull(
                qualityState,
                "qualityState"
            );
            modelBinding = Objects.requireNonNull(
                modelBinding,
                "modelBinding"
            );
            modelConfiguration = Objects.requireNonNull(
                modelConfiguration,
                "modelConfiguration"
            );
            labels = Set.copyOf(Objects.requireNonNull(labels, "labels"));
            if (current != labels.contains(PromptVersionLabel.LATEST)) {
                throw new IllegalArgumentException(
                    "LATEST label and current flag must match"
                );
            }
            createdBy = bounded(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        public EvaluatorPromptVersionSummary(
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            String promptDigest,
            PromptQualityState qualityState,
            ModelBinding modelBinding,
            ModelConfiguration modelConfiguration,
            Set<PromptVersionLabel> labels,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                evaluatorVersionId, version, baseVersionId, null,
                promptDigest, qualityState, modelBinding,
                modelConfiguration, labels, current, createdBy, createdAt
            );
        }

        public EvaluatorPromptVersionSummary(
            UUID evaluatorVersionId,
            int version,
            UUID baseVersionId,
            String promptDigest,
            PromptQualityState qualityState,
            ModelBinding modelBinding,
            boolean current,
            String createdBy,
            Instant createdAt
        ) {
            this(
                evaluatorVersionId, version, baseVersionId, null,
                promptDigest, qualityState, modelBinding,
                ModelConfiguration.DEFAULT,
                current ? Set.of(
                    PromptVersionLabel.LATEST,
                    PromptVersionLabel.PRODUCTION
                ) : Set.of(), current, createdBy, createdAt
            );
        }
    }

    /**
     * Current or historical exact evaluator prompt version.
     *
     * <p>The ETag fences the mutable definition pointer. Saving edited text
     * creates another immutable version and increments that revision.</p>
     */
    public record EvaluatorPromptVersionView(
        String contractVersion,
        UUID projectId,
        String evaluatorCode,
        String familyCode,
        SemanticTaskType taskType,
        long definitionRevision,
        UUID evaluatorVersionId,
        int version,
        UUID baseVersionId,
        UUID sourceTemplateVersionId,
        String promptTemplate,
        String promptDigest,
        PromptQualityState qualityState,
        List<EvaluatorPromptSlotLintIssue> lintIssues,
        PromptProtection protection,
        ModelBinding modelBinding,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        Set<PromptVersionLabel> labels,
        boolean current,
        String createdBy,
        Instant createdAt
    ) {

        public EvaluatorPromptVersionView {
            contractVersion = bounded(
                contractVersion,
                "contractVersion",
                80
            );
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator prompt contract version is unsupported"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = PushEvaluatorPromptContracts.evaluatorCode(
                evaluatorCode
            );
            familyCode = bounded(familyCode, "familyCode", 80)
                .toUpperCase(java.util.Locale.ROOT);
            if (!familyCode.matches("[A-Z][A-Z0-9_]{1,79}")) {
                throw new IllegalArgumentException(
                    "Evaluator prompt family is invalid"
                );
            }
            taskType = Objects.requireNonNull(taskType, "taskType");
            positive(definitionRevision, "definitionRevision");
            Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            positive(version, "version");
            promptTemplate = bounded(
                promptTemplate,
                "promptTemplate",
                4_000
            );
            promptDigest = hash(promptDigest, "promptDigest");
            qualityState = Objects.requireNonNull(
                qualityState,
                "qualityState"
            );
            lintIssues = List.copyOf(Objects.requireNonNull(
                lintIssues,
                "lintIssues"
            ));
            protection = Objects.requireNonNull(protection, "protection");
            modelBinding = Objects.requireNonNull(
                modelBinding,
                "modelBinding"
            );
            modelConfiguration = Objects.requireNonNull(
                modelConfiguration,
                "modelConfiguration"
            );
            runtimeConfiguration = Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            labels = Set.copyOf(Objects.requireNonNull(labels, "labels"));
            if (current != labels.contains(PromptVersionLabel.LATEST)) {
                throw new IllegalArgumentException(
                    "LATEST label and current flag must match"
                );
            }
            createdBy = bounded(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        @JsonIgnore
        public String etag() {
            return "\"push-evaluator-" + evaluatorCode
                + "-" + definitionRevision + "\"";
        }
    }

    public record EvaluatorPromptVersionHistory(
        String contractVersion,
        UUID projectId,
        String evaluatorCode,
        long definitionRevision,
        List<EvaluatorPromptVersionSummary> versions
    ) {

        public EvaluatorPromptVersionHistory {
            contractVersion = bounded(
                contractVersion,
                "contractVersion",
                80
            );
            if (!CONTRACT_VERSION.equals(contractVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator prompt contract version is unsupported"
                );
            }
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = PushEvaluatorPromptContracts.evaluatorCode(
                evaluatorCode
            );
            positive(definitionRevision, "definitionRevision");
            versions = List.copyOf(Objects.requireNonNull(
                versions,
                "versions"
            ));
            if (versions.isEmpty()
                || versions.stream().filter(
                EvaluatorPromptVersionSummary::current
            ).count() != 1) {
                throw new IllegalArgumentException(
                    "Evaluator prompt history must have one current version"
                );
            }
        }

        @JsonIgnore
        public String etag() {
            return "\"push-evaluator-" + evaluatorCode
                + "-" + definitionRevision + "\"";
        }
    }

    public static String evaluatorCode(String value) {
        String normalized = bounded(value, "evaluatorCode", 120);
        if (!RULE_CODE.matcher(normalized).matches()) {
            throw new IllegalArgumentException("evaluatorCode is invalid");
        }
        return normalized;
    }

    private static void positive(long value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }

    private static String bounded(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    private static String hash(String value, String field) {
        String normalized = bounded(value, field, 64);
        if (!SHA_256.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
