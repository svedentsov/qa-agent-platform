package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Recomputes legacy model-authored evidence coordinates from exact source
 * excerpts.
 *
 * <p>The projector changes coordinates only when the NFC excerpt has exactly
 * one occurrence in the selected NFC source field. Missing or ambiguous
 * excerpts remain untouched and are therefore rejected by the downstream
 * grounding validator. For numeric evaluators, an incorrectly labelled field
 * is repaired after all same-field repairs when the exact quote is absent from
 * the declared field and occurs exactly once in the other push field.
 * Ambiguous or approximate cross-field matches remain untouched. It never changes excerpt meaning,
 * candidate, classification or result state. For numeric evaluators whose
 * contract requires evidence only for a deviation, evidence attached to a
 * perfect score remains untouched so the strict output contract rejects it.
 * Other numeric evidence is repaired only for a unique quote that differs solely by
 * letter case, е/ё, a dash code point, or their combination, or when the
 * provider appended exactly one terminal punctuation mark to an otherwise
 * unique exact source quote. The CRM number
 * exception evaluator also
 * restores a shortened range endpoint only when it maps to one exact range in
 * the source. It also restores the source order of one percentage and its
 * adjacent noun when the model returned those same two tokens in reverse and
 * the source match is unique. A complete long source field may also be restored after one
 * word-final Cyrillic inflection drift when the unchanged word stem is long
 * enough to make the mapping deterministic. The
 * {@code TOV_WORD_REPETITION} evaluator additionally permits one unique
 * same-length word-final inflection variant because that metric compares
 * repeated lemmas across fields. {@code TOV_USER_BENEFIT} permits one unique
 * bounded word-final inflection in an otherwise exact quote because provider
 * normalization of a cited product phrase must not turn an exact source
 * observation into a terminal model error. Short excerpts for every other evaluator,
 * whitespace, word order, non-final inflection and ambiguous matches remain
 * untouched and are therefore rejected by the downstream grounding
 * validator.</p>
 */
@Component
public final class PushSemanticEvidenceCanonicalizer {

    public static final String VERSION = "push-semantic-evidence-canonicalizer-v17";

    private static final int MIN_FULL_FIELD_NEAR_MATCH_CODE_POINTS = 24;
    private static final int MIN_SHARED_WORD_STEM_CODE_POINTS = 4;
    private static final int MIN_WORD_REPETITION_QUOTE_CODE_POINTS = 4;
    private static final int MIN_WORD_REPETITION_STEM_CODE_POINTS = 3;
    private static final String CRM_NUMBER_EXCEPTION_RULE =
        "TOV_CRM_NUMBER_EXCEPTION";
    private static final String USER_BENEFIT_RULE = "TOV_USER_BENEFIT";
    private static final String WORD_REPETITION_RULE = "TOV_WORD_REPETITION";
    private static final Pattern NUMBER_WITH_UNIT = Pattern.compile(
        "(?<number>\\p{N}+(?:[.,]\\p{N}+)?)(?:\\s+)(?<unit>\\p{L}+)",
        Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern PERCENT_WITH_NOUN = Pattern.compile(
        "(?<number>\\p{N}+(?:[.,]\\p{N}+)?)%\\s+"
            + "(?<noun>\\p{L}+(?:[\\p{Pd}-]\\p{L}+)*)",
        Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern WORD_TOKEN = Pattern.compile(
        "\\p{L}+",
        Pattern.UNICODE_CHARACTER_CLASS
    );

    public PushSemanticTaskOutput canonicalize(
        SemanticTaskInput input,
        PushSemanticTaskOutput output
    ) {
        SemanticTaskInput requiredInput =
            Objects.requireNonNull(input, "input");
        PushSemanticTaskOutput requiredOutput =
            Objects.requireNonNull(output, "output");
        if (requiredInput.taskType() != requiredOutput.taskType()) {
            return requiredOutput;
        }
        if (requiredInput instanceof ConfigurableEvaluatorTaskInput evaluator) {
            return switch (requiredOutput) {
                case ConfigurableEvaluatorOutput categorical ->
                    canonicalizeEvaluator(evaluator, categorical);
                case ConfigurableEvaluatorScoreOutput numeric ->
                    canonicalizeNumericEvaluator(evaluator, numeric);
                default -> requiredOutput;
            };
        }
        if (!(requiredInput instanceof ContentTaskInput content)) {
            return requiredOutput;
        }
        Map<String, SemanticContentItem> items = content.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                SemanticContentItem::itemRef,
                Function.identity()
            ));
        return switch (requiredOutput) {
            case ClaimExtractOutput claims -> new ClaimExtractOutput(
                claims.schemaVersion(),
                claims.results().stream()
                    .map(result -> canonicalizeClaim(
                        result,
                        items.get(result.itemRef())
                    ))
                    .toList()
            );
            case LanguageRelationOutput language -> new LanguageRelationOutput(
                language.schemaVersion(),
                language.results().stream()
                    .map(result -> canonicalizeLanguage(
                        result,
                        items.get(result.itemRef())
                    ))
                    .toList()
            );
            case ToneSafetyOutput tone -> new ToneSafetyOutput(
                tone.schemaVersion(),
                tone.results().stream()
                    .map(result -> canonicalizeTone(
                        result,
                        items.get(result.itemRef())
                    ))
                    .toList()
            );
            default -> requiredOutput;
        };
    }

