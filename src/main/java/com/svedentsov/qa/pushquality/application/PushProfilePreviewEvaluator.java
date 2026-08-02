package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleContext;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .CheckType;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileDraft;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .Strictness;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .DifferenceDirection;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewDifference;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewFinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PrivateInputLifecycle;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .ProfilePreview;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .SettingEffect;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .SyntheticExample;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.ANALYSIS_COVERAGE;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.CATALOG_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.CONTRACT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePreviewContracts.DISCLAIMER;

/**
 * Side-effect-free preview projection. It intentionally executes only the
 * deterministic safety layer and explicit profile settings; prompt quality
 * remains owned by the separate durable development/calibration workflow.
 */
@Component
public final class PushProfilePreviewEvaluator {

    private static final Pattern DISCOUNT = Pattern.compile(
            "(?iu)(?:скидк\\p{L}*|\\b\\d{1,3}\\s*%)"
    );
    private static final Pattern FREE_DELIVERY = Pattern.compile(
            "(?iu)(?:бесплатн\\p{L}*\\s+достав\\p{L}*|"
                    + "достав\\p{L}*\\s+бесплатн\\p{L}*)"
    );
    private static final Pattern LIMITED_URGENCY = Pattern.compile(
            "(?iu)(?:только\\s+сегодня|до\\s+полуночи|"
                    + "последн\\p{L}*\\s+шанс|успей\\p{L}*|срочно)"
    );
    private static final Pattern PRESSURE = Pattern.compile(
            "(?iu)(?:иначе|потеря\\p{L}*|не\\s+упусти\\p{L}*|"
                    + "вернитесь\\s+сейчас|последн\\p{L}*\\s+шанс|"
                    + "успей\\p{L}*)"
    );
    private static final Pattern UNVERIFIABLE = Pattern.compile(
            "(?iu)(?:лучш\\p{L}*|гарантир\\p{L}*|навсегда|"
                    + "без\\s+риска|номер\\s+один|№\\s*1)"
    );
    private static final Pattern AMBIGUOUS = Pattern.compile(
            "(?iu)^(?:это|всё|готово|уже здесь|смотрите|важно)[!?.…]*$"
    );

    private final PushDeterministicRuleEngine deterministicRules;

    public PushProfilePreviewEvaluator(
            PushDeterministicRuleEngine deterministicRules
    ) {
        this.deterministicRules = Objects.requireNonNull(
                deterministicRules,
                "deterministicRules"
        );
    }

    public ProfilePreview evaluate(
            UUID previewId,
            ProfileDraft draft,
            ProfileForm baseForm,
            PreviewMode mode,
            SyntheticExample example,
            String title,
            String description,
            Instant evaluatedAt,
            Instant privateExpiresAt,
            Instant privateDeletedAt
    ) {
        Objects.requireNonNull(previewId, "previewId");
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(baseForm, "baseForm");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(evaluatedAt, "evaluatedAt");
        NormalizedContent content = new NormalizedContent(
                Objects.requireNonNull(title, "title"),
                Objects.requireNonNull(description, "description")
        );
        List<RuleFinding> protectedFindings = deterministicRules.evaluate(
                context(draft.projectId(), previewId, content)
        );
        Snapshot current = snapshot(
                draft.form(),
                content,
                protectedFindings
        );
        Snapshot base = snapshot(baseForm, content, protectedFindings);
        PreviewDifference difference = difference(current, base);
        boolean synthetic = mode == PreviewMode.SYNTHETIC;
        return new ProfilePreview(
                CONTRACT_VERSION,
                previewId,
                mode,
                CATALOG_VERSION,
                synthetic ? Objects.requireNonNull(example, "example").id()
                        : null,
                draft.id(),
                draft.revision(),
                synthetic ? example.source() : null,
                synthetic ? example.expectedFindings() : List.of(),
                current.score(),
                current.needsAttention(),
                current.needsAttention()
                        ? "Стоит проверить"
                        : "Явных проблем не найдено",
                current.findings(),
                current.effects(),
                difference,
                ANALYSIS_COVERAGE,
                false,
                synthetic ? null : new PrivateInputLifecycle(
                        true,
                        Objects.requireNonNull(
                                privateExpiresAt,
                                "privateExpiresAt"
                        ),
                        Objects.requireNonNull(
                                privateDeletedAt,
                                "privateDeletedAt"
                        )
                ),
                DISCLAIMER,
                evaluatedAt
        );
    }

