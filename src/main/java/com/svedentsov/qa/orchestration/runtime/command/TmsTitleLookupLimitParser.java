package com.svedentsov.qa.orchestration.runtime.command;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TmsTitleLookupLimitParser {

    private static final Pattern EXPLICIT_LIMIT = Pattern.compile(
            "(?iU)(?:^|\\b)(?:show|list|return|give|get|find|search|display|покаж\\S*|привед\\S*|верн\\S*|дай|вывед\\S*|найд\\S*)"
                    + "[\\s,;:]+(?:(?:me|please|мне|пожалуйста)[\\s,;:]+){0,2}(\\d{1,3})\\b"
    );

    int parse(String commandText, String normalized) {
        Matcher matcher = EXPLICIT_LIMIT.matcher(commandText);
        if (matcher.find()) {
            return Math.min(parseInt(matcher.group(1), 20), 100);
        }
        if (containsAny(normalized, "all", "все", "всех")) return 100;
        if (containsAny(normalized, "один", "one")) return 1;
        if (containsAny(normalized, "два", "two")) return 2;
        if (containsAny(normalized, "три", "three")) return 3;
        if (containsAny(normalized, "четыр", "four")) return 4;
        if (containsAny(normalized, "пят", "five")) return 5;
        if (containsAny(normalized, "десят", "ten")) return 10;
        return 20;
    }

    private int parseInt(String value, int fallback) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed <= 0 ? fallback : parsed;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private boolean containsAny(String source, String... candidates) {
        if (source == null || source.isBlank()) {
            return false;
        }
        for (String candidate : candidates) {
            if (source.contains(candidate)) {
                return true;
            }
        }
        return false;
    }
}
