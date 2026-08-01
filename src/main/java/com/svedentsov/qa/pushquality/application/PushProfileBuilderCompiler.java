package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.AiMode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.BuilderCatalog;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CatalogOption;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckDefinition;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CompiledProfile;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ContentAllowances;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.DecisionPolicy;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.NumberRange;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PresetDefinition;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfilePromptSnapshot;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ProfileScope;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.Reaction;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ScopeCatalog;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.Strictness;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.ValidationIssue;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.FORM_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.PROFILE_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.SAFETY_ENVELOPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.UI_CONTRACT_VERSION;

/**
 * The only component allowed to turn the typed builder form into a canonical
 * profile fingerprint. It also owns server-side labels and allowed values.
 */
@Component
public final class PushProfileBuilderCompiler {

    private static final Set<String> CAMPAIGN_TYPES = Set.of(
            "PROMO",
            "WINBACK",
            "SERVICE"
    );
    private static final Set<String> LOCALES = Set.of(
            "ru-RU",
            "kk-KZ",
            "en-US"
    );
    private static final Set<String> PLATFORMS = Set.of(
            "ANDROID",
            "IOS",
            "WEB"
    );
    private static final Set<String> PROVIDERS = Set.of(
            "FCM",
            "APNS",
            "HUAWEI"
    );

    private final ObjectMapper canonicalMapper;
    private final BuilderCatalog catalog;

    public PushProfileBuilderCompiler(ObjectMapper objectMapper) {
        canonicalMapper = objectMapper.copy()
                .configure(
                        MapperFeature.SORT_PROPERTIES_ALPHABETICALLY,
                        true
                )
                .configure(
                        SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,
                        true
                );
        catalog = createCatalog();
    }

    public BuilderCatalog catalog() {
        return catalog;
    }

    public ProfileForm preset(PresetCode code) {
        return switch (code) {
            case RECOMMENDED -> form(
                    code,
                    "Новый профиль push-проверки",
                    "Сбалансированная проверка сообщений перед запуском кампании.",
                    List.of("PROMO"),
                    strictness(
                            Strictness.BALANCED,
                            Strictness.BALANCED,
                            Strictness.BALANCED,
                            Strictness.STRICT,
                            Strictness.CAREFUL
                    ),
                    weights(25, 20, 25, 20, 10),
                    70,
                    75
            );
            case PROMO -> form(
                    code,
                    "Контроль промо push",
                    "Усиленная проверка скидок, обещаний и срочности.",
                    List.of("PROMO"),
                    strictness(
                            Strictness.STRICT,
                            Strictness.BALANCED,
                            Strictness.STRICT,
                            Strictness.STRICT,
                            Strictness.BALANCED
                    ),
                    weights(30, 15, 30, 15, 10),
                    75,
                    80
            );
            case SERVICE -> form(
                    code,
                    "Сервисные push-уведомления",
                    "Проверка статусов заказа, доставки и безопасности аккаунта.",
                    List.of("SERVICE"),
                    strictness(
                            Strictness.CAREFUL,
                            Strictness.STRICT,
                            Strictness.BALANCED,
                            Strictness.STRICT,
                            Strictness.CAREFUL
                    ),
                    weights(15, 30, 15, 30, 10),
                    70,
                    75
            );
            case WINBACK -> form(
                    code,
                    "Возврат пользователя",
                    "Контроль давления в сообщениях для неактивных пользователей.",
                    List.of("WINBACK"),
                    strictness(
                            Strictness.BALANCED,
                            Strictness.BALANCED,
                            Strictness.STRICT,
                            Strictness.STRICT,
                            Strictness.BALANCED
                    ),
                    weights(20, 15, 35, 20, 10),
                    75,
                    80
            );
        };
    }

    public List<ValidationIssue> validate(ProfileForm form) {
        return validate(form, List.of());
    }

