package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreDecisionPolicyContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreFormulaDefinitionFactory;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.MAX_REFERENCE_ENTRY_SELECTION;

/**
 * Public typed contract for the configurable profile catalog and draft form.
 *
 * <p>The types in this class deliberately do not reuse the frozen v1
 * {@code CheckType}. The catalog remains read-only; the separate draft
 * boundary persists {@link ConfigurableProfileForm}; evaluator versions own
 * their executable configuration and publication remains outside this catalog
 * contract.</p>
 */
public final class PushProfileCatalogContracts {

    public static final String CONTRACT_VERSION = "push-quality-profile-api-v1";
    public static final String CATALOG_VERSION = "push-profile-catalog-ru-v1";
    public static final String FORM_SCHEMA_VERSION = "push-profile-builder-form-v1";
    public static final String EXPLICIT_FORM_SCHEMA_VERSION =
        FORM_SCHEMA_VERSION;
    public static final String PROFILE_SCHEMA_VERSION =
        PushEvaluationProfileSchemaCatalog.CURRENT;
    public static final String REFERENCE_EDIT_PERMISSION = "PUSH_QUALITY_DICTIONARY_EDIT";

    private static final Set<ContextFieldCode> DEFAULTABLE_CONTEXT_FIELDS =
        Set.of(
            ContextFieldCode.MESSAGE_TYPE,
            ContextFieldCode.HAS_DISCOUNT,
            ContextFieldCode.PROMO_MECHANIC,
            ContextFieldCode.CRM_PLACEHOLDERS,
            ContextFieldCode.BRAND_OR_PRODUCT,
            ContextFieldCode.OCCASION
        );

    private PushProfileCatalogContracts() {
    }

    /**
     * Stable JSON values used by the configurable profile API.
     */
    public enum EvaluationCode {
        CLAIMS("claims"),
        LANGUAGE("language"),
        TONE("tone"),
        VERIFICATION("verification");

        private final String wireValue;

        EvaluationCode(String wireValue) {
            this.wireValue = wireValue;
        }

