package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.EnumSet;
import java.util.Set;

/**
 * Описывает область capabilities, доступную режиму.
 *
 * <p>Политика не расширяет права пользователя и не заменяет RBAC. Она задает верхнюю
 * границу возможностей режима: каталог, provider schema и executor должны пересекать
 * ее с tenant/project scope, agent policy и approval policy.</p>
 */
public record ModeCapabilityPolicy(
    Set<AgentCapabilityType> allowedTypes,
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

    public ModeCapabilityPolicy {
        allowedTypes = immutableCapabilityTypes(allowedTypes);
        allowedLevels = cleanSet(allowedLevels);
        allowedCategories = cleanSet(allowedCategories);
        allowedTags = cleanSet(allowedTags);
        deniedTags = cleanSet(deniedTags);
        deniedNames = cleanSet(deniedNames);
    }

    public static ModeCapabilityPolicy unrestricted() {
        return new ModeCapabilityPolicy(
            EnumSet.allOf(AgentCapabilityType.class),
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
            Set.of(AgentCapabilityType.RUNTIME_ACTION, AgentCapabilityType.RAG),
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

    private static Set<AgentCapabilityType> immutableCapabilityTypes(Set<AgentCapabilityType> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(EnumSet.copyOf(values));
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