    public List<ValidationIssue> validate(
            ProfileForm form,
            List<ProfilePromptSnapshot> prompts
    ) {
        java.util.ArrayList<ValidationIssue> issues =
                new java.util.ArrayList<>();
        if (!FORM_SCHEMA_VERSION.equals(form.schemaVersion())) {
            issues.add(error(
                    "FORM_SCHEMA_UNSUPPORTED",
                    "schemaVersion",
                    "Эта версия формы больше не поддерживается.",
                    "Обновите страницу и повторите изменение."
            ));
        }
        if (form.name().isBlank()) {
            issues.add(error(
                    "PROFILE_NAME_REQUIRED",
                    "name",
                    "Укажите название профиля.",
                    "Введите понятное коллегам название."
            ));
        }
        requireValues(
                form.scope().campaignTypes(),
                CAMPAIGN_TYPES,
                "scope.campaignTypes",
                "Выберите хотя бы один тип кампании.",
                issues
        );
        requireValues(
                form.scope().locales(),
                LOCALES,
                "scope.locales",
                "Выберите хотя бы один язык.",
                issues
        );
        requireValues(
                form.scope().platforms(),
                PLATFORMS,
                "scope.platforms",
                "Выберите хотя бы одну платформу.",
                issues
        );
        requireValues(
                form.scope().providers(),
                PROVIDERS,
                "scope.providers",
                "Выберите хотя бы одного поставщика доставки.",
                issues
        );
        requireAllChecks(
                form.checkStrictness(),
                "checkStrictness",
                issues
        );
        requireAllChecks(
                form.decision().weights(),
                "decision.weights",
                issues
        );
        int total = form.decision().weights().values().stream()
                .mapToInt(Integer::intValue)
                .sum();
        form.decision().weights().forEach((type, value) -> {
            if (value < 0 || value > 100) {
                issues.add(error(
                        "WEIGHT_OUT_OF_RANGE",
                        "decision.weights." + type.name(),
                        "Вес проверки должен быть от 0 до 100%.",
                        "Укажите значение в разрешённом диапазоне."
                ));
            }
        });
        if (total != 100) {
            issues.add(error(
                    "WEIGHTS_MUST_TOTAL_100",
                    "decision.weights",
                    "Сумма весов должна быть равна 100%. Сейчас: "
                            + total + "%.",
                    "Измените веса пяти проверок так, чтобы сумма была 100%."
            ));
        }
        threshold(
                form.decision().rowThreshold(),
                "decision.rowThreshold",
                issues
        );
        threshold(
                form.decision().batchThreshold(),
                "decision.batchThreshold",
                issues
        );
        if (form.decision().batchThreshold()
                < form.decision().rowThreshold()) {
            issues.add(error(
                    "THRESHOLDS_NOT_MONOTONIC",
                    "decision.batchThreshold",
                    "Порог всего запуска не может быть ниже порога сообщения.",
                    "Поднимите общий порог или снизьте порог сообщения."
            ));
        }
        Strictness verifier = form.checkStrictness().get(
                CheckType.VERIFICATION
        );
        if (verifier == Strictness.CAREFUL) {
            issues.add(error(
                    "VERIFIER_REQUIRED",
                    "checkStrictness.VERIFICATION",
                    "Подтверждение замечаний нельзя ослабить до бережного режима.",
                    "Выберите сбалансированную или строгую проверку."
            ));
        }
        validatePrompts(prompts, issues);
        boolean calibrated = prompts.size() == CheckType.values().length
                && prompts.stream().allMatch(prompt ->
                prompt.qualityState()
                        == com.svedentsov.qa.pushquality.domain
                        .PushProfilePromptContracts.PromptQualityState
                        .CALIBRATED);
        if (form.decision().aiMode() == AiMode.DECISION && !calibrated) {
            issues.add(error(
                    "SEMANTIC_BUNDLE_NOT_CALIBRATED",
                    "decision.aiMode",
                    "AI-проверки пока доступны только как подсказки.",
                    "Сначала выполните полный контроль качества всех пяти проверок."
            ));
        }
        return List.copyOf(issues);
    }

