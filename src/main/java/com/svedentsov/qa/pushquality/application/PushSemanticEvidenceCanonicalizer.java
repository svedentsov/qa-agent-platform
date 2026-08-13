package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Recomputes model-authored evidence coordinates from exact source excerpts.
 *
 * <p>The projector changes coordinates only when the NFC excerpt has exactly
 * one occurrence in the selected NFC source field. Missing or ambiguous
 * excerpts remain untouched and are therefore rejected by the downstream
 * grounding validator. It never changes a field, excerpt meaning, candidate,
 * classification or result state.</p>
 */
@Component
public final class PushSemanticEvidenceCanonicalizer {

    public static final String VERSION = "push-semantic-evidence-canonicalizer-v3";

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
                    canonicalizeEvaluatorScore(evaluator, numeric);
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

    private static ConfigurableEvaluatorScoreOutput canonicalizeEvaluatorScore(
        ConfigurableEvaluatorTaskInput input,
        ConfigurableEvaluatorScoreOutput output
    ) {
        Map<String, ConfigurableEvaluatorItem> items = input.items().stream()
            .collect(Collectors.toUnmodifiableMap(
                ConfigurableEvaluatorItem::itemRef,
                Function.identity()
            ));
        var results = output.results().stream()
            .map(result -> canonicalizeEvaluatorScoreResult(
                result,
                items.get(result.itemRef())
            ))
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

    private static ConfigurableEvaluatorScoreResult
    canonicalizeEvaluatorScoreResult(
        ConfigurableEvaluatorScoreResult result,
        ConfigurableEvaluatorItem item
    ) {
        if (item == null || result.evidence().isEmpty()) {
            return result;
        }
        var evidence = result.evidence().stream()
            .map(value -> canonicalizeScoreEvidence(item.content(), value))
            .toList();
        if (evidence.equals(result.evidence())) {
            return result;
        }
        return new ConfigurableEvaluatorScoreResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            result.score(),
            result.reason(),
            evidence
        );
    }

    /**
     * Restores only presentation-level drift in a model-selected quote.
     *
     * <p>Case, accidental outer whitespace, spacing immediately adjacent to
     * sentence punctuation and a typographic dash variant do not change which
     * contiguous source fragment the model selected. Word reordering, missing
     * words, lexical changes and reference-derived text are deliberately left
     * untouched so the grounding validator continues to reject them.</p>
     */
    private static EvaluatorScoreEvidence canonicalizeScoreEvidence(
        SemanticContentItem item,
        EvaluatorScoreEvidence evidence
    ) {
        String source = switch (evidence.field()) {
            case TITLE -> item.title();
            case DESCRIPTION -> item.description();
        };
        String normalizedSource = Normalizer.normalize(
            source,
            Normalizer.Form.NFC
        );
        String normalizedQuote = Normalizer.normalize(
            evidence.quote(),
            Normalizer.Form.NFC
        );
        if (occurrenceStart(
            normalizedSource,
            normalizedQuote,
            evidence.occurrence(),
            false
        ) >= 0) {
            return evidence;
        }
        String candidate = normalizedQuote.strip();
        if (candidate.isEmpty()) {
            return evidence;
        }
        int start = occurrenceStart(
            normalizedSource,
            candidate,
            evidence.occurrence(),
            true
        );
        if (start < 0) {
            return canonicalizePresentationDrift(
                evidence,
                normalizedSource,
                candidate
            );
        }
        String exactQuote = normalizedSource.substring(
            start,
            start + candidate.length()
        );
        return new EvaluatorScoreEvidence(
            evidence.field(),
            exactQuote,
            evidence.occurrence()
        );
    }

    private static EvaluatorScoreEvidence canonicalizePresentationDrift(
        EvaluatorScoreEvidence evidence,
        String source,
        String quote
    ) {
        PresentationIndex indexedSource = presentationIndex(source);
        String indexedQuote = presentationIndex(quote).text();
        if (indexedQuote.isEmpty()) {
            return evidence;
        }
        int start = occurrenceStart(
            indexedSource.text(),
            indexedQuote,
            evidence.occurrence(),
            false
        );
        if (start < 0) {
            return evidence;
        }
        int end = start + indexedQuote.length() - 1;
        String exactQuote = source.substring(
            indexedSource.sourceStarts()[start],
            indexedSource.sourceEnds()[end]
        );
        if (!presentationIndex(exactQuote).text().equals(indexedQuote)) {
            return evidence;
        }
        return new EvaluatorScoreEvidence(
            evidence.field(),
            exactQuote,
            evidence.occurrence()
        );
    }

    private static PresentationIndex presentationIndex(String value) {
        StringBuilder text = new StringBuilder(value.length());
        int[] starts = new int[value.length()];
        int[] ends = new int[value.length()];
        int size = 0;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isWhitespace(character)
                && adjacentToSentencePunctuation(value, index)) {
                continue;
            }
            text.append(canonicalPresentationCharacter(character));
            starts[size] = index;
            ends[size] = index + 1;
            size++;
        }
        return new PresentationIndex(
            text.toString(),
            java.util.Arrays.copyOf(starts, size),
            java.util.Arrays.copyOf(ends, size)
        );
    }

    private static boolean adjacentToSentencePunctuation(
        String value,
        int whitespaceIndex
    ) {
        int previous = whitespaceIndex - 1;
        while (previous >= 0
            && Character.isWhitespace(value.charAt(previous))) {
            previous--;
        }
        int next = whitespaceIndex + 1;
        while (next < value.length()
            && Character.isWhitespace(value.charAt(next))) {
            next++;
        }
        return previous >= 0
            && sentencePunctuation(value.charAt(previous))
            || next < value.length()
            && sentencePunctuation(value.charAt(next));
    }

    private static boolean sentencePunctuation(char value) {
        return value == ','
            || value == '.'
            || value == ';'
            || value == ':'
            || value == '!'
            || value == '?';
    }

    private static char canonicalPresentationCharacter(char value) {
        return dash(value) ? '-' : Character.toLowerCase(value);
    }

    private static boolean dash(char value) {
        return value == '-'
            || value == '\u058a'
            || value == '\u05be'
            || value == '\u1400'
            || value == '\u1806'
            || value >= '\u2010' && value <= '\u2015'
            || value == '\u2e17'
            || value == '\u2e1a'
            || value == '\u2e3a'
            || value == '\u2e3b'
            || value == '\u2e40'
            || value == '\u30a0'
            || value == '\ufe58'
            || value == '\ufe63'
            || value == '\uff0d';
    }

    private record PresentationIndex(
        String text,
        int[] sourceStarts,
        int[] sourceEnds
    ) {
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
        String source = switch (evidence.field()) {
            case TITLE -> item.title();
            case DESCRIPTION -> item.description();
        };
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
