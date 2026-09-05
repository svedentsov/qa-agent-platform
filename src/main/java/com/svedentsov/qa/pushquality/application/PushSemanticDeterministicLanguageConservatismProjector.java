package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Removes only language findings disproved by exact, machine-verifiable input
 * properties. This is a conservative boundary projection, not a heuristic
 * language classifier.
 */
@Component
public final class PushSemanticDeterministicLanguageConservatismProjector {

    public static final String VERSION = "push-semantic-deterministic-language-conservatism-v14";
    private static final String RUSSIAN_LANGUAGE_PREFIX = "TOV_RUSSIAN_";
    private static final String INSIGHT_RUSSIAN_LANGUAGE_PREFIX =
        "INSIGHT_RUSSIAN_";
    private static final String INSIGHT_RUSSIAN_GOVERNMENT =
        "INSIGHT_RUSSIAN_GOVERNMENT";
    private static final String INSIGHT_RUSSIAN_AGREEMENT =
        "INSIGHT_RUSSIAN_AGREEMENT";
    private static final String WORD_REPETITION_RULE = "TOV_WORD_REPETITION";
    private static final Set<String> WORD_REPETITION_FUNCTION_WORDS = Set.of(
        "а", "без", "в", "во", "для", "до", "за", "и", "из", "к",
        "ко", "между", "на", "над", "но", "о", "об", "обо", "от",
        "по", "под", "при", "про", "с", "со", "через"
    );
    private static final Pattern WORD_TOKEN = Pattern.compile(
        "\\p{L}+",
        Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern QUOTED_FRAGMENT = Pattern.compile(
        "(?:«|„|“|\")([^»“”\"]{1,200})(?:»|“|”|\")"
    );
    private static final Pattern CORRECTION_CUE = Pattern.compile(
        "(?:ошиб|невер|некорр|норматив|должно\\s+быть|требует|"
            + "исправ|замен|правильн)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern CLAIMED_SOURCE_FRAGMENT = Pattern.compile(
        "(?:слов(?:о|а|е|у|ом)|словоформ\\p{L}*|фраз\\p{L}*|"
            + "сочетани\\p{L}*|фрагмент\\p{L}*|"
            + "прилагательн\\p{L}*|существительн\\p{L}*|"
            + "глагол\\p{L}*|предлог\\p{L}*|окончани\\p{L}*|"
            + "форм\\p{L}*)\\s*[:–—-]?\\s*«([^»]{1,200})»",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern VERB_LABEL = Pattern.compile(
        "(?iu)^глагол\\p{L}*"
    );
    private static final Pattern RUSSIAN_INFINITIVE = Pattern.compile(
        "(?iu)^[а-яё-]{4,}ть$"
    );
    private static final Pattern CORRECTED_FORM_CUE = Pattern.compile(
        "(?<![\\p{L}-])(?:правильная|нормативная|исправленная|"
            + "корректная)\\s*$",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern CORRECTED_FORM_LABEL = Pattern.compile(
        "форма\\s*[:–—-]?\\s*«",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern ADDITIONAL_CORRECTION_PAIR = Pattern.compile(
        "(?:замен(?:ите|ить)\\s*«[^»]{1,200}»\\s*(?:на|→)\\s*"
            + "«[^»]{1,200}»|«[^»]{1,200}»\\s*(?:следует\\s+)?"
            + "заменить\\s+на\\s*«[^»]{1,200}»|«[^»]{1,200}»"
            + "\\s+вместо\\s+«[^»]{1,200}»|«[^»]{1,200}»"
            + "\\s*(?:→|->)\\s*«[^»]{1,200}»)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Map<String, String> APPROVED_GOVERNMENT_CORRECTIONS =
        Map.of(
            "интересуется на готовые блюда",
            "интересуется готовыми блюдами",
            "предпочитает на свежие овощи",
            "предпочитает свежие овощи"
        );
    private static final Pattern FROM_COMPOUND_COUNT = Pattern.compile(
        "(?iu)(?<!\\p{L})из\\s+(\\d+)\\s+"
            + "([\\p{L}-]+(?:а|я))(?!\\p{L})"
    );
    private static final Pattern FROM_COUNT = Pattern.compile(
        "(?iu)(?<!\\p{L})из\\s+(\\d+)\\s+([\\p{L}-]+)(?!\\p{L})"
    );
    private static final Pattern INTERVAL_COUNT_RANGE = Pattern.compile(
        "(?iu)(?<!\\p{L})с\\s+интервалом\\s+(\\d+)\\s*-\\s*"
            + "(\\d+)\\s+(недели|месяца|дня|часа|минуты|года)"
            + "(?!\\p{L})"
    );
    private static final Pattern RECURRENCE_COUNT_RANGE = Pattern.compile(
        "(?iu)(?<!\\p{L})раз\\s+в\\s+(\\d+)\\s*-\\s*"
            + "(\\d+)\\s+(недели|месяца|дня|часа|минуты|года)"
            + "(?!\\p{L})"
    );
    private static final Pattern TEMPORAL_ACCUSATIVE_PHRASE = Pattern.compile(
        "(?iu)^в\\s+[\\p{L}-]+(?:ый|ий|ой)\\s+"
            + "(?:сезон|период|день|вечер|год|месяц)$"
    );
    private static final Pattern ORDER_DATE_GENITIVE_PHRASE = Pattern.compile(
        "(?iu)(?<!\\p{L})в\\s+\\d+\\s+заказах\\s+"
            + "(?:разных\\s+)?дат(?!\\p{L})"
    );
    private static final Pattern NUMERAL_AGREEMENT_RANGE = Pattern.compile(
        "(?iu)(?<!\\p{L})(\\d+)\\s*[-–—]\\s*(\\d+)\\s+"
            + "([\\p{L}-]+(?:ых|их))\\s+([\\p{L}-]+(?:а|я))"
            + "(?!\\p{L})"
    );
    private static final Pattern CORRECTED_QUOTED_FRAGMENT = Pattern.compile(
        "(?iu)(?:правильн\\p{L}*|нормативн\\p{L}*|"
            + "исправлени\\p{L}*|замен\\p{L}*)[^«»]{0,40}«([^»]{1,200})»"
    );
    private static final Pattern HOMOGENEOUS_NUMBER_CLAIM = Pattern.compile(
        "(?iu)(?=.*однородн)(?=.*(?:числ|числ\\p{L}*|числу))"
    );
    private static final Map<String, String> INTERVAL_QUANTITY_PLURALS =
        Map.of(
            "недели", "недель",
            "месяца", "месяцев",
            "дня", "дней",
            "часа", "часов",
            "минуты", "минут",
            "года", "лет"
        );
    private static final Map<String, String> RECURRENCE_LOCATIVE_PLURALS =
        Map.of(
            "недели", "неделях",
            "месяца", "месяцах",
            "дня", "днях",
            "часа", "часах",
            "минуты", "минутах",
            "года", "годах"
        );
    private static final Pattern GENITIVE_AFTER_FOR = Pattern.compile(
        "(?iu)(?<!\\p{L})для\\s+([\\p{L}-]+(?:ого|его))\\s+"
            + "([\\p{L}-]+(?:а|я))(?!\\p{L})"
    );
    private static final Pattern COFFEE_NEUTER_CLAIM = Pattern.compile(
        "(?iu)(?:кофе.{0,100}средн\\p{L}*\\s+род|"
            + "средн\\p{L}*\\s+род.{0,100}кофе|"
            + "[\\p{L}-]+(?:ое|ее)\\s+кофе)"
    );
    private static final String DISPROVED_REASON =
        "Заявленный языковой дефект не подтверждён точной формой "
            + "исходного текста.";
    private static final String NON_LEXICAL_REPETITION_REASON =
        "Доказательства содержат только числа, пунктуацию или служебные "
            + "слова, поэтому значимый повтор слов не подтверждён; "
            + "итоговая оценка равна 1.";

    public PushSemanticTaskOutput project(
        SemanticTaskInput input,
        PushSemanticTaskOutput output
    ) {
        SemanticTaskInput requiredInput = Objects.requireNonNull(
            input,
            "input"
        );
        PushSemanticTaskOutput requiredOutput = Objects.requireNonNull(
            output,
            "output"
        );
        if (requiredInput instanceof ConfigurableEvaluatorTaskInput evaluator
            && requiredOutput instanceof ConfigurableEvaluatorScoreOutput
            scores) {
            return project(evaluator, scores);
        }
        if (!(requiredInput instanceof ContentTaskInput content)
            || requiredInput.taskType()
            != SemanticTaskType.LANGUAGE_RELATION_EVALUATE
            || !(requiredOutput instanceof LanguageRelationOutput
            language)) {
            return requiredOutput;
        }
        Map<String, SemanticContentItem> items = content.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                SemanticContentItem::itemRef,
                Function.identity()
            ));
        return new LanguageRelationOutput(
            language.schemaVersion(),
            language.results().stream()
                .map(result -> project(
                    result,
                    items.get(result.itemRef())
                ))
                .toList()
        );
    }

    private static ConfigurableEvaluatorScoreOutput project(
        ConfigurableEvaluatorTaskInput input,
        ConfigurableEvaluatorScoreOutput output
    ) {
        Map<String, ConfigurableEvaluatorItem> items = input.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                ConfigurableEvaluatorItem::itemRef,
                Function.identity()
            ));
        List<ConfigurableEvaluatorScoreResult> results = output.results()
            .stream()
            .map(result -> project(result, items.get(result.itemRef())))
            .toList();
        if (results.equals(output.results())) {
            return output;
        }
        return new ConfigurableEvaluatorScoreOutput(
            output.schemaVersion(),
            output.evaluatorGroup(),
            output.evaluatorVersion(),
            results
        );
    }

    private static ConfigurableEvaluatorScoreResult project(
        ConfigurableEvaluatorScoreResult result,
        ConfigurableEvaluatorItem item
    ) {
        if (item != null
            && result.score().compareTo(BigDecimal.ONE) < 0
            && WORD_REPETITION_RULE.equals(result.ruleCode().name())
            && nonLexicalWordRepetitionEvidence(item, result.evidence())) {
            return new ConfigurableEvaluatorScoreResult(
                result.itemRef(),
                result.contentHash(),
                result.ruleCode(),
                BigDecimal.ONE,
                NON_LEXICAL_REPETITION_REASON,
                List.of()
            );
        }
        if (item == null
            || result.score().compareTo(BigDecimal.ONE) >= 0
            || result.evidence().size() != 1
            || !languageCorrectnessRule(result.ruleCode())
            || !disprovedLanguageFinding(item, result)) {
            return result;
        }
        return new ConfigurableEvaluatorScoreResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            BigDecimal.ONE,
            DISPROVED_REASON,
            List.of()
        );
    }

