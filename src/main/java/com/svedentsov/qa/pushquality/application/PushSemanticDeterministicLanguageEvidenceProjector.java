package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicSignalEnricher.DeterministicEvidenceHint;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicSignalEnricher
        .EXPLICIT_TEMPORAL_CONTRADICTION;
import static com.svedentsov.qa.pushquality.application
        .PushSemanticDeterministicSignalEnricher
        .UNRESOLVED_DEMONSTRATIVE;

/**
 * Projects a model-selected language signal onto one unique trusted hint.
 *
 * <p>The projector never creates or removes a signal and never changes its
 * ordinal value or result state. Ambiguous hints or model selections remain
 * untouched and are rejected by the normal grounding boundary when needed.</p>
 */
@Component
public final class PushSemanticDeterministicLanguageEvidenceProjector {

    public static final String VERSION =
            "push-semantic-deterministic-language-evidence-v1";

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

    private static LanguageItemResult project(
            LanguageItemResult result,
            SemanticContentItem item
    ) {
        if (item == null || result.signals().isEmpty()) {
            return result;
        }
        List<CanonicalHint> hints = canonicalHints(item);
        if (hints.isEmpty()) {
            return result;
        }
        return new LanguageItemResult(
                result.itemRef(),
                result.contentHash(),
                result.status(),
                result.signals().stream()
                        .map(signal -> project(
                                signal,
                                result.signals(),
                                hints
                        ))
                        .toList(),
                result.abstainReason()
        );
    }

    private static LanguageDimensionSignal project(
            LanguageDimensionSignal signal,
            List<LanguageDimensionSignal> signals,
            List<CanonicalHint> hints
    ) {
        List<CanonicalHint> matching = hints.stream()
                .filter(hint -> containsHint(signal.evidence(), hint))
                .toList();
        if (matching.size() != 1) {
            return signal;
        }
        CanonicalHint hint = matching.getFirst();
        if (signals.stream()
                .filter(value -> containsHint(value.evidence(), hint))
                .count() != 1) {
            return signal;
        }
        LanguageDimension targetDimension = targetDimension(hint);
        if (targetDimension == null || signals.stream().anyMatch(
                value -> value != signal
                        && value.dimension() == targetDimension
        )) {
            return signal;
        }
        return switch (hint.signalCode()) {
            case UNRESOLVED_DEMONSTRATIVE -> new LanguageDimensionSignal(
                    LanguageDimension.CLARITY,
                    signal.ordinalValue(),
                    LanguageRuleCode.UNCLEAR_MESSAGE,
                    hint.evidence(),
                    RationaleCode.LOCAL_LANGUAGE_DEFECT
            );
            case EXPLICIT_TEMPORAL_CONTRADICTION ->
                    new LanguageDimensionSignal(
                            LanguageDimension.TITLE_BODY_CONSISTENCY,
                            signal.ordinalValue(),
                            LanguageRuleCode.TITLE_BODY_CONTRADICTION,
                            hint.evidence(),
                            RationaleCode.TITLE_BODY_RELATION
                    );
            default -> signal;
        };
    }

    private static LanguageDimension targetDimension(CanonicalHint hint) {
        return switch (hint.signalCode()) {
            case UNRESOLVED_DEMONSTRATIVE -> LanguageDimension.CLARITY;
            case EXPLICIT_TEMPORAL_CONTRADICTION ->
                    LanguageDimension.TITLE_BODY_CONSISTENCY;
            default -> null;
        };
    }

    private static List<CanonicalHint> canonicalHints(
            SemanticContentItem item
    ) {
        return PushSemanticDeterministicSignalEnricher.evidenceHints(
                        item.deterministicSignals(),
                        item.locale(),
                        item.title(),
                        item.description()
                ).stream()
                .map(hint -> canonicalHint(item, hint))
                .filter(Objects::nonNull)
                .toList();
    }

    private static CanonicalHint canonicalHint(
            SemanticContentItem item,
            DeterministicEvidenceHint hint
    ) {
        String source = switch (hint.field()) {
            case TITLE -> item.title();
            case DESCRIPTION -> item.description();
        };
        String normalizedSource = Normalizer.normalize(
                source,
                Normalizer.Form.NFC
        );
        String excerpt = Normalizer.normalize(
                hint.excerpt(),
                Normalizer.Form.NFC
        );
        int first = normalizedSource.indexOf(excerpt);
        if (first < 0 || normalizedSource.indexOf(
                excerpt,
                first + 1
        ) >= 0) {
            return null;
        }
        int start = normalizedSource.codePointCount(0, first);
        return new CanonicalHint(
                hint.signalCode(),
                new EvidenceSpan(
                        hint.field(),
                        start,
                        Math.addExact(
                                start,
                                excerpt.codePointCount(0, excerpt.length())
                        ),
                        excerpt
                )
        );
    }

    private static boolean containsHint(
            EvidenceSpan evidence,
            CanonicalHint hint
    ) {
        if (evidence == null) {
            return false;
        }
        EvidenceSpan exact = hint.evidence();
        return evidence.field() == exact.field()
                && evidence.startCodePoint() <= exact.startCodePoint()
                && evidence.endCodePoint() >= exact.endCodePoint()
                && Normalizer.normalize(
                evidence.excerpt(),
                Normalizer.Form.NFC
        ).contains(exact.excerpt());
    }

    private record CanonicalHint(
            String signalCode,
            EvidenceSpan evidence
    ) {

        private CanonicalHint {
            signalCode = Objects.requireNonNull(signalCode, "signalCode");
            evidence = Objects.requireNonNull(evidence, "evidence");
        }
    }
}
