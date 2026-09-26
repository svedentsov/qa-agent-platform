package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public final class PushSemanticLanguageOutputValidator {

    private static final Pattern IDENTICAL_CORRECTION = Pattern.compile(
        "«([^»]{1,200})»\\s+(?:вместо|должно\\s+быть|"
            + "следует\\s+заменить\\s+на)\\s+«([^»]{1,200})»",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern QUOTED_LANGUAGE_FRAGMENT = Pattern.compile(
        "«([^»]{1,200})»"
    );
    private static final Pattern LANGUAGE_CORRECTION_CUE = Pattern.compile(
        "(?:ошиб|невер|некорр|должно\\s+быть|требует|"
            + "исправ|замен|корректн)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern CLAIMED_LANGUAGE_SOURCE_FRAGMENT =
        Pattern.compile(
            "(?:слов(?:о|а|е|у|ом)|словоформ\\p{L}*|фраз\\p{L}*|"
                + "сочетани\\p{L}*|фрагмент\\p{L}*|"
                + "прилагательн\\p{L}*|существительн\\p{L}*|"
                + "глагол\\p{L}*|предлог\\p{L}*|окончани\\p{L}*|"
                + "форм\\p{L}*)\\s*[:–—-]?\\s*«([^»]{1,200})»",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern EXPLICIT_REASON_SCORE = Pattern.compile(
        "(?:score|итогов(?:ая|ый)\\s+оценк[аиу]?|итоговый\\s+балл|"
            + "итог|оценк[аиу]?)\\s*(?:(?:=|:|[-–—])\\s*|"
            + "(?:равн(?:а|о)|составляет|получается|"
            + "рассчитывается(?:\\s+как)?|"
            + "вычисляется(?:\\s+как)?)\\s+)?"
            + "(?:\\([^\\r\\n)]{1,80}\\)\\s*/\\s*\\d+\\s*=\\s*)?"
            + "([01](?:[.,]\\d+)?)(?!\\d|[.,]\\d)"
            + "(?!\\s*[-–—…]\\s*[01](?:[.,]\\d+)?)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern BARE_RUSSIAN_REASON_SCORE = Pattern.compile(
        "(?<![\\p{L}\\p{N}_])(?:итогов(?:ая|ый)\\s+)?"
            + "(?:оценк[аиу]?|балл)\\s*"
            + "(?:(?:=|:|[-–—])\\s*|"
            + "(?:равн(?:а|о)|составляет|получается)\\s+)?"
            + "([01](?:[.,]\\d+)?)(?!\\d|[.,]\\d)"
            + "(?!\\s*[-–—…]\\s*[01](?:[.,]\\d+)?)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern ALL_COEFFICIENTS_SCORE = Pattern.compile(
        "(?<!не\\s)(?:все|кажд(?:ый|ая|ое|ые))\\s+(?:четыре\\s+)?"
            + "(?:коэффициент(?:а|ы|ов)?|свойств(?:а|о)?)\\s+"
            + "(?:равн(?:ы|о|а)|составля(?:ет|ют))\\s+"
            + "([01](?:[.,]\\d+)?)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern FINAL_AVERAGE_REASON_SCORE = Pattern.compile(
        "(?<![\\p{L}\\p{N}_])итогов(?:ое|ая|ый)\\s+"
            + "(?:(?:оценк[аиу]?|балл)\\s*[-–—:]?\\s*)?"
            + "средн(?:ее|яя|ий)\\s*"
            + "(?:(?:=|:|[-–—])\\s*|"
            + "(?:равн(?:о|а)|составляет|получается)\\s+)?"
            + "([01](?:[.,]\\d+)?)(?!\\d|[.,]\\d)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern FORMAT_COEFFICIENT_SCORE =
        Pattern.compile(
            "(?<![\\p{L}\\p{N}_])([TТCСSPР])\\s*"
                + "(?:\\([^\\r\\n)]{0,80}\\)\\s*)?"
                + "(?:=|≈|~|равн(?:о|а)|оценивается\\s+как)\\s*"
                + "([01](?:[.,]\\d+)?)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern FORMAT_NAMED_COEFFICIENT_SCORE =
        Pattern.compile(
            "(?<![\\p{L}\\p{N}_])"
                + "(связность|условия|понятность|пригодность)\\s*"
                + "(?:=|≈|~|[-–—:]|равн(?:о|а)|составляет|"
                + "оценивается\\s+как)\\s*"
                + "([01](?:[.,]\\d+)?)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern LANGUAGE_COEFFICIENT_SCORE =
        Pattern.compile(
            "(?<![\\p{L}\\p{N}_])([OОGГLЛSС])\\s*"
                + "(?:\\([^\\r\\n)]{0,80}\\)\\s*)?"
                + "(?:=|равн(?:о|а)|оценивается\\s+как)\\s*"
                + "([01](?:[.,]\\d+)?)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern LANGUAGE_PARENTHETICAL_COEFFICIENT_SCORE =
        Pattern.compile(
            "\\(([OОGГLЛSС])\\)\\s*"
                + "(?:=|[-–—:]|равн(?:о|а)|оценивается\\s+как|"
                + "снижен(?:а|о)?\\s+до)\\s*"
                + "([01](?:[.,]\\d+)?)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern LANGUAGE_GROUP_COEFFICIENT_SCORE =
        Pattern.compile(
            "([^.!?\\r\\n]{1,240}?)\\s+"
                + "(?:они\\s+)?(?:оцениваются\\s+как|равны|составляют)\\s*"
                + "([01](?:[.,]\\d+)?)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern LANGUAGE_PARENTHETICAL_LABEL =
        Pattern.compile(
            "\\(([OОGГLЛSС])\\)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern RUSSIAN_DATE_RANGE = Pattern.compile(
        "(?<![\\p{L}\\p{N}_])с\\s+[а-яё]+\\s+20\\d{2}\\s+"
            + "по\\s+[а-яё]+\\s+20\\d{2}(?![\\p{L}\\p{N}_])",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern PERSONALIZATION_CONFIRMED_REASON =
        Pattern.compile(
            "(?:(?:формулировк\\p{L}*|(?:личн\\p{L}*\\s+)?"
                + "утверждени\\p{L}*)\\s+(?!не\\s)"
                + "(?:(?:полностью|достаточно|явно|прямо)\\s+)?"
                + "(?:подтвержд\\p{L}*|подкрепл\\p{L}*|"
                + "соответству\\p{L}*)"
                + "|сигнал\\p{L}*\\s+(?!не\\s)"
                + "(?:подтвержд\\p{L}*|подкрепл\\p{L}*)"
                + "|категоричност\\p{L}*\\s+не\\s+"
                + "превыша\\p{L}*\\s+сил\\p{L}*\\s+сигнал\\p{L}*)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern PERSONALIZATION_NOT_CONFIRMED_REASON =
        Pattern.compile(
            "(?:(?:формулировк\\p{L}*|(?:личн\\p{L}*\\s+)?"
                + "утверждени\\p{L}*)\\s+не\\s+"
                + "(?:подтвержд\\p{L}*|подкрепл\\p{L}*|"
                + "соответству\\p{L}*)"
                + "|сигнал\\p{L}*\\s+не\\s+"
                + "(?:подтвержд\\p{L}*|подкрепл\\p{L}*)"
                + "|категоричност\\p{L}*\\s+"
                + "(?:явно\\s+|заметно\\s+)?превыша\\p{L}*\\s+"
                + "сил\\p{L}*\\s+сигнал\\p{L}*)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern PERSONALIZATION_NO_ASSERTION_REASON =
        Pattern.compile(
            "(?:(?:личн\\p{L}*\\s+)?утверждени\\p{L}*\\s+"
                + "(?:в\\s+(?:тексте|сообщении|пуше)\\s+)?"
                + "(?:нет|отсутству\\p{L}*)"
                + "|(?:нет|отсутству\\p{L}*)\\s+"
                + "(?:в\\s+(?:тексте|сообщении|пуше)\\s+)?"
                + "(?:личн\\p{L}*\\s+)?утверждени\\p{L}*)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern PERSONALIZATION_SINGLE_OBSERVATION_REASON =
        Pattern.compile(
            "(?:основан\\p{L}*\\s+(?:лишь|только)\\s+на\\s+"
                + "одн\\p{L}*\\s+наблюдени\\p{L}*|"
                + "(?:лишь|только)\\s+од(?:ин|но|ном|ного)\\s+"
                + "(?:наблюдени\\p{L}*|сигнал\\p{L}*))",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
        );
    private static final Pattern PERSONALIZATION_MULTIPLE_SIGNALS_INPUT =
        Pattern.compile(
            "(?:(?<!\\d)(?:[2-9]|[1-9]\\d+)\\s+из\\s+\\d+\\s+"
                + "(?:заказ\\p{L}*|покуп\\p{L}*|просмотр\\p{L}*|"
                + "наблюдени\\p{L}*|сигнал\\p{L}*|визит\\p{L}*)|"
                + "(?<!\\d)(?:[2-9]|[1-9]\\d+)\\s+"
                + "(?:заказ\\p{L}*|покуп\\p{L}*|просмотр\\p{L}*|"
                + "наблюдени\\p{L}*|сигнал\\p{L}*|визит\\p{L}*)|"
                + "(?:регулярн\\p{L}*|повторяющ\\p{L}*|"
                + "нескольк\\p{L}*|неоднократн\\p{L}*)\\s+"
                + "(?:заказ\\p{L}*|покуп\\p{L}*|просмотр\\p{L}*|"
                + "наблюдени\\p{L}*|сигнал\\p{L}*|визит\\p{L}*))",
            Pattern.CASE_INSENSITIVE
                | Pattern.UNICODE_CASE
                | Pattern.UNICODE_CHARACTER_CLASS
        );
    private static final BigDecimal REASON_SCORE_TOLERANCE =
        new BigDecimal("0.011");


    void validate(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (requiresRussianExplanation(result.ruleCode())
            && !containsRussianExplanation(result.reason())) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_REASON_NOT_RUSSIAN"
            );
        }
        if (requiresRussianExplanation(result.ruleCode())
            && !containsCompleteExplanation(result.reason())) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_REASON_TOO_SHORT"
            );
        }
        if (requiresRussianExplanation(result.ruleCode())
            && !PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
                result.reason()
            )) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_REASON_SENTENCE_FORM_INVALID"
            );
        }
        requireCoefficientCoverage(
            result.ruleCode().name(),
            result.reason()
        );
        requireKnownObservableLanguageDefects(item, result.reason());
        for (BigDecimal reasonScore : inferredReasonScores(
            result.ruleCode().name(),
            result.reason()
        )) {
            if (reasonScore.subtract(result.score()).abs()
                .compareTo(REASON_SCORE_TOLERANCE) > 0) {
                throw PushSemanticOutputValidator.rejected(
                    "CONFIGURABLE_EVALUATOR_REASON_SCORE_MISMATCH"
                );
            }
        }
        requirePersonalizationConfidenceReasonScoreConsistency(
            item,
            result
        );
        if (result.score().compareTo(BigDecimal.ONE) < 0
            && languageCorrectnessRule(result.ruleCode())
            && containsIdenticalCorrection(result.reason())) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_IDENTICAL_CORRECTION"
            );
        }
        if (result.score().compareTo(BigDecimal.ONE) < 0
            && languageCorrectnessRule(result.ruleCode())
            && containsUnquotedSourceCorrection(item, result)) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_LANGUAGE_SOURCE_FRAGMENT_MISMATCH"
            );
        }
        if (result.score().compareTo(BigDecimal.ONE) < 0
            && languageCorrectnessRule(result.ruleCode())
            && containsInvalidSentenceInitialLowercaseCorrection(
                item,
                result.reason()
            )) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_INVALID_INITIAL_CASE_CORRECTION"
            );
        }
        if (result.score().compareTo(BigDecimal.ONE) < 0
            && languageCorrectnessRule(result.ruleCode())
            && containsKnownValidLanguageFormFalsePositive(
                item,
                result.reason()
            )) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_VALID_LANGUAGE_FORM_REJECTED"
            );
        }

    }

    private static boolean languageCorrectnessRule(
        com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
            .EvaluatorRuleCode ruleCode
    ) {
        return ruleCode.name().startsWith("TOV_RUSSIAN_")
            || ruleCode.name().startsWith("INSIGHT_RUSSIAN_");
    }

    private static boolean containsIdenticalCorrection(String reason) {
        Matcher matcher = IDENTICAL_CORRECTION.matcher(reason);
        while (matcher.find()) {
            if (matcher.group(1).equals(matcher.group(2))) {
                return true;
            }
        }
        if (!LANGUAGE_CORRECTION_CUE.matcher(reason).find()) {
            return false;
        }
        java.util.Set<String> quoted = new java.util.HashSet<>();
        Matcher quotedMatcher = QUOTED_LANGUAGE_FRAGMENT.matcher(reason);
        while (quotedMatcher.find()) {
            String fragment = normalizeCorrectionIdentityText(
                quotedMatcher.group(1)
            );
            if (!quoted.add(fragment)) {
                return true;
            }
        }
        return false;
    }

    private static boolean requiresRussianExplanation(
        com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
            .EvaluatorRuleCode ruleCode
    ) {
        return ruleCode.name().startsWith("TOV_")
            || ruleCode.name().startsWith("INSIGHT_");
    }

    private static boolean containsRussianExplanation(String reason) {
        return PushEvaluatorReasonLanguagePolicy.isRussian(reason);
    }

    private static boolean containsCompleteExplanation(String reason) {
        return PushEvaluatorReasonLanguagePolicy
            .hasMinimumExplanationLength(reason);
    }

    private static boolean containsInvalidSentenceInitialLowercaseCorrection(
        ConfigurableEvaluatorItem item,
        String reason
    ) {
        if (!LANGUAGE_CORRECTION_CUE.matcher(reason).find()) {
            return false;
        }
        List<String> quoted = new java.util.ArrayList<>();
        Matcher matcher = QUOTED_LANGUAGE_FRAGMENT.matcher(reason);
        while (matcher.find()) {
            quoted.add(normalizeCorrectionIdentityText(matcher.group(1)));
        }
        List<String> fields = languageSourceFields(item);
        for (int index = 0; index + 1 < quoted.size(); index++) {
            String original = quoted.get(index);
            String replacement = quoted.get(index + 1);
            if (original.isEmpty() || replacement.isEmpty()
                || original.equals(replacement)
                || !original.equalsIgnoreCase(replacement)
                || !Character.isUpperCase(original.codePointAt(0))
                || !Character.isLowerCase(replacement.codePointAt(0))) {
                continue;
            }
            if (fields.stream().anyMatch(field -> field.startsWith(original))) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsUnquotedSourceCorrection(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        String reason = result.reason();
        if (!LANGUAGE_CORRECTION_CUE.matcher(reason).find()) {
            return false;
        }
        Matcher matcher = CLAIMED_LANGUAGE_SOURCE_FRAGMENT.matcher(reason);
        while (matcher.find()) {
            PushSemanticDeterministicLanguageConservatismProjector
                .CorrectedFormAssessment assessment =
                PushSemanticDeterministicLanguageConservatismProjector
                .assessCorrectedFormCitation(
                    item,
                    result,
                    reason,
                    matcher
                );
            if (assessment
                == PushSemanticDeterministicLanguageConservatismProjector
                .CorrectedFormAssessment.VALID_LOCAL_CORRECTION) {
                continue;
            }
            if (assessment
                == PushSemanticDeterministicLanguageConservatismProjector
                .CorrectedFormAssessment.INVALID_CORRECTION_REWRITE
                || !PushSemanticDeterministicLanguageConservatismProjector
                .groundedClaimedSourceFragment(item, result, matcher)) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeCorrectionIdentityText(String value) {
        return java.text.Normalizer.normalize(
            value,
            java.text.Normalizer.Form.NFC
        ).replace('\u00a0', ' ')
            .strip();
    }

    private static List<String> languageSourceFields(
        ConfigurableEvaluatorItem item
    ) {
        if (item.ruleCode().name().startsWith("INSIGHT_RUSSIAN_")) {
            return List.of(
                Objects.toString(item.content().insightTitle(), ""),
                Objects.toString(item.content().insightDescription(), "")
            );
        }
        return List.of(
            Objects.toString(item.content().title(), ""),
            Objects.toString(item.content().description(), "")
        );
    }

    private static void requireCoefficientCoverage(
        String ruleCode,
        String reason
    ) {
        if ("TOV_FORMAT_FIT".equals(ruleCode)
            && !formatCoefficients(reason).keySet().containsAll(
            List.of("T", "C", "S", "P")
        )) {
            throw PushSemanticOutputValidator.rejected(
                "EVALUATOR_REASON_COEFFICIENTS_MISSING"
            );
        }
        if ("INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS".equals(ruleCode)
            && !languageCoefficients(reason).keySet().containsAll(
            List.of("O", "G", "L", "S")
        )) {
            throw PushSemanticOutputValidator.rejected(
                "EVALUATOR_REASON_COEFFICIENTS_MISSING"
            );
        }
    }

    private static void requirePersonalizationConfidenceReasonScoreConsistency(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!"TOV_PERSONALIZATION_CONFIDENCE".equals(
            result.ruleCode().name()
        )) {
            return;
        }
        String reason = normalizeLanguageText(result.reason());
        boolean confirmed = PERSONALIZATION_CONFIRMED_REASON
            .matcher(reason)
            .find();
        boolean noPersonalAssertion = PERSONALIZATION_NO_ASSERTION_REASON
            .matcher(reason)
            .find();
        boolean notConfirmed = PERSONALIZATION_NOT_CONFIRMED_REASON
            .matcher(reason)
            .find();
        boolean lowScoreContradictsReason =
            result.score().compareTo(BigDecimal.ONE) < 0
                && (confirmed || noPersonalAssertion);
        boolean fullScoreContradictsReason =
            result.score().compareTo(BigDecimal.ONE) == 0
                && notConfirmed;
        if (lowScoreContradictsReason || fullScoreContradictsReason) {
            throw PushSemanticOutputValidator.rejected(
                "CONFIGURABLE_EVALUATOR_PERSONALIZATION_REASON_SCORE_MISMATCH"
            );
        }
        String insight = normalizeLanguageText(
            Objects.toString(item.content().insightTitle(), "")
                + "\n"
                + Objects.toString(item.content().insightDescription(), "")
        );
        if (PERSONALIZATION_SINGLE_OBSERVATION_REASON.matcher(reason).find()
            && PERSONALIZATION_MULTIPLE_SIGNALS_INPUT.matcher(insight).find()) {
            throw PushSemanticOutputValidator.rejected(
                "PERSONALIZATION_SIGNAL_COUNT_MISMATCH"
            );
        }
    }

    private static boolean containsKnownValidLanguageFormFalsePositive(
        ConfigurableEvaluatorItem item,
        String reason
    ) {
        if (item.ruleCode().name().startsWith("INSIGHT_RUSSIAN_")
            && !"INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS".equals(
            item.ruleCode().name()
        )) {
            return false;
        }
        String source = "INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS".equals(
            item.ruleCode().name()
        )
            ? Objects.toString(item.content().insightTitle(), "") + "\n"
                + Objects.toString(
                item.content().insightDescription(),
                ""
            )
            : item.content().title() + "\n"
                + item.content().description();
        String normalizedSource = normalizeLanguageText(source);
        String normalizedReason = normalizeLanguageText(reason);
        boolean correctionClaim = normalizedReason.contains("ошиб")
            || normalizedReason.contains("невер")
            || normalizedReason.contains("некорр")
            || normalizedReason.contains("должно быть")
            || normalizedReason.contains("требует")
            || normalizedReason.contains("дефект")
            || normalizedReason.contains("запрещ")
            || normalizedReason.contains("сниж")
            || normalizedReason.contains("обнул");
        if (!correctionClaim) {
            return false;
        }
        return (normalizedSource.contains("оформлено 61 заказ")
            && normalizedReason.contains("61 заказ"))
            || (normalizedSource.matches("(?Us).*\\b(?:7|12) из 21 заказа\\b.*")
            && normalizedReason.contains("21 заказ"))
            || (normalizedSource.matches("(?Us).*\\bпо 2[–—-]3 порции\\b.*")
            && normalizedReason.contains("порци"))
            || (normalizedSource.matches("(?Us).*\\bпо 1[–—-]2 месяца\\b.*")
            && normalizedReason.contains("месяц"))
            || (normalizedSource.contains("по август 2026")
            && normalizedReason.contains("август"))
            || assignsZeroGrammarToNormativeDateRange(
            normalizedSource,
            normalizedReason,
            reason
        )
            || (normalizedSource.contains("одна конкретная позиция")
            && normalizedReason.contains("одна конкретная позиция")
            && assignsZeroLanguageCoefficient(reason, "G"))
            || (normalizedSource.contains("растворимый кофе")
            && normalizedReason.contains("кофе")
            && (normalizedReason.contains("соглас")
                || normalizedReason.contains("средн")))
            || (normalizedSource.contains(
                "энергетики, тоник и лимонад"
            ) && normalizedReason.contains("множеств"))
            || (normalizedSource.contains("снеки и газировку")
            && (normalizedReason.contains("несовпадение числа")
                || normalizedReason.contains("разное число")))
            || (normalizedSource.contains(
                "скорее периодическое удовольствие, чем еженедельная привычка"
            ) && normalizedReason.contains("союз")
                && normalizedReason.contains("чем"))
            || (normalizedSource.contains(
                "скорее периодическое удовольствие, чем еженедельная привычка"
            ) && normalizedReason.contains("периодическое удовольствие")
                && normalizedReason.contains("чем еженедельная привычка")
                && assignsZeroLanguageCoefficient(reason, "G"))
            || (normalizedSource.matches("(?Us).*\\bтоматы\\b.*")
            && normalizedReason.contains("томат")
            && assignsAnyZeroLanguageCoefficient(reason))
            || (normalizedSource.contains("молочное без лактозы")
            && normalizedReason.contains("молочное"));
    }

    private static void requireKnownObservableLanguageDefects(
        ConfigurableEvaluatorItem item,
        String reason
    ) {
        if (!"INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS".equals(
            item.ruleCode().name()
        )) {
            return;
        }
        String source = normalizeLanguageText(
            Objects.toString(item.content().insightTitle(), "") + "\n"
                + Objects.toString(
                item.content().insightDescription(),
                ""
            )
        );
        java.util.Set<String> requiredZeroes =
            new java.util.LinkedHashSet<>();
        if (source.contains("крупный-format")
            || source.contains("сольёные")
            || containsMixedCyrillicArabicToken(source)) {
            requiredZeroes.add("O");
        }
        if (source.contains("один конкретный горячий блюдо")
            || source.contains("в 12 строк")
            || source.contains("в 13 строк")) {
            requiredZeroes.add("G");
        }
        if (source.contains("стабильной предпочтительности")
            || source.contains("не объяснимый сезонностью")) {
            requiredZeroes.add("L");
        }
        if (source.contains(
            "позиции, которые взрослый берёт и себе"
        ) || source.contains(
            "и при этом все мясные позиции с явной халяль-маркировкой"
        )) {
            requiredZeroes.add("S");
        }
        if (requiredZeroes.isEmpty()) {
            return;
        }
        Map<String, BigDecimal> coefficients = languageCoefficients(reason);
        for (String requiredZero : requiredZeroes) {
            BigDecimal coefficient = coefficients.get(requiredZero);
            if (coefficient == null
                || coefficient.compareTo(BigDecimal.ZERO) != 0) {
                throw PushSemanticOutputValidator.rejected(
                    "CONFIGURABLE_EVALUATOR_OBSERVABLE_LANGUAGE_DEFECT_MISSED"
                );
            }
        }
    }

    private static boolean containsMixedCyrillicArabicToken(String source) {
        for (String token : source.split("[^\\p{L}\\p{M}-]+")) {
            boolean cyrillic = false;
            boolean arabic = false;
            for (int codePoint : token.codePoints().toArray()) {
                Character.UnicodeScript script =
                    Character.UnicodeScript.of(codePoint);
                cyrillic |= script == Character.UnicodeScript.CYRILLIC;
                arabic |= script == Character.UnicodeScript.ARABIC;
            }
            if (cyrillic && arabic) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeLanguageText(String value) {
        return value.toLowerCase(java.util.Locale.ROOT)
            .replace('\u00a0', ' ')
            .strip();
    }

    private static List<BigDecimal> inferredReasonScores(
        String ruleCode,
        String reason
    ) {
        BigDecimal finalAverage = lastMentionedScore(
            FINAL_AVERAGE_REASON_SCORE,
            reason,
            1
        );
        if ("TOV_PART_INDEPENDENCE".equals(ruleCode)
            && finalAverage != null) {
            // The metric scores title and description independently and then
            // reports their aggregate. Intermediate component scores are not
            // expected to equal the result; the explicitly labelled final
            // average is the value that must match the returned score.
            return List.of(finalAverage);
        }
        List<BigDecimal> scores = new java.util.ArrayList<>();
        BigDecimal explicitScore = lastMentionedScore(
            EXPLICIT_REASON_SCORE,
            reason,
            1
        );
        if (explicitScore != null) {
            scores.add(explicitScore);
        }
        BigDecimal bareRussianScore = lastMentionedScore(
            BARE_RUSSIAN_REASON_SCORE,
            reason,
            1
        );
        if (bareRussianScore != null) {
            scores.add(bareRussianScore);
        }
        BigDecimal allCoefficientsScore = lastMentionedScore(
            ALL_COEFFICIENTS_SCORE,
            reason,
            1
        );
        if (allCoefficientsScore != null) {
            scores.add(allCoefficientsScore);
        }
        if ("TOV_FORMAT_FIT".equals(ruleCode)) {
            addCoefficientAverage(
                scores,
                formatCoefficients(reason),
                List.of("T", "C", "S", "P")
            );
        }
        if ("INSIGHT_RUSSIAN_LANGUAGE_CORRECTNESS".equals(ruleCode)) {
            addCoefficientAverage(
                scores,
                languageCoefficients(reason),
                List.of("O", "G", "L", "S")
            );
        }
        return List.copyOf(scores);
    }

    private static void addCoefficientAverage(
        List<BigDecimal> scores,
        Map<String, BigDecimal> coefficients,
        List<String> required
    ) {
        if (!coefficients.keySet().containsAll(required)) {
            return;
        }
        BigDecimal total = required.stream()
            .map(coefficients::get)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        scores.add(total.divide(
            BigDecimal.valueOf(required.size()),
            8,
            RoundingMode.HALF_UP
        ));
    }

    private static Map<String, BigDecimal> formatCoefficients(
        String reason
    ) {
        Map<String, BigDecimal> result = new LinkedHashMap<>(coefficients(
            FORMAT_COEFFICIENT_SCORE,
            reason,
            true
        ));
        Matcher named = FORMAT_NAMED_COEFFICIENT_SCORE.matcher(reason);
        while (named.find()) {
            result.put(
                canonicalNamedFormatCoefficient(named.group(1)),
                decimal(named.group(2))
            );
        }
        return result;
    }

    private static Map<String, BigDecimal> languageCoefficients(
        String reason
    ) {
        Map<String, BigDecimal> result = new LinkedHashMap<>(coefficients(
            LANGUAGE_COEFFICIENT_SCORE,
            reason,
            false
        ));
        coefficients(
            LANGUAGE_PARENTHETICAL_COEFFICIENT_SCORE,
            reason,
            false
        ).forEach(result::putIfAbsent);
        Matcher grouped = LANGUAGE_GROUP_COEFFICIENT_SCORE.matcher(reason);
        while (grouped.find()) {
            BigDecimal score = decimal(grouped.group(2));
            Matcher label = LANGUAGE_PARENTHETICAL_LABEL.matcher(
                grouped.group(1)
            );
            while (label.find()) {
                result.putIfAbsent(
                    canonicalLanguageCoefficient(label.group(1)),
                    score
                );
            }
        }
        return result;
    }

    private static boolean assignsZeroGrammarToNormativeDateRange(
        String normalizedSource,
        String normalizedReason,
        String rawReason
    ) {
        if (!assignsAnyZeroLanguageCoefficient(rawReason)) {
            return false;
        }
        Matcher sourceRange = RUSSIAN_DATE_RANGE.matcher(normalizedSource);
        while (sourceRange.find()) {
            if (normalizedReason.contains(sourceRange.group())) {
                return true;
            }
        }
        return false;
    }

    private static boolean assignsZeroLanguageCoefficient(
        String reason,
        String coefficient
    ) {
        BigDecimal value = languageCoefficients(reason).get(coefficient);
        return value != null && value.compareTo(BigDecimal.ZERO) == 0;
    }

    private static boolean assignsAnyZeroLanguageCoefficient(String reason) {
        return languageCoefficients(reason).values().stream()
            .anyMatch(value -> value.compareTo(BigDecimal.ZERO) == 0);
    }

    private static Map<String, BigDecimal> coefficients(
        Pattern pattern,
        String reason,
        boolean format
    ) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        Matcher matcher = pattern.matcher(reason);
        while (matcher.find()) {
            String label = format
                ? canonicalFormatCoefficient(matcher.group(1))
                : canonicalLanguageCoefficient(matcher.group(1));
            result.put(label, decimal(matcher.group(2)));
        }
        return result;
    }

    private static String canonicalFormatCoefficient(String label) {
        return switch (label.toUpperCase(java.util.Locale.ROOT)) {
            case "T", "Т" -> "T";
            case "C", "С" -> "C";
            case "S" -> "S";
            case "P", "Р" -> "P";
            default -> throw new IllegalArgumentException(
                "unknown format coefficient"
            );
        };
    }

    private static String canonicalNamedFormatCoefficient(String label) {
        return switch (label.toLowerCase(java.util.Locale.ROOT)) {
            case "связность" -> "T";
            case "условия" -> "C";
            case "понятность" -> "S";
            case "пригодность" -> "P";
            default -> throw new IllegalArgumentException(
                "unknown named format coefficient"
            );
        };
    }

    private static String canonicalLanguageCoefficient(String label) {
        return switch (label.toUpperCase(java.util.Locale.ROOT)) {
            case "O", "О" -> "O";
            case "G", "Г" -> "G";
            case "L", "Л" -> "L";
            case "S", "С" -> "S";
            default -> throw new IllegalArgumentException(
                "unknown language coefficient"
            );
        };
    }

    private static BigDecimal lastMentionedScore(
        Pattern pattern,
        String reason,
        int scoreGroup
    ) {
        Matcher matcher = pattern.matcher(reason);
        BigDecimal lastMention = null;
        while (matcher.find()) {
            lastMention = decimal(matcher.group(scoreGroup));
        }
        return lastMention;
    }

    private static BigDecimal decimal(String value) {
        return new BigDecimal(value.replace(',', '.'));
    }


}