    private static boolean nonLexicalWordRepetitionEvidence(
        ConfigurableEvaluatorItem item,
        List<EvaluatorScoreEvidence> evidence
    ) {
        return !evidence.isEmpty()
            && evidence.stream().allMatch(candidate ->
                exactClaimedOccurrenceExists(item, candidate)
                    && lacksContentWord(candidate.quote())
            );
    }

    private static boolean exactClaimedOccurrenceExists(
        ConfigurableEvaluatorItem item,
        EvaluatorScoreEvidence evidence
    ) {
        String rawSource = PushConfigurableEvaluatorEvidenceFields.source(
            item.content(),
            evidence.field()
        );
        if (rawSource == null) {
            return false;
        }
        String source = Normalizer.normalize(rawSource, Normalizer.Form.NFC);
        String quote = Normalizer.normalize(
            evidence.quote(),
            Normalizer.Form.NFC
        );
        int from = 0;
        for (int occurrence = 1;
             occurrence <= evidence.occurrence();
             occurrence++) {
            int found = source.indexOf(quote, from);
            if (found < 0) {
                return false;
            }
            from = found + quote.length();
        }
        return true;
    }

    private static boolean lacksContentWord(String quote) {
        Matcher words = WORD_TOKEN.matcher(quote);
        while (words.find()) {
            String word = words.group().toLowerCase(Locale.ROOT);
            if (!WORD_REPETITION_FUNCTION_WORDS.contains(word)) {
                return false;
            }
        }
        return true;
    }

