package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Описывает вложенный компонент Skill Curator Collections, используемый в контуре куратора навыков агентов.
 */
final class SkillCuratorCollections {

    private SkillCuratorCollections() {
    }

    static List<String> strings(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    static Set<String> normalizedSet(Collection<String> values, boolean upperCase) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .map(value -> upperCase ? value.toUpperCase(Locale.ROOT) : value.toLowerCase(Locale.ROOT))
                .sorted(Comparator.naturalOrder())
                .forEach(normalized::add);
        return Set.copyOf(normalized);
    }

    static Map<String, Object> metadata(Map<String, Object> value) {
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(value);
    }

    static String text(String value) {
        return value == null ? "" : value.trim();
    }

    static double score(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }
}
