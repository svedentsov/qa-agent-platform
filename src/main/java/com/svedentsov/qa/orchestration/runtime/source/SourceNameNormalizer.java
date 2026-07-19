package com.svedentsov.qa.orchestration.runtime.source;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

final class SourceNameNormalizer {

    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");

    private SourceNameNormalizer() {
    }

    static String normalize(String value) {
        String displayValue = normalizeForStorage(value);
        if (displayValue == null) {
            return null;
        }
        return displayValue.toLowerCase(Locale.ROOT);
    }

    static String normalizeForStorage(String value) {
        if (value == null) {
            return null;
        }
        String unicodeNormalized = Normalizer.normalize(value, Normalizer.Form.NFKC).trim();
        if (unicodeNormalized.isEmpty()) {
            return null;
        }
        return WHITESPACE.matcher(unicodeNormalized).replaceAll(" ");
    }
}
