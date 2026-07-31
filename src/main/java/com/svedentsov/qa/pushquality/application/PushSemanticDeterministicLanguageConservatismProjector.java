package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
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
        .SemanticContentField;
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

/**
 * Removes only language findings disproved by exact, machine-verifiable input
 * properties. This is a conservative boundary projection, not a heuristic
 * language classifier.
 */
@Component
public final class PushSemanticDeterministicLanguageConservatismProjector {

    public static final String VERSION =
            "push-semantic-deterministic-language-conservatism-v2";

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
