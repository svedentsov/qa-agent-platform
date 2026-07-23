package com.svedentsov.qa.rag.fast;

import java.util.Locale;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FastRagFileInventoryIntent {

    private static final Pattern FILE_NOUN = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:файл(?:ы|ов|а|ам|ами|ах)?|files?)(?![\\p{L}\\p{N}_-])"
    );
    private static final Pattern INVENTORY_REQUEST = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:какие|какой|покажи|показать|перечисли|перечислить|список|"
            + "which|what|show|list|available)(?![\\p{L}\\p{N}_-])"
    );
    private static final Pattern INVENTORY_SCOPE = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:есть|имеются|доступн(?:ый|ые|ых|о)?|загружен(?:ный|ные|ных|о)?|"
            + "систем(?:а|е|ы|у|ой)?|баз(?:а|е|ы|у|ой)?|друг(?:ой|ие|их)?|ещ[её]|"
            + "available|uploaded|system|knowledge\\s+base|other)(?![\\p{L}\\p{N}_-])"
    );
    private static final Pattern TRUNCATED_INVENTORY_MARKER = Pattern.compile(
        "(?iu)^\\s*(?:показан(?:ы|о)?|shown)\\s+(?:перв(?:ые|ых)|(?:the\\s+)?first)\\s+"
            + "(\\d{1,3})\\s+(?:файл(?:ы|ов|а)?|files?)(?:\\s|[.!?,;:]|$)"
    );
    private static final Pattern RESULT_LIMIT_REQUEST = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:остав(?:ь|ить)|покаж(?:и|ите|ать)|вывед(?:и|ите|ти)|"
            + "верн(?:и|ите|уть)|keep|show|list|return)(?![\\p{L}\\p{N}_-])"
            + "\\s+(?:(?:только|only)\\s+)?(?:(?:перв(?:ые|ых)|(?:the\\s+)?first)\\s+)?"
            + "(\\d{1,3})(?!\\d)"
    );

    private FastRagFileInventoryIntent() {
    }

    public static boolean matches(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return TRUNCATED_INVENTORY_MARKER.matcher(normalized).find()
            || FILE_NOUN.matcher(normalized).find()
            && INVENTORY_REQUEST.matcher(normalized).find()
            && INVENTORY_SCOPE.matcher(normalized).find();
    }

    public static OptionalInt requestedLimit(String query) {
        if (query == null || query.isBlank()) {
            return OptionalInt.empty();
        }
        Matcher request = RESULT_LIMIT_REQUEST.matcher(query);
        if (request.find()) {
            return positiveLimit(request.group(1));
        }
        Matcher marker = TRUNCATED_INVENTORY_MARKER.matcher(query);
        return marker.find() ? positiveLimit(marker.group(1)) : OptionalInt.empty();
    }

    public static boolean excludesSelectedSources(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("ещё")
            || normalized.contains("еще")
            || normalized.contains("друг")
            || normalized.contains("other");
    }

    private static OptionalInt positiveLimit(String value) {
        try {
            int limit = Integer.parseInt(value);
            return limit > 0 ? OptionalInt.of(limit) : OptionalInt.empty();
        } catch (NumberFormatException ignored) {
            return OptionalInt.empty();
        }
    }
}