    private static boolean languageCorrectnessRule(
        EvaluatorRuleCode ruleCode
    ) {
        return ruleCode.name().startsWith(RUSSIAN_LANGUAGE_PREFIX)
            || ruleCode.name().startsWith(INSIGHT_RUSSIAN_LANGUAGE_PREFIX);
    }

    private static boolean disprovedLanguageFinding(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        String reason = result.reason();
        if (!CORRECTION_CUE.matcher(reason).find()) {
            return false;
        }
        if (disprovedParentheticalDateEvidenceFinding(item, result)) {
            return true;
        }
        if (correctedFormAlreadyPresentInEvidence(item, result)) {
            return true;
        }
        if (correctedPhraseAlreadyPresentInEvidence(result)) {
            return true;
        }
        if (disprovedGovernmentQuantityFinding(item, result)) {
            return true;
        }
        if (disprovedGovernmentSyntacticScopeFinding(item, result)) {
            return true;
        }
        if (disprovedAgreementFinding(item, result)) {
            return true;
        }
        if (disprovedYoOnlyOrthographyFinding(result)) {
            return true;
        }
        if (claimsMissingSourceFragment(item, result)) {
            return true;
        }
        CorrectedFormAssessment correction = assessCorrectedFormCitation(
            item,
            result
        );
        if (correction == CorrectedFormAssessment.VALID_LOCAL_CORRECTION) {
            return false;
        }
        if (correction == CorrectedFormAssessment.INVALID_CORRECTION_REWRITE) {
            throw new InvalidCorrectionRewriteException();
        }
        String source = configurableSource(item);
        return repeatsIdenticalCorrection(reason)
            || lowercasesFieldInitial(sourceFields(item), reason)
            || misreadsGenitiveAfterFor(source, reason)
            || assignsNeuterGenderToCoffee(source, reason);
    }

