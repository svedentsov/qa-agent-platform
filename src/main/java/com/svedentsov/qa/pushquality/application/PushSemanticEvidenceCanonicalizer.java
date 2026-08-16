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
 * Recomputes legacy model-authored evidence coordinates from exact source
 * excerpts.
 *
 * <p>The projector changes coordinates only when the NFC excerpt has exactly
 * one occurrence in the selected NFC source field. Missing or ambiguous
 * excerpts remain untouched and are therefore rejected by the downstream
 * grounding validator. It never changes a field, excerpt meaning, candidate,
 * classification or result state. Numeric evaluator evidence is deliberately
 * never rewritten: the provider response must already contain a literal
 * source substring and the grounding validator rejects any drift.</p>
 */
@Component
public final class PushSemanticEvidenceCanonicalizer {

    public static final String VERSION = "push-semantic-evidence-canonicalizer-v4";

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
                case ConfigurableEvaluatorScoreOutput numeric -> numeric;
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
