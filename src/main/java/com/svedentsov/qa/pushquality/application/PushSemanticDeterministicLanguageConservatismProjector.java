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

    public static final String VERSION = "push-semantic-deterministic-language-conservatism-v5";
    private static final String RUSSIAN_LANGUAGE_PREFIX = "TOV_RUSSIAN_";
    private static final String INSIGHT_RUSSIAN_LANGUAGE_PREFIX =
        "INSIGHT_RUSSIAN_";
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
        String source = configurableSource(item);
        return repeatsIdenticalCorrection(reason)
            || lowercasesFieldInitial(sourceFields(item), reason)
            || claimsMissingSourceFragment(source, reason)
            || misreadsGenitiveAfterFor(source, reason)
            || assignsNeuterGenderToCoffee(source, reason);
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
        String source,
        String reason
    ) {
        Matcher matcher = CLAIMED_SOURCE_FRAGMENT.matcher(reason);
        while (matcher.find()) {
            if (!source.contains(normalizeExact(matcher.group(1)))) {
                return true;
            }
        }
        return false;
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
