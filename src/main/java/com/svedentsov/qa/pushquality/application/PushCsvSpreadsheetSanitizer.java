package com.svedentsov.qa.pushquality.application;

import org.springframework.stereotype.Component;

/**
 * Export-only neutralization for spreadsheet formula interpretation.
 */
@Component
public final class PushCsvSpreadsheetSanitizer {

    public String sanitize(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        int offset = 0;
        while (offset < value.length()) {
            int codePoint = value.codePointAt(offset);
            if (!Character.isWhitespace(codePoint)) {
                break;
            }
            offset += Character.charCount(codePoint);
        }
        if (offset >= value.length()) {
            return value;
        }
        int first = value.codePointAt(offset);
        if (first == '=' || first == '+' || first == '-' || first == '@') {
            return "'" + value;
        }
        return value;
    }
}
