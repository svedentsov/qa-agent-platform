package com.svedentsov.qa.orchestration.runtime.mode;

import java.util.Locale;
import java.util.Set;

/**
 * Описывает область capabilities, доступную режиму.
 *
 * <p>Политика не расширяет права пользователя и не заменяет RBAC. Она задает верхнюю
 * границу возможностей режима: каталог, provider schema и executor должны пересекать
 * ее с tenant/project scope, agent policy и approval policy.</p>
 */
public record ModeCapabilityPolicy(
    Set<String> allowedTypes,
    Set<String> allowedLevels,
    Set<String> allowedCategories,
    Set<String> allowedTags,
    Set<String> deniedTags,
    Set<String> deniedNames,
    boolean allowCustomAgents,
    boolean allowPipelines,
    boolean allowExternalIntegrations,
    boolean allowWriteScopes,
    boolean allowAdminRisk
) {

    private static final Set<String> KNOWN_TYPES = Set.of(
        "RUNTIME_ACTION",
        "SYSTEM_AGENT",
        "TOOL_AGENT",
        "CUSTOM_AGENT",
        "SKILL",
        "PIPELINE",
        "RAG"
    );

    public ModeCapabilityPolicy {
        allowedTypes = capabilityTypes(allowedTypes);
        allowedLevels = cleanSet(allowedLevels);
        allowedCategories = cleanSet(allowedCategories);
        allowedTags = cleanSet(allowedTags);
        deniedTags = cleanSet(deniedTags);
        deniedNames = cleanSet(deniedNames);
    }

    public static ModeCapabilityPolicy unrestricted() {
        return new ModeCapabilityPolicy(
            allTypes(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            true,
            true,
            true,
            true,
            true
        );
    }

    public static ModeCapabilityPolicy readOnlyCore() {
        return new ModeCapabilityPolicy(
            Set.of("RUNTIME_ACTION", "RAG"),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            false,
            false,
            false,
            false,
            false
        );
    }

    static Set<String> allTypes() {
        return KNOWN_TYPES;
    }

    private static Set<String> capabilityTypes(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = values.stream()
            .filter(value -> value != null && !value.isBlank())
            .map(value -> value.trim().toUpperCase(Locale.ROOT))
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (!KNOWN_TYPES.containsAll(normalized)) {
            Set<String> unknown = new java.util.LinkedHashSet<>(normalized);
            unknown.removeAll(KNOWN_TYPES);
            throw new IllegalArgumentException("Неизвестные типы возможностей режима: " + unknown);
        }
        return normalized;
    }

    private static Set<String> cleanSet(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return values.stream()
            .filter(value -> value != null && !value.isBlank())
            .map(String::trim)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
}
