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
    public static final String LOCALE = "ru-RU";
    public static final String REFERENCE_EDIT_PERMISSION = "PUSH_QUALITY_DICTIONARY_EDIT";

    private static final Set<ContextFieldCode> DEFAULTABLE_CONTEXT_FIELDS =
        Set.of(
            ContextFieldCode.MESSAGE_TYPE,
            ContextFieldCode.CAMPAIGN_TYPE,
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
        CAMPAIGN_TYPE,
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

    public enum ConfigurableCampaignType {
        PROMO,
        SERVICE,
        WINBACK
    }

    public enum ConfigurableProfileLocale {
        RU_RU("ru-RU");

        private final String wireValue;

        ConfigurableProfileLocale(String wireValue) {
            this.wireValue = wireValue;
        }

        @JsonValue
        public String wireValue() {
            return wireValue;
        }

        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        public static ConfigurableProfileLocale fromWireValue(String value) {
            if (RU_RU.wireValue.equals(value)) {
                return RU_RU;
            }
            throw new IllegalArgumentException(
                "The profile supports exact locale ru-RU"
            );
        }
    }

    public enum ConfigurablePushPlatform {
        ANDROID,
        IOS,
        WEB
    }

    public enum ConfigurablePushProvider {
        FCM,
        APNS,
        HUAWEI
    }

    public enum ConditionOperator {
        EQUALS,
        IN
    }

    public record ConfigurableProfileScope(
        List<ConfigurableCampaignType> campaignTypes,
        List<ConfigurableProfileLocale> locales,
        List<ConfigurablePushPlatform> platforms,
        List<ConfigurablePushProvider> providers
    ) implements StrictJsonInput {

        public ConfigurableProfileScope {
            campaignTypes = immutableRequired(
                campaignTypes,
                "campaignTypes"
            );
            locales = immutableRequired(locales, "locales");
            platforms = immutableRequired(platforms, "platforms");
            providers = immutableRequired(providers, "providers");
            requireDistinct(campaignTypes, "campaign types");
            requireDistinct(locales, "locales");
            requireDistinct(platforms, "platforms");
            requireDistinct(providers, "providers");
            if (!locales.equals(List.of(ConfigurableProfileLocale.RU_RU))) {
                throw new IllegalArgumentException(
                    "The profile supports exact locale ru-RU"
                );
            }
        }
    }

    public record ConfigurableContentAllowances(
        boolean emojiAllowed,
        boolean discountsAllowed,
        boolean freeDeliveryAllowed,
        boolean limitedUrgencyAllowed
    ) implements StrictJsonInput {
    }

    /**
     * Exact evaluator version selected by a profile. The evaluator owns its
     * prompt, inputs, result contract and failure policy; the profile only pins
     * an immutable version.
     */
    public record EvaluatorSelection(
        String evaluatorCode,
        UUID evaluatorVersionId,
        Map<ReferenceType, UUID> referenceBindings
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
        }

        public EvaluatorSelection(
            String evaluatorCode,
            UUID evaluatorVersionId
        ) {
            this(evaluatorCode, evaluatorVersionId, Map.of());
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
        ConfigurableProfileScope scope,
        ConfigurableContentAllowances allowances,
        List<EvaluatorSelection> evaluatorBindings,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        PushNumericScoringContracts.ScoreFormulaDefinition scoreFormula
    ) implements StrictJsonInput {

        public ConfigurableProfileForm(
            String schemaVersion,
            String name,
            String description,
            ConfigurablePresetCode preset,
            ConfigurableProfileScope scope,
            ConfigurableContentAllowances allowances,
            List<EvaluatorSelection> evaluatorBindings
        ) {
            this(
                schemaVersion,
                name,
                description,
                preset,
                scope,
                allowances,
                evaluatorBindings,
                null
            );
        }

        public ConfigurableProfileForm {
            schemaVersion = required(
                schemaVersion,
                "schemaVersion",
                80
            );
            if (!PROFILE_SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                    "ConfigurableProfileForm requires the exact schema"
                );
            }
            name = required(name, "name", 160);
            description = optional(description, "description", 1_000);
            preset = Objects.requireNonNull(preset, "preset");
            scope = Objects.requireNonNull(scope, "scope");
            allowances = Objects.requireNonNull(allowances, "allowances");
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
            if (scoreFormula != null) {
                List<EvaluatorSelection> exactBindings = evaluatorBindings;
                Set<String> selectedCodes = exactBindings.stream()
                    .map(EvaluatorSelection::evaluatorCode)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
                Set<String> formulaCodes = scoreFormula.evaluatorWeights()
                    .stream()
                    .map(PushNumericScoringContracts.EvaluatorWeight
                        ::evaluatorCode)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
                boolean exactVersions = scoreFormula.evaluatorWeights()
                    .stream()
                    .allMatch(weight -> exactBindings.stream().anyMatch(
                        selection -> selection.evaluatorCode().equals(
                            weight.evaluatorCode()
                        ) && selection.evaluatorVersionId().equals(
                            weight.evaluatorVersionId()
                        )
                    ));
                if (!selectedCodes.equals(formulaCodes) || !exactVersions) {
                    throw new IllegalArgumentException(
                        "score formula must cover exact selected evaluator versions"
                    );
                }
            }
        }
    }

    public record ProfileCatalog(
        String contractVersion,
        String catalogVersion,
        String formSchemaVersion,
        String profileSchemaVersion,
        String locale,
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
            locale = required(locale, "locale", 35);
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
            LOCALE,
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
            new ConfigurableProfileScope(
                List.of(
                    ConfigurableCampaignType.PROMO,
                    ConfigurableCampaignType.SERVICE,
                    ConfigurableCampaignType.WINBACK
                ),
                List.of(ConfigurableProfileLocale.RU_RU),
                List.of(ConfigurablePushPlatform.values()),
                List.of(ConfigurablePushProvider.values())
            ),
            new ConfigurableContentAllowances(
                true,
                true,
                true,
                false
            ),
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
