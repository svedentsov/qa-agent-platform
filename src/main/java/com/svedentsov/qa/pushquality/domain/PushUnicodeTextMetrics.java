package com.svedentsov.qa.pushquality.domain;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PushUnicodeTextMetrics {

    private static final Pattern EXTENDED_GRAPHEME = Pattern.compile("\\X");

    private PushUnicodeTextMetrics() {
    }

    public static Measurement measure(String value) {
        if (value == null) {
            throw new IllegalArgumentException("text is required");
        }
        int graphemes = 0;
        Matcher matcher = EXTENDED_GRAPHEME.matcher(value);
        while (matcher.find()) {
            graphemes++;
        }
        return new Measurement(
                value.codePointCount(0, value.length()),
                graphemes,
                value.getBytes(StandardCharsets.UTF_8).length
        );
    }

    public record Measurement(int codePoints, int graphemes, int utf8Bytes) {

        public Measurement {
            if (codePoints < 0 || graphemes < 0 || utf8Bytes < 0) {
                throw new IllegalArgumentException("text metrics cannot be negative");
            }
        }
    }
}
