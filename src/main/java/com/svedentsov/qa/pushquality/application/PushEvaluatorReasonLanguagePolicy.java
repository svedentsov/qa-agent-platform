package com.svedentsov.qa.pushquality.application;

import java.util.regex.Pattern;

/**
 * Platform output contract for human-readable numeric evaluator reasons.
 */
final class PushEvaluatorReasonLanguagePolicy {

    private static final String RUSSIAN_TEXT_PATTERN = ".*[А-Яа-яЁё]{2,}.*";
    static final String JSON_SCHEMA_DESCRIPTION =
        "Краткое объяснение оценки на русском языке.";

    private static final Pattern RUSSIAN_TEXT = Pattern.compile(
        RUSSIAN_TEXT_PATTERN,
        Pattern.DOTALL
    );

    private PushEvaluatorReasonLanguagePolicy() {
    }

    static boolean isRussian(String value) {
        return value != null && RUSSIAN_TEXT.matcher(value).matches();
    }
}
