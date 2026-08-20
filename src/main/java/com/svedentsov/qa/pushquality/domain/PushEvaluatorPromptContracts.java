package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Runtime prompt contracts owned by immutable global evaluator versions.
 *
 * <p>A project profile only pins an exact global version and project-scoped
 * reference inputs. It never owns, copies, or mutates prompt material.</p>
 */
public final class PushEvaluatorPromptContracts {

    /**
     * Bounded exact entry selection for one project reference input.
     *
     * <p>Four entries were insufficient for inflected editorial forms of one
     * rule. Sixteen keeps the request and compiled prompt bounded while
     * allowing a small reviewed lexical set without pinning an entire
     * dictionary.</p>
     */
    public static final int MAX_REFERENCE_ENTRY_SELECTION = 16;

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
    public enum GlobalEvaluatorVersionLabel {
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
        INSIGHT_TITLE,
        INSIGHT_DESCRIPTION,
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
        MATCHED,
        EQUALS,
        ONE_OF
    }

    /**
     * Dictionary fields that may make a project reference applicable.
     *
     * <p>This is intentionally independent from the entries exposed to the
     * prompt. A profile may expose a reviewed policy slice with
     * {@code referenceEntryIds}, while an evaluator version separately owns
     * the exact entry terms and fields that are allowed to trigger a
     * {@link ApplicabilityOperator#MATCHED} condition.</p>
     */
    public enum ReferenceMatchField {
        TERM,
        VALUE,
        NOTE
    }

    public enum ReferenceMatchEntryScope {
        ALL,
        TERMS
    }

    /**
     * Immutable, evaluator-owned projection used only by MATCHED
     * applicability. Entry terms are stable dictionary-row identities;
     * fields describe which visible values may be searched in the message.
     */
    public record ReferenceMatchProjection(
        String projectionVersion,
        ReferenceMatchEntryScope entryScope,
        List<String> eligibleEntryTerms,
        List<ReferenceMatchField> fields
    ) {
        public static final String VERSION =
            "push-evaluator-reference-match-v1";

        public ReferenceMatchProjection {
            if (!VERSION.equals(projectionVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator reference match projection version is unsupported"
                );
            }
            entryScope = Objects.requireNonNull(entryScope, "entryScope");
            eligibleEntryTerms = List.copyOf(Objects.requireNonNull(
                eligibleEntryTerms,
                "eligibleEntryTerms"
            )).stream()
                .map(term -> bounded(
                    term == null ? null : term.trim(),
                    "eligible reference entry term",
                    PushProjectDictionaryContracts.MAX_TERM_LENGTH
                ))
                .sorted(Comparator.comparing(
                    term -> term.toLowerCase(Locale.ROOT)
                ))
                .toList();
            fields = List.copyOf(Objects.requireNonNull(fields, "fields"))
                .stream().sorted().toList();
            Set<String> canonicalTerms = eligibleEntryTerms.stream()
                .map(term -> term.toLowerCase(Locale.ROOT))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            if (entryScope == ReferenceMatchEntryScope.ALL
                && !eligibleEntryTerms.isEmpty()
                || entryScope == ReferenceMatchEntryScope.TERMS
                && eligibleEntryTerms.isEmpty()
                || eligibleEntryTerms.size() > MAX_REFERENCE_ENTRY_SELECTION
                || canonicalTerms.size() != eligibleEntryTerms.size()
                || fields.isEmpty()
                || fields.size() != Set.copyOf(fields).size()) {
                throw new IllegalArgumentException(
                    "Evaluator reference match projection is invalid"
                );
            }
        }

        public ReferenceMatchProjection(
            String projectionVersion,
            List<String> eligibleEntryTerms,
            List<ReferenceMatchField> fields
        ) {
            this(
                projectionVersion,
                ReferenceMatchEntryScope.TERMS,
                eligibleEntryTerms,
                fields
            );
        }
    }