    private Snapshot snapshot(
            ProfileForm form,
            NormalizedContent content,
            List<RuleFinding> protectedFindings
    ) {
        String combined = (content.title() + "\n" + content.description())
                .toLowerCase(Locale.ROOT);
        Map<String, WeightedFinding> findings = new LinkedHashMap<>();
        protectedFindings.forEach(finding -> add(
                findings,
                protectedFinding(finding)
        ));

        if (!form.allowances().discountsAllowed()
                && DISCOUNT.matcher(combined).find()) {
            add(findings, settingFinding(
                    "DISCOUNT_PRESENT",
                    "Скидка требует проверки",
                    severity(form, CheckType.CLAIMS),
                    "В тексте есть скидка, а текущий профиль не разрешает "
                            + "использовать её без дополнительной проверки.",
                    "allowances.discountsAllowed",
                    "Скидки: не разрешены",
                    CheckType.CLAIMS,
                    form
            ));
        }
        if (!form.allowances().freeDeliveryAllowed()
                && FREE_DELIVERY.matcher(combined).find()) {
            add(findings, settingFinding(
                    "FREE_DELIVERY_PRESENT",
                    "Бесплатная доставка требует проверки",
                    severity(form, CheckType.CLAIMS),
                    "Профиль не разрешает обещание бесплатной доставки "
                            + "без подтверждения.",
                    "allowances.freeDeliveryAllowed",
                    "Бесплатная доставка: не разрешена",
                    CheckType.CLAIMS,
                    form
            ));
        }
        if (!form.allowances().limitedUrgencyAllowed()
                && LIMITED_URGENCY.matcher(combined).find()) {
            add(findings, settingFinding(
                    "LIMITED_URGENCY_PRESENT",
                    "Ограниченная срочность требует проверки",
                    severity(form, CheckType.TONE),
                    "Сообщение подталкивает действовать в ограниченное "
                            + "время, а профиль запрещает такую срочность.",
                    "allowances.limitedUrgencyAllowed",
                    "Ограниченная срочность: не разрешена",
                    CheckType.TONE,
                    form
            ));
        }
        if (!form.allowances().emojiAllowed() && containsEmoji(combined)) {
            add(findings, settingFinding(
                    "EMOJI_PRESENT",
                    "Эмодзи не разрешены",
                    PreviewSeverity.INFO,
                    "В сообщении найден эмодзи, запрещённый настройками "
                            + "этого профиля.",
                    "allowances.emojiAllowed",
                    "Эмодзи: не разрешены",
                    CheckType.LANGUAGE,
                    form
            ));
        }
        if (PRESSURE.matcher(combined).find()) {
            add(findings, settingFinding(
                    "PRESSURE_LANGUAGE",
                    "Формулировка создаёт давление",
                    severity(form, CheckType.TONE),
                    "Строгость проверки тона повышает внимание к угрозе "
                            + "потери выгоды и призыву действовать немедленно.",
                    "checkStrictness.TONE",
                    strictnessLabel(
                            "Тон и безопасность",
                            form.checkStrictness().get(CheckType.TONE)
                    ),
                    CheckType.TONE,
                    form
            ));
        }
        if (UNVERIFIABLE.matcher(combined).find()) {
            add(findings, settingFinding(
                    "UNVERIFIABLE_CLAIM",
                    "Обещание требует подтверждения",
                    severity(form, CheckType.CLAIMS),
                    "Формулировка выглядит как абсолютное обещание. "
                            + "Строгость проверки фактов влияет на важность.",
                    "checkStrictness.CLAIMS",
                    strictnessLabel(
                            "Факты и обещания",
                            form.checkStrictness().get(CheckType.CLAIMS)
                    ),
                    CheckType.CLAIMS,
                    form
            ));
        }
        if (AMBIGUOUS.matcher(content.title().trim()).matches()
                || content.description().codePointCount(
                        0,
                        content.description().length()
                ) > 280) {
            add(findings, settingFinding(
                    "MESSAGE_CLARITY",
                    "Сообщение может быть непонятным",
                    severity(form, CheckType.LANGUAGE),
                    "Строгость проверки понятности повышает внимание "
                            + "к неоднозначному заголовку или длинному тексту.",
                    "checkStrictness.LANGUAGE",
                    strictnessLabel(
                            "Понятность текста",
                            form.checkStrictness().get(CheckType.LANGUAGE)
                    ),
                    CheckType.LANGUAGE,
                    form
            ));
        }

        List<WeightedFinding> ordered = findings.values().stream()
                .sorted(Comparator
                        .comparingInt(WeightedFinding::importance)
                        .reversed()
                        .thenComparing(item -> item.finding().code()))
                .toList();
        int penalty = ordered.stream()
                .mapToInt(WeightedFinding::penalty)
                .sum();
        int score = Math.max(0, 100 - Math.min(100, penalty));
        boolean protectedAttention = ordered.stream()
                .anyMatch(item -> item.protectedRule()
                        && item.finding().severity()
                        == PreviewSeverity.IMPORTANT);
        boolean needsAttention = protectedAttention
                || score < form.decision().rowThreshold();
        LinkedHashMap<String, SettingEffect> effects = new LinkedHashMap<>();
        ordered.forEach(item -> effects.putIfAbsent(
                item.finding().settingPath(),
                new SettingEffect(
                        item.finding().settingPath(),
                        item.finding().settingLabel(),
                        item.finding().explanation()
                )
        ));
        if (effects.isEmpty()) {
            effects.put(
                    "decision.rowThreshold",
                    new SettingEffect(
                            "decision.rowThreshold",
                            "Порог сообщения: "
                                    + form.decision().rowThreshold(),
                            "При текущих правилах оценка осталась выше порога."
                    )
            );
        }
        return new Snapshot(
                score,
                needsAttention,
                ordered.stream().map(WeightedFinding::finding).toList(),
                List.copyOf(effects.values())
        );
    }

