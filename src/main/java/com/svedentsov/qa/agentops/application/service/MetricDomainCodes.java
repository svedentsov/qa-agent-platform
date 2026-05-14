package com.svedentsov.qa.agentops.application.service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class MetricDomainCodes {

    private static final Set<String> DOMAIN_TYPES = Set.of("business", "technical", "internal");

    private MetricDomainCodes() {
    }

    static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    static List<String> normalizeAll(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        values.stream()
                .map(MetricDomainCodes::normalize)
                .filter(code -> code != null && !code.isBlank())
                .forEach(codes::add);
        return List.copyOf(codes);
    }

    static String displayName(String code, String storedName) {
        if (storedName != null && !storedName.isBlank()) {
            return storedName.trim();
        }
        return normalize(code);
    }

    static String normalizeType(String value) {
        if (value == null || value.isBlank()) {
            return "business";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return DOMAIN_TYPES.contains(normalized) ? normalized : "business";
    }

}
