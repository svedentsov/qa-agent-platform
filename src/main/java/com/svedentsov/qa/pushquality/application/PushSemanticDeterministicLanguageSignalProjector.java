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

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Canonicalizes only a model-selected language taxonomy tuple whose exact
 * evidence equals a trusted deterministic evidence hint.
 *
 * <p>The projector never creates or removes a signal, never changes evidence,
 * result status or ordinal value, and never operates without an exact bounded
 * server hint.</p>
 */
@Component
public final class PushSemanticDeterministicLanguageSignalProjector {

    public static final String VERSION =
            "push-semantic-deterministic-language-projection-v1";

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
        List<DeterministicEvidenceHint> hints =
                PushSemanticDeterministicSignalEnricher.evidenceHints(
                        item.deterministicSignals(),
                        item.locale(),
                        item.title(),
                        item.description()
                );
        if (hints.isEmpty()) {
            return result;
        }
        return new LanguageItemResult(
                result.itemRef(),
                result.contentHash(),
                result.status(),
                result.signals().stream()
                        .map(signal -> project(signal, hints))
                        .toList(),
                result.abstainReason()
        );
    }

    private static LanguageDimensionSignal project(
            LanguageDimensionSignal signal,
            List<DeterministicEvidenceHint> hints
    ) {
        List<DeterministicEvidenceHint> matching = hints.stream()
                .filter(hint -> exactEvidence(signal.evidence(), hint))
                .toList();
        if (matching.size() != 1) {
            return signal;
        }
        DeterministicEvidenceHint hint = matching.getFirst();
        if (PushSemanticDeterministicSignalEnricher
                .UNRESOLVED_DEMONSTRATIVE.equals(hint.signalCode())) {
            return new LanguageDimensionSignal(
                    LanguageDimension.CLARITY,
                    signal.ordinalValue(),
                    LanguageRuleCode.UNCLEAR_MESSAGE,
                    signal.evidence(),
                    RationaleCode.LOCAL_LANGUAGE_DEFECT
            );
        }
        if (PushSemanticDeterministicSignalEnricher
                .EXPLICIT_TEMPORAL_CONTRADICTION.equals(
                        hint.signalCode()
                )) {
            return new LanguageDimensionSignal(
                    LanguageDimension.TITLE_BODY_CONSISTENCY,
                    signal.ordinalValue(),
                    LanguageRuleCode.TITLE_BODY_CONTRADICTION,
                    signal.evidence(),
                    RationaleCode.TITLE_BODY_RELATION
            );
        }
        return signal;
    }

    private static boolean exactEvidence(
            EvidenceSpan evidence,
            DeterministicEvidenceHint hint
    ) {
        return evidence != null
                && evidence.field() == hint.field()
                && evidence.startCodePoint() == hint.startCodePoint()
                && evidence.endCodePoint() == hint.endCodePoint()
                && evidence.excerpt().equals(hint.excerpt());
    }
}
