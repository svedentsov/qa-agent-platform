package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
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

    public static final String VERSION =
            "push-semantic-evidence-canonicalizer-v1";

    public PushSemanticTaskOutput canonicalize(
            SemanticTaskInput input,
            PushSemanticTaskOutput output
    ) {
        SemanticTaskInput requiredInput =
                Objects.requireNonNull(input, "input");
        PushSemanticTaskOutput requiredOutput =
                Objects.requireNonNull(output, "output");
        if (!(requiredInput instanceof ContentTaskInput content)
                || requiredInput.taskType() != requiredOutput.taskType()) {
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
            case LanguageRelationOutput language ->
                    new LanguageRelationOutput(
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
