package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agent.registry.ToolRegistryService;
import com.svedentsov.qa.agent.registry.model.AgentDefinition;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Описывает системных и инструментальных агентов из реестра платформы.
 */
final class AgentRegisteredCapabilityFactory {

    private final AgentRegistryService agentRegistryService;
    private final ToolRegistryService toolRegistryService;

    AgentRegisteredCapabilityFactory(
            AgentRegistryService agentRegistryService,
            ToolRegistryService toolRegistryService
    ) {
        this.agentRegistryService = agentRegistryService;
        this.toolRegistryService = toolRegistryService;
    }

    List<AgentCapability> build(CapabilityProfile profile) {
        Map<String, Map<String, Object>> toolDescriptors = toolDescriptorIndex();
        return agentRegistryService.getAllAgents().stream()
                .map(definition -> agentCapability(definition, profile, toolDescriptors.get(definition.name())))
                .toList();
    }

    private Map<String, Map<String, Object>> toolDescriptorIndex() {
        if (toolRegistryService == null) {
            return Map.of();
        }
        try {
            Map<String, Map<String, Object>> index = new LinkedHashMap<>();
            for (Map<String, Object> descriptor : toolRegistryService.getToolDescriptors()) {
                Object name = descriptor.get("name");
                if (name instanceof String stringName && !stringName.isBlank()) {
                    index.put(stringName, descriptor);
                }
            }
            return index;
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private AgentCapability agentCapability(
            AgentDefinition definition,
            CapabilityProfile profile,
            Map<String, Object> toolDescriptor
    ) {
        boolean toolAgent = definition.level() == AgentLevel.L2 || definition.level() == AgentLevel.L3;
        boolean coreVisible = !toolAgent && !AgentCapabilityApprovalPolicy.requiresApproval(definition);
        boolean deferrable = !coreVisible;
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("level", definition.level().name());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "category", definition.category() == null ? null : definition.category().name());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "version", definition.version());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "owner", definition.owner());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "riskLevel", definition.policy() == null ? null : definition.policy().riskLevel());
        metadata.put("writeScopeCount", definition.policy() == null ? 0 : size(definition.policy().writeScopes()));
        metadata.put("externalIntegrationCount", definition.policy() == null ? 0 : size(definition.policy().externalIntegrations()));
        metadata.put("permissionCount", definition.policy() == null ? size(definition.permissions()) : size(definition.policy().permissions()));
        if (toolAgent && toolDescriptor != null && !toolDescriptor.isEmpty()) {
            metadata.put("toolRegistrySource", true);
            AgentCapabilityMetadataSupport.putIfPresent(metadata, "contract", toolDescriptor.get("contract"));
            AgentCapabilityMetadataSupport.putIfPresent(metadata, "policy", toolDescriptor.get("policy"));
        }

        return new AgentCapability(
                definition.name(),
                toolAgent ? AgentCapabilityType.TOOL_AGENT : AgentCapabilityType.SYSTEM_AGENT,
                definition.description(),
                profile,
                coreVisible,
                deferrable,
                AgentCapabilityApprovalPolicy.requiresApproval(definition),
                CapabilityAvailability.available(),
                metadata,
                definition.tags()
        );
    }

    private int size(List<?> values) {
        return values == null ? 0 : values.size();
    }
}