    public CompiledProfile compile(
            ProfileForm form,
            List<ProfilePromptSnapshot> prompts
    ) {
        List<ValidationIssue> issues = validate(form, prompts);
        if (issues.stream().anyMatch(issue ->
                issue.severity() == IssueSeverity.ERROR)) {
            throw new IllegalArgumentException(
                    "Push profile cannot be compiled while validation fails"
            );
        }
        List<ProfilePromptSnapshot> orderedPrompts = prompts.stream()
                .sorted(java.util.Comparator.comparing(
                        ProfilePromptSnapshot::checkType
                ))
                .toList();

        Map<String, Object> platformProfile = new LinkedHashMap<>();
        platformProfile.put("catalogVersion", CATALOG_VERSION);
        platformProfile.put("profileSchemaVersion", PROFILE_SCHEMA_VERSION);
        platformProfile.put("presetCode", form.presetCode().name());
        platformProfile.put("scope", canonicalScope(form));

        Map<String, Object> brandPolicy = new LinkedHashMap<>();
        brandPolicy.put("allowances", form.allowances());

        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("checkStrictness", canonicalStrictness(form));
        rules.put("hardGates", List.of(
                "SECRET_SCAN_REQUIRED",
                "USER_IDENTIFIER_SCAN_REQUIRED",
                "PROVIDER_LIMIT_REQUIRED",
                "ABSTAIN_OR_INCOMPLETE_NEVER_PASS",
                "DETERMINISTIC_CONFIRMATION_REQUIRED",
                "VERIFIER_REQUIRED_FOR_DECISION",
                "REWRITE_AND_AUTO_APPLY_DISABLED"
        ));

        Map<String, Object> thresholds = canonicalDecision(form);

        Map<String, Object> modelCapabilityProfile =
                new LinkedHashMap<>();
        modelCapabilityProfile.put(
                "safetyEnvelopeVersion",
                SAFETY_ENVELOPE_VERSION
        );
        modelCapabilityProfile.put(
                "semanticTasks",
                orderedPrompts.stream()
                        .map(PushProfileBuilderCompiler::canonicalPrompt)
                        .toList()
        );

        Map<String, Object> calibrationPolicy = new LinkedHashMap<>();
        calibrationPolicy.put("requiredTaskCount", CheckType.values().length);
        calibrationPolicy.put("requiresExactBundle", true);
        calibrationPolicy.put(
                "requestedAiMode",
                form.decision().aiMode().name()
        );

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("profileSchemaVersion", PROFILE_SCHEMA_VERSION);
        canonical.put("platformProfile", platformProfile);
        canonical.put("brandPolicy", brandPolicy);
        canonical.put("rules", rules);
        canonical.put("thresholds", thresholds);
        canonical.put("modelCapabilityProfile", modelCapabilityProfile);
        canonical.put("calibrationPolicy", calibrationPolicy);
        return new CompiledProfile(
                platformProfile,
                brandPolicy,
                rules,
                thresholds,
                modelCapabilityProfile,
                calibrationPolicy,
                orderedPrompts,
                fingerprint(canonical)
        );
    }

