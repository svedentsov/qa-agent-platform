package com.svedentsov.qa.agentops.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScenarioGeneratorWorkspaceResponse(
        List<AgentOptionDto> agents,
        List<OptionDto> domains,
        List<KnowledgeSourceOptionDto> knowledgeSources,
        List<OptionDto> checkTypes,
        List<OptionDto> generationLevels,
        List<OptionDto> languages,
        List<ScenarioGenerationPresetResponse> presets,
        DefaultSettingsDto defaults,
        LimitsDto limits
) {

    @Builder
    public record AgentOptionDto(
            String id,
            String name,
            String description,
            String level,
            String category,
            List<String> tags
    ) {
    }

    @Builder
    public record OptionDto(
            String value,
            String label,
            String description
    ) {
    }

    @Builder
    public record KnowledgeSourceOptionDto(
            UUID id,
            String name,
            String status,
            String description
    ) {
    }

    @Builder
    public record DefaultSettingsDto(
            List<String> checkTypes,
            String generationLevel,
            int scenarioCount,
            BigDecimal creativity,
            String language,
            Map<String, Object> additionalSettings
    ) {
    }

    @Builder
    public record LimitsDto(
            int minScenarioCount,
            int maxScenarioCount,
            int maxGoalLength,
            int maxSelectedKnowledgeSources
    ) {
    }
}
