package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;

import java.util.List;

/**
 * Общие правила поиска и доступности возможности для планировщиков агентской среды.
 */
final class AgentRuntimePlannerCapabilityLookup {

    boolean executableAgent(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || target == null || target.isBlank()) {
            return false;
        }
        return catalog.visible().stream().anyMatch(capability -> matchesExecutableAgent(capability, target))
                || catalog.deferrable().stream().anyMatch(capability -> matchesExecutableAgent(capability, target));
    }

    boolean knownAgentTarget(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || target == null || target.isBlank()) {
            return false;
        }
        return catalog.allCapabilities().stream().anyMatch(capability -> capability != null
                && target.equals(capability.name())
                && (capability.type() == AgentCapabilityType.SYSTEM_AGENT
                || capability.type() == AgentCapabilityType.TOOL_AGENT
                || capability.type() == AgentCapabilityType.CUSTOM_AGENT));
    }

    boolean knownCapability(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || target == null || target.isBlank()) {
            return false;
        }
        return catalog.visible().stream().anyMatch(capability -> target.equals(capability.name()))
                || catalog.deferrable().stream().anyMatch(capability -> target.equals(capability.name()));
    }

    String knownSkillCapabilityName(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || target == null || target.isBlank()) {
            return null;
        }
        return java.util.stream.Stream.concat(catalog.visible().stream(), catalog.deferrable().stream())
                .filter(capability -> matchesSkillCapability(capability, target))
                .map(AgentCapability::name)
                .findFirst()
                .orElse(null);
    }

    boolean executablePipeline(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || target == null || target.isBlank()) {
            return false;
        }
        return catalog.visible().stream().anyMatch(capability -> matchesExecutablePipeline(capability, target))
                || catalog.deferrable().stream().anyMatch(capability -> matchesExecutablePipeline(capability, target));
    }

    boolean knownPipelineTarget(AgentCapabilityCatalog catalog, String target) {
        if (catalog == null || target == null || target.isBlank()) {
            return false;
        }
        return catalog.allCapabilities().stream().anyMatch(capability -> capability != null
                && target.equals(capability.name())
                && capability.type() == AgentCapabilityType.PIPELINE);
    }

    List<String> knownCapabilityNames(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        return java.util.stream.Stream.concat(catalog.visible().stream(), catalog.deferrable().stream())
                .map(AgentCapability::name)
                .filter(name -> name != null)
                .sorted()
                .toList();
    }

    List<String> executableAgentNames(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        return java.util.stream.Stream.concat(catalog.visible().stream(), catalog.deferrable().stream())
                .filter(capability -> matchesExecutableAgent(capability, capability == null ? null : capability.name()))
                .map(AgentCapability::name)
                .filter(name -> name != null)
                .sorted()
                .toList();
    }

    List<String> executablePipelineNames(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        return java.util.stream.Stream.concat(catalog.visible().stream(), catalog.deferrable().stream())
                .filter(capability -> matchesExecutablePipeline(capability, capability == null ? null : capability.name()))
                .map(AgentCapability::name)
                .filter(name -> name != null)
                .sorted()
                .toList();
    }

    List<String> knownSkillNames(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        return java.util.stream.Stream.concat(catalog.visible().stream(), catalog.deferrable().stream())
                .filter(capability -> capability != null && capability.type() == AgentCapabilityType.SKILL)
                .filter(capability -> !capability.requiresApproval())
                .filter(capability -> capability.availability().isAvailable())
                .map(AgentCapability::name)
                .filter(name -> name != null)
                .sorted()
                .toList();
    }

    private boolean matchesSkillCapability(AgentCapability capability, String target) {
        if (capability == null || target == null || target.isBlank()) {
            return false;
        }
        if (capability.type() != AgentCapabilityType.SKILL
                || capability.requiresApproval()
                || !capability.availability().isAvailable()) {
            return false;
        }
        String normalizedTarget = target.trim();
        Object id = capability.metadata().get("id");
        Object name = capability.metadata().get("name");
        return normalizedTarget.equals(capability.name())
                || capability.name().equals("skill:" + normalizedTarget)
                || normalizedTarget.equals(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(id))
                || normalizedTarget.equals(AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(name));
    }

    private boolean matchesExecutableAgent(AgentCapability capability, String target) {
        return capability != null
                && target.equals(capability.name())
                && (capability.type() == AgentCapabilityType.SYSTEM_AGENT
                || capability.type() == AgentCapabilityType.TOOL_AGENT
                || capability.type() == AgentCapabilityType.CUSTOM_AGENT)
                && capability.availability().isAvailable();
    }

    private boolean matchesExecutablePipeline(AgentCapability capability, String target) {
        return capability != null
                && target.equals(capability.name())
                && capability.type() == AgentCapabilityType.PIPELINE
                && capability.availability().isAvailable();
    }
}