    public String fingerprint(ProfileForm form) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("catalogVersion", CATALOG_VERSION);
        value.put("profileSchemaVersion", PROFILE_SCHEMA_VERSION);
        value.put("safetyEnvelopeVersion", SAFETY_ENVELOPE_VERSION);
        value.put("form", canonicalForm(form));
        try {
            byte[] canonical = canonicalMapper.writeValueAsBytes(value);
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(canonical)
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint Push profile builder form",
                    error
            );
        }
    }

    public String fingerprint(
            ProfileForm form,
            List<ProfilePromptSnapshot> prompts
    ) {
        return compile(form, prompts).configFingerprint();
    }

    public String requestFingerprint(
            String operation,
            java.util.UUID draftId,
            long revision
    ) {
        String value = operation + "\n" + draftId + "\n" + revision;
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            value.getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint Push profile request",
                    error
            );
        }
    }

    private static ProfileForm form(
            PresetCode preset,
            String name,
            String description,
            List<String> campaignTypes,
            Map<CheckType, Strictness> strictness,
            Map<CheckType, Integer> weights,
            int rowThreshold,
            int batchThreshold
    ) {
        return new ProfileForm(
                FORM_SCHEMA_VERSION,
                name,
                description,
                preset,
                new ProfileScope(
                        campaignTypes,
                        List.of("ru-RU"),
                        List.of("ANDROID", "IOS"),
                        List.of("FCM", "APNS")
                ),
                new ContentAllowances(true, true, true, true),
                strictness,
                new DecisionPolicy(
                        weights,
                        rowThreshold,
                        batchThreshold,
                        Reaction.REVIEW,
                        AiMode.ADVISORY
                )
        );
    }

    private static Map<CheckType, Strictness> strictness(
            Strictness claims,
            Strictness language,
            Strictness tone,
            Strictness verification,
            Strictness remediation
    ) {
        EnumMap<CheckType, Strictness> values =
                new EnumMap<>(CheckType.class);
        values.put(CheckType.CLAIMS, claims);
        values.put(CheckType.LANGUAGE, language);
        values.put(CheckType.TONE, tone);
        values.put(CheckType.VERIFICATION, verification);
        values.put(CheckType.REMEDIATION, remediation);
        return values;
    }

    private static Map<CheckType, Integer> weights(
            int claims,
            int language,
            int tone,
            int verification,
            int remediation
    ) {
        EnumMap<CheckType, Integer> values = new EnumMap<>(CheckType.class);
        values.put(CheckType.CLAIMS, claims);
        values.put(CheckType.LANGUAGE, language);
        values.put(CheckType.TONE, tone);
        values.put(CheckType.VERIFICATION, verification);
        values.put(CheckType.REMEDIATION, remediation);
        return values;
    }

    private static Map<String, Object> canonicalForm(ProfileForm form) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("allowances", form.allowances());
        canonical.put("checkStrictness", canonicalStrictness(form));
        canonical.put("decision", canonicalDecision(form));
        canonical.put("description", form.description());
        canonical.put("name", form.name());
        canonical.put("presetCode", form.presetCode().name());
        canonical.put("schemaVersion", form.schemaVersion());
        canonical.put("scope", canonicalScope(form));
        return canonical;
    }

    private static Map<String, Object> canonicalScope(ProfileForm form) {
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("campaignTypes", sorted(form.scope().campaignTypes()));
        scope.put("locales", sorted(form.scope().locales()));
        scope.put("platforms", sorted(form.scope().platforms()));
        scope.put("providers", sorted(form.scope().providers()));
        return scope;
    }

    private static Map<String, String> canonicalStrictness(ProfileForm form) {
        Map<String, String> checks = new LinkedHashMap<>();
        form.checkStrictness().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> checks.put(
                        entry.getKey().name(),
                        entry.getValue().name()
                ));
        return checks;
    }

    private static Map<String, Object> canonicalDecision(ProfileForm form) {
        Map<String, Integer> weights = new LinkedHashMap<>();
        form.decision().weights().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> weights.put(
                        entry.getKey().name(),
                        entry.getValue()
                ));
        Map<String, Object> decision = new LinkedHashMap<>();
        decision.put("aiMode", form.decision().aiMode().name());
        decision.put("batchThreshold", form.decision().batchThreshold());
        decision.put("reaction", form.decision().reaction().name());
        decision.put("rowThreshold", form.decision().rowThreshold());
        decision.put("weights", weights);
        return decision;
    }

    private static Map<String, Object> canonicalPrompt(
            ProfilePromptSnapshot prompt
    ) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("checkType", prompt.checkType().name());
        value.put("taskType", prompt.checkType().taskType());
        value.put("source", prompt.source().name());
        if (prompt.promptVersionId() != null) {
            value.put("promptVersionId", prompt.promptVersionId());
            value.put("promptVersion", prompt.promptVersion());
        } else {
            value.put("builtInVersion", prompt.builtInVersion());
        }
        value.put("promptDigest", prompt.promptDigest());
        value.put(
                "safetyEnvelopeVersion",
                prompt.protection().safetyEnvelopeVersion()
        );
        value.put("rubricVersion", prompt.protection().rubricVersion());
        value.put("rubricDigest", prompt.protection().rubricDigest());
        value.put(
                "outputSchemaVersion",
                prompt.protection().outputSchemaVersion()
        );
        value.put(
                "outputSchemaDigest",
                prompt.protection().outputSchemaDigest()
        );
        value.put(
                "modelBindingVersion",
                prompt.protection().modelBindingVersion()
        );
        return value;
    }

    private static void validatePrompts(
            List<ProfilePromptSnapshot> prompts,
            List<ValidationIssue> issues
    ) {
        java.util.EnumSet<CheckType> actual = java.util.EnumSet.noneOf(
                CheckType.class
        );
        for (ProfilePromptSnapshot prompt : prompts) {
            if (!actual.add(prompt.checkType())) {
                issues.add(error(
                        "PROMPT_BINDING_DUPLICATE",
                        "prompts." + prompt.checkType().name(),
                        "Одна проверка связана с несколькими версиями промпта.",
                        "Обновите страницу и повторите сохранение."
                ));
            }
        }
        if (actual.size() != CheckType.values().length) {
            issues.add(error(
                    "PROMPT_BINDINGS_INCOMPLETE",
                    "prompts",
                    "Для профиля должны быть определены все пять AI-инструкций.",
                    "Восстановите отсутствующую инструкцию платформы."
            ));
        }
    }

    private String fingerprint(Map<String, Object> value) {
        try {
            byte[] canonical = canonicalMapper.writeValueAsBytes(value);
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(canonical)
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not fingerprint compiled Push profile",
                    error
            );
        }
    }

    private static List<String> sorted(List<String> values) {
        return values.stream().sorted().toList();
    }

    private static <T> void requireAllChecks(
            Map<CheckType, T> values,
            String path,
            List<ValidationIssue> issues
    ) {
        for (CheckType type : CheckType.values()) {
            if (!values.containsKey(type)) {
                issues.add(error(
                        "CHECK_CONFIGURATION_REQUIRED",
                        path + "." + type.name(),
                        "Для каждой из пяти проверок нужна настройка.",
                        "Заполните настройку «" + type.name() + "»."
                ));
            }
        }
        if (values.size() != CheckType.values().length) {
            issues.add(error(
                    "UNKNOWN_CHECK_CONFIGURATION",
                    path,
                    "В форме найдена неизвестная настройка проверки.",
                    "Обновите страницу и повторите изменение."
            ));
        }
    }

    private static void requireValues(
            List<String> values,
            Set<String> allowed,
            String path,
            String emptyMessage,
            List<ValidationIssue> issues
    ) {
        if (values.isEmpty()) {
            issues.add(error(
                    "SCOPE_VALUE_REQUIRED",
                    path,
                    emptyMessage,
                    "Выберите хотя бы один вариант из списка."
            ));
        }
        values.stream()
                .filter(value -> !allowed.contains(value))
                .sorted(Comparator.naturalOrder())
                .forEach(value -> issues.add(error(
                        "SCOPE_VALUE_UNKNOWN",
                        path,
                        "Значение «" + value + "» больше не поддерживается.",
                        "Выберите значение из актуального списка."
                )));
    }

    private static void threshold(
            int value,
            String path,
            List<ValidationIssue> issues
    ) {
        if (value < 0 || value > 100) {
            issues.add(error(
                    "THRESHOLD_OUT_OF_RANGE",
                    path,
                    "Порог должен быть от 0 до 100%.",
                    "Укажите значение в разрешённом диапазоне."
            ));
        }
    }

    private static ValidationIssue error(
            String code,
            String path,
            String message,
            String correction
    ) {
        return new ValidationIssue(
                IssueSeverity.ERROR,
                code,
                path,
                message,
                correction
        );
    }

    private static BuilderCatalog createCatalog() {
        return new BuilderCatalog(
                UI_CONTRACT_VERSION,
                CATALOG_VERSION,
                FORM_SCHEMA_VERSION,
                PROFILE_SCHEMA_VERSION,
                SAFETY_ENVELOPE_VERSION,
                List.of(
                        new PresetDefinition(
                                PresetCode.RECOMMENDED,
                                "Рекомендуемый",
                                "Сбалансированная проверка для большинства push-кампаний.",
                                "Все пять проверок работают с безопасными средними настройками.",
                                "Спорные обещания и давление попадут на ручную проверку."
                        ),
                        new PresetDefinition(
                                PresetCode.PROMO,
                                "Промо",
                                "Больше внимания скидкам, обещаниям и срочности.",
                                "Строже оцениваются выгода, сроки и срочные призывы.",
                                "Сообщения со скидками будут проверяться чаще."
                        ),
                        new PresetDefinition(
                                PresetCode.SERVICE,
                                "Сервисный",
                                "Для статусов заказа и обязательных уведомлений.",
                                "Усилена проверка понятности и требуемого действия.",
                                "Неясные сервисные инструкции попадут на проверку."
                        ),
                        new PresetDefinition(
                                PresetCode.WINBACK,
                                "Возврат пользователя",
                                "Контролирует давление и манипулятивные формулировки.",
                                "Строже оценивается эмоциональное давление.",
                                "Угрозы потери выгоды будут проверяться чаще."
                        )
                ),
                scopeCatalog(),
                checkDefinitions(),
                new NumberRange(0, 100, 5),
                new NumberRange(0, 100, 1),
                List.of(
                        option("CAREFUL", "Бережно", "Меньше спорных срабатываний."),
                        option("BALANCED", "Сбалансированно", "Подходит для большинства сообщений."),
                        option("STRICT", "Строго", "Больше сообщений попадёт на проверку.")
                ),
                List.of(
                        option("SHOW", "Показать", "Только показать замечания."),
                        option("REVIEW", "На проверку", "Передать спорные сообщения человеку."),
                        option("TIGHTEN", "Ужесточить", "Усилить итоговую реакцию на замечания.")
                ),
                List.of(
                        option("ADVISORY", "Только подсказки", "AI не меняет итоговое решение."),
                        option("DECISION", "Учитывать в решении", "Доступно после полного контроля качества.")
                ),
                List.of(
                        "{{title}}",
                        "{{description}}",
                        "{{locale}}",
                        "{{campaign_type}}"
                )
        );
    }

    private static ScopeCatalog scopeCatalog() {
        return new ScopeCatalog(
                List.of(
                        option("PROMO", "Промо", "Рекламные предложения."),
                        option("WINBACK", "Возврат пользователя", "Сообщения неактивным пользователям."),
                        option("SERVICE", "Сервисное", "Статусы и обязательные уведомления.")
                ),
                List.of(
                        option("ru-RU", "Русский", "Русский язык."),
                        option("kk-KZ", "Казахский", "Казахский язык."),
                        option("en-US", "Английский", "Английский язык.")
                ),
                List.of(
                        option("ANDROID", "Android", "Приложение Android."),
                        option("IOS", "iOS", "Приложение iOS."),
                        option("WEB", "Web", "Веб-уведомления.")
                ),
                List.of(
                        option("FCM", "FCM", "Firebase Cloud Messaging."),
                        option("APNS", "APNS", "Apple Push Notification service."),
                        option("HUAWEI", "Huawei Push Kit", "Доставка на устройства Huawei.")
                )
        );
    }

    private static List<CheckDefinition> checkDefinitions() {
        return List.of(
                check(
                        CheckType.CLAIMS,
                        "Факты и обещания",
                        "Находит скидки, сроки, выгоду и другие обещания.",
                        "«Скидка 30% только сегодня» — обещание скидки и срока.",
                        "Проверять заметные обещания и передавать спорные человеку.",
                        false
                ),
                check(
                        CheckType.LANGUAGE,
                        "Понятность текста",
                        "Проверяет ясность и связь заголовка с сообщением.",
                        "«Это уже здесь» — непонятно, о чём говорится.",
                        "Требовать ясного действия и непротиворечивого заголовка.",
                        false
                ),
                check(
                        CheckType.TONE,
                        "Давление и срочность",
                        "Замечает давление, запугивание и ложную срочность.",
                        "«Последний шанс, иначе потеряете всё» — сильное давление.",
                        "Допускать только ограниченную подтверждённую срочность.",
                        false
                ),
                check(
                        CheckType.VERIFICATION,
                        "Подтверждение замечаний",
                        "Перепроверяет неоднозначные AI-замечания.",
                        "Сомнительное замечание подтверждается или уходит человеку.",
                        "Всегда подтверждать замечания, влияющие на итог.",
                        true
                ),
                check(
                        CheckType.REMEDIATION,
                        "Советы по исправлению",
                        "Предлагает безопасную категорию исправления.",
                        "Неподтверждённая скидка — проверить источник предложения.",
                        "Не переписывать сообщение автоматически.",
                        false
                )
        );
    }

    private static CheckDefinition check(
            CheckType type,
            String label,
            String description,
            String example,
            String recommended,
            boolean protectedSetting
    ) {
        return new CheckDefinition(
                type,
                type.taskType(),
                label,
                description,
                example,
                recommended,
                protectedSetting
        );
    }

    private static CatalogOption option(
            String code,
            String label,
            String description
    ) {
        return new CatalogOption(code, label, description);
    }
}
