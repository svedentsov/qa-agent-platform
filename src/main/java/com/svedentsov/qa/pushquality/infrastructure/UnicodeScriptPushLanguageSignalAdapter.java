package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushLanguageSignalPort;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.ExpectedScript;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageRelation;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageSignal;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.LanguageSignalRequest;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.ObservedScript;
import com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.ScriptSignal;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.SEMANTIC_TASK_TYPE;
import static com.svedentsov.qa.pushquality.domain.PushLanguageSignalContracts.SIGNAL_VERSION;

/**
 * Deterministic Unicode-script signal for the RU/EN MVP locale profiles.
 *
 * <p>It intentionally does not claim to identify arbitrary natural languages.
 * A mixed or mismatching signal must be evaluated by the bounded semantic task
 * and cannot directly become a finding.</p>
 */
@Component
public final class UnicodeScriptPushLanguageSignalAdapter
        implements PushLanguageSignalPort {

    static final int MIN_LETTERS = 3;
    static final int MIXED_MIN_LETTERS_PER_SCRIPT = 3;
    static final int MIXED_MIN_SHARE_BASIS_POINTS = 2_000;

    @Override
    public LanguageSignal analyze(LanguageSignalRequest request) {
        ExpectedScript expected = expectedScript(request.expectedLocale());
        Counts titleCounts = count(request.content().title());
        Counts descriptionCounts = count(request.content().description());
        Counts aggregateCounts = titleCounts.plus(descriptionCounts);
        ScriptSignal aggregate = signal(
                ContentField.ROW,
                aggregateCounts,
                expected
        );
        return new LanguageSignal(
                SIGNAL_VERSION,
                SEMANTIC_TASK_TYPE,
                request.expectedLocale(),
                expected,
                aggregate,
                List.of(
                        signal(ContentField.TITLE, titleCounts, expected),
                        signal(
                                ContentField.DESCRIPTION,
                                descriptionCounts,
                                expected
                        )
                )
        );
    }

    private static ExpectedScript expectedScript(String localeTag) {
        return switch (Locale.forLanguageTag(localeTag).getLanguage()) {
            case "ru" -> ExpectedScript.CYRILLIC;
            case "en" -> ExpectedScript.LATIN;
            default -> ExpectedScript.UNSUPPORTED;
        };
    }

    private static ScriptSignal signal(
            ContentField field,
            Counts counts,
            ExpectedScript expected
    ) {
        ObservedScript observed = observed(counts);
        LanguageRelation relation = relation(expected, observed);
        return new ScriptSignal(
                field,
                observed,
                relation,
                counts.letters(),
                counts.cyrillic(),
                counts.latin(),
                counts.other(),
                counts.mixedTokens()
        );
    }

    private static LanguageRelation relation(
            ExpectedScript expected,
            ObservedScript observed
    ) {
        if (expected == ExpectedScript.UNSUPPORTED) {
            return LanguageRelation.UNSUPPORTED_LOCALE;
        }
        if (observed == ObservedScript.UNDETERMINED) {
            return LanguageRelation.INSUFFICIENT_TEXT;
        }
        if (observed == ObservedScript.MIXED_CYRILLIC_LATIN) {
            return LanguageRelation.MIXED_SCRIPT;
        }
        if ((expected == ExpectedScript.CYRILLIC
                && observed == ObservedScript.CYRILLIC)
                || (expected == ExpectedScript.LATIN
                && observed == ObservedScript.LATIN)) {
            return LanguageRelation.MATCH;
        }
        return LanguageRelation.POSSIBLE_MISMATCH;
    }

    private static ObservedScript observed(Counts counts) {
        if (counts.letters() < MIN_LETTERS) {
            return ObservedScript.UNDETERMINED;
        }
        if (counts.mixedTokens() > 0 || materialMix(counts)) {
            return ObservedScript.MIXED_CYRILLIC_LATIN;
        }
        if (counts.cyrillic() >= counts.latin()
                && counts.cyrillic() >= counts.other()) {
            return ObservedScript.CYRILLIC;
        }
        if (counts.latin() >= counts.other()) {
            return ObservedScript.LATIN;
        }
        return ObservedScript.OTHER;
    }

    private static boolean materialMix(Counts counts) {
        int relevant = counts.cyrillic() + counts.latin();
        if (counts.cyrillic() < MIXED_MIN_LETTERS_PER_SCRIPT
                || counts.latin() < MIXED_MIN_LETTERS_PER_SCRIPT) {
            return false;
        }
        int minority = Math.min(counts.cyrillic(), counts.latin());
        return minority * 10_000L
                >= relevant * (long) MIXED_MIN_SHARE_BASIS_POINTS;
    }

    private static Counts count(String source) {
        String text = Normalizer.normalize(source, Normalizer.Form.NFC);
        int cyrillic = 0;
        int latin = 0;
        int other = 0;
        int mixedTokens = 0;
        int tokenMask = 0;
        boolean mixedTokenCounted = false;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (Character.isLetter(codePoint)) {
                int scriptMask = switch (Character.UnicodeScript.of(codePoint)) {
                    case CYRILLIC -> 1;
                    case LATIN -> 2;
                    default -> 4;
                };
                if (scriptMask == 1) {
                    cyrillic++;
                } else if (scriptMask == 2) {
                    latin++;
                } else {
                    other++;
                }
                tokenMask |= scriptMask;
                if (!mixedTokenCounted && (tokenMask & 3) == 3) {
                    mixedTokens++;
                    mixedTokenCounted = true;
                }
            } else if (!Character.isDigit(codePoint)
                    && !isCombiningMark(codePoint)) {
                tokenMask = 0;
                mixedTokenCounted = false;
            }
        }
        return new Counts(cyrillic, latin, other, mixedTokens);
    }

    private static boolean isCombiningMark(int codePoint) {
        int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }

    private record Counts(
            int cyrillic,
            int latin,
            int other,
            int mixedTokens
    ) {

        int letters() {
            return cyrillic + latin + other;
        }

        Counts plus(Counts otherCounts) {
            return new Counts(
                    cyrillic + otherCounts.cyrillic,
                    latin + otherCounts.latin,
                    other + otherCounts.other,
                    mixedTokens + otherCounts.mixedTokens
            );
        }
    }
}