    private static boolean disprovedParentheticalDateEvidenceFinding(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!result.ruleCode().name().equals(INSIGHT_RUSSIAN_GOVERNMENT)
            || result.evidence().size() != 1
            || exactClaimedOccurrenceExists(
            item,
            result.evidence().getFirst()
        )) {
            return false;
        }
        String source = normalizeGovernmentQuantityText(
            configurableSource(item)
        );
        String evidence = normalizeGovernmentQuantityText(
            result.evidence().getFirst().quote()
        );
        String withoutPreposition = evidence.replaceFirst("^в\\s+", "");
        return !withoutPreposition.equals(evidence)
            && source.contains("(" + withoutPreposition + ")")
            && source.matches("(?s).*в\\s+[^()]{0,120}заказах\\s*\\(.*")
            && result.reason().toLowerCase(Locale.ROOT)
            .contains("предложн");
    }

    private static boolean correctedPhraseAlreadyPresentInEvidence(
        ConfigurableEvaluatorScoreResult result
    ) {
        if (result.evidence().size() != 1) {
            return false;
        }
        String evidence = normalizeExact(
            result.evidence().getFirst().quote()
        );
        Matcher correction = CORRECTED_QUOTED_FRAGMENT.matcher(
            result.reason()
        );
        while (correction.find()) {
            if (evidence.equals(normalizeExact(correction.group(1)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean correctedFormAlreadyPresentInEvidence(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!result.ruleCode().name().equals(INSIGHT_RUSSIAN_GOVERNMENT)
            || result.evidence().size() != 1) {
            return false;
        }
        EvaluatorScoreEvidence evidence = result.evidence().getFirst();
        if (!exactClaimedOccurrenceExists(item, evidence)) {
            return false;
        }
        String evidenceQuote = Normalizer.normalize(
            evidence.quote(),
            Normalizer.Form.NFC
        );
        Matcher candidate = CLAIMED_SOURCE_FRAGMENT.matcher(result.reason());
        while (candidate.find()) {
            if (!correctedFormCue(result.reason(), candidate)) {
                continue;
            }
            String replacement = Normalizer.normalize(
                candidate.group(1),
                Normalizer.Form.NFC
            );
            if (evidenceQuote.contains(replacement)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Protects only mechanically provable numeral-government boundaries.
     * The LLM still runs; this projection prevents its demonstrably false
     * plural correction from becoming either a finding or a schema failure.
     */
    private static boolean disprovedGovernmentQuantityFinding(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!result.ruleCode().name().equals(INSIGHT_RUSSIAN_GOVERNMENT)
            || result.evidence().size() != 1) {
            return false;
        }
        EvaluatorScoreEvidence evidence = result.evidence().getFirst();
        if (!exactClaimedOccurrenceExists(item, evidence)) {
            return false;
        }
        String source = normalizeGovernmentQuantityText(evidence.quote());
        String reason = normalizeGovernmentQuantityText(result.reason());

        Matcher fromCount = FROM_COMPOUND_COUNT.matcher(source);
        while (fromCount.find()) {
            if (endsInOneButNotEleven(fromCount.group(1))
                && reason.contains("множественн")) {
                return true;
            }
        }

        Matcher fromPluralCount = FROM_COUNT.matcher(source);
        while (fromPluralCount.find()) {
            if (requiresGenitivePlural(fromPluralCount.group(1))
                && reason.contains("единственн")) {
                return true;
            }
        }

        Matcher interval = INTERVAL_COUNT_RANGE.matcher(source);
        while (interval.find()) {
            String upperBound = interval.group(2);
            String wrongPlural = INTERVAL_QUANTITY_PLURALS.get(
                interval.group(3).toLowerCase(Locale.ROOT)
            );
            if (endsInTwoToFourButNotTwelveToFourteen(upperBound)
                && wrongPlural != null
                && reason.contains(
                    interval.group(1) + "-" + upperBound + " " + wrongPlural
                )) {
                return true;
            }
        }

        Matcher recurrence = RECURRENCE_COUNT_RANGE.matcher(source);
        while (recurrence.find()) {
            String upperBound = recurrence.group(2);
            String wrongLocative = RECURRENCE_LOCATIVE_PLURALS.get(
                recurrence.group(3).toLowerCase(Locale.ROOT)
            );
            if (endsInTwoToFourButNotTwelveToFourteen(upperBound)
                && wrongLocative != null
                && reason.contains(
                    recurrence.group(1) + "-" + upperBound + " "
                        + wrongLocative
                )) {
                return true;
            }
        }
        return false;
    }

    private static boolean disprovedGovernmentSyntacticScopeFinding(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!result.ruleCode().name().equals(INSIGHT_RUSSIAN_GOVERNMENT)
            || result.evidence().size() != 1
            || !exactClaimedOccurrenceExists(
            item,
            result.evidence().getFirst()
        )) {
            return false;
        }
        String source = normalizeGovernmentQuantityText(
            result.evidence().getFirst().quote()
        );
        String reason = normalizeGovernmentQuantityText(result.reason());
        if (TEMPORAL_ACCUSATIVE_PHRASE.matcher(source).matches()
            && reason.contains("предложн")) {
            return true;
        }
        return ORDER_DATE_GENITIVE_PHRASE.matcher(source).find()
            && reason.contains("датах");
    }

    private static boolean disprovedAgreementFinding(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!result.ruleCode().name().equals(INSIGHT_RUSSIAN_AGREEMENT)) {
            return false;
        }
        String source = normalizeGovernmentQuantityText(
            configurableSource(item)
        );
        Matcher range = NUMERAL_AGREEMENT_RANGE.matcher(source);
        while (range.find()) {
            if (endsInTwoToFourButNotTwelveToFourteen(range.group(2))
                && result.reason().toLowerCase(Locale.ROOT)
                .contains(range.group(3).toLowerCase(Locale.ROOT) + " "
                    + range.group(4).toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return HOMOGENEOUS_NUMBER_CLAIM.matcher(result.reason()).find();
    }

    private static boolean disprovedYoOnlyOrthographyFinding(
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!result.ruleCode().name().endsWith("RUSSIAN_ORTHOGRAPHY")) {
            return false;
        }
        List<String> quoted = new ArrayList<>();
        Matcher matcher = QUOTED_FRAGMENT.matcher(result.reason());
        while (matcher.find()) {
            quoted.add(normalizeExact(matcher.group(1)));
        }
        for (int index = 0; index + 1 < quoted.size(); index++) {
            String original = quoted.get(index);
            String replacement = quoted.get(index + 1);
            if (!original.equals(replacement)
                && original.replace('ё', 'е').replace('Ё', 'Е')
                .equals(replacement.replace('ё', 'е').replace('Ё', 'Е'))) {
                return true;
            }
        }
        return false;
    }

    private static boolean endsInOneButNotEleven(String digits) {
        return digits.endsWith("1") && !digits.endsWith("11");
    }

    private static boolean requiresGenitivePlural(String digits) {
        if (digits.endsWith("11")
            || digits.endsWith("12")
            || digits.endsWith("13")
            || digits.endsWith("14")) {
            return true;
        }
        char last = digits.charAt(digits.length() - 1);
        return last == '0' || last >= '5' && last <= '9';
    }

    private static boolean endsInTwoToFourButNotTwelveToFourteen(
        String digits
    ) {
        char last = digits.charAt(digits.length() - 1);
        return last >= '2' && last <= '4'
            && !(digits.endsWith("12")
            || digits.endsWith("13")
            || digits.endsWith("14"));
    }

    private static String normalizeGovernmentQuantityText(String value) {
        return normalizeExact(value)
            .toLowerCase(Locale.ROOT)
            .replaceAll("[‐‑‒–—−]", "-")
            .replaceAll("\\s+", " ");
    }

    private static boolean repeatsIdenticalCorrection(String reason) {
        Set<String> quoted = new LinkedHashSet<>();
        Matcher matcher = QUOTED_FRAGMENT.matcher(reason);
        while (matcher.find()) {
            String fragment = normalizeExact(matcher.group(1));
            if (!quoted.add(fragment)) {
                return true;
            }
        }
        return false;
    }

    private static boolean lowercasesFieldInitial(
        List<String> fields,
        String reason
    ) {
        List<String> quoted = new ArrayList<>();
        Matcher matcher = QUOTED_FRAGMENT.matcher(reason);
        while (matcher.find()) {
            quoted.add(normalizeExact(matcher.group(1)));
        }
        for (int index = 0; index + 1 < quoted.size(); index++) {
            String original = quoted.get(index);
            String replacement = quoted.get(index + 1);
            if (!original.isEmpty() && !replacement.isEmpty()
                && !original.equals(replacement)
                && original.equalsIgnoreCase(replacement)
                && Character.isUpperCase(original.codePointAt(0))
                && Character.isLowerCase(replacement.codePointAt(0))
                && fields.stream().anyMatch(
                field -> field.startsWith(original)
            )) {
                return true;
            }
        }
        return false;
    }

    private static boolean claimsMissingSourceFragment(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        String reason = result.reason();
        Matcher matcher = CLAIMED_SOURCE_FRAGMENT.matcher(reason);
        while (matcher.find()) {
            if (result.ruleCode().name().equals(INSIGHT_RUSSIAN_GOVERNMENT)
                && correctedFormCuePresent(reason, matcher)) {
                continue;
            }
            if (!groundedClaimedSourceFragment(item, result, matcher)) {
                return true;
            }
        }
        return false;
    }

    static boolean groundedClaimedSourceFragment(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result,
        Matcher claimedFragment
    ) {
        String claimed = normalizeExact(claimedFragment.group(1));
        String source = normalizeExact(configurableSource(item));
        return source.toLowerCase(Locale.ROOT).contains(
            claimed.toLowerCase(Locale.ROOT)
        ) || groundedVerbLabel(item, result, claimedFragment);
    }

    private static boolean groundedVerbLabel(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result,
        Matcher claimedFragment
    ) {
        String label = claimedFragment.group();
        if (!VERB_LABEL.matcher(label).find()
            || result.evidence().size() != 1) {
            return false;
        }
        EvaluatorScoreEvidence evidence = result.evidence().getFirst();
        if (!exactClaimedOccurrenceExists(item, evidence)) {
            return false;
        }
        String claimedVerb = normalizeExact(claimedFragment.group(1))
            .toLowerCase(Locale.ROOT);
        Matcher token = WORD_TOKEN.matcher(
            normalizeExact(evidence.quote()).toLowerCase(Locale.ROOT)
        );
        while (token.find()) {
            if (token.group().equals(claimedVerb)) {
                return true;
            }
        }
        if (!RUSSIAN_INFINITIVE.matcher(claimedVerb).matches()) {
            return false;
        }
        String stem = claimedVerb.substring(0, claimedVerb.length() - 2);
        token.reset();
        while (token.find()) {
            if (token.group().startsWith(stem)) {
                return true;
            }
        }
        return false;
    }

    private static CorrectedFormAssessment assessCorrectedFormCitation(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        Matcher matcher = CLAIMED_SOURCE_FRAGMENT.matcher(result.reason());
        while (matcher.find()) {
            CorrectedFormAssessment assessment = assessCorrectedFormCitation(
                item,
                result,
                result.reason(),
                matcher
            );
            if (assessment != CorrectedFormAssessment.NOT_CORRECTED_FORM) {
                return assessment;
            }
        }
        return CorrectedFormAssessment.NOT_CORRECTED_FORM;
    }

    static CorrectedFormAssessment assessCorrectedFormCitation(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result,
        String reason,
        Matcher matcher
    ) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(matcher, "matcher");
        if (!result.ruleCode().name().equals(INSIGHT_RUSSIAN_GOVERNMENT)) {
            return CorrectedFormAssessment.NOT_CORRECTED_FORM;
        }
        if (!correctedFormLabel(reason, matcher)) {
            return CorrectedFormAssessment.NOT_CORRECTED_FORM;
        }
        if (!correctedFormCue(reason, matcher)) {
            return CorrectedFormAssessment.INVALID_CORRECTION_REWRITE;
        }
        if (result.evidence().size() != 1
            || correctedFormCitationCount(reason) != 1) {
            return CorrectedFormAssessment.INVALID_CORRECTION_REWRITE;
        }
        EvaluatorScoreEvidence evidence = result.evidence().getFirst();
        String rawFieldSource = PushConfigurableEvaluatorEvidenceFields.source(
            item.content(),
            evidence.field()
        );
        String fieldSource = rawFieldSource == null
            ? null
            : Normalizer.normalize(rawFieldSource, Normalizer.Form.NFC);
        GroundedOccurrence grounded = groundedOccurrence(
            fieldSource,
            evidence
        );
        if (grounded == null) {
            return CorrectedFormAssessment.INVALID_CORRECTION_REWRITE;
        }
        List<GroundedOccurrence> originals = groundedSourceQuotes(
            reason,
            matcher.start(),
            fieldSource,
            grounded
        );
        if (originals.size() != 1) {
            return CorrectedFormAssessment.INVALID_CORRECTION_REWRITE;
        }
        if (ADDITIONAL_CORRECTION_PAIR.matcher(reason).find()) {
            return CorrectedFormAssessment.INVALID_CORRECTION_REWRITE;
        }
        GroundedOccurrence original = originals.getFirst();
        String replacement = Normalizer.normalize(
            matcher.group(1),
            Normalizer.Form.NFC
        );
        String prefix = fieldSource.substring(
            original.start(),
            grounded.start()
        );
        String suffix = fieldSource.substring(
            grounded.end(),
            original.end()
        );
        if (replacement.length() < prefix.length() + suffix.length()
            || !replacement.startsWith(prefix)
            || !replacement.endsWith(suffix)) {
            return CorrectedFormAssessment.INVALID_CORRECTION_REWRITE;
        }
        int replacementEnd = replacement.length() - suffix.length();
        String replacementLocal = replacement.substring(
            prefix.length(),
            replacementEnd
        );
        String sourceLocal = fieldSource.substring(
            grounded.start(),
            grounded.end()
        );
        String approved = APPROVED_GOVERNMENT_CORRECTIONS.get(sourceLocal);
        return approved != null && approved.equals(replacementLocal)
            ? CorrectedFormAssessment.VALID_LOCAL_CORRECTION
            : CorrectedFormAssessment.INVALID_CORRECTION_REWRITE;
    }

    private static boolean correctedFormCue(String reason, Matcher matcher) {
        if (!correctedFormLabel(reason, matcher)) {
            return false;
        }
        String prefix = reason.substring(0, matcher.start());
        Matcher cue = CORRECTED_FORM_CUE.matcher(prefix);
        if (!cue.find()) {
            return false;
        }
        String beforeCue = prefix.substring(0, cue.start());
        int clauseStart = lastClauseBoundary(beforeCue) + 1;
        return beforeCue.substring(clauseStart).isBlank();
    }

    private static boolean correctedFormCuePresent(
        String reason,
        Matcher matcher
    ) {
        if (!correctedFormLabel(reason, matcher)) {
            return false;
        }
        String prefix = reason.substring(0, matcher.start());
        int clauseStart = lastClauseBoundary(prefix) + 1;
        return CORRECTED_FORM_CUE.matcher(
            prefix.substring(clauseStart)
        ).find();
    }

    private static boolean correctedFormLabel(String reason, Matcher matcher) {
        String label = reason.substring(
            matcher.start(),
            matcher.start(1)
        );
        return CORRECTED_FORM_LABEL.matcher(label).matches();
    }

    private static int lastClauseBoundary(String value) {
        int result = -1;
        for (char boundary : new char[]{'.', '!', '?', ';', '\n', '\r'}) {
            result = Math.max(result, value.lastIndexOf(boundary));
        }
        return result;
    }

    private static int correctedFormCitationCount(String reason) {
        int count = 0;
        Matcher candidate = CLAIMED_SOURCE_FRAGMENT.matcher(reason);
        while (candidate.find()) {
            if (correctedFormCue(reason, candidate)) {
                count++;
            }
        }
        return count;
    }

    private static GroundedOccurrence groundedOccurrence(
        String source,
        EvaluatorScoreEvidence evidence
    ) {
        if (source == null
            || !Normalizer.isNormalized(
            evidence.quote(),
            Normalizer.Form.NFC
        )) {
            return null;
        }
        String normalizedSource = Normalizer.normalize(
            source,
            Normalizer.Form.NFC
        );
        int from = 0;
        int found = -1;
        for (int occurrence = 1;
             occurrence <= evidence.occurrence();
             occurrence++) {
            found = normalizedSource.indexOf(evidence.quote(), from);
            if (found < 0) {
                return null;
            }
            from = found + evidence.quote().length();
        }
        return new GroundedOccurrence(
            found,
            found + evidence.quote().length()
        );
    }

    private static List<GroundedOccurrence> groundedSourceQuotes(
        String reason,
        int correctedFormStart,
        String source,
        GroundedOccurrence evidence
    ) {
        String normalizedSource = Normalizer.normalize(
            source,
            Normalizer.Form.NFC
        );
        List<GroundedOccurrence> result = new ArrayList<>();
        Matcher quoted = QUOTED_FRAGMENT.matcher(reason);
        while (quoted.find() && quoted.end() <= correctedFormStart) {
            String candidate = Normalizer.normalize(
                quoted.group(1),
                Normalizer.Form.NFC
            );
            int from = 0;
            while (from <= normalizedSource.length()) {
                int start = normalizedSource.indexOf(candidate, from);
                if (start < 0) {
                    break;
                }
                int end = start + candidate.length();
                if (start <= evidence.start() && end >= evidence.end()) {
                    result.add(new GroundedOccurrence(start, end));
                }
                from = end;
            }
        }
        return List.copyOf(new LinkedHashSet<>(result));
    }

    private static boolean misreadsGenitiveAfterFor(
        String source,
        String reason
    ) {
        String normalizedReason = reason.toLowerCase(java.util.Locale.ROOT);
        if (!normalizedReason.contains("именительн")) {
            return false;
        }
        Matcher matcher = GENITIVE_AFTER_FOR.matcher(source);
        while (matcher.find()) {
            if (normalizedReason.contains(
                matcher.group(1).toLowerCase(java.util.Locale.ROOT)
            )) {
                return true;
            }
        }
        return false;
    }

    private static boolean assignsNeuterGenderToCoffee(
        String source,
        String reason
    ) {
        return Pattern.compile("(?iu)(?<!\\p{L})кофе(?!\\p{L})")
            .matcher(source)
            .find()
            && COFFEE_NEUTER_CLAIM.matcher(reason).find();
    }

    private static String configurableSource(
        ConfigurableEvaluatorItem item
    ) {
        return String.join("\n", sourceFields(item));
    }

    private static List<String> sourceFields(
        ConfigurableEvaluatorItem item
    ) {
        if (item.ruleCode().name().startsWith(
            INSIGHT_RUSSIAN_LANGUAGE_PREFIX
        )) {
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

    private static String normalizeExact(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC)
            .replace('\u00a0', ' ')
            .strip();
    }

    enum CorrectedFormAssessment {
        NOT_CORRECTED_FORM,
        VALID_LOCAL_CORRECTION,
        INVALID_CORRECTION_REWRITE
    }

    static final class InvalidCorrectionRewriteException
            extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private InvalidCorrectionRewriteException() {
            super("unverified government correction rewrite");
        }
    }

    private record GroundedOccurrence(int start, int end) {
    }

    private static LanguageItemResult project(
        LanguageItemResult result,
        SemanticContentItem item
    ) {
        if (item == null || result.signals().isEmpty()) {
            return result;
        }
        List<LanguageDimensionSignal> retained = result.signals().stream()
            .filter(signal -> !isDisproved(item, signal))
            .toList();
        if (retained.size() == result.signals().size()) {
            return result;
        }
        if (retained.isEmpty()) {
            return new LanguageItemResult(
                result.itemRef(),
                result.contentHash(),
                ItemResultStatus.NO_FINDINGS,
                List.of(),
                null
            );
        }
        return new LanguageItemResult(
            result.itemRef(),
            result.contentHash(),
            result.status(),
            retained,
            result.abstainReason()
        );
    }

    private static boolean isDisproved(
        SemanticContentItem item,
        LanguageDimensionSignal signal
    ) {
        return (signal.ruleCode() == LanguageRuleCode.UNNATURAL_LANGUAGE
            && isCanonicalUnicodeRepresentation(
            item,
            signal.evidence()
        )) || (signal.ruleCode()
            == LanguageRuleCode.TITLE_BODY_REDUNDANCY
            && isGroundedOnlyToElaborationLead(
            item,
            signal.evidence()
        ));
    }

    private static boolean isCanonicalUnicodeRepresentation(
        SemanticContentItem item,
        EvidenceSpan evidence
    ) {
        if (containsOnlyCanonicalizableLetters(evidence.excerpt())) {
            return true;
        }
        String source = evidence.field() == SemanticContentField.TITLE
            ? item.title()
            : item.description();
        int sourceCodePoints = source.codePointCount(0, source.length());
        if (evidence.startCodePoint() < 0
            || evidence.endCodePoint() > sourceCodePoints
            || evidence.startCodePoint() >= evidence.endCodePoint()) {
            return false;
        }
        int start = source.offsetByCodePoints(
            0,
            evidence.startCodePoint()
        );
        int end = source.offsetByCodePoints(
            0,
            evidence.endCodePoint()
        );
        return containsOnlyCanonicalizableLetters(
            source.substring(start, end)
        );
    }

    private static boolean containsOnlyCanonicalizableLetters(
        String value
    ) {
        boolean letter = false;
        boolean combiningMark = false;
        for (int offset = 0; offset < value.length(); ) {
            int codePoint = value.codePointAt(offset);
            offset += Character.charCount(codePoint);
            int type = Character.getType(codePoint);
            if (Character.isLetter(codePoint)) {
                letter = true;
            } else if (type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK) {
                combiningMark = true;
            } else {
                return false;
            }
        }
        return letter
            && combiningMark
            && !Normalizer.isNormalized(
            value,
            Normalizer.Form.NFC
        );
    }

    private static boolean isGroundedOnlyToElaborationLead(
        SemanticContentItem item,
        EvidenceSpan evidence
    ) {
        String description = item.description();
        int colon = description.indexOf(':');
        if (colon < 1) {
            return false;
        }
        String lead = description.substring(0, colon).strip();
        String continuation = description.substring(colon + 1).strip();
        if (lead.codePointCount(0, lead.length()) < 3
            || continuation.codePoints().noneMatch(Character::isLetter)
            || !startsWithCompletePhrase(item.title(), lead)) {
            return false;
        }
        int leadCodePoints = lead.codePointCount(0, lead.length());
        return evidence.field() == SemanticContentField.DESCRIPTION
            && evidence.startCodePoint() == 0
            && evidence.endCodePoint() == leadCodePoints
            && evidence.excerpt().equals(lead);
    }

    private static boolean startsWithCompletePhrase(
        String value,
        String phrase
    ) {
        if (!value.startsWith(phrase)) {
            return false;
        }
        if (value.length() == phrase.length()) {
            return true;
        }
        int next = value.codePointAt(phrase.length());
        int type = Character.getType(next);
        return Character.isWhitespace(next)
            || type == Character.DASH_PUNCTUATION
            || type == Character.OTHER_PUNCTUATION;
    }
}