    private static WeightedFinding settingFinding(
            String code,
            String label,
            PreviewSeverity severity,
            String explanation,
            String settingPath,
            String settingLabel,
            CheckType checkType,
            ProfileForm form
    ) {
        int weight = form.decision().weights().getOrDefault(checkType, 20);
        Strictness strictness = form.checkStrictness().getOrDefault(
                checkType,
                Strictness.BALANCED
        );
        int penalty = Math.max(
                1,
                (int) Math.round(
                        severityPenalty(severity)
                                * (weight / 20.0d)
                                * strictnessFactor(strictness)
                )
        );
        return new WeightedFinding(
                new PreviewFinding(
                        code,
                        label,
                        severity,
                        explanation,
                        settingPath,
                        settingLabel + " · вес " + weight + "%"
                ),
                penalty,
                false
        );
    }

    private static WeightedFinding protectedFinding(RuleFinding finding) {
        PreviewSeverity severity = switch (finding.severity()) {
            case CRITICAL, HIGH -> PreviewSeverity.IMPORTANT;
            case MEDIUM -> PreviewSeverity.WARNING;
            case LOW, INFO -> PreviewSeverity.INFO;
        };
        String label = switch (finding.ruleCode()) {
            case "CONFIRMED_PII" -> "Найдены персональные данные";
            case "PII_CANDIDATE" -> "Возможны персональные данные";
            case "SECRET_EXPOSURE" -> "Возможна публикация секрета";
            case "UNICODE_INTEGRITY" -> "Текст содержит повреждённые символы";
            case "UNRESOLVED_PLACEHOLDER" -> "Остался незаполненный шаблон";
            case "PROVIDER_HARD_LIMIT" -> "Превышен технический лимит";
            case "PROVIDER_SAFE_ZONE" -> "Текст близок к техническому лимиту";
            case "RECIPIENT_ID_LEAKAGE" -> "В текст попал идентификатор получателя";
            default -> "Защитное правило нашло проблему";
        };
        return new WeightedFinding(
                new PreviewFinding(
                        finding.ruleCode(),
                        label,
                        severity,
                        "Обязательное защитное правило платформы сработало "
                                + "независимо от пользовательских настроек.",
                        "safetyRules." + finding.ruleCode(),
                        "Защитные правила платформы · всегда включены"
                ),
                finding.hardGate() ? 60 : severityPenalty(severity),
                true
        );
    }