    private static ConfigurableEvaluatorOutput canonicalizeEvaluator(
        ConfigurableEvaluatorTaskInput input,
        ConfigurableEvaluatorOutput output
    ) {
        Map<String, ConfigurableEvaluatorItem> items = input.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                ConfigurableEvaluatorItem::itemRef,
                Function.identity()
            ));
        return new ConfigurableEvaluatorOutput(
            output.schemaVersion(),
            output.evaluatorGroup(),
            output.evaluatorVersion(),
            output.results().stream()
                .map(result -> canonicalizeEvaluatorResult(
                    result,
                    items.get(result.itemRef())
                ))
                .toList()
        );
    }

    private static ConfigurableEvaluatorScoreOutput canonicalizeNumericEvaluator(
        ConfigurableEvaluatorTaskInput input,
        ConfigurableEvaluatorScoreOutput output
    ) {
        Map<String, ConfigurableEvaluatorItem> items = input.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                ConfigurableEvaluatorItem::itemRef,
                Function.identity()
            ));
        Set<SemanticContentField> allowedEvidenceFields = Set.copyOf(
            PushConfigurableEvaluatorEvidenceFields.declared(
                input.runtimeConfiguration()
            )
        );
        var canonical = output.results().stream()
            .map(result -> canonicalizeNumericResult(
                result,
                items.get(result.itemRef()),
                allowedEvidenceFields
            ))
            .toList();
        boolean unchanged = java.util.stream.IntStream
            .range(0, canonical.size())
            .allMatch(index -> canonical.get(index) == output.results().get(index));
        return unchanged ? output : new ConfigurableEvaluatorScoreOutput(
            output.schemaVersion(),
            output.evaluatorGroup(),
            output.evaluatorVersion(),
            canonical
        );
    }

    private static ConfigurableEvaluatorScoreResult canonicalizeNumericResult(
        ConfigurableEvaluatorScoreResult result,
        ConfigurableEvaluatorItem item,
        Set<SemanticContentField> allowedEvidenceFields
    ) {
        if (item == null || result.evidence().isEmpty()) {
            return result;
        }
        var canonical = result.evidence().stream()
            .map(evidence -> canonicalizeNumericEvidence(
                item,
                result.ruleCode(),
                evidence,
                allowedEvidenceFields
            ))
            .toList();
        boolean unchanged = java.util.stream.IntStream
            .range(0, canonical.size())
            .allMatch(index -> canonical.get(index) == result.evidence().get(index));
        return unchanged ? result : new ConfigurableEvaluatorScoreResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            result.score(),
            result.reason(),
            canonical
        );
    }

    private static EvaluatorScoreEvidence canonicalizeNumericEvidence(
        ConfigurableEvaluatorItem item,
        EvaluatorRuleCode ruleCode,
        EvaluatorScoreEvidence evidence,
        Set<SemanticContentField> allowedEvidenceFields
    ) {
        if (!allowedEvidenceFields.contains(evidence.field())) {
            return evidence;
        }
        String source = PushConfigurableEvaluatorEvidenceFields.source(
            item.content(),
            evidence.field()
        );
        if (source == null) {
            return evidence;
        }
        String normalizedSource = Normalizer.normalize(source, Normalizer.Form.NFC);
        String quote = evidence.quote();
        if (!Normalizer.isNormalized(quote, Normalizer.Form.NFC)) {
            return evidence;
        }
        if (occurrenceStart(
            normalizedSource,
            quote,
            evidence.occurrence(),
            false
        ) >= 0) {
            return evidence;
        }
        if (exactOccurrenceCount(normalizedSource, quote, 2) == 1) {
            // The quote and field are already byte-exact and identify one
            // unique source fragment. A provider can still number that sole
            // fragment as occurrence 2 by counting the same word in another
            // field. Repair only this unambiguous coordinate; zero or
            // multiple same-field matches remain fail-closed below.
            return new EvaluatorScoreEvidence(
                evidence.field(),
                quote,
                1
            );
        }
        if (exactOccurrenceCount(
            normalizedSource,
            quote,
            evidence.occurrence()
        ) > 0) {
            return evidence;
        }
        String exactDashVariant = uniqueDashEquivalentSubstring(
            normalizedSource,
            quote
        );
        if (exactDashVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactDashVariant,
                evidence.occurrence()
            );
        }
        String exactCaseVariant = uniqueCaseEquivalentSubstring(
            normalizedSource,
            quote
        );
        if (exactCaseVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactCaseVariant,
                evidence.occurrence()
            );
        }
        String exactYoVariant = uniqueYoEquivalentSubstring(
            normalizedSource,
            quote
        );
        if (exactYoVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactYoVariant,
                evidence.occurrence()
            );
        }
        String exactCaseAndDashVariant = uniqueCaseAndDashEquivalentSubstring(
            normalizedSource,
            quote
        );
        if (exactCaseAndDashVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactCaseAndDashVariant,
                evidence.occurrence()
            );
        }
        String exactTerminalPunctuationVariant =
            uniqueProviderAddedTerminalPunctuationVariant(
                normalizedSource,
                quote
            );
        if (exactTerminalPunctuationVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactTerminalPunctuationVariant,
                evidence.occurrence()
            );
        }
        String exactRangeVariant = CRM_NUMBER_EXCEPTION_RULE.equals(
            ruleCode.name()
        )
            ? uniqueNumericRangeEndpointExpansion(normalizedSource, quote)
            : null;
        if (exactRangeVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactRangeVariant,
                evidence.occurrence()
            );
        }
        String exactPercentageVariant = CRM_NUMBER_EXCEPTION_RULE.equals(
            ruleCode.name()
        )
            ? uniqueCrmPercentageNounOrderVariant(normalizedSource, quote)
            : null;
        if (exactPercentageVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactPercentageVariant,
                evidence.occurrence()
            );
        }
        String exactFullFieldVariant = fullFieldSingleInflectionVariant(
            normalizedSource,
            quote
        );
        if (exactFullFieldVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactFullFieldVariant,
                evidence.occurrence()
            );
        }
        String exactWordVariant = WORD_REPETITION_RULE.equals(ruleCode.name())
            ? uniqueWordFinalInflectionSubstring(normalizedSource, quote)
            : USER_BENEFIT_RULE.equals(ruleCode.name())
                ? uniqueUserBenefitInflectionSubstring(
                    normalizedSource,
                    quote
                )
                : null;
        if (exactWordVariant != null) {
            return new EvaluatorScoreEvidence(
                evidence.field(),
                exactWordVariant,
                evidence.occurrence()
            );
        }
        if (exactOccurrenceCount(normalizedSource, quote, 1) != 0
            || uniqueUserBenefitInflectionSubstring(
                normalizedSource,
                quote
            ) != null) {
            return evidence;
        }
        SemanticContentField alternateField =
            PushConfigurableEvaluatorEvidenceFields.pairedField(
                evidence.field()
            );
        if (!allowedEvidenceFields.contains(alternateField)) {
            return evidence;
        }
        String alternateValue = PushConfigurableEvaluatorEvidenceFields
            .source(item.content(), alternateField);
        if (alternateValue == null) {
            return evidence;
        }
        String alternateSource = Normalizer.normalize(
            alternateValue,
            Normalizer.Form.NFC
        );
        return exactOccurrenceCount(alternateSource, quote, 2) == 1
            ? new EvaluatorScoreEvidence(
                alternateField,
                quote,
                evidence.occurrence()
            )
            : evidence;
    }

    private static String uniqueNumericRangeEndpointExpansion(
        String source,
        String quote
    ) {
        Matcher quoteMatcher = NUMBER_WITH_UNIT.matcher(quote);
        if (!quoteMatcher.matches()) {
            return null;
        }
        Pattern rangePattern = Pattern.compile(
            "(?<![\\p{L}\\p{N}])"
                + Pattern.quote(quoteMatcher.group("number"))
                + "\\s*[\\p{Pd}-]\\s*"
                + "\\p{N}+(?:[.,]\\p{N}+)?\\s+"
                + Pattern.quote(quoteMatcher.group("unit"))
                + "(?![\\p{L}\\p{N}])",
            Pattern.UNICODE_CHARACTER_CLASS
        );
        Matcher rangeMatcher = rangePattern.matcher(source);
        if (!rangeMatcher.find()) {
            return null;
        }
        String unique = rangeMatcher.group();
        return rangeMatcher.find() ? null : unique;
    }

    private static String uniqueCrmPercentageNounOrderVariant(
        String source,
        String quote
    ) {
        Matcher quoteMatcher = PERCENT_WITH_NOUN.matcher(quote);
        if (!quoteMatcher.matches()) {
            return null;
        }
        Pattern sourcePattern = Pattern.compile(
            "(?<![\\p{L}\\p{N}])"
                + Pattern.quote(quoteMatcher.group("noun"))
                + "\\s+"
                + Pattern.quote(quoteMatcher.group("number"))
                + "%(?![%\\p{L}\\p{N}])",
            Pattern.UNICODE_CHARACTER_CLASS
                | Pattern.CASE_INSENSITIVE
                | Pattern.UNICODE_CASE
        );
        Matcher sourceMatcher = sourcePattern.matcher(source);
        if (!sourceMatcher.find()) {
            return null;
        }
        String unique = sourceMatcher.group();
        return sourceMatcher.find() ? null : unique;
    }

    private static String uniqueProviderAddedTerminalPunctuationVariant(
        String source,
        String quote
    ) {
        if (quote.codePointCount(0, quote.length()) < 2) {
            return null;
        }
        int punctuation = quote.codePointBefore(quote.length());
        if (!isTerminalPunctuation(punctuation)) {
            return null;
        }
        int candidateEnd = quote.offsetByCodePoints(quote.length(), -1);
        String candidate = quote.substring(0, candidateEnd);
        if (candidate.isBlank()
            || Character.isWhitespace(candidate.codePointBefore(
                candidate.length()
            ))) {
            return null;
        }
        return exactOccurrenceCount(source, candidate, 2) == 1
            ? candidate
            : null;
    }

    private static boolean isTerminalPunctuation(int codePoint) {
        return codePoint == '.'
            || codePoint == '!'
            || codePoint == '?'
            || codePoint == ';'
            || codePoint == ':'
            || codePoint == 0x2026;
    }

    private static int exactOccurrenceCount(
        String source,
        String quote,
        int limit
    ) {
        if (quote.isEmpty()) {
            return 0;
        }
        int count = 0;
        int from = 0;
        while (count < limit) {
            int found = source.indexOf(quote, from);
            if (found < 0) {
                return count;
            }
            count++;
            from = found + quote.length();
        }
        return count;
    }

    private static String uniqueDashEquivalentSubstring(
        String source,
        String quote
    ) {
        int[] sourcePoints = source.codePoints().toArray();
        int[] quotePoints = quote.codePoints().toArray();
        if (quotePoints.length == 0 || quotePoints.length > sourcePoints.length) {
            return null;
        }
        int matchStart = -1;
        for (int start = 0;
             start <= sourcePoints.length - quotePoints.length;
             start++) {
            boolean equal = true;
            boolean dashDrift = false;
            for (int offset = 0; offset < quotePoints.length; offset++) {
                int sourcePoint = sourcePoints[start + offset];
                int quotePoint = quotePoints[offset];
                if (sourcePoint == quotePoint) {
                    continue;
                }
                if (!isDash(sourcePoint) || !isDash(quotePoint)) {
                    equal = false;
                    break;
                }
                dashDrift = true;
            }
            if (!equal || !dashDrift) {
                continue;
            }
            if (matchStart >= 0) {
                return null;
            }
            matchStart = start;
        }
        if (matchStart < 0) {
            return null;
        }
        int startChar = source.offsetByCodePoints(0, matchStart);
        int endChar = source.offsetByCodePoints(
            startChar,
            quotePoints.length
        );
        return source.substring(startChar, endChar);
    }

    private static boolean isDash(int codePoint) {
        return codePoint == '-'
            || codePoint == 0x2010
            || codePoint == 0x2011
            || codePoint == 0x2012
            || codePoint == 0x2013
            || codePoint == 0x2014
            || codePoint == 0x2212;
    }

    private static String uniqueCaseEquivalentSubstring(
        String source,
        String quote
    ) {
        if (quote.isEmpty() || quote.length() > source.length()) {
            return null;
        }
        int first = indexOfIgnoreCase(source, quote, 0);
        if (first < 0) {
            return null;
        }
        int second = indexOfIgnoreCase(
            source,
            quote,
            first + quote.length()
        );
        return second < 0
            ? source.substring(first, first + quote.length())
            : null;
    }

    private static String uniqueCaseAndDashEquivalentSubstring(
        String source,
        String quote
    ) {
        int[] sourcePoints = source.codePoints().toArray();
        int[] quotePoints = quote.codePoints().toArray();
        if (quotePoints.length == 0 || quotePoints.length > sourcePoints.length) {
            return null;
        }
        int matchStart = -1;
        for (int start = 0;
             start <= sourcePoints.length - quotePoints.length;
             start++) {
            boolean equal = true;
            boolean caseDrift = false;
            boolean dashDrift = false;
            for (int offset = 0; offset < quotePoints.length; offset++) {
                int sourcePoint = sourcePoints[start + offset];
                int quotePoint = quotePoints[offset];
                if (sourcePoint == quotePoint) {
                    continue;
                }
                if (isDash(sourcePoint) && isDash(quotePoint)) {
                    dashDrift = true;
                    continue;
                }
                if (Character.toLowerCase(sourcePoint)
                    == Character.toLowerCase(quotePoint)) {
                    caseDrift = true;
                    continue;
                }
                equal = false;
                break;
            }
            if (!equal || !caseDrift || !dashDrift) {
                continue;
            }
            if (matchStart >= 0) {
                return null;
            }
            matchStart = start;
        }
        if (matchStart < 0) {
            return null;
        }
        int startChar = source.offsetByCodePoints(0, matchStart);
        int endChar = source.offsetByCodePoints(
            startChar,
            quotePoints.length
        );
        return source.substring(startChar, endChar);
    }

    private static String uniqueYoEquivalentSubstring(
        String source,
        String quote
    ) {
        int[] sourcePoints = source.codePoints().toArray();
        int[] quotePoints = quote.codePoints().toArray();
        if (quotePoints.length == 0 || quotePoints.length > sourcePoints.length) {
            return null;
        }
        int matchStart = -1;
        for (int start = 0;
             start <= sourcePoints.length - quotePoints.length;
             start++) {
            boolean equal = true;
            boolean yoDrift = false;
            for (int offset = 0; offset < quotePoints.length; offset++) {
                int sourcePoint = sourcePoints[start + offset];
                int quotePoint = quotePoints[offset];
                if (sourcePoint == quotePoint) {
                    continue;
                }
                if (foldYo(sourcePoint) != foldYo(quotePoint)) {
                    equal = false;
                    break;
                }
                yoDrift = yoDrift
                    || isYo(sourcePoint)
                    || isYo(quotePoint);
            }
            if (!equal || !yoDrift) {
                continue;
            }
            if (matchStart >= 0) {
                return null;
            }
            matchStart = start;
        }
        if (matchStart < 0) {
            return null;
        }
        int startChar = source.offsetByCodePoints(0, matchStart);
        int endChar = source.offsetByCodePoints(
            startChar,
            quotePoints.length
        );
        return source.substring(startChar, endChar);
    }

    private static int foldYo(int codePoint) {
        int lower = Character.toLowerCase(codePoint);
        return lower == 'ё' ? 'е' : lower;
    }

    private static boolean isYo(int codePoint) {
        return Character.toLowerCase(codePoint) == 'ё';
    }

    private static String fullFieldSingleInflectionVariant(
        String source,
        String quote
    ) {
        int[] sourcePoints = source.codePoints().toArray();
        int[] quotePoints = quote.codePoints().toArray();
        if (sourcePoints.length != quotePoints.length
            || sourcePoints.length < MIN_FULL_FIELD_NEAR_MATCH_CODE_POINTS) {
            return null;
        }
        int mismatch = -1;
        for (int index = 0; index < sourcePoints.length; index++) {
            if (sourcePoints[index] == quotePoints[index]
                || Character.toLowerCase(sourcePoints[index])
                == Character.toLowerCase(quotePoints[index])) {
                continue;
            }
            if (mismatch >= 0) {
                return null;
            }
            mismatch = index;
        }
        if (mismatch < 0
            || !isCyrillicLetter(sourcePoints[mismatch])
            || !isCyrillicLetter(quotePoints[mismatch])
            || !isWordEnd(sourcePoints, mismatch)
            || !isWordEnd(quotePoints, mismatch)) {
            return null;
        }
        int sharedStem = 0;
        for (int index = mismatch - 1;
             index >= 0
                 && Character.isLetter(sourcePoints[index])
                 && Character.isLetter(quotePoints[index])
                 && Character.toLowerCase(sourcePoints[index])
                 == Character.toLowerCase(quotePoints[index]);
             index--) {
            sharedStem++;
        }
        return sharedStem >= MIN_SHARED_WORD_STEM_CODE_POINTS
            ? source
            : null;
    }

    private static boolean isWordEnd(int[] points, int index) {
        return index == points.length - 1
            || !Character.isLetterOrDigit(points[index + 1]);
    }

    private static boolean isCyrillicLetter(int codePoint) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
        return Character.isLetter(codePoint)
            && (block == Character.UnicodeBlock.CYRILLIC
                || block == Character.UnicodeBlock.CYRILLIC_SUPPLEMENTARY
                || block == Character.UnicodeBlock.CYRILLIC_EXTENDED_A
                || block == Character.UnicodeBlock.CYRILLIC_EXTENDED_B
                || block == Character.UnicodeBlock.CYRILLIC_EXTENDED_C);
    }

    private static String uniqueWordFinalInflectionSubstring(
        String source,
        String quote
    ) {
        int[] sourcePoints = source.codePoints().toArray();
        int[] quotePoints = quote.codePoints().toArray();
        if (quotePoints.length < MIN_WORD_REPETITION_QUOTE_CODE_POINTS
            || quotePoints.length > sourcePoints.length
            || java.util.Arrays.stream(quotePoints)
                .anyMatch(point -> !isCyrillicLetter(point))) {
            return null;
        }
        int matchStart = -1;
        for (int start = 0;
             start <= sourcePoints.length - quotePoints.length;
             start++) {
            int end = start + quotePoints.length;
            if ((start > 0
                && Character.isLetterOrDigit(sourcePoints[start - 1]))
                || (end < sourcePoints.length
                && Character.isLetterOrDigit(sourcePoints[end]))) {
                continue;
            }
            boolean candidate = true;
            for (int offset = 0;
                 offset < quotePoints.length - 1;
                 offset++) {
                if (Character.toLowerCase(sourcePoints[start + offset])
                    != Character.toLowerCase(quotePoints[offset])) {
                    candidate = false;
                    break;
                }
            }
            int sourceEnding = sourcePoints[end - 1];
            int quoteEnding = quotePoints[quotePoints.length - 1];
            if (!candidate
                || Character.toLowerCase(sourceEnding)
                == Character.toLowerCase(quoteEnding)
                || !isCyrillicLetter(sourceEnding)
                || !isCyrillicLetter(quoteEnding)
                || quotePoints.length - 1
                < MIN_WORD_REPETITION_STEM_CODE_POINTS) {
                continue;
            }
            if (matchStart >= 0) {
                return null;
            }
            matchStart = start;
        }
        if (matchStart < 0) {
            return null;
        }
        int startChar = source.offsetByCodePoints(0, matchStart);
        int endChar = source.offsetByCodePoints(
            startChar,
            quotePoints.length
        );
        return source.substring(startChar, endChar);
    }

    private static String uniqueUserBenefitInflectionSubstring(
        String source,
        String quote
    ) {
        String singleWord = uniqueWordFinalInflectionSubstring(source, quote);
        if (singleWord != null) {
            return singleWord;
        }
        var quoteWords = WORD_TOKEN.matcher(quote).results().toList();
        if (quoteWords.isEmpty()
            || quoteWords.getFirst().start() != 0
            || quoteWords.getLast().end() != quote.length()
            || quoteWords.stream().anyMatch(word -> !cyrillicWord(
                quote.substring(word.start(), word.end())
            ))) {
            return null;
        }
        var sourceWords = WORD_TOKEN.matcher(source).results().toList();
        if (quoteWords.size() > sourceWords.size()) {
            return null;
        }
        String unique = null;
        for (int start = 0;
             start <= sourceWords.size() - quoteWords.size();
             start++) {
            boolean candidate = true;
            int inflectionDrifts = 0;
            for (int index = 0; index < quoteWords.size(); index++) {
                var quoteWord = quoteWords.get(index);
                var sourceWord = sourceWords.get(start + index);
                String expected = quote.substring(
                    quoteWord.start(),
                    quoteWord.end()
                );
                String observed = source.substring(
                    sourceWord.start(),
                    sourceWord.end()
                );
                if (!expected.equalsIgnoreCase(observed)) {
                    if (!wordFinalInflectionEquivalent(observed, expected)) {
                        candidate = false;
                        break;
                    }
                    inflectionDrifts++;
                }
                if (index + 1 < quoteWords.size()) {
                    var nextQuote = quoteWords.get(index + 1);
                    var nextSource = sourceWords.get(start + index + 1);
                    String quoteSeparator = quote.substring(
                        quoteWord.end(),
                        nextQuote.start()
                    );
                    String sourceSeparator = source.substring(
                        sourceWord.end(),
                        nextSource.start()
                    );
                    if (!quoteSeparator.equals(sourceSeparator)) {
                        candidate = false;
                        break;
                    }
                }
            }
            if (!candidate || inflectionDrifts != 1) {
                continue;
            }
            var first = sourceWords.get(start);
            var last = sourceWords.get(start + quoteWords.size() - 1);
            String exact = source.substring(first.start(), last.end());
            if (unique != null) {
                return null;
            }
            unique = exact;
        }
        return unique;
    }

    private static boolean wordFinalInflectionEquivalent(
        String sourceWord,
        String quoteWord
    ) {
        if (!cyrillicWord(sourceWord) || !cyrillicWord(quoteWord)) {
            return false;
        }
        int[] sourcePoints = sourceWord.toLowerCase(
            java.util.Locale.ROOT
        ).codePoints().toArray();
        int[] quotePoints = quoteWord.toLowerCase(
            java.util.Locale.ROOT
        ).codePoints().toArray();
        int shared = 0;
        while (shared < sourcePoints.length
            && shared < quotePoints.length
            && sourcePoints[shared] == quotePoints[shared]) {
            shared++;
        }
        return shared >= MIN_WORD_REPETITION_STEM_CODE_POINTS
            && sourcePoints.length - shared <= 3
            && quotePoints.length - shared <= 3;
    }

    private static boolean cyrillicWord(String value) {
        return !value.isEmpty()
            && value.codePoints().allMatch(
                PushSemanticEvidenceCanonicalizer::isCyrillicLetter
            );
    }

    private static int occurrenceStart(
        String source,
        String quote,
        int requestedOccurrence,
        boolean ignoreCase
    ) {
        if (quote.isEmpty()) {
            return -1;
        }
        int from = 0;
        int found = -1;
        for (int occurrence = 1;
             occurrence <= requestedOccurrence;
             occurrence++) {
            found = ignoreCase
                ? indexOfIgnoreCase(source, quote, from)
                : source.indexOf(quote, from);
            if (found < 0) {
                return -1;
            }
            from = found + quote.length();
        }
        return found;
    }

    private static int indexOfIgnoreCase(
        String source,
        String quote,
        int from
    ) {
        int last = source.length() - quote.length();
        for (int index = from; index <= last; index++) {
            if (source.regionMatches(true, index, quote, 0, quote.length())) {
                return index;
            }
        }
        return -1;
    }

    private static ConfigurableEvaluatorResult canonicalizeEvaluatorResult(
        ConfigurableEvaluatorResult result,
        ConfigurableEvaluatorItem item
    ) {
        if (item == null || result.evidence() == null) {
            return result;
        }
        EvidenceSpan evidence = result.evidence();
        EvidenceSpan canonical = item.evidenceWindows().stream()
            .filter(window -> window.field() == evidence.field()
                && window.startCodePoint()
                == evidence.startCodePoint()
                && window.endCodePoint() == evidence.endCodePoint())
            .findFirst()
            .orElseGet(() -> exactWindowByText(item, evidence));
        if (canonical == evidence) {
            return result;
        }
        return new ConfigurableEvaluatorResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            result.outcome(),
            result.reasonCode(),
            canonical,
            result.rationaleCode(),
            result.abstainReason()
        );
    }

    private static EvidenceSpan exactWindowByText(
        ConfigurableEvaluatorItem item,
        EvidenceSpan evidence
    ) {
        String expected = Normalizer.normalize(
            evidence.excerpt(),
            Normalizer.Form.NFC
        );
        var matches = item.evidenceWindows().stream()
            .filter(window -> window.field() == evidence.field())
            .filter(window -> Normalizer.normalize(
                window.excerpt(),
                Normalizer.Form.NFC
            ).equals(expected))
            .limit(2)
            .toList();
        return matches.size() == 1 ? matches.getFirst() : evidence;
    }

    private static ClaimItemResult canonicalizeClaim(
        ClaimItemResult result,
        SemanticContentItem item
    ) {
        if (item == null || result.claimCandidates().isEmpty()) {
            return result;
        }
        return new ClaimItemResult(
            result.itemRef(),
            result.contentHash(),
            result.status(),
            result.claimCandidates().stream()
                .map(candidate -> new ClaimCandidate(
                    candidate.claimType(),
                    canonicalizeSpan(
                        item,
                        candidate.evidence()
                    ),
                    candidate.normalizedLiteral(),
                    candidate.rationaleCode()
                ))
                .toList(),
            result.abstainReason()
        );
    }

    private static LanguageItemResult canonicalizeLanguage(
        LanguageItemResult result,
        SemanticContentItem item
    ) {
        if (item == null || result.signals().isEmpty()) {
            return result;
        }
        return new LanguageItemResult(
            result.itemRef(),
            result.contentHash(),
            result.status(),
            result.signals().stream()
                .map(signal -> canonicalizeSignal(item, signal))
                .toList(),
            result.abstainReason()
        );
    }

    private static LanguageDimensionSignal canonicalizeSignal(
        SemanticContentItem item,
        LanguageDimensionSignal signal
    ) {
        if (signal.evidence() == null) {
            return signal;
        }
        return new LanguageDimensionSignal(
            signal.dimension(),
            signal.ordinalValue(),
            signal.ruleCode(),
            canonicalizeSpan(item, signal.evidence()),
            signal.rationaleCode()
        );
    }

    private static ToneItemResult canonicalizeTone(
        ToneItemResult result,
        SemanticContentItem item
    ) {
        if (item == null || result.candidates().isEmpty()) {
            return result;
        }
        return new ToneItemResult(
            result.itemRef(),
            result.contentHash(),
            result.status(),
            result.candidates().stream()
                .map(candidate -> new ToneCandidate(
                    candidate.category(),
                    canonicalizeSpan(
                        item,
                        candidate.evidence()
                    ),
                    candidate.rationaleCode()
                ))
                .toList(),
            result.abstainReason()
        );
    }

    private static EvidenceSpan canonicalizeSpan(
        SemanticContentItem item,
        EvidenceSpan evidence
    ) {
        String source = PushConfigurableEvaluatorEvidenceFields.source(
            item,
            evidence.field()
        );
        if (source == null) {
            return evidence;
        }
        String normalizedSource = Normalizer.normalize(
            source,
            Normalizer.Form.NFC
        );
        String normalizedExcerpt = Normalizer.normalize(
            evidence.excerpt(),
            Normalizer.Form.NFC
        );
        int first = normalizedSource.indexOf(normalizedExcerpt);
        if (first < 0
            || normalizedSource.indexOf(
            normalizedExcerpt,
            first + 1
        ) >= 0) {
            return evidence;
        }
        int startCodePoint = normalizedSource.codePointCount(0, first);
        int endCodePoint = Math.addExact(
            startCodePoint,
            normalizedExcerpt.codePointCount(
                0,
                normalizedExcerpt.length()
            )
        );
        return new EvidenceSpan(
            evidence.field(),
            startCodePoint,
            endCodePoint,
            normalizedExcerpt
        );
    }
}
