package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Privacy-minimal contracts for the deterministic language pre-signal.
 *
 * <p>The signal is advisory input to {@code LANGUAGE_RELATION_EVALUATE}. It is
 * deliberately unable to express a finding, severity, score, verdict or
 * remediation.</p>
 */
public final class PushLanguageSignalContracts {

    public static final String SIGNAL_VERSION = "language-signal-v1";
    public static final String SEMANTIC_TASK_TYPE =
            "LANGUAGE_RELATION_EVALUATE";
    public static final int MAX_FIELD_CODE_POINTS = 32_768;

    private PushLanguageSignalContracts() {
    }

    public enum ExpectedScript {
        CYRILLIC,
        LATIN,
        UNSUPPORTED
    }

    public enum ObservedScript {
        CYRILLIC,
        LATIN,
        MIXED_CYRILLIC_LATIN,
        OTHER,
        UNDETERMINED
    }

    public enum LanguageRelation {
        MATCH,
        POSSIBLE_MISMATCH,
        MIXED_SCRIPT,
        INSUFFICIENT_TEXT,
        UNSUPPORTED_LOCALE
    }

    public record LanguageSignalRequest(
            String expectedLocale,
            NormalizedContent content
    ) {

        public LanguageSignalRequest {
            expectedLocale = canonicalLocale(expectedLocale);
            content = Objects.requireNonNull(content, "content");
            bounded(content.title(), "title");
            bounded(content.description(), "description");
        }

        @Override
        public String toString() {
            return "LanguageSignalRequest[expectedLocale="
                    + expectedLocale
                    + ", content=[REDACTED_PUSH_CONTENT]]";
        }
    }

    public record ScriptSignal(
            ContentField field,
            ObservedScript observedScript,
            LanguageRelation relation,
            int letterCount,
            int cyrillicLetterCount,
            int latinLetterCount,
            int otherLetterCount,
            int mixedScriptTokenCount
    ) {

        public ScriptSignal {
            field = Objects.requireNonNull(field, "field");
            observedScript = Objects.requireNonNull(
                    observedScript,
                    "observedScript"
            );
            relation = Objects.requireNonNull(relation, "relation");
            if (letterCount < 0
                    || cyrillicLetterCount < 0
                    || latinLetterCount < 0
                    || otherLetterCount < 0
                    || mixedScriptTokenCount < 0
                    || letterCount != cyrillicLetterCount
                    + latinLetterCount + otherLetterCount
                    || mixedScriptTokenCount > letterCount) {
                throw new IllegalArgumentException(
                        "language signal counts are inconsistent"
                );
            }
            if ((observedScript == ObservedScript.UNDETERMINED)
                    != (relation == LanguageRelation.INSUFFICIENT_TEXT
                    || relation == LanguageRelation.UNSUPPORTED_LOCALE)
                    && letterCount == 0) {
                throw new IllegalArgumentException(
                        "empty language signal must be undetermined"
                );
            }
            if (observedScript == ObservedScript.MIXED_CYRILLIC_LATIN
                    && (cyrillicLetterCount == 0
                    || latinLetterCount == 0)) {
                throw new IllegalArgumentException(
                        "mixed language signal requires both scripts"
                );
            }
        }
    }

    public record LanguageSignal(
            String signalVersion,
            String semanticTaskType,
            String expectedLocale,
            ExpectedScript expectedScript,
            ScriptSignal aggregate,
            List<ScriptSignal> fields
    ) {

        public LanguageSignal {
            if (!SIGNAL_VERSION.equals(signalVersion)) {
                throw new IllegalArgumentException(
                        "unsupported language signal version"
                );
            }
            if (!SEMANTIC_TASK_TYPE.equals(semanticTaskType)) {
                throw new IllegalArgumentException(
                        "invalid semantic task type"
                );
            }
            expectedLocale = canonicalLocale(expectedLocale);
            expectedScript = Objects.requireNonNull(
                    expectedScript,
                    "expectedScript"
            );
            aggregate = Objects.requireNonNull(aggregate, "aggregate");
            if (aggregate.field() != ContentField.ROW) {
                throw new IllegalArgumentException(
                        "aggregate language signal must target ROW"
                );
            }
            fields = List.copyOf(fields);
            if (fields.size() != 2
                    || fields.get(0).field() != ContentField.TITLE
                    || fields.get(1).field() != ContentField.DESCRIPTION
                    || EnumSet.copyOf(fields.stream()
                    .map(ScriptSignal::field)
                    .toList()).size() != 2) {
                throw new IllegalArgumentException(
                        "language signal requires title and description fields"
                );
            }
            if ((expectedScript == ExpectedScript.UNSUPPORTED)
                    != (aggregate.relation()
                    == LanguageRelation.UNSUPPORTED_LOCALE)) {
                throw new IllegalArgumentException(
                        "unsupported locale relation mismatch"
                );
            }
            int fieldLetters = fields.stream()
                    .mapToInt(ScriptSignal::letterCount)
                    .sum();
            if (fieldLetters != aggregate.letterCount()) {
                throw new IllegalArgumentException(
                        "aggregate language signal coverage is incomplete"
                );
            }
        }
    }

    public static String canonicalLocale(String value) {
        if (value == null || value.isBlank() || value.length() > 35) {
            throw new IllegalArgumentException(
                    "expectedLocale must be a bounded BCP 47 language tag"
            );
        }
        try {
            Locale locale = new Locale.Builder()
                    .setLanguageTag(value.trim())
                    .build();
            if (locale.getLanguage().isBlank()) {
                throw new IllegalArgumentException(
                        "expectedLocale requires a language subtag"
                );
            }
            return locale.toLanguageTag();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(
                    "expectedLocale must be a bounded BCP 47 language tag",
                    exception
            );
        }
    }

    private static void bounded(String value, String field) {
        int codePoints = value.codePointCount(0, value.length());
        if (codePoints > MAX_FIELD_CODE_POINTS) {
            throw new IllegalArgumentException(
                    field + " exceeds language signal input limit"
            );
        }
    }
}