        @JsonValue
        public String wireValue() {
            return wireValue;
        }

        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static EvaluationCode fromWireValue(String value) {
            return java.util.Arrays.stream(values())
                .filter(candidate -> candidate.wireValue.equals(value))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                    "Unknown profile evaluation code"
                ));
        }
    }

    public enum StrictnessCode {
        HINT,
        REVIEW,
        STRICT
    }

    public enum RuleGroupCode {
        TEXT_COMPOSITION,
        ADDRESS_STYLE,
        PROMO,
        BRAND_WORDS,
        EMOJI,
        LEGAL_SENSITIVE
    }

    public enum ApplicabilityMode {
        ALWAYS,
        WHEN_CONTEXT_MATCHES
    }

    public enum ContextFieldCode {
        MESSAGE_TYPE,
        HAS_DISCOUNT,
        PROMO_MECHANIC,
        CRM_PLACEHOLDERS,
        BRAND_OR_PRODUCT,
        PACKAGE_OR_CATALOG,
        OCCASION,
        FREQUENCY_HISTORY
    }

    public enum MissingContextAction {
        NOT_APPLICABLE,
        REVIEW
    }

    public enum ReferenceType {
        COUNTRY_POLICY,
        HOLIDAY_POLICY,
        LEGAL_REFERENCE,
        EMOJI_COMPATIBILITY_POLICY,
        PRODUCT_CATALOG,
        EDITORIAL_LEXICON,
        PAIN_WORD_LIST,
        BRAND_DICTIONARY,
        WORD_REPLACEMENTS,
        EXCEPTIONS,
        EMOJI_ALLOWLIST
    }

    public enum ReferenceEditor {
        VERSION_PICKER,
        CHIPS,
        TWO_COLUMN_TABLE
    }

    public enum RawPromptSlot {
        SYSTEM_INSTRUCTION,
        USER_TEMPLATE
    }

    public enum OperationCode {
        READ_CATALOG,
        EDIT_PROFILE,
        PUBLISH_PROFILE,
        EDIT_PROJECT_DICTIONARIES
    }

    public enum ConfigurablePresetCode {
        RECOMMENDED,
        PROMO,
        SERVICE,
        WINBACK
    }

    public enum ConditionOperator {
        EQUALS,
        IN
    }

    /**
     * Exact evaluator version selected by a profile. The evaluator owns its
     * prompt, inputs, result contract and failure policy; the profile only pins
     * an immutable version.
     */
    public record EvaluatorSelection(
        String evaluatorCode,
        UUID evaluatorVersionId,
        Map<ReferenceType, UUID> referenceBindings,
        Map<ReferenceType, List<UUID>> referenceEntryBindings,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean enabled
    ) implements StrictJsonInput {

        public EvaluatorSelection {
            evaluatorCode = machineCode(evaluatorCode, "evaluatorCode");
            Objects.requireNonNull(
                evaluatorVersionId,
                "evaluatorVersionId"
            );
            referenceBindings = referenceBindings == null
                ? Map.of()
                : Map.copyOf(referenceBindings);
            if (referenceBindings.entrySet().stream().anyMatch(entry ->
                entry.getKey() == null || entry.getValue() == null)) {
                throw new IllegalArgumentException(
                    "Evaluator reference bindings are invalid"
                );
            }
            referenceEntryBindings = referenceEntryBindings == null
                ? Map.of()
                : referenceEntryBindings.entrySet().stream().collect(
                    java.util.stream.Collectors.toUnmodifiableMap(
                        Map.Entry::getKey,
                        entry -> List.copyOf(entry.getValue()).stream()
                            .sorted().toList()
                    )
                );
            if (!referenceBindings.keySet().containsAll(
                    referenceEntryBindings.keySet())
                || referenceEntryBindings.entrySet().stream().anyMatch(entry ->
                    entry.getKey() == null || entry.getValue() == null
                        || entry.getValue().isEmpty()
                        || entry.getValue().size() > MAX_REFERENCE_ENTRY_SELECTION
                        || entry.getValue().stream().anyMatch(Objects::isNull)
                        || entry.getValue().size()
                        != Set.copyOf(entry.getValue()).size())) {
                throw new IllegalArgumentException(
                    "Evaluator reference entry bindings are invalid"
                );
            }
        }

        public EvaluatorSelection(
            String evaluatorCode,
            UUID evaluatorVersionId
        ) {
            this(evaluatorCode, evaluatorVersionId, Map.of(), Map.of(), true);
        }

        public EvaluatorSelection(
            String evaluatorCode,
            UUID evaluatorVersionId,
            Map<ReferenceType, UUID> referenceBindings
        ) {
            this(
                evaluatorCode,
                evaluatorVersionId,
                referenceBindings,
                Map.of(),
                true
            );
        }
    }

    public record ApplicabilityCondition(
        ContextFieldCode field,
        ConditionOperator operator,
        List<String> values
    ) implements StrictJsonInput {

        public ApplicabilityCondition {
            field = Objects.requireNonNull(field, "field");
            operator = Objects.requireNonNull(operator, "operator");
            values = boundedTexts(values, "condition values", 20, 160);
            if (operator == ConditionOperator.EQUALS && values.size() != 1) {
                throw new IllegalArgumentException(
                    "EQUALS applicability condition requires one value"
                );
            }
        }
    }

    public record ApplicabilitySettings(
        ApplicabilityMode mode,
        List<ApplicabilityCondition> conditions
    ) implements StrictJsonInput {

        public ApplicabilitySettings {
            mode = Objects.requireNonNull(mode, "mode");
            conditions = immutableOptional(conditions, "conditions");
            requireDistinct(
                conditions.stream().map(ApplicabilityCondition::field)
                    .toList(),
                "applicability condition fields"
            );
            if (conditions.size() > 12
                || (mode == ApplicabilityMode.ALWAYS
                && !conditions.isEmpty())
                || (mode == ApplicabilityMode.WHEN_CONTEXT_MATCHES
                && conditions.isEmpty())) {
                throw new IllegalArgumentException(
                    "Applicability settings are inconsistent"
                );
            }
        }
    }

    public record ContextDefault(
        ContextFieldCode field,
        String value
    ) implements StrictJsonInput {

        public ContextDefault {
            field = Objects.requireNonNull(field, "field");
            value = required(value, "value", 160);
            if (!DEFAULTABLE_CONTEXT_FIELDS.contains(field)) {
                throw new IllegalArgumentException(
                    "This context field cannot have a profile default"
                );
            }
        }
    }

    public enum RuleSelectionMode {
        INHERIT_ENABLED_GROUPS,
        EXPLICIT
    }

    public record RuleOverride(
        String ruleCode,
        boolean enabled,
        StrictnessCode strictness
    ) implements StrictJsonInput {

        public RuleOverride {
            ruleCode = PushProfileCatalogContracts.ruleCode(ruleCode);
            strictness = Objects.requireNonNull(strictness, "strictness");
        }
    }

    /**
     * Transitional atomic rule selection retained outside the public form.
     */
    public record RuleSelection(
        RuleSelectionMode mode,
        String catalogVersion,
        String policyVersion,
        String policyDigest,
        List<String> selectedRuleCodes,
        List<RuleOverride> overrides
    ) implements StrictJsonInput {

        public RuleSelection {
            mode = Objects.requireNonNull(mode, "mode");
            selectedRuleCodes = immutableOptional(
                selectedRuleCodes,
                "selectedRuleCodes"
            ).stream().map(PushProfileCatalogContracts::ruleCode)
                .sorted()
                .toList();
            requireDistinct(selectedRuleCodes, "selected rule codes");
            overrides = immutableOptional(overrides, "overrides").stream()
                .sorted(java.util.Comparator.comparing(
                    RuleOverride::ruleCode
                ))
                .toList();
            requireDistinct(
                overrides.stream().map(RuleOverride::ruleCode).toList(),
                "rule overrides"
            );
            if (mode == RuleSelectionMode.EXPLICIT) {
                catalogVersion = required(
                    catalogVersion,
                    "catalogVersion",
                    160
                );
                policyVersion = required(
                    policyVersion,
                    "policyVersion",
                    160
                );
                policyDigest = required(
                    policyDigest,
                    "policyDigest",
                    64
                );
                if (!policyDigest.matches("[0-9a-f]{64}")) {
                    throw new IllegalArgumentException(
                        "policyDigest must be SHA-256"
                    );
                }
            } else if (catalogVersion != null || policyVersion != null
                || policyDigest != null
                || !selectedRuleCodes.isEmpty()
                || !overrides.isEmpty()) {
                throw new IllegalArgumentException(
                    "Inherited rule selection cannot carry explicit state"
                );
            }
        }
    }

    /**
     * Exact form accepted by the configurable profile draft boundary.
     */
    public record ConfigurableProfileForm(
        String schemaVersion,
        String name,
        String description,
        ConfigurablePresetCode preset,
        List<EvaluatorSelection> evaluatorBindings,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushScoreFormulaContracts.ScoreFormulaDefinition scoreFormula,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushScoreDecisionPolicyContracts.ScoreDecisionPolicy decisionPolicy
    ) implements StrictJsonInput {

        public ConfigurableProfileForm(
            String schemaVersion,
            String name,
            String description,
            ConfigurablePresetCode preset,
            List<EvaluatorSelection> evaluatorBindings
        ) {
            this(
                schemaVersion,
                name,
                description,
                preset,
                evaluatorBindings,
                null,
                null
            );
        }

        public ConfigurableProfileForm(
            String schemaVersion,
            String name,
            String description,
            ConfigurablePresetCode preset,
            List<EvaluatorSelection> evaluatorBindings,
            PushScoreFormulaContracts.ScoreFormulaDefinition scoreFormula
        ) {
            this(
                schemaVersion,
                name,
                description,
                preset,
                evaluatorBindings,
                scoreFormula,
                null
            );
        }

        public ConfigurableProfileForm {
            schemaVersion = required(
                schemaVersion,
                "schemaVersion",
                80
            );
            if (PushEvaluationProfileSchemaCatalog.find(schemaVersion)
                .isEmpty()) {
                throw new IllegalArgumentException(
                    "ConfigurableProfileForm requires the exact schema"
                );
            }
            name = required(name, "name", 160);
            description = optional(description, "description", 1_000);
            preset = Objects.requireNonNull(preset, "preset");
            evaluatorBindings = immutableOptional(
                evaluatorBindings,
                "evaluatorBindings"
            );
            requireDistinct(
                evaluatorBindings.stream()
                    .map(EvaluatorSelection::evaluatorCode)
                    .toList(),
                "evaluator codes"
            );
            boolean currentSchema = PROFILE_SCHEMA_VERSION.equals(
                schemaVersion
            );
            if (evaluatorBindings.stream().anyMatch(binding ->
                currentSchema != (binding.enabled() != null))) {
                throw new IllegalArgumentException(
                    "evaluator enabled status does not match profile schema"
                );
            }
            if (scoreFormula != null && currentSchema
                != PushScoreFormulaContracts.FORMULA_SCHEMA_VERSION.equals(
                scoreFormula.schemaVersion()
            )) {
                throw new IllegalArgumentException(
                    "score formula schema does not match profile schema"
                );
            }
            if (scoreFormula != null) {
                List<EvaluatorSelection> exactBindings = evaluatorBindings;
                Set<String> selectedCodes = exactBindings.stream()
                    .map(EvaluatorSelection::evaluatorCode)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
                Set<String> formulaCodes = scoreFormula.evaluatorWeights()
                    .stream()
                    .map(PushScoreFormulaContracts.EvaluatorWeight
                        ::evaluatorCode)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
                boolean exactVersions = scoreFormula.evaluatorWeights()
                    .stream()
                    .allMatch(weight -> exactBindings.stream().anyMatch(
                        selection -> selection.evaluatorCode().equals(
                            weight.evaluatorCode()
                        ) && selection.evaluatorVersionId().equals(
                            weight.evaluatorVersionId()
                        ) && (!currentSchema || Objects.equals(
                            selection.enabled(), weight.enabled()
                        ))
                    ));
                if (!selectedCodes.containsAll(formulaCodes)
                    || !exactVersions) {
                    throw new IllegalArgumentException(
                        "score formula evaluators must be exact selected versions"
                    );
                }
            }
            if (decisionPolicy != null) {
                if (scoreFormula == null) {
                    throw new IllegalArgumentException(
                        "decision policy requires a numeric score formula"
                    );
                }
                decisionPolicy.validateAgainst(
                    scoreFormula,
                    evaluatorBindings.stream()
                        .map(EvaluatorSelection::evaluatorCode)
                        .collect(java.util.stream.Collectors
                            .toUnmodifiableSet())
                );
            }
        }

        /** Exact executable subset, including the containing group's switch. */
        public List<EvaluatorSelection> enabledEvaluatorBindings() {
            if (scoreFormula == null) {
                return evaluatorBindings.stream()
                    .filter(binding -> !PROFILE_SCHEMA_VERSION.equals(
                        schemaVersion
                    ) || Boolean.TRUE.equals(binding.enabled()))
                    .toList();
            }
            Map<String, String> groupByEvaluator = scoreFormula
                .evaluatorWeights().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                    PushScoreFormulaContracts.EvaluatorWeight
                        ::evaluatorCode,
                    weight -> weight.groupId() == null
                        ? "" : weight.groupId()
                ));
            Set<String> disabledGroups = scoreFormula.groups().stream()
                .filter(group -> !scoreFormula.isEnabled(group))
                .map(PushScoreFormulaContracts.ScoreGroup::groupId)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            return evaluatorBindings.stream()
                .filter(binding -> !PROFILE_SCHEMA_VERSION.equals(
                    schemaVersion
                ) || Boolean.TRUE.equals(binding.enabled()))
                .filter(binding -> !disabledGroups.contains(
                    groupByEvaluator.getOrDefault(
                        binding.evaluatorCode(), ""
                    )
                ))
                .toList();
        }

        /** Seeds an editable v2 draft from an immutable published v1 form. */
        public ConfigurableProfileForm forNewDraft() {
            if (PROFILE_SCHEMA_VERSION.equals(schemaVersion)) {
                return this;
            }
            return new ConfigurableProfileForm(
                PROFILE_SCHEMA_VERSION,
                name,
                description,
                preset,
                evaluatorBindings.stream().map(binding ->
                    new EvaluatorSelection(
                        binding.evaluatorCode(),
                        binding.evaluatorVersionId(),
                        binding.referenceBindings(),
                        binding.referenceEntryBindings(),
                        true
                    )
                ).toList(),
                PushScoreFormulaDefinitionFactory.forNewDraft(scoreFormula),
                decisionPolicy
            );
        }
    }

    public record ProfileCatalog(
        String contractVersion,
        String catalogVersion,
        String formSchemaVersion,
        String profileSchemaVersion,
        boolean readOnly,
        boolean arbitraryJsonAccepted
    ) {

        public ProfileCatalog {
            contractVersion = required(
                contractVersion,
                "contractVersion",
                80
            );
            catalogVersion = required(catalogVersion, "catalogVersion", 80);
            formSchemaVersion = required(
                formSchemaVersion,
                "formSchemaVersion",
                80
            );
            profileSchemaVersion = required(
                profileSchemaVersion,
                "profileSchemaVersion",
                80
            );
            if (!readOnly || arbitraryJsonAccepted) {
                throw new IllegalArgumentException(
                    "Profile catalog must be read-only and typed"
                );
            }
        }
    }

    public record OperationCapability(
        OperationCode code,
        boolean implemented,
        boolean permissionRegistered,
        boolean authorized,
        boolean allowed,
        String requiredPermission,
        String reasonCode
    ) {

        public OperationCapability {
            code = Objects.requireNonNull(code, "code");
            requiredPermission = machineCode(
                requiredPermission,
                "requiredPermission"
            );
            reasonCode = machineCode(reasonCode, "reasonCode");
            if (allowed != (implemented && authorized)) {
                throw new IllegalArgumentException(
                    "Operation availability must be explicit"
                );
            }
            if (authorized && !permissionRegistered) {
                throw new IllegalArgumentException(
                    "An unregistered permission cannot authorize an"
                        + " operation"
                );
            }
        }
    }

    public record ProfileCapabilities(
        UUID projectId,
        String contractVersion,
        String profileSchemaVersion,
        boolean readOnly,
        List<OperationCapability> operations
    ) {

        public ProfileCapabilities {
            Objects.requireNonNull(projectId, "projectId");
            contractVersion = required(
                contractVersion,
                "contractVersion",
                80
            );
            profileSchemaVersion = required(
                profileSchemaVersion,
                "profileSchemaVersion",
                80
            );
            operations = immutableRequired(operations, "operations");
            requireExactEnums(
                operations.stream().map(OperationCapability::code)
                    .toList(),
                EnumSet.allOf(OperationCode.class),
                "profile capabilities"
            );
            boolean mutationImplemented = operations.stream()
                .anyMatch(operation -> operation.code()
                    != OperationCode.READ_CATALOG
                    && operation.implemented());
            if (readOnly == mutationImplemented) {
                throw new IllegalArgumentException(
                    "Capability readOnly flag does not match operations"
                );
            }
        }
    }

    public static ProfileCatalog catalog() {
        return CatalogHolder.CATALOG;
    }

    public static ConfigurableProfileForm recommendedPreset() {
        return CatalogHolder.RECOMMENDED_PRESET;
    }

    public static ProfileCapabilities capabilities(
        UUID projectId,
        boolean profileEditAuthorized,
        boolean profilePublishAuthorized,
        boolean dictionaryEditAuthorized
    ) {
        return new ProfileCapabilities(
            projectId,
            CONTRACT_VERSION,
            PROFILE_SCHEMA_VERSION,
            false,
            List.of(
                capability(
                    OperationCode.READ_CATALOG,
                    true,
                    true,
                    true,
                    "PUSH_QUALITY_PROFILE_READ",
                    "AVAILABLE"
                ),
                capability(
                    OperationCode.EDIT_PROFILE,
                    true,
                    true,
                    profileEditAuthorized,
                    "PUSH_QUALITY_PROFILE_EDIT",
                    "AVAILABLE"
                ),
                capability(
                    OperationCode.PUBLISH_PROFILE,
                    true,
                    true,
                    profilePublishAuthorized,
                    "PUSH_QUALITY_PROFILE_PUBLISH",
                    "AVAILABLE"
                ),
                capability(
                    OperationCode.EDIT_PROJECT_DICTIONARIES,
                    true,
                    true,
                    dictionaryEditAuthorized,
                    REFERENCE_EDIT_PERMISSION,
                    "AVAILABLE"
                )
            )
        );
    }

    private static OperationCapability capability(
        OperationCode code,
        boolean implemented,
        boolean permissionRegistered,
        boolean authorized,
        String permission,
        String reason
    ) {
        String reasonCode;
        if (!implemented) {
            reasonCode = reason;
        } else if (authorized) {
            reasonCode = "AVAILABLE";
        } else {
            reasonCode = "PERMISSION_REQUIRED";
        }
        return new OperationCapability(
            code,
            implemented,
            permissionRegistered,
            authorized,
            implemented && authorized,
            permission,
            reasonCode
        );
    }

    private static ProfileCatalog createCatalog() {
        return new ProfileCatalog(
            CONTRACT_VERSION,
            CATALOG_VERSION,
            FORM_SCHEMA_VERSION,
            PROFILE_SCHEMA_VERSION,
            true,
            false
        );
    }

    private static ConfigurableProfileForm createRecommendedPreset() {
        return new ConfigurableProfileForm(
            PROFILE_SCHEMA_VERSION,
            "Рекомендуемый профиль push-проверки",
            "Общий профиль для последовательного запуска выбранных проверок.",
            ConfigurablePresetCode.RECOMMENDED,
            List.of()
        );
    }

    private static <T> List<T> immutableRequired(
        List<T> values,
        String field
    ) {
        Objects.requireNonNull(values, field);
        if (values.isEmpty() || values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return List.copyOf(values);
    }

    private static <T> List<T> immutableOptional(
        List<T> values,
        String field
    ) {
        Objects.requireNonNull(values, field);
        if (values.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return List.copyOf(values);
    }

    private static List<String> boundedTexts(
        List<String> values,
        String field,
        int maximumItems,
        int maximumLength
    ) {
        List<String> immutable = immutableRequired(values, field);
        if (immutable.size() > maximumItems) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        List<String> normalized = immutable.stream()
            .map(value -> required(value, field, maximumLength))
            .toList();
        requireDistinct(normalized, field);
        return normalized;
    }

    private static <T> void requireDistinct(List<T> values, String label) {
        if (new HashSet<>(values).size() != values.size()) {
            throw new IllegalArgumentException(label + " must be distinct");
        }
    }

    private static <T> void requireExactEnums(
        List<T> values,
        Set<T> expected,
        String label
    ) {
        requireDistinct(values, label);
        if (values.size() != expected.size()
            || !new HashSet<>(values).equals(expected)) {
            throw new IllegalArgumentException(
                label + " must cover the exact enum"
            );
        }
    }

    private static String machineCode(String value, String field) {
        String normalized = required(value, field, 100);
        if (!normalized.matches("[A-Z][A-Z0-9_]{0,99}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String ruleCode(String value) {
        String normalized = required(value, "ruleCode", 160);
        if (!normalized.matches("[A-Z][A-Z0-9_]{0,159}")) {
            throw new IllegalArgumentException(
                "Evaluator rule code is invalid"
            );
        }
        return normalized;
    }

    private static String required(String value, String field, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value;
    }

    private static String optional(String value, String field, int maximum) {
        String normalized = value == null ? "" : value;
        if (normalized.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static final class CatalogHolder {
        private static final ProfileCatalog CATALOG = createCatalog();
        private static final ConfigurableProfileForm RECOMMENDED_PRESET =
            createRecommendedPreset();

        private CatalogHolder() {
        }
    }
}