    /**
     * One condition over an explicitly declared evaluator input variable.
     */
    public record ApplicabilityCondition(
        String inputName,
        ApplicabilityOperator operator,
        List<String> values,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ReferenceMatchProjection referenceMatchProjection
    ) {
        public ApplicabilityCondition(
            String inputName,
            ApplicabilityOperator operator,
            List<String> values
        ) {
            this(inputName, operator, values, null);
        }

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
                || (operator == ApplicabilityOperator.PRESENT
                    || operator == ApplicabilityOperator.MATCHED)
                && !values.isEmpty()
                || operator == ApplicabilityOperator.EQUALS
                && values.size() != 1
                || operator == ApplicabilityOperator.ONE_OF
                && (values.isEmpty() || values.size() > 20)) {
                throw new IllegalArgumentException(
                    "Evaluator applicability condition is inconsistent"
                );
            }
            if (referenceMatchProjection != null
                && operator != ApplicabilityOperator.MATCHED) {
                throw new IllegalArgumentException(
                    "Reference match projection requires MATCHED applicability"
                );
            }
        }

        /**
         * Keep the exact legacy record identity for v1 conditions. The
         * profile binding digest historically hashes RuntimeConfiguration's
         * string form, so rendering an extra {@code =null} component would
         * invalidate every immutable published v1 binding.
         */
        @Override
        public String toString() {
            String legacy = "ApplicabilityCondition[inputName=" + inputName
                + ", operator=" + operator + ", values=" + values;
            return referenceMatchProjection == null
                ? legacy + "]"
                : legacy + ", referenceMatchProjection="
                    + referenceMatchProjection + "]";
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
        public static final String PROJECTED_MATCH_VERSION =
            "push-evaluator-applicability-v2";

        public ApplicabilityPolicy {
            if (!VERSION.equals(policyVersion)
                && !PROJECTED_MATCH_VERSION.equals(policyVersion)) {
                throw new IllegalArgumentException(
                    "Evaluator applicability policy version is unsupported"
                );
            }
            conditions = List.copyOf(Objects.requireNonNull(
                conditions,
                "conditions"
            ));
            if (conditions.isEmpty() || conditions.size() > 12
                || conditions.stream().distinct().count()
                != conditions.size()) {
                throw new IllegalArgumentException(
                    "Evaluator applicability conditions must be non-empty and unique"
                );
            }
            if (VERSION.equals(policyVersion)
                && conditions.stream().anyMatch(condition ->
                condition.referenceMatchProjection() != null)
                || PROJECTED_MATCH_VERSION.equals(policyVersion)
                && conditions.stream().anyMatch(condition ->
                condition.operator() == ApplicabilityOperator.MATCHED
                    && condition.referenceMatchProjection() == null
                    || condition.operator() != ApplicabilityOperator.MATCHED
                    && condition.referenceMatchProjection() != null)) {
                throw new IllegalArgumentException(
                    "Evaluator applicability projection does not match its policy version"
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
        UUID referenceVersionId,
        String inputSchemaVersion,
        List<String> requiredJsonPointers,
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        List<UUID> referenceEntryIds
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
                referenceEntryIds = List.copyOf(
                    referenceEntryIds == null
                        ? List.of()
                        : referenceEntryIds
                ).stream().sorted().toList();
                if (referenceEntryIds.size() > MAX_REFERENCE_ENTRY_SELECTION
                    || referenceEntryIds.stream().anyMatch(Objects::isNull)
                    || referenceEntryIds.size()
                    != Set.copyOf(referenceEntryIds).size()) {
                    throw new IllegalArgumentException(
                        "Evaluator project reference entry selection is invalid"
                    );
                }
            } else if (referenceType != null || referenceVersionId != null) {
                throw new IllegalArgumentException(
                    "Only a project reference input may pin a dictionary"
                );
            } else if (referenceEntryIds != null
                && !referenceEntryIds.isEmpty()) {
                throw new IllegalArgumentException(
                    "Only a project reference input may select entries"
                );
            } else {
                referenceEntryIds = List.of();
            }
            if (source == InputSource.CAMPAIGN_CONTEXT) {
                if (inputSchemaVersion != null) {
                    inputSchemaVersion = bounded(
                        inputSchemaVersion,
                        "inputSchemaVersion",
                        80
                    );
                    if (!PushCampaignContextContracts.CURRENT_VERSION.equals(
                        inputSchemaVersion
                    )) {
                        throw new IllegalArgumentException(
                            "Campaign context schema version is unsupported"
                        );
                    }
                }
                requiredJsonPointers = PushCampaignContextContracts
                    .normalizePointers(requiredJsonPointers);
                if (!requiredJsonPointers.isEmpty()
                    && inputSchemaVersion == null) {
                    throw new IllegalArgumentException(
                        "Campaign context pointers require a schema version"
                    );
                }
            } else {
                if (inputSchemaVersion != null
                    || requiredJsonPointers != null
                    && !requiredJsonPointers.isEmpty()) {
                    throw new IllegalArgumentException(
                        "Only campaign context may declare a JSON schema"
                    );
                }
                inputSchemaVersion = null;
                requiredJsonPointers = List.of();
            }
        }

        public InputVariable(
            String name,
            InputSource source,
            boolean required,
            ReferenceType referenceType,
            UUID referenceVersionId
        ) {
            this(
                name,
                source,
                required,
                referenceType,
                referenceVersionId,
                null,
                List.of(),
                List.of()
            );
        }

        public InputVariable(
            String name,
            InputSource source,
            boolean required,
            ReferenceType referenceType,
            UUID referenceVersionId,
            String inputSchemaVersion,
            List<String> requiredJsonPointers
        ) {
            this(
                name,
                source,
                required,
                referenceType,
                referenceVersionId,
                inputSchemaVersion,
                requiredJsonPointers,
                List.of()
            );
        }

        public InputVariable(
            String name,
            InputSource source,
            boolean required
        ) {
            this(
                name,
                source,
                required,
                null,
                null,
                null,
                List.of(),
                List.of()
            );
        }

        public static InputVariable typedCampaignContext(
            String name,
            boolean required,
            List<String> requiredJsonPointers
        ) {
            return new InputVariable(
                name,
                InputSource.CAMPAIGN_CONTEXT,
                required,
                null,
                null,
                PushCampaignContextContracts.CURRENT_VERSION,
                requiredJsonPointers,
                List.of()
            );
        }

        public static InputVariable selectedProjectReference(
            String name,
            boolean required,
            ReferenceType referenceType,
            UUID referenceVersionId,
            List<UUID> referenceEntryIds
        ) {
            return new InputVariable(
                name,
                InputSource.PROJECT_REFERENCE,
                required,
                referenceType,
                referenceVersionId,
                null,
                List.of(),
                referenceEntryIds
            );
        }

        public static String projectReferenceBindingName(
            ReferenceType referenceType
        ) {
            ReferenceType type = Objects.requireNonNull(
                referenceType,
                "referenceType"
            );
            if (!PushProjectDictionaryContracts.isDictionaryType(type)) {
                throw new IllegalArgumentException(
                    "Evaluator project reference type is invalid"
                );
            }
            return "reference_" + type.name().toLowerCase(Locale.ROOT);
        }

        private static boolean isDeferredProjectReferenceName(String name) {
            return Arrays.stream(ReferenceType.values())
                .filter(PushProjectDictionaryContracts::isDictionaryType)
                .map(InputVariable::projectReferenceBindingName)
                .anyMatch(name::equals);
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
     * Trusted algorithms available to immutable deterministic evaluator
     * versions. The algorithm is versioned data; evaluator codes are never
     * interpreted by the runtime.
     */
    public enum DeterministicEvaluatorAlgorithm {
        AGE_MARKER_ABSENT,
        MAX_EMOJI_COUNT,
        EMOJI_SPACING,
        EMOJI_PLACEMENT,
        FLAG_EMOJI_ABSENT,
        KEYCAP_DIGIT_ABSENT,
        QUESTION_MARK_ABSENT,
        RAW_EXTERNAL_LINK_ABSENT,
        DESCRIPTION_NOT_SHORTER_THAN_TITLE,
        TITLE_CODE_POINT_LIMIT,
        DESCRIPTION_CODE_POINT_LINEAR_LIMIT,
        REFERENCE_CANONICAL_VALUE_FRACTION,
        REFERENCE_UNQUOTED_MENTION_FRACTION,
        DISCOUNT_CTA_FRACTION,
        DISCOUNT_DIGIT_FRACTION,
        DISCOUNT_TITLE_FRACTION,
        REFERENCE_REPLACEMENT_FRACTION,
        EMOJI_REFERENCE_COMPATIBILITY_FRACTION,
        EMOJI_REFERENCE_PROHIBITION_FRACTION,
        EXCLAMATION_CONTEXT_FRACTION,
        HOLIDAY_DIRECT_MENTION_FRACTION,
        SMALL_NUMBER_WORD_FRACTION,
        LARGE_NUMBER_DIGIT_FRACTION,
        OWN_BRAND_NAMING_FRACTION,
        TITLE_PREFIX_STOP_WORD_FRACTION,
        POLITE_SECOND_PERSON_FRACTION,
        REFERENCE_PROHIBITION_FRACTION,
        SUPERLATIVE_SUPPORT_FRACTION,
        WORD_REPETITION_FRACTION,
        POSITIONING_DELIVERY_FRACTION,
        COURIER_NAMING_FRACTION,
        DARKSTORE_TERMINOLOGY_FRACTION,
        TYPOGRAPHIC_QUOTES_FRACTION,
        PUNCTUATION_SPACING_FRACTION,
        DASH_HYPHEN_FRACTION,
        ORDINAL_NUMBER_FORMAT_FRACTION,
        MONEY_FORMAT_FRACTION
    }

    public record DeterministicConfiguration(
        String configurationVersion,
        DeterministicEvaluatorAlgorithm algorithm,
        Map<String, Integer> parameters
    ) {
        public static final String VERSION =
            "push-deterministic-evaluator-v1";

        public DeterministicConfiguration {
            if (!VERSION.equals(configurationVersion)) {
                throw new IllegalArgumentException(
                    "Deterministic evaluator configuration version is unsupported"
                );
            }
            algorithm = Objects.requireNonNull(algorithm, "algorithm");
            parameters = Map.copyOf(parameters == null
                ? Map.of() : parameters);
            if (parameters.size() > 8 || parameters.entrySet().stream()
                .anyMatch(entry -> entry.getKey() == null
                    || !entry.getKey().matches("[a-z][a-zA-Z0-9]{0,63}")
                    || entry.getValue() == null
                    || entry.getValue() < 0
                    || entry.getValue() > 10_000)) {
                throw new IllegalArgumentException(
                    "Deterministic evaluator parameters are invalid"
                );
            }
        }

        public int requiredParameter(String name) {
            Integer value = parameters.get(name);
            if (value == null) {
                throw new IllegalArgumentException(
                    "Required deterministic evaluator parameter is missing: "
                        + name
                );
            }
            return value;
        }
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
                if (!allowedValues.isEmpty() || anchors.size() < 2) {
                    throw new IllegalArgumentException(
                        "Continuous evaluator scale uses endpoint guidance anchors and no allowlist"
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
        ApplicabilityPolicy applicabilityPolicy,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        DeterministicConfiguration deterministicConfiguration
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
                NUMERIC_VERSION,
                ExecutionMechanism.DETERMINISTIC,
                DEFAULT_LLM.inputs(),
                new OutputConfiguration(
                    OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                    Set.of(),
                    true,
                    new ScoreScale(
                        ScoreScale.CURRENT_VERSION,
                        ScoreDirection.HIGHER_IS_BETTER,
                        ScoreScaleMode.BINARY,
                        List.of(BigDecimal.ZERO, BigDecimal.ONE),
                        List.of(
                            new ScoreAnchor(
                                BigDecimal.ZERO,
                                "Не соответствует",
                                "Наблюдаемый текст нарушает бинарное правило."
                            ),
                            new ScoreAnchor(
                                BigDecimal.ONE,
                                "Соответствует",
                                "Наблюдаемый текст соответствует бинарному правилу."
                            )
                        )
                    )
                ),
                FailureAction.MARK_FAILED,
                null,
                new DeterministicConfiguration(
                    DeterministicConfiguration.VERSION,
                    DeterministicEvaluatorAlgorithm.QUESTION_MARK_ABSENT,
                    Map.of()
                )
            );

        public RuntimeConfiguration(
            String configurationVersion,
            ExecutionMechanism mechanism,
            List<InputVariable> inputs,
            OutputConfiguration output,
            FailureAction failureAction,
            ApplicabilityPolicy applicabilityPolicy
        ) {
            this(
                configurationVersion,
                mechanism,
                inputs,
                output,
                failureAction,
                applicabilityPolicy,
                null
            );
        }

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
                null,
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
                && failureAction != FailureAction.MARK_FAILED) {
                throw new IllegalArgumentException(
                    "Numeric evaluator runtime must use MARK_FAILED"
                );
            }
            if (mechanism == ExecutionMechanism.DETERMINISTIC
                && (!output.numeric()
                    || deterministicConfiguration == null)
                || mechanism == ExecutionMechanism.LLM
                && deterministicConfiguration != null) {
                throw new IllegalArgumentException(
                    "Deterministic evaluator configuration must match the execution mechanism"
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
                        if (!InputVariable.isDeferredProjectReferenceName(
                            condition.inputName()
                        ) || condition.operator()
                            != ApplicabilityOperator.PRESENT
                            && condition.operator()
                            != ApplicabilityOperator.MATCHED) {
                            throw new IllegalArgumentException(
                                "Evaluator applicability condition references an unknown input"
                            );
                        }
                        return;
                    }
                    if (input.source() == InputSource.PROJECT_REFERENCE
                        && condition.operator()
                        != ApplicabilityOperator.PRESENT
                        && condition.operator()
                        != ApplicabilityOperator.MATCHED) {
                        throw new IllegalArgumentException(
                            "Project reference applicability supports PRESENT or MATCHED only"
                        );
                    }
                    if (input.source() != InputSource.PROJECT_REFERENCE
                        && condition.operator()
                        == ApplicabilityOperator.MATCHED) {
                        throw new IllegalArgumentException(
                            "MATCHED applicability requires a project reference"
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
                    + Objects.toString(input.referenceVersionId(), "-") + ":"
                    + input.referenceEntryIds().stream()
                    .map(UUID::toString)
                    .collect(java.util.stream.Collectors.joining(";"));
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
            inputs.forEach(input -> {
                canonical.append("|input-schema=")
                    .append(Objects.toString(
                        input.inputSchemaVersion(),
                        "-"
                    ));
                input.requiredJsonPointers().forEach(pointer ->
                    appendFingerprintPart(canonical, pointer)
                );
            });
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
                    ReferenceMatchProjection projection = condition
                        .referenceMatchProjection();
                    if (projection != null) {
                        appendFingerprintPart(
                            canonical,
                            projection.projectionVersion()
                        );
                        appendFingerprintPart(
                            canonical,
                            projection.entryScope().name()
                        );
                        canonical.append(projection.eligibleEntryTerms().size())
                            .append('|');
                        projection.eligibleEntryTerms().forEach(term ->
                            appendFingerprintPart(canonical, term));
                        canonical.append(projection.fields().size())
                            .append('|');
                        projection.fields().forEach(field ->
                            appendFingerprintPart(canonical, field.name()));
                    }
                });
            }
            if (deterministicConfiguration != null) {
                canonical.append("|deterministic=");
                appendFingerprintPart(
                    canonical,
                    deterministicConfiguration.configurationVersion()
                );
                appendFingerprintPart(
                    canonical,
                    deterministicConfiguration.algorithm().name()
                );
                deterministicConfiguration.parameters().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> {
                        appendFingerprintPart(canonical, entry.getKey());
                        appendFingerprintPart(
                            canonical,
                            Integer.toString(entry.getValue())
                        );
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
