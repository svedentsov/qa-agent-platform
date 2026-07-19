package com.svedentsov.qa.orchestration.runtime.source.tool;

import java.util.Locale;

public enum SourceToolSearchMethod {
    AUTO,
    FTS,
    VECTOR,
    RAW;

    static SourceToolSearchMethod from(Object value) {
        if (value == null) {
            return AUTO;
        }
        String text = value.toString().trim();
        if (text.isEmpty()) {
            return AUTO;
        }
        try {
            return valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw SourceToolException.invalidArguments(
                    "method",
                    "method must be one of AUTO, FTS, VECTOR, or RAW."
            );
        }
    }
}
