package com.svedentsov.qa.orchestration.runtime.source;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic, fail-closed policy for attachment-free source continuation. */
final class SourceContinuationPolicy {

    private static final Pattern SOURCE_NAME = Pattern.compile(
        "(?<![\\p{L}\\p{N}_-])[\\p{L}\\p{N}._-]+\\.(?:txt|md|pdf|csv|json|docx?|xlsx?|ya?ml)(?![\\p{L}\\p{N}_-])",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS
    );

    boolean shouldInherit(String query, AssistantInteractionMode mode) {
        if (mode != AssistantInteractionMode.AGENT) {
            return false;
        }
        String normalized = normalize(query);
        if (normalized.isBlank() || containsAny(normalized,
                "без источника", "без текущей страницы", "не используй источник",
                "without source", "without the source", "do not use the source")) {
            return false;
        }
        if (mentionedSourceName(normalized) != null) {
            return true;
        }
        if (containsAny(normalized,
                "этой страницы", "этого документа", "этого файла", "этого источника",
                "из страницы", "из документа", "из файла", "из источника",
                "same page", "same document", "same file", "same source",
                "this page", "this document", "this file", "this source",
                "повтори", "точный текст", "точное значение", "точную формулировку",
                "canonical", "token", "токен", "quote", "repeat")) {
            return true;
        }
        return normalized.contains("?") || startsWithAny(normalized,
                "какой", "какая", "какое", "какие", "котор", "кто", "где", "когда",
                "сколько", "почему", "зачем", "что ", "чем ", "как ",
                "what ", "which ", "who ", "where ", "when ", "how ", "why ");
    }

    String mentionedSourceName(String query) {
        Matcher matcher = SOURCE_NAME.matcher(query == null ? "" : query);
        return matcher.find() ? matcher.group() : null;
    }

    boolean matches(String mentionedName, AgentSourceRecord source) {
        if (mentionedName == null || source == null) {
            return false;
        }
        String expected = normalize(mentionedName);
        if (normalize(source.displayName()).equals(expected)) {
            return true;
        }
        return source.aliases().stream().map(this::normalize).anyMatch(expected::equals);
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private boolean startsWithAny(String value, String... prefixes) {
        for (String prefix : prefixes) {
            if (value.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
    }
}