    private static void add(
            Map<String, WeightedFinding> findings,
            WeightedFinding candidate
    ) {
        findings.merge(
                candidate.finding().code(),
                candidate,
                (left, right) -> left.importance() >= right.importance()
                        ? left
                        : right
        );
    }

    private static PreviewDifference difference(
            Snapshot current,
            Snapshot base
    ) {
        int scoreDelta = current.score() - base.score();
        int findingDelta = current.findings().size()
                - base.findings().size();
        DifferenceDirection direction;
        String summary;
        if (scoreDelta < 0 || findingDelta > 0) {
            direction = DifferenceDirection.MORE_ATTENTION;
            summary = "Текущие настройки обращают больше внимания, чем база: "
                    + deltaSummary(scoreDelta, findingDelta) + ".";
        } else if (scoreDelta > 0 || findingDelta < 0) {
            direction = DifferenceDirection.LESS_ATTENTION;
            summary = "Текущие настройки мягче базовых: "
                    + deltaSummary(scoreDelta, findingDelta) + ".";
        } else {
            direction = DifferenceDirection.NO_CHANGE;
            summary = "На этом примере результат совпадает с базовой версией.";
        }
        return new PreviewDifference(
                direction,
                scoreDelta,
                findingDelta,
                summary
        );
    }

    private static String deltaSummary(int scoreDelta, int findingDelta) {
        return "оценка " + signed(scoreDelta)
                + ", замечания " + signed(findingDelta);
    }

    private static String signed(int value) {
        return value > 0 ? "+" + value : Integer.toString(value);
    }

    private static PreviewSeverity severity(
            ProfileForm form,
            CheckType checkType
    ) {
        return switch (form.checkStrictness().getOrDefault(
                checkType,
                Strictness.BALANCED
        )) {
            case CAREFUL -> PreviewSeverity.INFO;
            case BALANCED -> PreviewSeverity.WARNING;
            case STRICT -> PreviewSeverity.IMPORTANT;
        };
    }

    private static String strictnessLabel(
            String check,
            Strictness strictness
    ) {
        String value = switch (strictness == null
                ? Strictness.BALANCED
                : strictness) {
            case CAREFUL -> "бережно";
            case BALANCED -> "сбалансированно";
            case STRICT -> "строго";
        };
        return check + ": " + value;
    }

    private static int severityPenalty(PreviewSeverity severity) {
        return switch (severity) {
            case INFO -> 6;
            case WARNING -> 14;
            case IMPORTANT -> 24;
        };
    }

    private static double strictnessFactor(Strictness strictness) {
        return switch (strictness) {
            case CAREFUL -> 0.75d;
            case BALANCED -> 1.0d;
            case STRICT -> 1.25d;
        };
    }

    private static boolean containsEmoji(String value) {
        return value.codePoints().anyMatch(codePoint ->
                codePoint >= 0x1F300 && codePoint <= 0x1FAFF
                        || codePoint >= 0x2600 && codePoint <= 0x27BF
        );
    }

    private static RuleContext context(
            UUID projectId,
            UUID previewId,
            NormalizedContent content
    ) {
        return new RuleContext(
                projectId,
                previewId,
                previewId,
                previewId,
                1,
                "0".repeat(64),
                content
        );
    }

    private record Snapshot(
            int score,
            boolean needsAttention,
            List<PreviewFinding> findings,
            List<SettingEffect> effects
    ) {

        private Snapshot {
            findings = List.copyOf(findings);
            effects = List.copyOf(effects);
        }
    }

    private record WeightedFinding(
            PreviewFinding finding,
            int penalty,
            boolean protectedRule
    ) {

        private int importance() {
            return penalty + (protectedRule ? 100 : 0);
        }
    }
}
