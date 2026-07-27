package com.svedentsov.qa.orchestration.runtime.command;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Описывает вложенный компонент Multilingual Command Text, используемый в контуре детерминированных команд agent runtime.
 */
public final class MultilingualCommandText {

    private MultilingualCommandText() {
    }

    public static String clean(String value) {
        return value == null ? "" : value.trim().replaceAll("[\\s\u00A0]+", " ");
    }

    public static String foldForLookup(String value) {
        if (value == null) {
            return "";
        }
        String normalized = value.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replace('‑', '-');
        String decomposed = Normalizer.normalize(normalized, Normalizer.Form.NFD)
                .replaceAll("(?<=\\p{IsLatin})\\p{M}+", "");
        return Normalizer.normalize(decomposed, Normalizer.Form.NFC);
    }

    public static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public static boolean containsAny(String value, String... needles) {
        if (value == null || needles == null) {
            return false;
        }
        for (String needle : needles) {
            if (needle != null && value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    public static String stripOuterQuotes(String value) {
        return clean(value)
                .replaceAll("^[\"«“]+", "")
                .replaceAll("[\"»”]+$", "")
                .trim();
    }

    public static String stripTrailingPoliteSuffix(String value) {
        return clean(value)
                .replaceAll("(?iU)\\s+(?:пожалуйста|please|por favor|s'il vous pla[iî]t|bitte)$", "")
                .trim();
    }

    public static String normalizeEnumToken(String value) {
        String token = stripOuterQuotes(value)
                .replaceAll("[\"»”.,;!]+$", "")
                .replace('ё', 'е')
                .replace('‑', '-')
                .toLowerCase(Locale.ROOT)
                .trim();
        token = foldForLookup(token);
        return token
                .replaceAll("(?iU)^(?:на|в|to|as|a|al|en|para|por|auf|zu|als|como)\\s+", "")
                .replaceAll("(?iU)^(?:the|el|la|los|las|le|les|un|une|der|die|das|o|os|as)\\s+", "")
                .trim();
    }
}
