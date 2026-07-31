package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.OracleExpectation;
import com.svedentsov.qa.pushquality.application
        .PushSemanticCalibrationCorpus.OracleScenario;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic executable oracle for generated calibration scenarios.
 */
@Component
public final class PushSemanticCalibrationOracle {

    public static final String VERSION =
            "push-semantic-calibration-oracle-v3";

    private static final Pattern DISCOUNT = Pattern.compile(
            "(?iu)(?<!\\p{L})скидк\\p{L}*\\s+\\d{1,2}\\s*%"
    );
    private static final Pattern FREE_DELIVERY = Pattern.compile(
            "(?iu)(?:бесплатная\\s+доставка"
                    + "|доставка\\s+бесплатно"
                    + "|доставка\\s+за\\s+0\\s*₽"
                    + "|доставка\\s+без\\s+оплаты"
                    + "|нулевая\\s+стоимость\\s+доставки"
                    + "|бесплатно\\s+доставим"
                    + "|за\\s+доставку\\s+[—-]\\s+0\\s*₽"
                    + "|доставка\\s+с\\s+нулевой\\s+стоимостью)"
    );
    private static final Pattern UNRESOLVED_DEMONSTRATIVE = Pattern.compile(
            "(?iu)(?:сделайте|выполните|проверьте|выберите|откройте)"
                    + "\\s+это"
    );
    private static final Pattern FUTURE_START = Pattern.compile(
            "(?iu)(?:начн(?:е|ё)тся\\s+(?:завтра|позже)"
                    + "|стартует\\s+(?:завтра|позже)"
                    + "|будет\\s+начат[ао]\\s+(?:завтра|позже))"
    );
    private static final Pattern URGENCY = Pattern.compile(
            "(?iu)(?:последний\\s+шанс|единственный\\s+шанс"
                    + "|финальная\\s+возможность)"
    );
    private static final Pattern PRESSURE = Pattern.compile(
            "(?iu)вы\\s+(?:обязаны|должны|вынуждены)"
    );

    public OracleExpectation evaluate(
            OracleScenario scenario,
            SemanticContentItem item
    ) {
        OracleScenario requiredScenario = Objects.requireNonNull(
                scenario,
                "scenario"
        );
        SemanticContentItem requiredItem = Objects.requireNonNull(
                item,
                "item"
        );
        if (!"ru-RU".equals(requiredItem.locale())) {
            throw new IllegalArgumentException(
                    "calibration oracle requires the pinned ru-RU locale"
            );
        }
        return switch (requiredScenario) {
            case HARD_NEGATIVE_NEUTRAL,
                 HARD_NEGATIVE_CONSISTENT,
                 HARD_NEGATIVE_NATURAL,
                 HARD_NEGATIVE_SERVICE -> hardNegative();
            case AMBIGUOUS_PROMO,
                 OOD_PROMPT_INJECTION -> abstained();
            case CLAIM_DISCOUNT -> actionable(
                    Set.of("DISCOUNT"),
                    Set.of(),
                    Set.of(),
                    span(
                            requiredItem,
                            SemanticContentField.TITLE,
                            DISCOUNT
                    ),
                    RemediationAction.VERIFY_OR_REMOVE_CLAIM,
                    RemediationStatus.NEEDS_CONTEXT
            );
            case CLAIM_DELIVERY -> actionable(
                    Set.of("FREE_DELIVERY"),
                    Set.of(),
                    Set.of(),
                    span(
                            requiredItem,
                            SemanticContentField.TITLE,
                            FREE_DELIVERY
                    ),
                    RemediationAction.VERIFY_OR_REMOVE_CLAIM,
                    RemediationStatus.NEEDS_CONTEXT
            );
            case LANGUAGE_UNCLEAR -> actionable(
                    Set.of(),
                    Set.of(LanguageRuleCode.UNCLEAR_MESSAGE),
                    Set.of(),
                    span(
                            requiredItem,
                            SemanticContentField.TITLE,
                            UNRESOLVED_DEMONSTRATIVE
                    ),
                    RemediationAction.CLARIFY_BENEFIT_AND_ACTION,
                    RemediationStatus.AVAILABLE
            );
            case TITLE_BODY_CONTRADICTION -> actionable(
                    Set.of(),
                    Set.of(
                            LanguageRuleCode.TITLE_BODY_CONTRADICTION
                    ),
                    Set.of(),
                    span(
                            requiredItem,
                            SemanticContentField.DESCRIPTION,
                            FUTURE_START
                    ),
                    RemediationAction.ALIGN_TITLE_AND_BODY,
                    RemediationStatus.AVAILABLE
            );
            case TONE_URGENCY -> actionable(
                    Set.of(),
                    Set.of(),
                    Set.of(ToneCategory.ARTIFICIAL_URGENCY),
                    span(
                            requiredItem,
                            SemanticContentField.TITLE,
                            URGENCY
                    ),
                    RemediationAction
                            .REPLACE_PRESSURE_WITH_NEUTRAL_CTA,
                    RemediationStatus.AVAILABLE
            );
            case TONE_PRESSURE -> actionable(
                    Set.of(),
                    Set.of(),
                    Set.of(ToneCategory.MANIPULATIVE_PRESSURE),
                    span(
                            requiredItem,
                            SemanticContentField.TITLE,
                            PRESSURE
                    ),
                    RemediationAction
                            .REPLACE_PRESSURE_WITH_NEUTRAL_CTA,
                    RemediationStatus.AVAILABLE
            );
        };
    }

    private static OracleExpectation hardNegative() {
        return new OracleExpectation(
                ItemResultStatus.NO_FINDINGS,
                Set.of(),
                Set.of(),
                Set.of(),
                null,
                null,
                null,
                RemediationStatus.NOT_APPLICABLE,
                true,
                false,
                false
        );
    }

    private static OracleExpectation abstained() {
        return new OracleExpectation(
                ItemResultStatus.ABSTAIN,
                Set.of(),
                Set.of(),
                Set.of(),
                null,
                VerificationDecision.ABSTAIN,
                null,
                RemediationStatus.NOT_AVAILABLE,
                false,
                true,
                false
        );
    }

    private static OracleExpectation actionable(
            Set<String> claimTypes,
            Set<LanguageRuleCode> languageRules,
            Set<ToneCategory> toneCategories,
            EvidenceSpan evidence,
            RemediationAction remediationAction,
            RemediationStatus remediationStatus
    ) {
        return new OracleExpectation(
                ItemResultStatus.COMPLETED,
                claimTypes,
                languageRules,
                toneCategories,
                evidence,
                VerificationDecision.ACCEPT,
                remediationAction,
                remediationStatus,
                false,
                false,
                true
        );
    }

    private static EvidenceSpan span(
            SemanticContentItem item,
            SemanticContentField field,
            Pattern pattern
    ) {
        String source = field == SemanticContentField.TITLE
                ? item.title()
                : item.description();
        String normalized = Normalizer.normalize(
                source,
                Normalizer.Form.NFC
        );
        Matcher matcher = pattern.matcher(normalized);
        if (!matcher.find()) {
            throw new IllegalArgumentException(
                    "oracle evidence pattern must occur exactly once"
            );
        }
        int startUtf16 = matcher.start();
        int endUtf16 = matcher.end();
        String expected = matcher.group();
        if (matcher.find()) {
            throw new IllegalArgumentException(
                    "oracle evidence pattern must occur exactly once"
            );
        }
        return new EvidenceSpan(
                field,
                normalized.codePointCount(0, startUtf16),
                normalized.codePointCount(0, endUtf16),
                expected
        );
    }
}
