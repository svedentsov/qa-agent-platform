package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

/**
 * Ищет исполняемые возможности в каталоге агентской среды.
 *
 * <p>Общий resolver убирает дублирование между прямым вызовом агента,
 * делегированием и будущими сервисами-исполнителями.</p>
 */
final class AgentRuntimeExecutableCapabilityResolver {

    private AgentRuntimeExecutableCapabilityResolver() {
    }

    static AgentCapability agent(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || !hasText(target)) {
            return null;
        }
        return catalog.visible().stream()
                .filter(capability -> matchesAgent(capability, target))
                .findFirst()
                .or(() -> catalog.deferrable().stream()
                        .filter(capability -> matchesAgent(capability, target))
                        .findFirst())
                .orElse(null);
    }

    private static boolean matchesAgent(AgentCapability capability, String target) {
        return capability != null
                && target.equals(capability.name())
                && (capability.type() == AgentCapabilityType.SYSTEM_AGENT
                || capability.type() == AgentCapabilityType.TOOL_AGENT
                || capability.type() == AgentCapabilityType.CUSTOM_AGENT)
                && capability.availability().isAvailable();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
