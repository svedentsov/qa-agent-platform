package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Описывает пользовательских агентов и выбранные для них навыки.
 */
final class AgentCustomCapabilityFactory {

    List<AgentCapability> buildCustomAgents(List<AgentInvocationDto> mentions, CapabilityProfile profile) {
        if (mentions == null || mentions.isEmpty()) {
            return List.of();
        }
        return mentions.stream()
                .filter(mention -> mention != null && mention.isCustomAgent())
                .map(mention -> customAgentCapability(mention, profile))
                .toList();
    }

    List<AgentCapability> buildSkills(List<AgentInvocationDto> mentions, CapabilityProfile profile) {
        if (mentions == null || mentions.isEmpty()) {
            return List.of();
        }
        List<AgentCapability> capabilities = new ArrayList<>();
        for (AgentInvocationDto mention : mentions) {
            if (mention == null || !mention.isCustomAgent()) {
                continue;
            }
            String ownerAgent = customAgentCapabilityName(mention);
            if (mention.skills() != null) {
                mention.skills().stream()
                        .filter(skill -> skill != null)
                        .map(skill -> skillCapability(skill, ownerAgent, profile))
                        .forEach(capabilities::add);
            }
            if (mention.skillIds() != null) {
                mention.skillIds().stream()
                        .filter(skillId -> skillId != null && !skillId.isBlank())
                        .map(skillId -> skillIdCapability(skillId, ownerAgent, profile))
                        .forEach(capabilities::add);
            }
        }
        return capabilities;
    }

    private AgentCapability customAgentCapability(AgentInvocationDto mention, CapabilityProfile profile) {
        String capabilityName = customAgentCapabilityName(mention);
        Map<String, Object> metadata = new LinkedHashMap<>();
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "id", mention.id());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "displayName", mention.name());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "modelName", mention.modelName());
        metadata.put("skillCount", mention.skills() == null ? 0 : mention.skills().size());
        metadata.put("skillIdCount", mention.skillIds() == null ? 0 : mention.skillIds().size());
        metadata.put("hasPrompt", mention.prompt() != null && !mention.prompt().isBlank());
        return new AgentCapability(
                capabilityName,
                AgentCapabilityType.CUSTOM_AGENT,
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(mention.description(), "Пользовательский агент, выбранный пользователем."),
                profile,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                metadata,
                List.of("custom-agent")
        );
    }

    private String customAgentCapabilityName(AgentInvocationDto mention) {
        return AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(mention.id(), mention.name(), "custom-agent");
    }

    private AgentCapability skillCapability(SkillInvocationDto skill, String ownerAgent, CapabilityProfile profile) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "id", skill.id());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "name", skill.name());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "version", skill.version());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "versionId", skill.versionId());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "contentHash", skill.contentHash());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "validationStatus", skill.validationStatus());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "sourceType", skill.sourceType());
        AgentCapabilityMetadataSupport.putIfPresent(metadata, "ownerAgent", ownerAgent);
        metadata.put("fileCount", skill.filesOrEmpty().size());
        return new AgentCapability(
                skillCapabilityName(skill.id(), skill.name()),
                AgentCapabilityType.SKILL,
                AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(skill.description(), "Навык агентского режима, доступный выбранному пользовательскому агенту."),
                profile,
                false,
                true,
                false,
                skillAvailability(skill),
                metadata,
                List.of("skill", "custom-agent-skill")
        );
    }

    private AgentCapability skillIdCapability(String skillId, String ownerAgent, CapabilityProfile profile) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("id", skillId.trim());
        metadata.put("ownerAgent", ownerAgent);
        metadata.put("resolved", false);
        return new AgentCapability(
                skillCapabilityName(skillId, null),
                AgentCapabilityType.SKILL,
                "Указанный навык агентского режима. Метаданные будут отложенно загружены для агента-владельца.",
                profile,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                metadata,
                List.of("skill", "skill-reference", "custom-agent-skill")
        );
    }

    private String skillCapabilityName(String id, String name) {
        String raw = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(id, name, "skill");
        return "skill:" + raw;
    }

    private CapabilityAvailability skillAvailability(SkillInvocationDto skill) {
        String validationStatus = skill.validationStatus();
        if (validationStatus != null && validationStatus.equalsIgnoreCase("INVALID")) {
            return CapabilityAvailability.unavailable("Статус валидации навыка: недействителен.");
        }
        return CapabilityAvailability.available();
    }
}
